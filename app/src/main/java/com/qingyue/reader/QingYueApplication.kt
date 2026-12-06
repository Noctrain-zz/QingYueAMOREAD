package com.qingyue.reader

import android.app.Application
import android.os.SystemClock
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.qingyue.reader.data.local.AppDatabase
import com.qingyue.reader.data.local.UserPreferencesRepository
import com.qingyue.reader.data.remote.SiteClient
import com.qingyue.reader.data.repository.BookRepository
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
        siteClient = SiteClient()
        val database = AppDatabase.getInstance(this)
        val prefs = UserPreferencesRepository(this)
        repository = BookRepository(siteClient, database, prefs)
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .okHttpClient(siteClient.okHttpClient)
            .crossfade(true)
            .build()
    }
}
