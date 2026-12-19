package com.qingyue.reader.data.remote

import android.annotation.SuppressLint
import android.content.Context
import android.net.http.SslError
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.qingyue.reader.BuildConfig
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

internal class WebViewNavigationGate(
    private val maxConcurrentFetches: Int = 6
) {
    private val navMutex = Mutex()
    private val fetchSemaphore = Semaphore(maxConcurrentFetches)

    suspend fun <T> withConcurrentFetch(block: suspend () -> T): T {
        navMutex.withLock {
            fetchSemaphore.acquire()
        }
        return try {
            block()
        } finally {
            fetchSemaphore.release()
        }
    }

    suspend fun <T> withExclusiveNavigation(block: suspend () -> T): T {
        return navMutex.withLock {
            var acquired = 0
            try {
                while (acquired < maxConcurrentFetches) {
                    fetchSemaphore.acquire()
                    acquired++
                }
                block()
            } finally {
                repeat(acquired) {
                    fetchSemaphore.release()
                }
            }
        }
    }
}

/**
 * Same-session concurrent HTML fetcher backed by Android WebView + window.fetch().
 * Used when a site is protected by Cloudflare/TLS fingerprinting and has already
 * been verified by the user. Never clicks or bypasses challenges.
 */
class WebViewHtmlFetcher(
    private val context: Context,
    private val userAgentResolver: (String?) -> String
) {

    constructor(context: Context, effectiveUserAgent: String) : this(
        context = context,
        userAgentResolver = { effectiveUserAgent }
    )

    private data class FetchResult(
        val status: Int,
        val cfMitigated: String?,
        val html: String,
        val error: String?,
        val contentType: String = ""
    )

    private val navigationGate = WebViewNavigationGate()
    private val htmlFetchSemaphore = Semaphore(3)
    private val binaryFetchSemaphore = Semaphore(2)
    private val pendingRequests = ConcurrentHashMap<String, CompletableDeferred<FetchResult>>()
    private val binaryUrlsLock = Any()
    private val activeBinaryUrlCounts = HashMap<String, Int>()
    private val reqCounter = AtomicLong(0L)
    private val activeNavigations = AtomicInteger(0)
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var webView: WebView? = null

    @Volatile
    private var isWebViewPaused: Boolean = false

    @Volatile
    private var readyOrigin: String? = null

    @Volatile
    private var currentTargetHost: String = ""

    /** App 退到后台时立即休眠空闲的隐藏 WebView，降低后台渲染进程耗电与发热。 */
    fun onAppBackground() {
        mainHandler.post {
            if (pendingRequests.isEmpty() && activeNavigations.get() <= 0) {
                pauseWebViewOnMain()
            }
        }
    }

    private fun pauseWebViewOnMain() {
        val wv = webView ?: return
        if (!isWebViewPaused) {
            runCatching { wv.onPause() }
            isWebViewPaused = true
        }
    }

    private fun resumeWebViewOnMain(wv: WebView): Boolean {
        if (isWebViewPaused) {
            runCatching { wv.onResume() }
            isWebViewPaused = false
            return true
        }
        return false
    }

    private fun abortJsRequestAsync(reqId: String) {
        val quoted = JSONObject.quote(reqId)
        mainHandler.post {
            val wv = webView ?: return@post
            val script = "(function(){try{var m=window.__qyAbortMap;if(m&&m[$quoted]){m[$quoted].abort();delete m[$quoted];}}catch(e){}})();"
            runCatching { wv.evaluateJavascript(script, null) }
        }
    }

    private fun isTransientFetchError(message: String?): Boolean {
        val lower = message?.lowercase().orEmpty()
        return lower.contains("failed to fetch") ||
            lower.contains("abort") ||
            lower.contains("network") ||
            lower.contains("timeout") ||
            lower.contains("load failed") ||
            lower.contains("超时")
    }

    /** 保留同源 origin、Cookie 与 JS Bridge，仅清空已加载页面的 DOM 与定时脚本，防止隐藏页持续空转耗电。 */
    private fun stripHiddenDomAndTimersOnMain(wv: WebView) {
        val cleanupScript = """
            (function() {
              try {
                var hi = setTimeout(function() {}, 0);
                var start = Math.max(1, hi - 500);
                for (var i = start; i <= hi; i++) {
                  clearTimeout(i);
                  clearInterval(i);
                }
                if (document.body) document.body.innerHTML = '';
                if (document.head) document.head.innerHTML = '';
              } catch (e) {}
            })();
        """.trimIndent()
        runCatching { wv.evaluateJavascript(cleanupScript, null) }
    }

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

    suspend fun fetchHtmlGet(url: String, timeoutMs: Long = 18_000L): String =
        fetchViaJs(method = "GET", url = url, postBody = null, timeoutMs = timeoutMs)

    suspend fun fetchHtmlPost(
        url: String,
        encodedBody: String,
        charset: String = "GBK",
        timeoutMs: Long = 22_000L
    ): String = fetchViaJs(
        method = "POST",
        url = url,
        postBody = encodedBody,
        postCharset = charset,
        timeoutMs = timeoutMs
    )

    suspend fun fetchBinaryGet(url: String, timeoutMs: Long = 12_000L): Pair<String, ByteArray> {
        val origin = extractOrigin(url) ?: throw IOException("Invalid image URL: $url")
        val targetHost = url.toHttpUrlOrNull()?.host.orEmpty()
        val startMs = System.currentTimeMillis()

        var attemptResult: FetchResult? = null
        for (attempt in 0 until 2) {
            ensureOriginReady(origin)
            val maybeResult = binaryFetchSemaphore.withPermit {
                navigationGate.withConcurrentFetch {
                    if (!readyOrigin.equals(origin, ignoreCase = true) || webView == null) {
                        return@withConcurrentFetch null
                    }
                    if (targetHost.isNotBlank()) {
                        currentTargetHost = targetHost
                    }
                    val reqId = "b_${reqCounter.incrementAndGet()}_${UUID.randomUUID().toString().take(8)}"
                    val deferred = CompletableDeferred<FetchResult>()
                    pendingRequests[reqId] = deferred

                    val script = """
                        (function() {
                          var reqId = ${JSONObject.quote(reqId)};
                          var url = ${JSONObject.quote(url)};
                          window.__qyAbortMap = window.__qyAbortMap || {};
                          var ac = (typeof AbortController !== 'undefined') ? new AbortController() : null;
                          if (ac) window.__qyAbortMap[reqId] = ac;
                          var timer = setTimeout(function() { if (ac) ac.abort(); }, $timeoutMs);
                          function cleanup() {
                            clearTimeout(timer);
                            if (window.__qyAbortMap) delete window.__qyAbortMap[reqId];
                          }
                          var opts = {
                            method: 'GET',
                            credentials: 'include',
                            cache: 'default',
                            redirect: 'follow'
                          };
                          if (ac) opts.signal = ac.signal;
                          fetch(url, opts).then(function(resp) {
                            var ct = resp.headers.get('content-type') || '';
                            return resp.arrayBuffer().then(function(buf) {
                              cleanup();
                              if (buf.byteLength > $MAX_JS_BINARY_BYTES) {
                                window.QingYueFetchBridge.onError(reqId, 'Image response too large');
                                return;
                              }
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
                            cleanup();
                            window.QingYueFetchBridge.onError(reqId, String(err && err.message ? err.message : err));
                          });
                        })();
                    """.trimIndent()

                    var completedNormally = false
                    try {
                        synchronized(binaryUrlsLock) {
                            activeBinaryUrlCounts[url] = (activeBinaryUrlCounts[url] ?: 0) + 1
                        }
                        val dispatched = withContext(Dispatchers.Main) {
                            val wv = webView
                            if (wv == null || !readyOrigin.equals(origin, ignoreCase = true)) {
                                return@withContext null
                            }
                            resumeWebViewOnMain(wv)
                        } ?: return@withConcurrentFetch null
                        if (dispatched) {
                            delay(35L)
                        }
                        val injected = withContext(Dispatchers.Main) {
                            val wv = webView
                            if (wv == null || !readyOrigin.equals(origin, ignoreCase = true)) {
                                return@withContext false
                            }
                            wv.evaluateJavascript(script, null)
                            true
                        }
                        if (!injected) {
                            return@withConcurrentFetch null
                        }
                        val fetched = withTimeoutOrNull(timeoutMs) { deferred.await() }
                            ?: throw IOException("图片请求超时")
                        completedNormally = true
                        fetched
                    } finally {
                        pendingRequests.remove(reqId)
                        if (!completedNormally) {
                            abortJsRequestAsync(reqId)
                        }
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
            }
            if (maybeResult != null) {
                attemptResult = maybeResult
                break
            }
        }
        val result = attemptResult ?: throw IOException("WebView origin not ready for $origin")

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
    }

    private suspend fun fetchViaJs(
        method: String,
        url: String,
        postBody: String?,
        postCharset: String = "GBK",
        timeoutMs: Long
    ): String {
        val parsedUrl = url.toHttpUrlOrNull()
        val host = parsedUrl?.host.orEmpty()
        val origin = extractOrigin(url)
            ?: return fetchSerialFallback(url = url, postBody = postBody, timeoutMs = timeoutMs)

        val startMs = System.currentTimeMillis()
        var attemptResult: FetchResult? = null
        var lastTimeoutError: IOException? = null
        for (attempt in 0 until 2) {
            val warmHtml = ensureOriginReady(origin)
            if (method == "GET" && warmHtml != null && isOriginRootUrl(url, origin)) {
                val elapsed = System.currentTimeMillis() - startMs
                logPerf("WV-warm $method $url -> HTTP 200 in ${elapsed}ms (${warmHtml.length} chars)")
                attemptResult = FetchResult(
                    status = 200,
                    cfMitigated = null,
                    html = warmHtml,
                    error = null
                )
                break
            }

            var timedOutThisAttempt = false
            val maybeResult = htmlFetchSemaphore.withPermit {
                navigationGate.withConcurrentFetch {
                    if (!readyOrigin.equals(origin, ignoreCase = true) || webView == null) {
                        return@withConcurrentFetch null
                    }
                    if (host.isNotBlank()) {
                        currentTargetHost = host
                    }
                    val reqId = "r_${reqCounter.incrementAndGet()}_${UUID.randomUUID().toString().take(8)}"
                    val deferred = CompletableDeferred<FetchResult>()
                    pendingRequests[reqId] = deferred

                    val isPost = postBody != null
                    val script = """
                        (function() {
                          var reqId = ${JSONObject.quote(reqId)};
                          var url = ${JSONObject.quote(url)};
                          var isPost = $isPost;
                          var postBody = ${JSONObject.quote(postBody.orEmpty())};
                          window.__qyAbortMap = window.__qyAbortMap || {};
                          var ac = (typeof AbortController !== 'undefined') ? new AbortController() : null;
                          if (ac) window.__qyAbortMap[reqId] = ac;
                          var timer = setTimeout(function() { if (ac) ac.abort(); }, $timeoutMs);
                          function cleanup() {
                            clearTimeout(timer);
                            if (window.__qyAbortMap) delete window.__qyAbortMap[reqId];
                          }
                          var opts = {
                            method: isPost ? 'POST' : 'GET',
                            credentials: 'include',
                            cache: 'no-store',
                            redirect: 'follow'
                          };
                          if (ac) opts.signal = ac.signal;
                          if (isPost) {
                            opts.headers = {
                              'Content-Type': 'application/x-www-form-urlencoded; charset=' + ${JSONObject.quote(postCharset)}
                            };
                            opts.body = postBody;
                          }
                          fetch(url, opts).then(function(resp) {
                            var ct = resp.headers.get('content-type') || '';
                            var cf = resp.headers.get('cf-mitigated') || '';
                            return resp.arrayBuffer().then(function(buf) {
                              cleanup();
                              if (buf.byteLength > $MAX_JS_HTML_BYTES) {
                                window.QingYueFetchBridge.onError(reqId, 'HTML response too large');
                                return;
                              }
                              var bytes = new Uint8Array(buf);
                              var headLen = Math.min(bytes.length, 2048);
                              var head = '';
                              for (var i = 0; i < headLen; i++) {
                                head += String.fromCharCode(bytes[i]);
                              }
                              var charset = '';
                              var ctMatch = /charset\s*=\s*["']?([a-z0-9_-]+)/i.exec(ct);
                              if (ctMatch) {
                                charset = ctMatch[1].toLowerCase();
                              } else {
                                var metaMatch = /<meta[^>]+charset\s*=\s*["']?([a-z0-9_-]+)/i.exec(head);
                                if (metaMatch) {
                                  charset = metaMatch[1].toLowerCase();
                                }
                              }
                              var isGbk = charset === 'gbk' || charset === 'gb2312' || charset === 'gb18030';
                              var html = '';
                              try {
                                html = new TextDecoder(isGbk ? 'gbk' : 'utf-8').decode(buf);
                              } catch (e) {
                                html = new TextDecoder('utf-8').decode(buf);
                              }
                              window.QingYueFetchBridge.onResult(reqId, resp.status, cf, html);
                            });
                          }).catch(function(err) {
                            cleanup();
                            window.QingYueFetchBridge.onError(reqId, String(err && err.message ? err.message : err));
                          });
                        })();
                    """.trimIndent()

                    var completedNormally = false
                    try {
                        val wasPaused = withContext(Dispatchers.Main) {
                            val wv = webView
                            if (wv == null || !readyOrigin.equals(origin, ignoreCase = true)) {
                                return@withContext null
                            }
                            resumeWebViewOnMain(wv)
                        } ?: return@withConcurrentFetch null
                        if (wasPaused) {
                            delay(35L)
                        }
                        val injected = withContext(Dispatchers.Main) {
                            val wv = webView
                            if (wv == null || !readyOrigin.equals(origin, ignoreCase = true)) {
                                return@withContext false
                            }
                            wv.evaluateJavascript(script, null)
                            true
                        }
                        if (!injected) {
                            return@withConcurrentFetch null
                        }
                        val fetched = withTimeoutOrNull(timeoutMs) { deferred.await() }
                        if (fetched == null) {
                            timedOutThisAttempt = true
                            return@withConcurrentFetch null
                        }
                        completedNormally = true
                        fetched
                    } finally {
                        pendingRequests.remove(reqId)
                        if (!completedNormally) {
                            abortJsRequestAsync(reqId)
                        }
                    }
                }
            }
            if (timedOutThisAttempt) {
                lastTimeoutError = IOException("网页请求超时")
                if (attempt == 0) {
                    logPerf("WV-fetch $method $url timed out on attempt 1, retrying once")
                    delay(350L)
                    continue
                }
                readyOrigin = null
                throw lastTimeoutError
            }
            if (maybeResult != null) {
                if (maybeResult.error != null && isTransientFetchError(maybeResult.error) && attempt == 0) {
                    logPerf("WV-fetch $method $url transient error (${maybeResult.error}), retrying once")
                    delay(350L)
                    continue
                }
                attemptResult = maybeResult
                break
            }
        }
        val result = attemptResult ?: FetchResult(
            status = -1,
            cfMitigated = null,
            html = "",
            error = "WebView origin switched during fetch"
        )

        val elapsed = System.currentTimeMillis() - startMs
        if (result.error != null) {
            if (result.error.contains("too large", ignoreCase = true)) {
                throw IOException("网页响应体积过大")
            }
            if (isTransientFetchError(result.error)) {
                readyOrigin = null
                throw IOException("网页请求超时")
            }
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
    }

    private suspend fun ensureOriginReady(origin: String): String? {
        if (readyOrigin.equals(origin, ignoreCase = true) && webView != null) {
            return null
        }
        return navigationGate.withExclusiveNavigation {
            if (readyOrigin.equals(origin, ignoreCase = true) && webView != null) {
                return@withExclusiveNavigation null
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
    ): String = navigationGate.withExclusiveNavigation {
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
        readyOrigin = null
        if (host.isNotBlank()) {
            currentTargetHost = host
        }
        activeNavigations.incrementAndGet()
        return try {
            withContext(Dispatchers.Main) {
                val wv = ensureWebView()
                resumeWebViewOnMain(wv)
                try {
                    withTimeoutOrNull(timeoutMs) {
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
                                stripHiddenDomAndTimersOnMain(wv)
                                return@withTimeoutOrNull html
                            }
                        }

                        if (html.isBlank()) {
                            throw IOException("网页内容为空")
                        }
                        readyOrigin = null
                        if (BuildConfig.DEBUG) {
                            runCatching { Log.d("QingYueVerify", "WebViewHtmlFetcher still saw challenge at $url") }
                        }
                        throw SiteClient.ChallengeRequiredException(url, host)
                    } ?: throw IOException("网页加载超时")
                } catch (t: Throwable) {
                    readyOrigin = null
                    withContext(NonCancellable + Dispatchers.Main) {
                        runCatching {
                            wv.stopLoading()
                            wv.webViewClient = createInterceptingWebViewClient()
                        }
                    }
                    throw t
                }
            }
        } finally {
            activeNavigations.decrementAndGet()
        }
    }

    private fun createInterceptingWebViewClient(
        onFinished: () -> Unit = {},
        onFailed: (String) -> Unit = {}
    ): WebViewClient {
        return object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val targetUrl = request?.url?.toString()
                return !isAllowedNavigationUrl(targetUrl, currentTargetHost)
            }

            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                val reqUrl = request?.url ?: return null
                val reqHost = reqUrl.host?.lowercase().orEmpty()
                val targetHost = currentTargetHost.lowercase()
                val isSameOrSubHost = isSameOrSubHost(reqHost, targetHost)
                val isCloudflare = isCloudflareHost(reqHost)
                if (!isSameOrSubHost && !isCloudflare) {
                    return blockedWebResponse()
                }
                val hasActiveBinaryFetch = synchronized(binaryUrlsLock) {
                    activeBinaryUrlCounts.containsKey(reqUrl.toString()) || activeBinaryUrlCounts.isNotEmpty()
                }
                if (hasActiveBinaryFetch && request.isForMainFrame == false) {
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

            override fun onRenderProcessGone(
                view: WebView?,
                detail: RenderProcessGoneDetail?
            ): Boolean {
                if (BuildConfig.DEBUG) {
                    runCatching {
                        Log.w(
                            "QingYueVerify",
                            "WebViewHtmlFetcher render process gone (didCrash=${detail?.didCrash()})"
                        )
                    }
                }
                handleRenderProcessGone(view)
                onFailed("WebView 渲染进程已重置，请重试")
                return true
            }
        }
    }

    private fun handleRenderProcessGone(view: WebView?) {
        readyOrigin = null
        isWebViewPaused = false
        val target = view ?: webView
        if (webView === view || view == null) {
            webView = null
        }
        target?.let { wv ->
            runCatching {
                wv.stopLoading()
                wv.webViewClient = WebViewClient()
                (wv.parent as? ViewGroup)?.removeView(wv)
                wv.removeAllViews()
                wv.destroy()
            }
        }
        val snapshotIds = pendingRequests.keys.toList()
        snapshotIds.forEach { reqId ->
            pendingRequests.remove(reqId)?.complete(
                FetchResult(
                    status = -1,
                    cfMitigated = null,
                    html = "",
                    error = "WebView render process gone"
                )
            )
        }
    }

    private fun emptyWebResponse(): WebResourceResponse {
        return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
    }

    private fun blockedWebResponse(): WebResourceResponse {
        return WebResourceResponse(
            "text/plain",
            "utf-8",
            403,
            "Blocked",
            emptyMap(),
            ByteArrayInputStream(ByteArray(0))
        )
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
        if (!BuildConfig.DEBUG) return
        runCatching { Log.d("QingYuePerf", msg) }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun ensureWebView(): WebView {
        webView?.let { existing ->
            val resolvedUa = userAgentResolver(existing.settings.userAgentString)
            if (resolvedUa.isNotBlank() && existing.settings.userAgentString != resolvedUa) {
                existing.settings.userAgentString = resolvedUa
            }
            return existing
        }
        val wv = WebView(context.applicationContext).apply {
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                loadsImagesAutomatically = true
                blockNetworkImage = false
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                cacheMode = WebSettings.LOAD_DEFAULT
                useWideViewPort = true
                loadWithOverviewMode = true
                val resolvedUa = userAgentResolver(userAgentString)
                if (resolvedUa.isNotBlank()) {
                    userAgentString = resolvedUa
                }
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
        isWebViewPaused = false
        return wv
    }

    companion object {
        private const val MAX_JS_HTML_BYTES = 8 * 1024 * 1024
        private const val MAX_JS_BINARY_BYTES = 6 * 1024 * 1024

        internal fun isCloudflareHost(host: String): Boolean {
            val normalized = host.trim().trimEnd('.').lowercase()
            return normalized == "cloudflare.com" || normalized.endsWith(".cloudflare.com")
        }

        private val COMMON_MULTI_LABEL_PUBLIC_SUFFIXES = setOf(
            "co.uk", "org.uk", "ac.uk", "gov.uk",
            "com.cn", "net.cn", "org.cn", "gov.cn", "edu.cn",
            "com.tw", "org.tw", "com.hk", "org.hk",
            "co.jp", "ne.jp", "or.jp", "com.au", "net.au",
            "pages.dev", "workers.dev", "github.io", "gitlab.io",
            "vercel.app", "netlify.app", "herokuapp.com", "appspot.com"
        )

        internal fun isSameOrSubHost(requestHost: String, targetHost: String): Boolean {
            val req = requestHost.trim().trimEnd('.').lowercase()
            val target = targetHost.trim().trimEnd('.').lowercase()
            if (req.isEmpty() || target.isEmpty()) return false
            if (req == target) return true
            if (req.endsWith(".$target")) return true
            // 剥离单层常见站点前缀（www. / m.）得到非公共后缀裸域后，允许访问裸域及同站兄弟子域（如 m. / www. / cdn.），同时阻断 com / co.uk / pages.dev 等公共后缀绕过
            val strippedTarget = when {
                target.startsWith("www.") -> target.removePrefix("www.")
                target.startsWith("m.") -> target.removePrefix("m.")
                else -> null
            }
            if (strippedTarget != null &&
                strippedTarget.contains('.') &&
                strippedTarget !in COMMON_MULTI_LABEL_PUBLIC_SUFFIXES &&
                (req == strippedTarget || req.endsWith(".$strippedTarget"))
            ) {
                return true
            }
            return false
        }

        internal fun isAllowedNavigationUrl(url: String?, targetHost: String): Boolean {
            val raw = url?.trim().orEmpty()
            if (raw.isEmpty()) return false
            val parsed = raw.toHttpUrlOrNull() ?: return false
            if (parsed.scheme !in setOf("http", "https")) return false
            val reqHost = parsed.host
            return isSameOrSubHost(reqHost, targetHost) || isCloudflareHost(reqHost)
        }
    }
}
