package com.qingyue.reader

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.qingyue.reader.ui.navigation.QingYueApp

class MainActivity : ComponentActivity() {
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
}
