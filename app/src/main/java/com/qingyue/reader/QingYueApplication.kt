package com.qingyue.reader

import android.app.Application
import android.os.SystemClock
import android.webkit.WebSettings
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.qingyue.reader.data.local.AppDatabase
import com.qingyue.reader.data.local.UserPreferencesRepository
import com.qingyue.reader.data.remote.SiteClient
import com.qingyue.reader.data.remote.WebViewHtmlFetcher
import com.qingyue.reader.data.repository.BookRepository
import com.qingyue.reader.ui.reader.WebViewImageFetcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

class QingYueApplication : Application(), ImageLoaderFactory {

    lateinit var repository: BookRepository
        private set

    private lateinit var siteClient: SiteClient
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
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
        siteClient = SiteClient(
            userAgent = SiteClient.DEFAULT_MOBILE_UA,
            useWebViewCookies = true
        ).apply {
            webViewHtmlFetcher = WebViewHtmlFetcher(this@QingYueApplication) { fallbackUa ->
                ensureUserAgentFromWebView(fallbackUa)
            }
        }

        val database = AppDatabase.getInstance(this)
        val prefs = UserPreferencesRepository(this)
        repository = BookRepository(
            siteClient = siteClient,
            db = database,
            preferences = prefs,
            introIndexFile = File(filesDir, "book_intro_index.json")
        )

        appScope.launch {
            val rawWebViewUa = runCatching { WebSettings.getDefaultUserAgent(this@QingYueApplication) }
                .getOrNull()
                .orEmpty()
            if (rawWebViewUa.isNotBlank()) {
                siteClient.updateUserAgent(rawWebViewUa)
            }
            if (BuildConfig.DEBUG) {
                runCatching {
                    android.util.Log.d("QingYueVerify", "Effective UA: ${siteClient.getEffectiveUserAgent()}")
                }
            }
        }
    }

    fun onHostStopped() {
        if (::siteClient.isInitialized) {
            siteClient.webViewHtmlFetcher?.onAppBackground()
        }
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .okHttpClient(siteClient.okHttpClient)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.20)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizeBytes(50L * 1024L * 1024L)
                    .build()
            }
            .components {
                add(WebViewImageFetcher.Factory(siteClient, this@QingYueApplication))
            }
            .crossfade(false)
            .build()
    }
}
