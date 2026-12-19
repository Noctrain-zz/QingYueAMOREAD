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
        private val pinnedCountFlow = MutableStateFlow(0)

        var touchCount = 0
            private set

        override suspend fun getByKey(cacheKey: String): ChapterCacheEntity? =
            synchronized(lock) { entries[cacheKey] }

        override suspend fun getByChapterId(chapterId: String): ChapterCacheEntity? =
            synchronized(lock) {
                entries.values
                    .filter { it.chapterId == chapterId }
                    .sortedWith(compareByDescending<ChapterCacheEntity> { it.pinned }.thenByDescending { it.cachedAt })
                    .firstOrNull()
            }

        override fun observeCachedChapterIds(bookId: String): Flow<List<String>> =
            MutableStateFlow(synchronized(lock) { entries.values.filter { it.bookId == bookId }.map { it.chapterId }.distinct() })

        override suspend fun getCachedChapterIds(bookId: String): List<String> =
            synchronized(lock) { entries.values.filter { it.bookId == bookId }.map { it.chapterId }.distinct() }

        override suspend fun hasPinnedByChapterId(chapterId: String): Boolean =
            synchronized(lock) { entries.values.any { it.chapterId == chapterId && it.pinned } }

        override suspend fun pinChapters(bookId: String, chapterIds: List<String>) {
            val idSet = chapterIds.toSet()
            synchronized(lock) {
                entries.keys.toList().forEach { key ->
                    val cur = entries[key] ?: return@forEach
                    if (cur.bookId == bookId && cur.chapterId in idSet && !cur.pinned) {
                        entries[key] = cur.copy(pinned = true)
                    }
                }
                pinnedCountFlow.value = entries.values.count { it.pinned }
            }
        }

        override suspend fun upsert(entity: ChapterCacheEntity) {
            synchronized(lock) {
                entries[entity.cacheKey] = entity
                countFlow.value = entries.size
                pinnedCountFlow.value = entries.values.count { it.pinned }
            }
        }

        override fun observeCount(): Flow<Int> = countFlow

        override fun observePinnedCount(): Flow<Int> = pinnedCountFlow

        override suspend fun touch(cacheKey: String, now: Long) {
            synchronized(lock) {
                val cur = entries[cacheKey] ?: return
                entries[cacheKey] = cur.copy(cachedAt = now)
                touchCount++
            }
        }

        override suspend fun trimToLimit(maxCount: Int) {
            synchronized(lock) {
                val unpinned = entries.values.filter { !it.pinned }
                if (unpinned.size <= maxCount) return
                val keepUnpinned = unpinned
                    .sortedByDescending { it.cachedAt }
                    .take(maxCount)
                    .map { it.cacheKey }
                    .toSet()
                val pinnedKeys = entries.values.filter { it.pinned }.map { it.cacheKey }.toSet()
                entries.keys.retainAll(keepUnpinned + pinnedKeys)
                countFlow.value = entries.size
                pinnedCountFlow.value = entries.values.count { it.pinned }
            }
        }

        override suspend fun clearUnpinned() {
            synchronized(lock) {
                entries.entries.removeAll { !it.value.pinned }
                countFlow.value = entries.size
                pinnedCountFlow.value = entries.values.count { it.pinned }
            }
        }

        override suspend fun clearAll() {
            synchronized(lock) {
                entries.clear()
                countFlow.value = 0
                pinnedCountFlow.value = 0
            }
        }

        override suspend fun deleteLegacyCache(prefix: String) {
            synchronized(lock) {
                entries.keys.removeAll { !it.startsWith(prefix) }
                countFlow.value = entries.size
                pinnedCountFlow.value = entries.values.count { it.pinned }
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

    @Test
    fun awaitInFlightPrefetch_ignoresIncompleteChapterAndKeepsItOutOfMemory() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val store = ChapterCacheStore(
                cacheDao = FakeChapterCacheDao(),
                scope = scope,
                maxMemoryChapters = 4,
                maxDiskChapters = 10
            )
            val base = "https://source.example.com"
            val loaderEntered = CompletableDeferred<Unit>()
            val allowFinish = CompletableDeferred<ChapterContent>()

            val prefetch = async(Dispatchers.Default) {
                store.launchOrJoinPrefetch(base, "ch5") {
                    loaderEntered.complete(Unit)
                    allowFinish.await()
                }
            }
            loaderEntered.await()
            val awaitedByReader = async(Dispatchers.Default) {
                store.awaitInFlightPrefetch(base, "ch5")
            }

            allowFinish.complete(sampleChapter("ch5", "partial-body").copy(missingSubPages = 1))
            prefetch.await()

            assertNull(awaitedByReader.await())
            assertNull(store.getInMemory("ch5", base))
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun pinnedOfflineChapters_surviveTrimAndHitAcrossMirrorChange() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val dao = FakeChapterCacheDao()
            val store = ChapterCacheStore(
                cacheDao = dao,
                scope = scope,
                maxMemoryChapters = 2,
                maxDiskChapters = 1
            )
            val mirrorA = "https://mirror-a.example.com"
            val mirrorB = "https://mirror-b.example.com"

            store.saveChapter(mirrorA, sampleChapter("offline_1", "离线正文"), pinned = true)
            Thread.sleep(5)
            store.saveChapter(mirrorA, sampleChapter("normal_1", "普通1"), pinned = false)
            Thread.sleep(5)
            store.saveChapter(mirrorA, sampleChapter("normal_2", "普通2"), pinned = false)

            // normal_1 evicted, pinned offline_1 preserved alongside normal_2
            assertEquals(
                setOf(
                    "${ChapterCacheStore.CACHE_KEY_PREFIX}$mirrorA#offline_1",
                    "${ChapterCacheStore.CACHE_KEY_PREFIX}$mirrorA#normal_2"
                ),
                dao.storedKeys()
            )

            // Switching to mirrorB must still hit offline_1 via chapterId fallback
            val loadedOnMirrorB = store.getFromDisk(mirrorB, "offline_1")
            assertNotNull(loadedOnMirrorB)
            assertEquals("离线正文", loadedOnMirrorB!!.paragraphs.first().plainText())

            // Re-saving offline_1 on mirrorB with pinned = false must preserve pinned across mirrors
            store.saveChapter(mirrorB, sampleChapter("offline_1", "镜像B刷新正文"), pinned = false)
            assertEquals(true, dao.hasPinnedByChapterId("offline_1"))

            // Upgrading an existing unpinned chapter via pinChapters protects it from trim
            store.pinChapters("book_1", listOf("normal_2"))
            assertEquals(true, dao.hasPinnedByChapterId("normal_2"))
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun clearAll_preventsInFlightPrefetchFromResurrectingClearedChapter() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val dao = FakeChapterCacheDao()
            val store = ChapterCacheStore(
                cacheDao = dao,
                scope = scope,
                maxMemoryChapters = 4,
                maxDiskChapters = 10
            )
            val base = "https://source.example.com"
            val loaderEntered = CompletableDeferred<Unit>()
            val allowFinish = CompletableDeferred<ChapterContent>()

            val prefetch = async(Dispatchers.Default) {
                store.launchOrJoinPrefetch(base, "ch_stale") {
                    loaderEntered.complete(Unit)
                    allowFinish.await()
                }
            }
            loaderEntered.await()

            val readerAwait = async(Dispatchers.Default) {
                store.awaitInFlightPrefetch(base, "ch_stale")
            }

            // Clear while prefetch is in-flight
            store.clearAll()
            allowFinish.complete(sampleChapter("ch_stale", "old-body"))
            prefetch.await()

            assertNull(readerAwait.await())
            assertNull(store.getInMemory("ch_stale", base))
            assertEquals(emptySet<String>(), dao.storedKeys())
        } finally {
            scope.cancel()
        }
    }
}
