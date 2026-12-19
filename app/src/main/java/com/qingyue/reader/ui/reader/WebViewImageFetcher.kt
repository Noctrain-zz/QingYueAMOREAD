package com.qingyue.reader.ui.reader

import android.content.Context
import android.net.Uri
import android.webkit.MimeTypeMap
import coil.ImageLoader
import coil.annotation.ExperimentalCoilApi
import coil.decode.DataSource
import coil.decode.ImageSource
import coil.disk.DiskCache
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.fetch.SourceResult
import coil.request.Options
import com.qingyue.reader.data.remote.SiteClient
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okio.Buffer
import java.io.IOException

/**
 * Suspending Coil [Fetcher] that delegates image downloads for WebView-backed hosts
 * to [SiteClient.fetchBinaryViaWebView] under a bounded concurrency semaphore,
 * with explicit Coil [DiskCache] read-through / write-through to avoid repeatedly
 * re-fetching sensitive-word inline glyph images across sessions.
 */
@OptIn(ExperimentalCoilApi::class)
class WebViewImageFetcher(
    private val url: String,
    private val context: Context,
    private val siteClient: SiteClient,
    private val semaphore: Semaphore,
    private val options: Options,
    private val diskCache: DiskCache?
) : Fetcher {

    private val diskCacheKey: String
        get() = "wv_img|${options.diskCacheKey ?: url}"

    override suspend fun fetch(): FetchResult {
        val cache = diskCache
        if (options.diskCachePolicy.readEnabled && cache != null) {
            val snapshot = runCatching { cache.openSnapshot(diskCacheKey) }.getOrNull()
            if (snapshot != null) {
                return SourceResult(
                    source = ImageSource(
                        file = snapshot.data,
                        fileSystem = cache.fileSystem,
                        diskCacheKey = diskCacheKey,
                        closeable = snapshot
                    ),
                    mimeType = guessMimeType(url),
                    dataSource = DataSource.DISK
                )
            }
        }

        val (contentType, bytes) = semaphore.withPermit {
            siteClient.fetchBinaryViaWebView(url)
        }
        val cleanMime = contentType.substringBefore(';').trim().lowercase()
        val detectedMime = detectImageMime(bytes)
        if (cleanMime.startsWith("text/") || cleanMime == "application/json" || detectedMime == null) {
            throw IOException("响应不是有效图片内容")
        }
        val effectiveMime = cleanMime.takeIf { it.startsWith("image/") } ?: detectedMime

        if (options.diskCachePolicy.writeEnabled && cache != null && bytes.isNotEmpty()) {
            val committedSnapshot = writeToDiskCache(cache, diskCacheKey, bytes)
            if (committedSnapshot != null) {
                return SourceResult(
                    source = ImageSource(
                        file = committedSnapshot.data,
                        fileSystem = cache.fileSystem,
                        diskCacheKey = diskCacheKey,
                        closeable = committedSnapshot
                    ),
                    mimeType = effectiveMime,
                    dataSource = DataSource.NETWORK
                )
            }
        }

        return SourceResult(
            source = ImageSource(
                source = Buffer().write(bytes),
                context = context
            ),
            mimeType = effectiveMime,
            dataSource = DataSource.NETWORK
        )
    }

    private fun writeToDiskCache(cache: DiskCache, key: String, bytes: ByteArray): DiskCache.Snapshot? {
        val editor = runCatching { cache.openEditor(key) }.getOrNull() ?: return null
        return try {
            cache.fileSystem.write(editor.data) {
                write(bytes)
            }
            editor.commitAndOpenSnapshot()
        } catch (_: Throwable) {
            runCatching { editor.abort() }
            null
        }
    }

    private fun detectImageMime(bytes: ByteArray): String? {
        if (bytes.size < 4) return null
        // PNG: 89 50 4E 47
        if (bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte()
        ) return "image/png"
        // JPEG: FF D8 FF
        if (bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() &&
            bytes[2] == 0xFF.toByte()
        ) return "image/jpeg"
        // GIF: GIF8
        if (bytes[0] == 'G'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() && bytes[3] == '8'.code.toByte()
        ) return "image/gif"
        // WEBP: RIFF....WEBP
        if (bytes.size >= 12 &&
            bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() && bytes[11] == 'P'.code.toByte()
        ) return "image/webp"
        // BMP: BM
        if (bytes[0] == 'B'.code.toByte() && bytes[1] == 'M'.code.toByte()) return "image/bmp"
        return null
    }

    private fun guessMimeType(rawUrl: String): String {
        val ext = MimeTypeMap.getFileExtensionFromUrl(rawUrl).lowercase()
        return when (ext) {
            "jpg", "jpeg" -> "image/jpeg"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            else -> "image/png"
        }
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
                semaphore = semaphore,
                options = options,
                diskCache = imageLoader.diskCache
            )
        }
    }
}
