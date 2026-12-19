package com.qingyue.reader.data.repository

import com.qingyue.reader.data.local.ChapterCacheDao
import com.qingyue.reader.data.local.ChapterCacheEntity
import com.qingyue.reader.data.local.ParagraphSerializer
import com.qingyue.reader.data.model.ChapterContent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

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
    private val writeMutex = Mutex()
    private val clearGeneration = AtomicLong(0L)
    private val subPageSemaphore = Semaphore(2)
    private val prefetchSemaphore = Semaphore(1)

    @Volatile
    var lastActiveBaseUrl: String? = null

    private inline fun <T> runCatchingNonCancellation(block: () -> T): Result<T> =
        runCatching(block).onFailure { if (it is CancellationException) throw it }

    fun observeCount(): Flow<Int> = cacheDao.observeCount()

    fun observePinnedCount(): Flow<Int> = cacheDao.observePinnedCount()

    fun observeCachedChapterIds(bookId: String): Flow<List<String>> =
        cacheDao.observeCachedChapterIds(bookId)

    suspend fun getCachedChapterIds(bookId: String): Set<String> =
        runCatchingNonCancellation { cacheDao.getCachedChapterIds(bookId).toSet() }.getOrElse { emptySet() }

    suspend fun pinChapters(bookId: String, chapterIds: List<String>) {
        if (bookId.isBlank() || chapterIds.isEmpty()) return
        val distinctIds = chapterIds.distinct()
        writeMutex.withLock {
            distinctIds.chunked(500).forEach { chunk ->
                runCatchingNonCancellation { cacheDao.pinChapters(bookId, chunk) }
            }
        }
    }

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
        if (chapterId.isBlank()) return null
        val gen = clearGeneration.get()
        val exactKey = if (baseUrl.isNotBlank()) buildDiskKey(baseUrl, chapterId) else null
        val cached = (exactKey?.let { runCatchingNonCancellation { cacheDao.getByKey(it) }.getOrNull() }
            ?: runCatchingNonCancellation { cacheDao.getByChapterId(chapterId) }.getOrNull()) ?: return null
        if (clearGeneration.get() != gen) return null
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
        val memBase = baseUrl.ifBlank { lastActiveBaseUrl ?: "offline" }
        putInMemory(memBase, content)
        scope.launch {
            runCatchingNonCancellation {
                if (clearGeneration.get() == gen) {
                    cacheDao.touch(cached.cacheKey, System.currentTimeMillis())
                }
            }
        }
        return content
    }

    suspend fun saveChapter(
        baseUrl: String,
        content: ChapterContent,
        pinned: Boolean = false
    ) {
        val gen = clearGeneration.get()
        val diskKey = buildDiskKey(baseUrl, content.chapterId)
        val serialized = ParagraphSerializer.serialize(content.paragraphs)
        val shouldTrim = writeMutex.withLock {
            if (clearGeneration.get() != gen) return
            val keepPinned = pinned ||
                runCatchingNonCancellation { cacheDao.getByKey(diskKey)?.pinned == true }.getOrDefault(false) ||
                runCatchingNonCancellation { cacheDao.hasPinnedByChapterId(content.chapterId) }.getOrDefault(false)
            cacheDao.upsert(
                ChapterCacheEntity(
                    cacheKey = diskKey,
                    chapterId = content.chapterId,
                    bookId = content.bookId,
                    bookTitle = content.bookTitle,
                    title = content.title,
                    prevChapterId = content.prevChapterId,
                    nextChapterId = content.nextChapterId,
                    serializedParagraphs = serialized,
                    cachedAt = System.currentTimeMillis(),
                    pinned = keepPinned
                )
            )
            putInMemory(baseUrl, content)
            !keepPinned
        }
        if (shouldTrim) {
            scope.launch {
                runCatchingNonCancellation {
                    writeMutex.withLock {
                        if (clearGeneration.get() == gen) {
                            cacheDao.trimToLimit(maxDiskChapters)
                        }
                    }
                }
            }
        }
    }

    private suspend fun awaitDeferredSafely(deferred: Deferred<ChapterContent>): ChapterContent? {
        return try {
            deferred.await()
        } catch (e: CancellationException) {
            if (!kotlinx.coroutines.currentCoroutineContext().let { ctx ->
                    ctx[kotlinx.coroutines.Job]?.isActive == true
                }
            ) {
                throw e
            }
            null
        } catch (_: Throwable) {
            null
        }
    }

    suspend fun awaitInFlightPrefetch(baseUrl: String, chapterId: String): ChapterContent? {
        val gen = clearGeneration.get()
        val inflight = inFlightPrefetches["$baseUrl#$chapterId"] ?: return null
        val prefetched = awaitDeferredSafely(inflight)
        if (clearGeneration.get() != gen) return null
        // 预加载若有子分页抓取失败，不复用、不写入内存缓存，交由调用方重新完整加载，避免章节内容缺失
        if (prefetched != null && prefetched.paragraphs.isNotEmpty() && prefetched.isComplete) {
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
        if (existing != null) {
            if (existing.isActive) {
                awaitDeferredSafely(existing)
                return
            }
            inFlightPrefetches.remove(prefetchKey, existing)
        }

        // LAZY：先登记到 inFlightPrefetches 再启动，保证阅读器 awaitInFlightPrefetch 不会错过刚启动的预加载
        var selfDeferred: Deferred<ChapterContent>? = null
        val deferred = scope.async(start = CoroutineStart.LAZY) {
            try {
                prefetchSemaphore.withPermit {
                    loader()
                }
            } finally {
                selfDeferred?.let { inFlightPrefetches.remove(prefetchKey, it) }
            }
        }
        selfDeferred = deferred
        val prev = inFlightPrefetches.putIfAbsent(prefetchKey, deferred)
        val activeDeferred = if (prev != null) {
            deferred.cancel()
            prev
        } else {
            deferred.start()
            deferred
        }
        awaitDeferredSafely(activeDeferred)
    }

    suspend fun <T> withSubPagePermit(block: suspend () -> T): T =
        subPageSemaphore.withPermit { block() }

    suspend fun clearAll() {
        clearGeneration.incrementAndGet()
        val activePrefetches = inFlightPrefetches.values.toList()
        inFlightPrefetches.clear()
        activePrefetches.forEach { runCatching { it.cancel() } }
        writeMutex.withLock {
            synchronized(memoryCacheLock) {
                memoryChapterCache.clear()
            }
            cacheDao.clearAll()
        }
    }

    private fun buildDiskKey(baseUrl: String, chapterId: String): String =
        "$CACHE_KEY_PREFIX$baseUrl#$chapterId"

    companion object {
        const val CACHE_KEY_PREFIX = "v2|"
        const val MAX_MEMORY_CHAPTERS = 12
        const val MAX_DISK_CHAPTERS = 250
    }
}
