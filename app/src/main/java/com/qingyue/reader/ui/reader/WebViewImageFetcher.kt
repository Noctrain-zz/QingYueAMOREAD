package com.qingyue.reader.ui.reader

import android.content.Context
import android.net.Uri
import coil.ImageLoader
import coil.decode.DataSource
import coil.decode.ImageSource
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.fetch.SourceResult
import coil.request.Options
import com.qingyue.reader.data.remote.SiteClient
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okio.Buffer

/**
 * Suspending Coil [Fetcher] that delegates image downloads for WebView-backed hosts
 * to [SiteClient.fetchBinaryViaWebView] under a bounded concurrency semaphore,
 * replacing blocking OkHttp interceptor `runBlocking` calls.
 */
class WebViewImageFetcher(
    private val url: String,
    private val context: Context,
    private val siteClient: SiteClient,
    private val semaphore: Semaphore
) : Fetcher {

    override suspend fun fetch(): FetchResult {
        val (contentType, bytes) = semaphore.withPermit {
            siteClient.fetchBinaryViaWebView(url)
        }
        val cleanMime = contentType.substringBefore(';').trim().ifBlank { "image/png" }
        return SourceResult(
            source = ImageSource(
                source = Buffer().write(bytes),
                context = context
            ),
            mimeType = cleanMime,
            dataSource = DataSource.NETWORK
        )
    }

    class Factory(
        private val siteClient: SiteClient,
        private val appContext: Context,
        maxConcurrency: Int = 3
    ) : Fetcher.Factory<Uri> {
        private val semaphore = Semaphore(maxConcurrency)

        override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? {
            val scheme = data.scheme?.lowercase().orEmpty()
            if (scheme != "http" && scheme != "https") return null
            val url = data.toString()
            if (!siteClient.isWebViewBackedHost(url)) return null
            return WebViewImageFetcher(
                url = url,
                context = appContext,
                siteClient = siteClient,
                semaphore = semaphore
            )
        }
    }
}
