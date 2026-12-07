package com.qingyue.reader

import com.qingyue.reader.data.local.ChapterCacheDao
import com.qingyue.reader.data.local.ChapterCacheEntity
import com.qingyue.reader.data.model.ChapterContent
import com.qingyue.reader.data.model.ChapterParagraph
import com.qingyue.reader.data.model.ParagraphToken
import com.qingyue.reader.data.repository.ChapterCacheStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class ChapterCacheStoreTest {

    private class FakeChapterCacheDao : ChapterCacheDao {
        private val lock = Any()
        private val entries = LinkedHashMap<String, ChapterCacheEntity>()
        private val countFlow = MutableStateFlow(0)

        var touchCount = 0
            private set

        override suspend fun getByKey(cacheKey: String): ChapterCacheEntity? =
            synchronized(lock) { entries[cacheKey] }

        override suspend fun upsert(entity: ChapterCacheEntity) {
            synchronized(lock) {
                entries[entity.cacheKey] = entity
                countFlow.value = entries.size
            }
        }

        override fun observeCount(): Flow<Int> = countFlow

        override suspend fun touch(cacheKey: String, now: Long) {
            synchronized(lock) {
                val cur = entries[cacheKey] ?: return
                entries[cacheKey] = cur.copy(cachedAt = now)
                touchCount++
            }
        }

        override suspend fun trimToLimit(maxCount: Int) {
            synchronized(lock) {
                if (entries.size <= maxCount) return
                val keepKeys = entries.values
                    .sortedByDescending { it.cachedAt }
                    .take(maxCount)
                    .map { it.cacheKey }
                    .toSet()
                entries.keys.retainAll(keepKeys)
                countFlow.value = entries.size
            }
        }

        override suspend fun clearAll() {
            synchronized(lock) {
                entries.clear()
                countFlow.value = 0
            }
        }

        override suspend fun deleteLegacyCache(prefix: String) {
            synchronized(lock) {
                entries.keys.removeAll { !it.startsWith(prefix) }
                countFlow.value = entries.size
            }
        }

        fun storedKeys(): Set<String> = synchronized(lock) { entries.keys.toSet() }
    }

    private fun sampleChapter(id: String, text: String = "正文-$id"): ChapterContent {
        return ChapterContent(
            chapterId = id,
            bookId = "book_1",
            bookTitle = "测试书籍",
            title = "第$id 章",
            prevChapterId = null,
            nextChapterId = null,
            paragraphs = listOf(ChapterParagraph(tokens = listOf(ParagraphToken.Text(text))))
        )
    }

    @Test
    fun memoryLru_evictsLeastRecentlyUsedEntryAfterAccessRefresh() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val store = ChapterCacheStore(
                cacheDao = FakeChapterCacheDao(),
                scope = scope,
                maxMemoryChapters = 2,
                maxDiskChapters = 10
            )
            val base = "https://source.example.com"
            store.putInMemory(base, sampleChapter("ch1"))
            store.putInMemory(base, sampleChapter("ch2"))

            // Accessing ch1 promotes it to most-recently-used
            assertNotNull(store.getInMemory("ch1", base))

            store.putInMemory(base, sampleChapter("ch3"))
            assertNotNull(store.getInMemory("ch1", base))
            assertNull(store.getInMemory("ch2", base))
            assertNotNull(store.getInMemory("ch3", base))
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun diskCache_updatesLruTimestampOnHitAndTrimsToLimit() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val dao = FakeChapterCacheDao()
            val store = ChapterCacheStore(
                cacheDao = dao,
                scope = scope,
                maxMemoryChapters = 2,
                maxDiskChapters = 2
            )
            val base = "https://source.example.com"

            store.saveChapter(base, sampleChapter("ch1"))
            Thread.sleep(5)
            store.saveChapter(base, sampleChapter("ch2"))
            Thread.sleep(5)

            // Hit ch1 from disk to refresh its cachedAt timestamp via touch()
            val loaded = store.getFromDisk(base, "ch1")
            assertNotNull(loaded)
            assertEquals(1, dao.touchCount)

            Thread.sleep(5)
            store.saveChapter(base, sampleChapter("ch3"))

            // ch2 is oldest and must be evicted by trimToLimit(2)
            assertEquals(
                setOf(
                    "${ChapterCacheStore.CACHE_KEY_PREFIX}$base#ch1",
                    "${ChapterCacheStore.CACHE_KEY_PREFIX}$base#ch3"
                ),
                dao.storedKeys()
            )

            store.clearAll()
            assertEquals(emptySet<String>(), dao.storedKeys())
            assertNull(store.getInMemory("ch1", base))
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun prefetch_deduplicatesConcurrentRequestsAndSharesInFlightResult() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val store = ChapterCacheStore(
                cacheDao = FakeChapterCacheDao(),
                scope = scope,
                maxMemoryChapters = 4,
                maxDiskChapters = 10
            )
            val base = "https://source.example.com"
            val loaderCalls = AtomicInteger(0)
            val loaderEntered = CompletableDeferred<Unit>()
            val allowFinish = CompletableDeferred<ChapterContent>()

            val first = async(Dispatchers.Default) {
                store.launchOrJoinPrefetch(base, "ch9") {
                    loaderCalls.incrementAndGet()
                    loaderEntered.complete(Unit)
                    allowFinish.await()
                }
            }

            loaderEntered.await()

            val duplicateJoin = async(Dispatchers.Default) {
                store.launchOrJoinPrefetch(base, "ch9") {
                    loaderCalls.incrementAndGet()
                    sampleChapter("ch9", "unexpected")
                }
            }
            val awaitedByReader = async(Dispatchers.Default) {
                store.awaitInFlightPrefetch(base, "ch9")
            }

            val expected = sampleChapter("ch9", "prefetched-body")
            allowFinish.complete(expected)

            first.await()
            duplicateJoin.await()
            val readerResult = awaitedByReader.await()

            assertEquals(1, loaderCalls.get())
            assertEquals(expected, readerResult)
            assertEquals(expected, store.getInMemory("ch9", base))
        } finally {
            scope.cancel()
        }
    }
}
