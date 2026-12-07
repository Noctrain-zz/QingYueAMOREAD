package com.qingyue.reader.data.repository

import com.qingyue.reader.data.local.ChapterCacheDao
import com.qingyue.reader.data.local.ChapterCacheEntity
import com.qingyue.reader.data.local.ParagraphSerializer
import com.qingyue.reader.data.model.ChapterContent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap

/**
 * Coordinates the two-tier chapter cache (12-chapter in-memory LRU + Room LRU trimmed to 250 entries),
 * sub-page concurrency limit, and in-flight prefetch deduplication.
 */
class ChapterCacheStore(
    private val cacheDao: ChapterCacheDao,
    private val scope: CoroutineScope,
    private val maxMemoryChapters: Int = MAX_MEMORY_CHAPTERS,
    private val maxDiskChapters: Int = MAX_DISK_CHAPTERS
) {
    private val memoryCacheLock = Any()
    private val memoryChapterCache = object : LinkedHashMap<String, ChapterContent>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ChapterContent>?): Boolean {
            return size > maxMemoryChapters
        }
    }

    private val inFlightPrefetches = ConcurrentHashMap<String, Deferred<ChapterContent>>()
    private val subPageSemaphore = Semaphore(4)
    private val prefetchSemaphore = Semaphore(2)

    @Volatile
    var lastActiveBaseUrl: String? = null

    fun observeCount(): Flow<Int> = cacheDao.observeCount()

    fun deleteLegacyCacheAsync() {
        scope.launch {
            runCatching { cacheDao.deleteLegacyCache(CACHE_KEY_PREFIX) }
        }
    }

    fun getInMemory(chapterId: String, baseUrl: String? = null): ChapterContent? {
        if (chapterId.isBlank()) return null
        val targetBase = baseUrl ?: lastActiveBaseUrl
        synchronized(memoryCacheLock) {
            if (!targetBase.isNullOrBlank()) {
                memoryChapterCache["$targetBase#$chapterId"]?.let { return it }
            }
            val suffix = "#$chapterId"
            return memoryChapterCache.entries.lastOrNull { it.key.endsWith(suffix) }?.value
        }
    }

    fun putInMemory(baseUrl: String, content: ChapterContent) {
        if (baseUrl.isBlank() || content.paragraphs.isEmpty()) return
        lastActiveBaseUrl = baseUrl
        synchronized(memoryCacheLock) {
            memoryChapterCache["$baseUrl#${content.chapterId}"] = content
        }
    }

    suspend fun getFromDisk(baseUrl: String, chapterId: String): ChapterContent? {
        if (baseUrl.isBlank() || chapterId.isBlank()) return null
        val cacheKey = buildDiskKey(baseUrl, chapterId)
        val cached = runCatching { cacheDao.getByKey(cacheKey) }.getOrNull() ?: return null
        val paragraphs = ParagraphSerializer.deserialize(cached.serializedParagraphs)
        if (paragraphs.isEmpty()) return null
        val content = ChapterContent(
            chapterId = cached.chapterId,
            bookId = cached.bookId,
            bookTitle = cached.bookTitle,
            title = cached.title,
            prevChapterId = cached.prevChapterId,
            nextChapterId = cached.nextChapterId,
            paragraphs = paragraphs
        )
        putInMemory(baseUrl, content)
        scope.launch {
            runCatching { cacheDao.touch(cacheKey, System.currentTimeMillis()) }
        }
        return content
    }

    suspend fun saveChapter(baseUrl: String, content: ChapterContent) {
        putInMemory(baseUrl, content)
        cacheDao.upsert(
            ChapterCacheEntity(
                cacheKey = buildDiskKey(baseUrl, content.chapterId),
                chapterId = content.chapterId,
                bookId = content.bookId,
                bookTitle = content.bookTitle,
                title = content.title,
                prevChapterId = content.prevChapterId,
                nextChapterId = content.nextChapterId,
                serializedParagraphs = ParagraphSerializer.serialize(content.paragraphs),
                cachedAt = System.currentTimeMillis()
            )
        )
        scope.launch {
            runCatching { cacheDao.trimToLimit(maxDiskChapters) }
        }
    }

    suspend fun awaitInFlightPrefetch(baseUrl: String, chapterId: String): ChapterContent? {
        val inflight = inFlightPrefetches["$baseUrl#$chapterId"] ?: return null
        val prefetched = runCatching { inflight.await() }.getOrNull()
        if (prefetched != null && prefetched.paragraphs.isNotEmpty()) {
            putInMemory(baseUrl, prefetched)
            return prefetched
        }
        return null
    }

    suspend fun launchOrJoinPrefetch(
        baseUrl: String,
        chapterId: String,
        loader: suspend () -> ChapterContent
    ) {
        val prefetchKey = "$baseUrl#$chapterId"
        val existing = inFlightPrefetches[prefetchKey]
        if (existing != null && existing.isActive) {
            runCatching { existing.await() }
            return
        }

        val deferred = scope.async {
            try {
                prefetchSemaphore.withPermit {
                    loader()
                }
            } finally {
                inFlightPrefetches.remove(prefetchKey)
            }
        }
        val prev = inFlightPrefetches.putIfAbsent(prefetchKey, deferred)
        val activeDeferred = if (prev != null) {
            deferred.cancel()
            prev
        } else {
            deferred
        }
        runCatching { activeDeferred.await() }
    }

    suspend fun <T> withSubPagePermit(block: suspend () -> T): T =
        subPageSemaphore.withPermit { block() }

    suspend fun clearAll() {
        synchronized(memoryCacheLock) {
            memoryChapterCache.clear()
        }
        cacheDao.clearAll()
    }

    private fun buildDiskKey(baseUrl: String, chapterId: String): String =
        "$CACHE_KEY_PREFIX$baseUrl#$chapterId"

    companion object {
        const val CACHE_KEY_PREFIX = "v2|"
        const val MAX_MEMORY_CHAPTERS = 12
        const val MAX_DISK_CHAPTERS = 250
    }
}
