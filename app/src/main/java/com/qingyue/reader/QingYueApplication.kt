package com.qingyue.reader

import android.app.Application
import android.os.SystemClock
import android.webkit.WebSettings
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.qingyue.reader.data.local.AppDatabase
import com.qingyue.reader.data.local.UserPreferencesRepository
import com.qingyue.reader.data.remote.SiteClient
import com.qingyue.reader.data.remote.WebViewHtmlFetcher
import com.qingyue.reader.data.repository.BookRepository
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

class QingYueApplication : Application(), ImageLoaderFactory {

    lateinit var repository: BookRepository
        private set

    private lateinit var siteClient: SiteClient
    private val coldSplashConsumed = AtomicBoolean(false)

    @Volatile
    private var continueBarExpireAtMs: Long? = null

    fun consumeColdSplash(): Boolean = coldSplashConsumed.compareAndSet(false, true)

    fun getOrStartContinueBarRemainingMs(durationMs: Long = 10_000L): Long {
        val now = SystemClock.elapsedRealtime()
        val expireAt = continueBarExpireAtMs ?: (now + durationMs).also { continueBarExpireAtMs = it }
        return (expireAt - now).coerceAtLeast(0L)
    }

    override fun onCreate() {
        super.onCreate()
        val rawWebViewUa = runCatching { WebSettings.getDefaultUserAgent(this) }
            .getOrNull()
            .orEmpty()
        val effectiveUa = SiteClient.sanitizeWebViewUserAgent(rawWebViewUa)
        runCatching { android.util.Log.d("QingYueVerify", "Effective UA: $effectiveUa") }

        siteClient = SiteClient(
            userAgent = effectiveUa,
            useWebViewCookies = true
        ).apply {
            webViewHtmlFetcher = WebViewHtmlFetcher(this@QingYueApplication, effectiveUa)
        }

        val database = AppDatabase.getInstance(this)
        val prefs = UserPreferencesRepository(this)
        repository = BookRepository(
            siteClient = siteClient,
            db = database,
            preferences = prefs,
            introIndexFile = File(filesDir, "book_intro_index.json")
        )
    }

    override fun newImageLoader(): ImageLoader {
        val imageClient = siteClient.okHttpClient.newBuilder()
            .addInterceptor { chain ->
                val request = chain.request()
                val url = request.url.toString()
                if (request.method.equals("GET", ignoreCase = true) && siteClient.isWebViewBackedHost(url)) {
                    val fetched = runCatching {
                        runBlocking { siteClient.fetchBinaryViaWebView(url) }
                    }.getOrNull()
                    if (fetched != null) {
                        val (contentType, bytes) = fetched
                        return@addInterceptor Response.Builder()
                            .request(request)
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(bytes.toResponseBody((contentType.ifBlank { "image/png" }).toMediaTypeOrNull()))
                            .build()
                    }
                }
                chain.proceed(request)
            }
            .build()
        return ImageLoader.Builder(this)
            .okHttpClient(imageClient)
            .crossfade(true)
            .build()
    }
}
