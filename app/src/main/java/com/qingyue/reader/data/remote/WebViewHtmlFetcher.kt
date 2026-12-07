package com.qingyue.reader.data.remote

import android.annotation.SuppressLint
import android.content.Context
import android.net.http.SslError
import android.util.Base64
import android.util.Log
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Same-session concurrent HTML fetcher backed by Android WebView + window.fetch().
 * Used when a site is protected by Cloudflare/TLS fingerprinting and has already
 * been verified by the user. Never clicks or bypasses challenges.
 */
class WebViewHtmlFetcher(
    private val context: Context,
    private val effectiveUserAgent: String
) {

    private data class FetchResult(
        val status: Int,
        val cfMitigated: String?,
        val html: String,
        val error: String?,
        val contentType: String = ""
    )

    private val originMutex = Mutex()
    private val fallbackMutex = Mutex()
    private val pendingRequests = ConcurrentHashMap<String, CompletableDeferred<FetchResult>>()
    private val binaryUrlsLock = Any()
    private val activeBinaryUrlCounts = HashMap<String, Int>()
    private val reqCounter = AtomicLong(0L)

    @Volatile
    private var webView: WebView? = null

    @Volatile
    private var readyOrigin: String? = null

    @Volatile
    private var currentTargetHost: String = ""

    private inner class FetchBridge {
        @JavascriptInterface
        fun onResult(reqId: String, status: Int, cfMitigated: String?, html: String?) {
            val deferred = pendingRequests.remove(reqId) ?: return
            deferred.complete(
                FetchResult(
                    status = status,
                    cfMitigated = cfMitigated,
                    html = html.orEmpty(),
                    error = null
                )
            )
        }

        @JavascriptInterface
        fun onBinaryResult(reqId: String, status: Int, contentType: String?, base64: String?) {
            val deferred = pendingRequests.remove(reqId) ?: return
            deferred.complete(
                FetchResult(
                    status = status,
                    cfMitigated = null,
                    html = base64.orEmpty(),
                    error = null,
                    contentType = contentType.orEmpty()
                )
            )
        }

        @JavascriptInterface
        fun onError(reqId: String, error: String?) {
            val deferred = pendingRequests.remove(reqId) ?: return
            deferred.complete(
                FetchResult(
                    status = -1,
                    cfMitigated = null,
                    html = "",
                    error = error ?: "fetch error"
                )
            )
        }
    }

    fun clearFallbackHost(host: String) {
        val clean = host.trim()
        if (clean.isEmpty() || readyOrigin?.contains(clean, ignoreCase = true) == true) {
            readyOrigin = null
        }
    }

    suspend fun warmOrigin(baseUrl: String) {
        val origin = extractOrigin(baseUrl) ?: return
        runCatching { ensureOriginReady(origin) }
    }

    suspend fun fetchHtmlGet(url: String, timeoutMs: Long = 15_000L): String =
        fetchViaJs(method = "GET", url = url, postBody = null, timeoutMs = timeoutMs)

    suspend fun fetchHtmlPost(url: String, gbkEncodedBody: String, timeoutMs: Long = 15_000L): String =
        fetchViaJs(method = "POST", url = url, postBody = gbkEncodedBody, timeoutMs = timeoutMs)

    suspend fun fetchBinaryGet(url: String, timeoutMs: Long = 10_000L): Pair<String, ByteArray> {
        val origin = extractOrigin(url) ?: throw IOException("Invalid image URL: $url")
        val startMs = System.currentTimeMillis()
        ensureOriginReady(origin)

        val reqId = "b_${reqCounter.incrementAndGet()}"
        val deferred = CompletableDeferred<FetchResult>()
        pendingRequests[reqId] = deferred

        val script = """
            (function() {
              var reqId = ${JSONObject.quote(reqId)};
              var url = ${JSONObject.quote(url)};
              fetch(url, {
                method: 'GET',
                credentials: 'include',
                cache: 'default',
                redirect: 'follow'
              }).then(function(resp) {
                var ct = resp.headers.get('content-type') || '';
                return resp.arrayBuffer().then(function(buf) {
                  var bytes = new Uint8Array(buf);
                  var chunk = 8192;
                  var parts = [];
                  for (var i = 0; i < bytes.length; i += chunk) {
                    parts.push(String.fromCharCode.apply(null, bytes.subarray(i, i + chunk)));
                  }
                  var b64 = btoa(parts.join(''));
                  window.QingYueFetchBridge.onBinaryResult(reqId, resp.status, ct, b64);
                });
              }).catch(function(err) {
                window.QingYueFetchBridge.onError(reqId, String(err && err.message ? err.message : err));
              });
            })();
        """.trimIndent()

        try {
            synchronized(binaryUrlsLock) {
                activeBinaryUrlCounts[url] = (activeBinaryUrlCounts[url] ?: 0) + 1
            }
            val result = withTimeout(timeoutMs) {
                withContext(Dispatchers.Main) {
                    val wv = ensureWebView()
                    wv.evaluateJavascript(script, null)
                }
                deferred.await()
            }
            val elapsed = System.currentTimeMillis() - startMs
            if (result.error != null) {
                throw IOException(result.error)
            }
            if (result.status !in 200..299) {
                throw SiteClient.HttpStatusException(result.status)
            }
            val bytes = runCatching { Base64.decode(result.html, Base64.DEFAULT) }
                .getOrElse { throw IOException("Invalid base64 image payload", it) }
            if (bytes.isEmpty()) {
                throw IOException("图片内容为空")
            }
            logPerf("WV-bin GET $url -> HTTP ${result.status} (${bytes.size}B) in ${elapsed}ms")
            return result.contentType.ifBlank { "image/png" } to bytes
        } finally {
            pendingRequests.remove(reqId)
            synchronized(binaryUrlsLock) {
                val count = (activeBinaryUrlCounts[url] ?: 1) - 1
                if (count <= 0) {
                    activeBinaryUrlCounts.remove(url)
                } else {
                    activeBinaryUrlCounts[url] = count
                }
            }
        }
    }

    private suspend fun fetchViaJs(
        method: String,
        url: String,
        postBody: String?,
        timeoutMs: Long
    ): String {
        val parsedUrl = url.toHttpUrlOrNull()
        val host = parsedUrl?.host.orEmpty()
        val origin = extractOrigin(url)
            ?: return fetchSerialFallback(url = url, postBody = postBody, timeoutMs = timeoutMs)

        val startMs = System.currentTimeMillis()
        val warmHtml = ensureOriginReady(origin)
        if (method == "GET" && warmHtml != null && isOriginRootUrl(url, origin)) {
            val elapsed = System.currentTimeMillis() - startMs
            logPerf("WV-warm $method $url -> HTTP 200 in ${elapsed}ms (${warmHtml.length} chars)")
            return warmHtml
        }

        val reqId = "r_${reqCounter.incrementAndGet()}"
        val deferred = CompletableDeferred<FetchResult>()
        pendingRequests[reqId] = deferred

        val isPost = postBody != null
        val script = """
            (function() {
              var reqId = ${JSONObject.quote(reqId)};
              var url = ${JSONObject.quote(url)};
              var isPost = $isPost;
              var postBody = ${JSONObject.quote(postBody.orEmpty())};
              var opts = {
                method: isPost ? 'POST' : 'GET',
                credentials: 'include',
                cache: 'no-store',
                redirect: 'follow'
              };
              if (isPost) {
                opts.headers = { 'Content-Type': 'application/x-www-form-urlencoded; charset=GBK' };
                opts.body = postBody;
              }
              fetch(url, opts).then(function(resp) {
                var ct = resp.headers.get('content-type') || '';
                var cf = resp.headers.get('cf-mitigated') || '';
                return resp.arrayBuffer().then(function(buf) {
                  var bytes = new Uint8Array(buf);
                  var headLen = Math.min(bytes.length, 2048);
                  var head = '';
                  for (var i = 0; i < headLen; i++) {
                    head += String.fromCharCode(bytes[i]);
                  }
                  var isUtf8 = /charset\s*=\s*["']?utf-8/i.test(ct) || /charset\s*=\s*["']?utf-8/i.test(head);
                  var html = '';
                  try {
                    html = new TextDecoder(isUtf8 ? 'utf-8' : 'gbk').decode(buf);
                  } catch (e) {
                    html = new TextDecoder('utf-8').decode(buf);
                  }
                  window.QingYueFetchBridge.onResult(reqId, resp.status, cf, html);
                });
              }).catch(function(err) {
                window.QingYueFetchBridge.onError(reqId, String(err && err.message ? err.message : err));
              });
            })();
        """.trimIndent()

        try {
            val result = withTimeout(timeoutMs) {
                withContext(Dispatchers.Main) {
                    val wv = ensureWebView()
                    wv.evaluateJavascript(script, null)
                }
                deferred.await()
            }

            val elapsed = System.currentTimeMillis() - startMs
            if (result.error != null) {
                logPerf("WV-fetch $method $url JS error after ${elapsed}ms: ${result.error}, falling back to serial load")
                readyOrigin = null
                return fetchSerialFallback(url = url, postBody = postBody, timeoutMs = timeoutMs)
            }

            logPerf("WV-fetch $method $url -> HTTP ${result.status} in ${elapsed}ms (${result.html.length} chars)")

            if (SiteClient.isCloudflareChallengeHtml(result.status, result.cfMitigated, null, result.html)) {
                readyOrigin = null
                throw SiteClient.ChallengeRequiredException(url, host)
            }
            if (result.status !in 200..299) {
                throw SiteClient.HttpStatusException(result.status)
            }
            if (result.html.isBlank()) {
                throw IOException("网页内容为空")
            }
            return result.html
        } finally {
            pendingRequests.remove(reqId)
        }
    }

    private suspend fun ensureOriginReady(origin: String): String? {
        if (readyOrigin.equals(origin, ignoreCase = true) && webView != null) {
            return null
        }
        return originMutex.withLock {
            if (readyOrigin.equals(origin, ignoreCase = true) && webView != null) {
                return@withLock null
            }
            val startMs = System.currentTimeMillis()
            val initTimeout = if (webView == null) 25_000L else 15_000L
            val html = loadPageSerialInternal(url = "$origin/", postBody = null, timeoutMs = initTimeout)
            readyOrigin = origin
            val elapsed = System.currentTimeMillis() - startMs
            logPerf("WV-origin ready for $origin in ${elapsed}ms")
            html
        }
    }

    private suspend fun fetchSerialFallback(
        url: String,
        postBody: String?,
        timeoutMs: Long
    ): String = fallbackMutex.withLock {
        val startMs = System.currentTimeMillis()
        val html = loadPageSerialInternal(url = url, postBody = postBody, timeoutMs = timeoutMs)
        extractOrigin(url)?.let { readyOrigin = it }
        val elapsed = System.currentTimeMillis() - startMs
        logPerf("WV-serial ${if (postBody != null) "POST" else "GET"} $url -> ${elapsed}ms (${html.length} chars)")
        html
    }

    private suspend fun loadPageSerialInternal(
        url: String,
        postBody: String?,
        timeoutMs: Long
    ): String {
        val host = url.toHttpUrlOrNull()?.host.orEmpty()
        if (host.isNotBlank()) {
            currentTargetHost = host
        }
        return withContext(Dispatchers.Main) {
            withTimeout(timeoutMs) {
                val wv = ensureWebView()
                val pageFinished = CompletableDeferred<Result<Unit>>()

                wv.webViewClient = createInterceptingWebViewClient(
                    onFinished = {
                        if (!pageFinished.isCompleted) {
                            pageFinished.complete(Result.success(Unit))
                        }
                    },
                    onFailed = { message ->
                        if (!pageFinished.isCompleted) {
                            pageFinished.complete(Result.failure(IOException(message)))
                        }
                    }
                )

                if (postBody != null) {
                    wv.postUrl(url, postBody.toByteArray(Charsets.ISO_8859_1))
                } else {
                    wv.loadUrl(url)
                }

                pageFinished.await().getOrThrow()

                var html = ""
                for (attempt in 0 until 5) {
                    delay(if (attempt == 0) 120L else 420L)
                    html = readOuterHtml(wv)
                    if (html.isNotBlank() && !SiteClient.isCloudflareChallengeHtml(200, null, null, html)) {
                        runCatching { CookieManager.getInstance().flush() }
                        return@withTimeout html
                    }
                }

                if (html.isBlank()) {
                    throw IOException("网页内容为空")
                }
                readyOrigin = null
                runCatching { Log.d("QingYueVerify", "WebViewHtmlFetcher still saw challenge at $url") }
                throw SiteClient.ChallengeRequiredException(url, host)
            }
        }
    }

    private fun createInterceptingWebViewClient(
        onFinished: () -> Unit = {},
        onFailed: (String) -> Unit = {}
    ): WebViewClient {
        return object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                return false
            }

            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                val reqUrl = request?.url ?: return null
                val reqHost = reqUrl.host?.lowercase().orEmpty()
                val targetHost = currentTargetHost.lowercase()
                val isSameOrSubHost = targetHost.isNotEmpty() && (
                    reqHost == targetHost ||
                        reqHost.endsWith(".$targetHost") ||
                        targetHost.endsWith(".$reqHost")
                    )
                val isCloudflare = reqHost.contains("cloudflare.com")
                if (!isSameOrSubHost && !isCloudflare) {
                    return emptyWebResponse()
                }
                val isExplicitBinary = synchronized(binaryUrlsLock) {
                    activeBinaryUrlCounts.containsKey(reqUrl.toString())
                }
                if (isExplicitBinary) {
                    return null
                }
                if (request.isForMainFrame == false && isSameOrSubHost) {
                    val path = reqUrl.encodedPath?.lowercase().orEmpty()
                    if (path.endsWith(".png") ||
                        path.endsWith(".jpg") ||
                        path.endsWith(".jpeg") ||
                        path.endsWith(".gif") ||
                        path.endsWith(".webp") ||
                        path.endsWith(".woff") ||
                        path.endsWith(".woff2") ||
                        path.endsWith(".ttf") ||
                        path.endsWith(".css")
                    ) {
                        return emptyWebResponse()
                    }
                }
                return null
            }

            override fun onPageFinished(view: WebView?, finishedUrl: String?) {
                if (finishedUrl.isNullOrBlank() || finishedUrl == "about:blank") return
                onFinished()
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                if (request?.isForMainFrame == true) {
                    onFailed("网页加载失败: ${error?.description ?: "未知错误"}")
                }
            }

            override fun onReceivedSslError(
                view: WebView?,
                handler: SslErrorHandler?,
                error: SslError?
            ) {
                handler?.cancel()
                onFailed("SSL 证书校验失败")
            }
        }
    }

    private fun emptyWebResponse(): WebResourceResponse {
        return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
    }

    private suspend fun readOuterHtml(wv: WebView): String {
        val deferred = CompletableDeferred<String>()
        wv.evaluateJavascript("(function(){try{return document.documentElement?document.documentElement.outerHTML:'';}catch(e){return '';}})();") { raw ->
            val decoded = decodeJsString(raw)
            if (!deferred.isCompleted) {
                deferred.complete(decoded)
            }
        }
        return deferred.await()
    }

    private fun decodeJsString(raw: String?): String {
        if (raw.isNullOrBlank() || raw == "null") return ""
        return runCatching {
            JSONTokener(raw).nextValue() as? String
        }.getOrNull() ?: raw.trim('"')
    }

    private fun extractOrigin(url: String): String? {
        val http = url.toHttpUrlOrNull() ?: return null
        val portPart = if ((http.scheme == "https" && http.port == 443) ||
            (http.scheme == "http" && http.port == 80)
        ) {
            ""
        } else {
            ":${http.port}"
        }
        return "${http.scheme.lowercase()}://${http.host.lowercase()}$portPart"
    }

    private fun isOriginRootUrl(url: String, origin: String): Boolean {
        val normalized = url.trim().trimEnd('/')
        return normalized.equals(origin.trimEnd('/'), ignoreCase = true)
    }

    private fun logPerf(msg: String) {
        runCatching { Log.d("QingYuePerf", msg) }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun ensureWebView(): WebView {
        webView?.let { return it }
        val wv = WebView(context.applicationContext).apply {
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                loadsImagesAutomatically = true
                blockNetworkImage = false
                mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                cacheMode = WebSettings.LOAD_DEFAULT
                useWideViewPort = true
                loadWithOverviewMode = true
            }
            addJavascriptInterface(FetchBridge(), "QingYueFetchBridge")
            webViewClient = createInterceptingWebViewClient()
            val targetWebView = this
            CookieManager.getInstance().apply {
                setAcceptCookie(true)
                setAcceptThirdPartyCookies(targetWebView, true)
            }
        }
        webView = wv
        return wv
    }
}
