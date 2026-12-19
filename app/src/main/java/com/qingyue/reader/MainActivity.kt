package com.qingyue.reader

import android.graphics.Color
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.qingyue.reader.ui.navigation.QingYueApp

/**
 * 轻量音量键翻页桥接：仅当阅读器前台活跃且用户开启「音量键翻页」时挂载回调，
 * 返回 true 表示消费该事件并阻止系统音量弹窗。
 */
object VolumeKeyPagingBridge {
    @Volatile
    var handler: ((isVolumeDown: Boolean) -> Boolean)? = null
}

class MainActivity : ComponentActivity() {
    private var volumeKeyConsumed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        val app = application as QingYueApplication
        val showColdSplash = savedInstanceState == null && app.consumeColdSplash()
        setContent {
            QingYueApp(
                repository = app.repository,
                showInitialSplash = showColdSplash
            )
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN) {
            val activeHandler = VolumeKeyPagingBridge.handler
            if (activeHandler != null) {
                return when (event.action) {
                    KeyEvent.ACTION_DOWN -> {
                        if (event.repeatCount > 0) {
                            if (volumeKeyConsumed) true else super.dispatchKeyEvent(event)
                        } else {
                            val consumed = activeHandler(code == KeyEvent.KEYCODE_VOLUME_DOWN)
                            volumeKeyConsumed = consumed
                            if (consumed) true else super.dispatchKeyEvent(event)
                        }
                    }
                    KeyEvent.ACTION_UP -> {
                        val wasConsumed = volumeKeyConsumed
                        volumeKeyConsumed = false
                        if (wasConsumed) true else super.dispatchKeyEvent(event)
                    }
                    else -> super.dispatchKeyEvent(event)
                }
            } else {
                volumeKeyConsumed = false
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onStop() {
        super.onStop()
        (application as? QingYueApplication)?.onHostStopped()
    }
}
