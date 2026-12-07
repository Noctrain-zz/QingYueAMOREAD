package com.qingyue.reader.ui.components

import android.annotation.SuppressLint
import android.util.Log
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.qingyue.reader.data.remote.SiteClient
import com.qingyue.reader.ui.theme.LocalAppleColors
import kotlinx.coroutines.delay
import org.json.JSONObject
import org.json.JSONTokener

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun CloudflareVerifyOverlay(
    targetUrl: String,
    effectiveUserAgent: String,
    onVerified: (verifiedUrl: String, verifiedHtml: String?) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalAppleColors.current
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var loadProgress by remember { mutableIntStateOf(0) }
    var pageFinishTick by remember { mutableIntStateOf(0) }
    var statusText by remember { mutableStateOf("等待验证...") }
    var verifiedTriggered by remember { mutableStateOf(false) }

    fun completeVerification(wv: WebView?, fallbackIfStillChallenge: Boolean) {
        if (verifiedTriggered) return
        if (wv == null) {
            verifiedTriggered = true
            statusText = "验证已通过，正在返回..."
            runCatching { CookieManager.getInstance().flush() }
            onVerified(targetUrl, null)
            return
        }
        val currentUrl = wv.url ?: targetUrl
        wv.evaluateJavascript("(function(){try{return document.documentElement?document.documentElement.outerHTML:'';}catch(e){return '';}})();") { raw ->
            if (verifiedTriggered) return@evaluateJavascript
            verifiedTriggered = true
            statusText = "验证已通过，正在返回..."
            runCatching { CookieManager.getInstance().flush() }
            val html = runCatching { JSONTokener(raw).nextValue() as? String }.getOrNull()
            val validHtml = html?.takeIf {
                it.length > 200 && !SiteClient.isCloudflareChallengeHtml(200, null, null, it)
            }
            if (validHtml == null && !fallbackIfStillChallenge) {
                verifiedTriggered = false
                statusText = "等待验证..."
                return@evaluateJavascript
            }
            runCatching {
                Log.d("QingYueVerify", "Verification completed at $currentUrl (htmlLen=${validHtml?.length ?: 0})")
            }
            onVerified(currentUrl, validHtml)
        }
    }

    fun inspectCurrentVerificationState(wv: WebView) {
        if (verifiedTriggered) return
        wv.evaluateJavascript(
            "(function(){try{var b=document.body?document.body.innerText:'';return JSON.stringify({t:document.title||'',c:b.length,links:document.links?document.links.length:0,body:b.slice(0,600),cf:!!(document.querySelector('#challenge-running,#challenge-form,.cf-turnstile,iframe[src*=\"challenges.cloudflare.com\"]')||window._cf_chl_opt)});}catch(e){return '';}})();"
        ) { raw ->
            if (verifiedTriggered) return@evaluateJavascript
            val jsonText = runCatching { JSONTokener(raw).nextValue() as? String }.getOrNull() ?: return@evaluateJavascript
            val obj = runCatching { JSONObject(jsonText) }.getOrNull() ?: return@evaluateJavascript
            val title = obj.optString("t")
            val textLen = obj.optInt("c", 0)
            val linkCount = obj.optInt("links", 0)
            val bodySnippet = obj.optString("body")
            val isChallengeDom = obj.optBoolean("cf", true)
            val isChallengeTitle = title.contains("Just a moment", ignoreCase = true) ||
                title.contains("请稍候", ignoreCase = true) ||
                title.contains("Attention Required", ignoreCase = true) ||
                title.contains("安全验证")
            val hasChallengeBody = bodySnippet.contains("正在进行安全验证") ||
                bodySnippet.contains("Verify you are human", ignoreCase = true) ||
                bodySnippet.contains("确认您是真人") ||
                bodySnippet.contains("Checking your browser", ignoreCase = true)

            if (!isChallengeDom && !isChallengeTitle && !hasChallengeBody && linkCount >= 6 && textLen > 120) {
                completeVerification(wv, fallbackIfStillChallenge = false)
            }
        }
    }

    LaunchedEffect(targetUrl) {
        verifiedTriggered = false
        statusText = "等待验证..."
        while (!verifiedTriggered) {
            delay(900L)
            val wv = webViewRef ?: continue
            inspectCurrentVerificationState(wv)
        }
    }

    LaunchedEffect(pageFinishTick) {
        if (pageFinishTick > 0 && !verifiedTriggered) {
            delay(350L)
            webViewRef?.let { inspectCurrentVerificationState(it) }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.apply {
                stopLoading()
                destroy()
            }
            webViewRef = null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .clickable(enabled = true, onClick = {})
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.navBarGlass)
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "关闭",
                        tint = colors.primaryText
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "站点人机验证",
                        color = colors.primaryText,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "请轻点下方勾选框，验证通过后将自动返回",
                        color = colors.secondaryText,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = { webViewRef?.reload() }
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "刷新",
                        tint = colors.accentBlue
                    )
                }
                TextButton(onClick = { completeVerification(webViewRef, fallbackIfStillChallenge = true) }) {
                    Text(
                        text = "已完成",
                        color = colors.accent,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp
                    )
                }
            }

            if (loadProgress in 1..99) {
                LinearProgressIndicator(
                    progress = { loadProgress / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp),
                    color = colors.accent,
                    trackColor = colors.separator.copy(alpha = 0.35f)
                )
            } else {
                HorizontalDivider(thickness = 0.5.dp, color = colors.separator)
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                loadsImagesAutomatically = true
                                javaScriptCanOpenWindowsAutomatically = true
                                setSupportMultipleWindows(false)
                                mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                                useWideViewPort = true
                                loadWithOverviewMode = true
                                cacheMode = WebSettings.LOAD_DEFAULT
                            }
                            val targetWebView = this
                            CookieManager.getInstance().apply {
                                setAcceptCookie(true)
                                setAcceptThirdPartyCookies(targetWebView, true)
                            }
                            webChromeClient = object : WebChromeClient() {
                                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                    loadProgress = newProgress
                                }

                                override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                                    consoleMessage?.let { msg ->
                                        runCatching {
                                            Log.d(
                                                "QingYueVerify",
                                                "WV console [${msg.messageLevel()}]: ${msg.message()}"
                                            )
                                        }
                                    }
                                    return super.onConsoleMessage(consoleMessage)
                                }
                            }
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): Boolean {
                                    return false
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    if (!url.isNullOrBlank() && url != "about:blank") {
                                        runCatching { Log.d("QingYueVerify", "VerifyOverlay onPageFinished: $url") }
                                        pageFinishTick++
                                    }
                                }
                            }
                            loadUrl(targetUrl)
                            webViewRef = this
                        }
                    },
                    update = { view ->
                        if (webViewRef == null) {
                            webViewRef = view
                        }
                    }
                )

                Surface(
                    shape = CircleShape,
                    color = colors.primaryText.copy(alpha = 0.88f),
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 18.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Spacer(modifier = Modifier.width(2.dp))
                        Text(
                            text = statusText,
                            color = colors.card,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}
