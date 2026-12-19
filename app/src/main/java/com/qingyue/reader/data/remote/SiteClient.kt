package com.qingyue.reader.data.remote

import android.webkit.CookieManager
import com.qingyue.reader.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import okio.BufferedSource
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URLEncoder
import java.nio.charset.Charset
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class SiteClient(
    userAgent: String = DEFAULT_MOBILE_UA,
    private val useWebViewCookies: Boolean = false
) {

    @Volatile
    private var effectiveUserAgent: String = sanitizeWebViewUserAgent(userAgent)

    @Volatile
    private var userAgentResolved: Boolean = sanitizeWebViewUserAgent(userAgent) != DEFAULT_MOBILE_UA

    private val cookieStore = ConcurrentHashMap<String, MutableList<Cookie>>()
    private val dnsCache = ConcurrentHashMap<String, Pair<Long, List<InetAddress>>>()
    private val dnsCacheTtlMs = 5 * 60 * 1000L
    private val webViewFallbackHosts = ConcurrentHashMap<String, Boolean>()
    private val primedHtmlCache = ConcurrentHashMap<String, Pair<Long, String>>()
    private val primedHtmlTtlMs = 30_000L

    @Volatile
    var webViewHtmlFetcher: WebViewHtmlFetcher? = null

    private val ipv4FirstDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val now = System.currentTimeMillis()
            val cached = dnsCache[hostname]
            if (cached != null && (now - cached.first) < dnsCacheTtlMs && cached.second.isNotEmpty()) {
                return cached.second
            }

            val all = Dns.SYSTEM.lookup(hostname)
            val ipv4 = all.filterIsInstance<Inet4Address>()
            val ipv6 = all.filterIsInstance<Inet6Address>().filter { addr ->
                // Drop Teredo / commonly poisoned 2001:0000:: addresses when IPv4 is available
                val hex = addr.hostAddress.orEmpty().lowercase()
                ipv4.isEmpty() || !hex.startsWith("2001:0:") && !hex.startsWith("2001::")
            }
            val ordered = ipv4 + ipv6
            if (ordered.isNotEmpty()) {
                dnsCache[hostname] = now to ordered
            }
            return ordered
        }
    }

    private val cookieJar = object : CookieJar {
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            val now = System.currentTimeMillis()
            val safeCookies = cookies.filter { cookie ->
                if (cookie.name.startsWith("cf_chl_", ignoreCase = true)) {
                    false
                } else if (cookie.name.equals("cf_clearance", ignoreCase = true)) {
                    cookie.value.isNotBlank() && cookie.expiresAt > now
                } else {
                    true
                }
            }
            if (safeCookies.isEmpty()) return

            if (useWebViewCookies) {
                runCatching {
                    val manager = CookieManager.getInstance()
                    val urlStr = url.toString()
                    safeCookies.forEach { cookie ->
                        manager.setCookie(urlStr, cookie.toString())
                    }
                    manager.flush()
                }
                return
            }

            val host = url.host
            val list = cookieStore.getOrPut(host) { mutableListOf() }
            synchronized(list) {
                safeCookies.forEach { newCookie ->
                    list.removeAll { it.name == newCookie.name && it.path == newCookie.path }
                    list.add(newCookie)
                }
            }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            if (useWebViewCookies) {
                val raw = runCatching {
                    CookieManager.getInstance().getCookie(url.toString())
                }.getOrNull().orEmpty()
                if (raw.isBlank()) return emptyList()
                return raw.split(";")
                    .mapNotNull { part ->
                        val trimmed = part.trim()
                        if (trimmed.isEmpty()) return@mapNotNull null
                        Cookie.parse(url, trimmed)
                    }
            }

            val now = System.currentTimeMillis()
            val list = cookieStore[url.host] ?: return emptyList()
            return synchronized(list) {
                list.removeAll { it.expiresAt < now }
                list.toList()
            }
        }
    }

    val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .dns(ipv4FirstDns)
        .connectionPool(ConnectionPool(8, 5, TimeUnit.MINUTES))
        .cookieJar(cookieJar)
        .followRedirects(true)
        .followSslRedirects(true)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val original = chain.request()
            val origin = "${original.url.scheme}://${original.url.host}"
            val updated = original.newBuilder()
                .header("User-Agent", effectiveUserAgent)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/webp,*/*;q=0.8")
                .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
                .apply {
                    if (original.header("Referer") == null) {
                        header("Referer", "$origin/")
                    }
                }
                .build()
            chain.proceed(updated)
        }
        .addNetworkInterceptor { chain ->
            val response = chain.proceed(chain.request())
            val isChallenge = response.code in setOf(403, 503) ||
                response.header("Cf-Mitigated")?.contains("challenge", ignoreCase = true) == true
            if (isChallenge) {
                response.newBuilder().removeHeader("Set-Cookie").build()
            } else {
                response
            }
        }
        .build()

    fun getEffectiveUserAgent(): String = effectiveUserAgent

    fun updateUserAgent(rawUa: String) {
        val trimmed = rawUa.trim()
        if (trimmed.isNotBlank()) {
            effectiveUserAgent = sanitizeWebViewUserAgent(trimmed)
            userAgentResolved = true
        }
    }

    fun ensureUserAgentFromWebView(rawWebViewUa: String?): String {
        val trimmed = rawWebViewUa?.trim().orEmpty()
        if (!userAgentResolved && trimmed.isNotBlank()) {
            effectiveUserAgent = sanitizeWebViewUserAgent(trimmed)
            userAgentResolved = true
        }
        return effectiveUserAgent
    }

    fun hasClearanceCookie(baseUrl: String): Boolean {
        if (!useWebViewCookies || baseUrl.isBlank()) return false
        val normalized = if (baseUrl.startsWith("http", ignoreCase = true)) baseUrl else "https://$baseUrl"
        val raw = runCatching { CookieManager.getInstance().getCookie(normalized) }.getOrNull().orEmpty()
        if (raw.isBlank()) return false
        return raw.split(";").any { part ->
            val trimmed = part.trim()
            val eqIdx = trimmed.indexOf('=')
            if (eqIdx <= 0) return@any false
            val name = trimmed.substring(0, eqIdx).trim()
            val value = trimmed.substring(eqIdx + 1).trim()
            name.equals("cf_clearance", ignoreCase = true) && value.length >= 20
        }
    }

    fun primeVerifiedHtml(url: String, html: String) {
        if (html.length <= 200 || isCloudflareChallengeHtml(200, null, null, html)) return
        val now = System.currentTimeMillis()
        primedHtmlCache.entries.removeIf { (_, entry) -> now - entry.first > primedHtmlTtlMs }
        while (primedHtmlCache.size >= 4) {
            val oldestKey = primedHtmlCache.entries.minByOrNull { it.value.first }?.key ?: break
            primedHtmlCache.remove(oldestKey)
        }
        val key = normalizeCacheUrl(url)
        primedHtmlCache[key] = now to html
        logVerify("Primed verified HTML for $key (${html.length} chars)")
    }

    fun clearCookiesForHost(baseUrl: String) {
        val host = baseUrl.toHttpUrlOrNull()?.host
            ?: baseUrl.removePrefix("https://").removePrefix("http://").substringBefore("/").substringBefore(":")
        if (host.isNotBlank()) {
            cookieStore.remove(host)
            webViewFallbackHosts.remove(host)
            webViewHtmlFetcher?.clearFallbackHost(host)
            primedHtmlCache.keys.removeAll { cachedUrl ->
                cachedUrl.toHttpUrlOrNull()?.host.equals(host, ignoreCase = true)
            }
        }
        if (useWebViewCookies) {
            runCatching {
                val manager = CookieManager.getInstance()
                val origin = if (baseUrl.startsWith("http", ignoreCase = true)) baseUrl else "https://$host"
                val existing = manager.getCookie(origin).orEmpty()
                val domainTargets = collectCookieDomainsForHost(host)
                existing.split(";").forEach { part ->
                    val name = part.substringBefore("=").trim()
                    if (name.isNotEmpty()) {
                        manager.setCookie(origin, "$name=; Max-Age=0; Path=/")
                        domainTargets.forEach { domain ->
                            manager.setCookie(origin, "$name=; Max-Age=0; Domain=$domain; Path=/")
                        }
                    }
                }
                manager.flush()
            }
        }
    }

    fun clearHostFallbackState(baseUrl: String) {
        val host = baseUrl.toHttpUrlOrNull()?.host
            ?: baseUrl.removePrefix("https://").removePrefix("http://").substringBefore("/").substringBefore(":")
        if (host.isNotBlank()) {
            webViewFallbackHosts.remove(host)
            webViewHtmlFetcher?.clearFallbackHost(host)
        }
    }

    fun preferWebViewForHost(url: String) {
        if (!useWebViewCookies) return
        val host = url.toHttpUrlOrNull()?.host
            ?: url.removePrefix("https://").removePrefix("http://").substringBefore("/").substringBefore(":")
        if (host.isNotBlank()) {
            webViewFallbackHosts[host] = true
            logVerify("Locked WebView session for verified host $host")
        }
    }

    fun isWebViewBackedHost(url: String): Boolean {
        val host = url.toHttpUrlOrNull()?.host.orEmpty()
        return host.isNotBlank() &&
            useWebViewCookies &&
            webViewHtmlFetcher != null &&
            (webViewFallbackHosts[host] == true || hasClearanceCookie(url))
    }

    suspend fun fetchBinaryViaWebView(url: String): Pair<String, ByteArray> {
        val fetcher = webViewHtmlFetcher ?: throw IOException("WebView fetcher unavailable")
        return fetcher.fetchBinaryGet(url)
    }

    suspend fun warmWebViewOrigin(baseUrl: String) {
        if (!useWebViewCookies || baseUrl.isBlank()) return
        if (hasClearanceCookie(baseUrl)) {
            preferWebViewForHost(baseUrl)
            webViewHtmlFetcher?.warmOrigin(baseUrl)
        }
    }

    suspend fun getRawHtml(fullUrl: String, usePrimedCache: Boolean = true): String = withContext(Dispatchers.IO) {
        if (usePrimedCache) {
            val cacheKey = normalizeCacheUrl(fullUrl)
            primedHtmlCache.remove(cacheKey)?.let { (ts, cachedHtml) ->
                if ((System.currentTimeMillis() - ts) < primedHtmlTtlMs) {
                    logVerify("Served primed HTML for $cacheKey")
                    return@withContext cachedHtml
                }
            }
        }

        val httpUrl = fullUrl.toHttpUrlOrNull()
        val host = httpUrl?.host.orEmpty()
        val fetcher = webViewHtmlFetcher
        if (fetcher != null && isWebViewBackedHost(fullUrl)) {
            return@withContext try {
                val html = fetcher.fetchHtmlGet(fullUrl)
                webViewFallbackHosts[host] = true
                html
            } catch (e: ChallengeRequiredException) {
                webViewFallbackHosts.remove(host)
                throw e
            }
        }

        val request = Request.Builder()
            .url(fullUrl)
            .get()
            .build()
        try {
            executeForHtml(request)
        } catch (e: ChallengeRequiredException) {
            val fetcher = webViewHtmlFetcher
            if (useWebViewCookies && fetcher != null && hasClearanceCookie(fullUrl)) {
                logVerify("OkHttp hit challenge on $host with cf_clearance present, switching to WebViewHtmlFetcher")
                try {
                    val html = fetcher.fetchHtmlGet(fullUrl)
                    if (host.isNotBlank()) {
                        webViewFallbackHosts[host] = true
                    }
                    return@withContext html
                } catch (fallbackErr: ChallengeRequiredException) {
                    logVerify("WebViewHtmlFetcher also saw challenge on $host, surfacing ChallengeRequiredException")
                    webViewFallbackHosts.remove(host)
                    throw fallbackErr
                }
            }
            logVerify("ChallengeRequiredException on $host (hasClearance=${hasClearanceCookie(fullUrl)})")
            throw e
        }
    }

    private fun normalizeCacheUrl(url: String): String {
        val parsed = url.toHttpUrlOrNull() ?: return url.trim().trimEnd('/')
        val portPart = if ((parsed.scheme == "https" && parsed.port == 443) ||
            (parsed.scheme == "http" && parsed.port == 80)
        ) {
            ""
        } else {
            ":${parsed.port}"
        }
        val path = parsed.encodedPath.ifEmpty { "/" }
        val query = parsed.encodedQuery?.let { "?$it" }.orEmpty()
        return "${parsed.scheme.lowercase()}://${parsed.host.lowercase()}$portPart$path$query"
    }

    private fun logVerify(msg: String) {
        if (!BuildConfig.DEBUG) return
        runCatching { android.util.Log.d("QingYueVerify", msg) }
    }

    suspend fun getHtml(baseUrl: String, pathOrUrl: String): String {
        val fullUrl = resolveUrl(baseUrl, pathOrUrl)
        return getRawHtml(fullUrl)
    }

    suspend fun postSearchHtml(
        baseUrl: String,
        keyword: String,
        page: Int,
        nextPageUrl: String?,
        useGbk: Boolean = false
    ): String = withContext(Dispatchers.IO) {
        if (page > 1 && !nextPageUrl.isNullOrBlank()) {
            return@withContext getHtml(baseUrl, nextPageUrl)
        }

        val cleanBase = baseUrl.trimEnd('/')
        val charsetName = if (useGbk) "GBK" else "UTF-8"
        val charset = Charset.forName(charsetName)
        val encodedKeyword = URLEncoder.encode(keyword.trim(), charsetName)
        if (page <= 1) {
            val searchUrl = "$cleanBase/wap.php?action=search"
            val bodyString = "wd=$encodedKeyword&objectType=2"
            executePostWithWebViewFallback(
                searchUrl = searchUrl,
                refererUrl = "$cleanBase/",
                originUrl = null,
                bodyString = bodyString,
                charset = charset,
                charsetName = charsetName
            )
        } else {
            val url = "$cleanBase/wap.php?action=search&type=top&wd=$encodedKeyword&pageno=$page"
            getHtml(baseUrl, url)
        }
    }

    suspend fun postBranchSearchHtml(
        baseUrl: String,
        keyword: String,
        page: Int
    ): String = withContext(Dispatchers.IO) {
        val cleanBase = baseUrl.trimEnd('/')
        val searchUrl = "$cleanBase/s.php"
        val gbk = Charset.forName("GBK")
        val encodedKeyword = URLEncoder.encode(keyword.trim(), "GBK")
        val safePage = page.coerceAtLeast(1)
        val bodyString = "type=articlename&s=$encodedKeyword&page=$safePage"
        executePostWithWebViewFallback(
            searchUrl = searchUrl,
            refererUrl = "$cleanBase/",
            originUrl = cleanBase,
            bodyString = bodyString,
            charset = gbk,
            charsetName = "GBK"
        )
    }

    private suspend fun executePostWithWebViewFallback(
        searchUrl: String,
        refererUrl: String,
        originUrl: String?,
        bodyString: String,
        charset: Charset,
        charsetName: String
    ): String {
        val host = searchUrl.toHttpUrlOrNull()?.host.orEmpty()
        val fetcher = webViewHtmlFetcher
        if (fetcher != null && isWebViewBackedHost(searchUrl)) {
            return try {
                val html = fetcher.fetchHtmlPost(searchUrl, bodyString, charset = charsetName)
                if (host.isNotBlank()) {
                    webViewFallbackHosts[host] = true
                }
                html
            } catch (e: ChallengeRequiredException) {
                webViewFallbackHosts.remove(host)
                throw e
            }
        }

        val requestBody = bodyString.toByteArray(charset)
            .toRequestBody("application/x-www-form-urlencoded; charset=$charsetName".toMediaType())
        val request = Request.Builder()
            .url(searchUrl)
            .header("Referer", refererUrl)
            .apply {
                if (!originUrl.isNullOrBlank()) {
                    header("Origin", originUrl)
                }
            }
            .post(requestBody)
            .build()

        return try {
            executeForHtml(request)
        } catch (e: ChallengeRequiredException) {
            val activeFetcher = webViewHtmlFetcher
            if (useWebViewCookies && activeFetcher != null && hasClearanceCookie(searchUrl)) {
                try {
                    val html = activeFetcher.fetchHtmlPost(searchUrl, bodyString, charset = charsetName)
                    if (host.isNotBlank()) {
                        webViewFallbackHosts[host] = true
                    }
                    return html
                } catch (fallbackErr: ChallengeRequiredException) {
                    webViewFallbackHosts.remove(host)
                    throw fallbackErr
                }
            }
            throw e
        }
    }

    suspend fun testConnection(baseUrl: String): Result<Long> = withContext(Dispatchers.IO) {
        runCatching {
            val start = System.currentTimeMillis()
            val normalized = baseUrl.trimEnd('/')
            getRawHtml("$normalized/", usePrimedCache = false)
            System.currentTimeMillis() - start
        }.onFailure { err ->
            if (err is CancellationException) throw err
        }
    }

    private suspend fun executeForHtml(request: Request): String {
        val call = okHttpClient.newCall(request)
        val cancelHandle = currentCoroutineContext().job.invokeOnCompletion { cause ->
            if (cause != null) runCatching { call.cancel() }
        }
        return try {
            val response = awaitResponse(call)
            response.use { res ->
                val body = res.body
                val contentLength = body?.contentLength() ?: -1L
                if (contentLength > MAX_HTML_RESPONSE_BYTES) {
                    throw IOException("网页响应体积过大")
                }
                val bytes = body?.source()?.let { readBoundedBytes(it, MAX_HTML_RESPONSE_BYTES) } ?: ByteArray(0)
                val headerCharset = body?.contentType()?.charset()
                val charset = detectCharset(bytes, headerCharset)
                val html = if (bytes.isNotEmpty()) String(bytes, charset) else ""

                val cfMitigated = res.header("Cf-Mitigated")
                val serverHeader = res.header("Server")
                if (isCloudflareChallengeHtml(res.code, cfMitigated, serverHeader, html)) {
                    throw ChallengeRequiredException(
                        challengeUrl = res.request.url.toString(),
                        host = res.request.url.host
                    )
                }

                if (!res.isSuccessful) {
                    throw HttpStatusException(res.code)
                }
                if (bytes.isEmpty()) {
                    throw IOException("响应内容为空")
                }
                html
            }
        } catch (e: IOException) {
            if (!currentCoroutineContext().job.isActive) {
                throw CancellationException("Request cancelled", e)
            }
            throw e
        } finally {
            cancelHandle.dispose()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun awaitResponse(call: Call): Response = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation {
            runCatching { call.cancel() }
        }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) {
                    cont.resumeWithException(e)
                }
            }

            override fun onResponse(call: Call, response: Response) {
                if (cont.isActive) {
                    cont.resume(response) {
                        runCatching { response.close() }
                    }
                } else {
                    runCatching { response.close() }
                }
            }
        })
    }

    class HttpStatusException(val code: Int) : IOException("请求失败 (HTTP $code)")

    class ChallengeRequiredException(
        val challengeUrl: String,
        val host: String,
        message: String = "当前站点需要完成网页人机验证"
    ) : IOException(message)

    private fun detectCharset(bytes: ByteArray, headerCharset: Charset?): Charset {
        if (headerCharset != null) return headerCharset
        val headSample = String(bytes, 0, minOf(bytes.size, 2048), Charsets.ISO_8859_1)
        val metaMatch = Regex("charset=[\"']?([a-zA-Z0-9_-]+)", RegexOption.IGNORE_CASE)
            .find(headSample)
        val metaCharsetName = metaMatch?.groupValues?.getOrNull(1)?.uppercase()
        return when (metaCharsetName) {
            "GBK", "GB2312", "GB18030" -> Charset.forName("GBK")
            else -> Charsets.UTF_8
        }
    }

    companion object {
        const val MAX_HTML_RESPONSE_BYTES = 8 * 1024 * 1024

        const val DEFAULT_MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

        internal fun readBoundedBytes(
            source: BufferedSource,
            maxBytes: Int = MAX_HTML_RESPONSE_BYTES
        ): ByteArray {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val read = source.read(buffer, 0, buffer.size)
                if (read == -1) break
                total += read
                if (total > maxBytes) {
                    throw IOException("网页响应体积过大")
                }
                out.write(buffer, 0, read)
            }
            return out.toByteArray()
        }

        fun sanitizeWebViewUserAgent(rawUa: String): String {
            return rawUa.trim().ifBlank { DEFAULT_MOBILE_UA }
        }

        internal fun collectCookieDomainsForHost(host: String): List<String> {
            val clean = host.trim().trimEnd('.').lowercase()
            if (clean.isEmpty() || !clean.contains('.') || clean.contains(':')) {
                return emptyList()
            }
            if (clean.all { it.isDigit() || it == '.' }) {
                return emptyList()
            }
            val parts = clean.split('.').filter { it.isNotEmpty() }
            if (parts.size < 2) return emptyList()
            return (0..(parts.size - 2)).map { idx ->
                ".${parts.subList(idx, parts.size).joinToString(".")}"
            }
        }

        fun isCloudflareChallengeHtml(
            statusCode: Int,
            cfMitigated: String?,
            server: String?,
            html: String
        ): Boolean {
            if (cfMitigated?.contains("challenge", ignoreCase = true) == true) {
                return true
            }
            val hasChallengeMarkers =
                html.contains("challenges.cloudflare.com", ignoreCase = true) ||
                    html.contains("cf-turnstile", ignoreCase = true) ||
                    html.contains("_cf_chl_opt", ignoreCase = true) ||
                    html.contains("challenge-running", ignoreCase = true) ||
                    html.contains("Just a moment", ignoreCase = true) ||
                    html.contains("Verify you are human", ignoreCase = true) ||
                    html.contains("确认您是真人") ||
                    html.contains("请稍候")

            if (statusCode in setOf(403, 503)) {
                if (server?.contains("cloudflare", ignoreCase = true) == true || hasChallengeMarkers) {
                    return true
                }
            }

            if (statusCode == 200) {
                val hasChallengeTitle =
                    html.contains("<title>Just a moment", ignoreCase = true) ||
                        html.contains("<title>请稍候", ignoreCase = true) ||
                        html.contains("<title>Attention Required", ignoreCase = true)
                val hasStrongScript =
                    html.contains("_cf_chl_opt", ignoreCase = true) ||
                        html.contains("challenges.cloudflare.com", ignoreCase = true) ||
                        html.contains("cf-turnstile", ignoreCase = true)
                if ((hasChallengeTitle || html.length < 25_000) && hasStrongScript) {
                    return true
                }
            }
            return false
        }

        fun resolveUrl(baseUrl: String, pathOrUrl: String): String {
            val trimmed = pathOrUrl.trim()
            if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
                return trimmed
            }
            if (trimmed.startsWith("//")) {
                val scheme = if (baseUrl.startsWith("http://", true)) "http:" else "https:"
                return "$scheme$trimmed"
            }
            val cleanBase = baseUrl.trimEnd('/')
            return if (trimmed.startsWith("/")) {
                "$cleanBase$trimmed"
            } else {
                "$cleanBase/$trimmed"
            }
        }
    }
}
