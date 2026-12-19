package com.qingyue.reader

import com.qingyue.reader.data.model.BookDetail
import com.qingyue.reader.data.model.BookSummary
import com.qingyue.reader.data.model.HomeData
import com.qingyue.reader.data.model.SiteSourceKind
import com.qingyue.reader.data.repository.IntroIndexCodec
import com.qingyue.reader.data.repository.IntroIndexStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class IntroIndexStoreTest {

    private val testCodec = object : IntroIndexCodec {
        override fun encode(books: Collection<BookSummary>): String =
            books.joinToString("\n") { b ->
                listOf(b.bookId, b.title, b.author, b.category, b.summary, b.wordCount, b.updatedAt, b.status)
                    .joinToString("\t")
            }

        override fun decode(raw: String): List<BookSummary> =
            raw.lines().filter { it.isNotBlank() }.map { line ->
                val parts = line.split("\t")
                BookSummary(
                    bookId = parts[0],
                    title = parts[1],
                    author = parts.getOrElse(2) { "" },
                    category = parts.getOrElse(3) { "" },
                    summary = parts.getOrElse(4) { "" },
                    wordCount = parts.getOrElse(5) { "" },
                    updatedAt = parts.getOrElse(6) { "" },
                    status = parts.getOrElse(7) { "" }
                )
            }
    }

    @Test
    fun query_isolatesSourcesAndRanksSummaryAboveTitle() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val tempFile = File.createTempFile("intro_index_test", ".dat").apply { deleteOnExit() }
        val store = IntroIndexStore(
            indexFile = tempFile,
            scope = scope,
            maxEntries = 10,
            debounceMs = 0L,
            codec = testCodec
        )

        store.indexHome(
            HomeData(
                featuredBanners = listOf(
                    BookSummary(bookId = "b1_101", title = "风雪夜归人", summary = "平平无奇的日常"),
                    BookSummary(bookId = "b1_102", title = "旧梦", summary = "那场风雪夜改变了命运"),
                    BookSummary(bookId = "201", title = "备源风雪", summary = "备源里的风雪故事")
                ),
                hotFeatured = null,
                hotList = emptyList(),
                newBooks = emptyList(),
                finishedBooks = emptyList(),
                rankBoards = emptyList(),
                recentUpdates = emptyList()
            )
        )

        val primaryHits = store.query("风雪", SiteSourceKind.PRIMARY_BRANCH)
        assertEquals(listOf("b1_102", "b1_101"), primaryHits.map { it.bookId })

        val backupHits = store.query("风雪", SiteSourceKind.BACKUP_LEGACY)
        assertEquals(listOf("201"), backupHits.map { it.bookId })
    }

    @Test
    fun persistAndReload_respectsCapacityLimit() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val tempFile = File.createTempFile("intro_index_cap", ".dat").apply { deleteOnExit() }
        val store = IntroIndexStore(
            indexFile = tempFile,
            scope = scope,
            maxEntries = 3,
            debounceMs = 0L,
            codec = testCodec
        )

        for (i in 1..5) {
            store.indexBookDetail(
                BookDetail(
                    bookId = "b1_$i",
                    title = "书名$i",
                    author = "作者$i",
                    authorId = null,
                    category = "玄幻",
                    wordCount = "1万",
                    popularity = "100",
                    status = "连载",
                    isSerialized = true,
                    coverUrl = null,
                    updatedAt = "",
                    intro = "简介关键字$i",
                    firstChapterId = null,
                    latestChapters = emptyList(),
                    chapters = emptyList(),
                    currentPage = 1,
                    totalPages = 1,
                    nextPageUrl = null
                )
            )
        }
        store.persistNow()

        val reloaded = IntroIndexStore(
            indexFile = tempFile,
            scope = scope,
            maxEntries = 3,
            debounceMs = 0L,
            codec = testCodec
        )
        reloaded.loadFromDisk()
        assertEquals(3, reloaded.size())
        assertTrue(reloaded.query("简介关键字", SiteSourceKind.PRIMARY_BRANCH).size == 3)

        // True LRU preserves newest 3 entries (b1_3, b1_4, b1_5)
        val remainingIds = reloaded.query("简介关键字", SiteSourceKind.PRIMARY_BRANCH).map { it.bookId }.toSet()
        assertEquals(setOf("b1_3", "b1_4", "b1_5"), remainingIds)

        // clear() wipes memory entries and removes backing disk file
        reloaded.clear()
        assertEquals(0, reloaded.size())
        assertTrue(!tempFile.exists())
    }

    @Test
    fun loadFromDisk_clearsRaceDoesNotResurrectAndNewInMemoryBooksWinLru() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val tempFile = File.createTempFile("intro_index_lru_merge", ".dat").apply { deleteOnExit() }

        // 先构造含 3 条旧书的磁盘索引
        val writer = IntroIndexStore(
            indexFile = tempFile,
            scope = scope,
            maxEntries = 3,
            debounceMs = 0L,
            codec = testCodec
        )
        listOf("b1_old1", "b1_old2", "b1_old3").forEach { id ->
            writer.indexBookDetail(
                BookDetail(
                    bookId = id,
                    title = "旧书-$id",
                    author = "作者",
                    authorId = null,
                    category = "都市",
                    wordCount = "1万",
                    popularity = "10",
                    status = "连载",
                    isSerialized = true,
                    coverUrl = null,
                    updatedAt = "",
                    intro = "共同词 $id",
                    firstChapterId = null,
                    latestChapters = emptyList(),
                    chapters = emptyList(),
                    currentPage = 1,
                    totalPages = 1,
                    nextPageUrl = null
                )
            )
        }
        writer.persistNow()

        // 模拟冷启动读盘前已并发写入 1 本新书（防抖窗口内尚未覆盖磁盘）-> 合并上限为 3 时，最老的 b1_old1 被淘汰，新书必须保留
        val cold = IntroIndexStore(
            indexFile = tempFile,
            scope = scope,
            maxEntries = 3,
            debounceMs = 60_000L,
            codec = testCodec
        )
        cold.indexBookDetail(
            BookDetail(
                bookId = "b1_new",
                title = "新书",
                author = "作者",
                authorId = null,
                category = "都市",
                wordCount = "1万",
                popularity = "10",
                status = "连载",
                isSerialized = true,
                coverUrl = null,
                updatedAt = "",
                intro = "共同词 新书",
                firstChapterId = null,
                latestChapters = emptyList(),
                chapters = emptyList(),
                currentPage = 1,
                totalPages = 1,
                nextPageUrl = null
            )
        )
        cold.loadFromDisk()

        val kept = cold.query("共同词", SiteSourceKind.PRIMARY_BRANCH).map { it.bookId }.toSet()
        assertEquals(setOf("b1_old2", "b1_old3", "b1_new"), kept)
        assertEquals(3, cold.size())
        cold.clear()
        assertEquals(0, cold.size())
    }

    @Test
    fun loadFromDisk_whenClearedDuringDecode_doesNotResurrectEntries() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val tempFile = File.createTempFile("intro_index_clear_race", ".dat").apply { deleteOnExit() }
        tempFile.writeText("b1_1\t书1\t作者\t都市\t简介关键词\t1万\t\t连载", Charsets.UTF_8)

        var storeRef: IntroIndexStore? = null
        val racingCodec = object : IntroIndexCodec {
            override fun encode(books: Collection<BookSummary>): String = testCodec.encode(books)
            override fun decode(raw: String): List<BookSummary> {
                storeRef?.clear()
                return testCodec.decode(raw)
            }
        }
        val store = IntroIndexStore(
            indexFile = tempFile,
            scope = scope,
            maxEntries = 5,
            debounceMs = 0L,
            codec = racingCodec
        )
        storeRef = store

        store.loadFromDisk()
        assertEquals(0, store.size())
    }
}
