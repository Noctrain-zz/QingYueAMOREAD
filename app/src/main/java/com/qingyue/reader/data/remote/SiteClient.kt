package com.qingyue.reader.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URLEncoder
import java.nio.charset.Charset
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class SiteClient {

    private val cookieStore = ConcurrentHashMap<String, MutableList<Cookie>>()
    private val dnsCache = ConcurrentHashMap<String, Pair<Long, List<InetAddress>>>()
    private val dnsCacheTtlMs = 5 * 60 * 1000L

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
            val host = url.host
            val list = cookieStore.getOrPut(host) { mutableListOf() }
            synchronized(list) {
                cookies.forEach { newCookie ->
                    list.removeAll { it.name == newCookie.name && it.path == newCookie.path }
                    list.add(newCookie)
                }
            }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> {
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
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(8, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val original = chain.request()
            val origin = "${original.url.scheme}://${original.url.host}"
            val updated = original.newBuilder()
                .header(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
                )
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
        .build()

    suspend fun getRawHtml(fullUrl: String): String = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(fullUrl)
            .get()
            .build()
        executeForHtml(request)
    }

    suspend fun getHtml(baseUrl: String, pathOrUrl: String): String = withContext(Dispatchers.IO) {
        val fullUrl = resolveUrl(baseUrl, pathOrUrl)
        val request = Request.Builder()
            .url(fullUrl)
            .get()
            .build()
        executeForHtml(request)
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

        val charsetName = if (useGbk) "GBK" else "UTF-8"
        val charset = Charset.forName(charsetName)
        val encodedKeyword = URLEncoder.encode(keyword.trim(), charsetName)
        if (page <= 1) {
            val bodyString = "wd=$encodedKeyword&objectType=2"
            val requestBody = bodyString.toByteArray(charset)
                .toRequestBody("application/x-www-form-urlencoded; charset=$charsetName".toMediaType())
            val request = Request.Builder()
                .url("${baseUrl.trimEnd('/')}/wap.php?action=search")
                .header("Referer", "${baseUrl.trimEnd('/')}/")
                .post(requestBody)
                .build()
            executeForHtml(request)
        } else {
            val gbkEncoded = URLEncoder.encode(keyword.trim(), "GBK")
            val url = "${baseUrl.trimEnd('/')}/wap.php?action=search&type=top&wd=$gbkEncoded&pageno=$page"
            getHtml(baseUrl, url)
        }
    }

    suspend fun testConnection(baseUrl: String): Result<Long> = withContext(Dispatchers.IO) {
        runCatching {
            val start = System.currentTimeMillis()
            val normalized = baseUrl.trimEnd('/')
            val request = Request.Builder()
                .url("$normalized/")
                .get()
                .build()
            okHttpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IOException("HTTP ${resp.code}")
                }
                resp.body?.bytes()
            }
            System.currentTimeMillis() - start
        }
    }

    private fun executeForHtml(request: Request): String {
        okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw HttpStatusException(response.code)
            }
            val body = response.body ?: throw IOException("响应内容为空")
            val bytes = body.bytes()
            val headerCharset = body.contentType()?.charset()
            val charset = detectCharset(bytes, headerCharset)
            return String(bytes, charset)
        }
    }

    class HttpStatusException(val code: Int) : IOException("请求失败 (HTTP $code)")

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
