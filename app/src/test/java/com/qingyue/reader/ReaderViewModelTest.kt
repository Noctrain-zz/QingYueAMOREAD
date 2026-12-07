package com.qingyue.reader

import com.qingyue.reader.data.local.ReadingHistoryEntity
import com.qingyue.reader.data.model.BookDetail
import com.qingyue.reader.data.model.ChapterContent
import com.qingyue.reader.data.model.ChapterItem
import com.qingyue.reader.data.model.ChapterLoadResult
import com.qingyue.reader.data.model.ChapterParagraph
import com.qingyue.reader.data.model.ParagraphToken
import com.qingyue.reader.ui.screens.reader.ReaderDataSource
import com.qingyue.reader.ui.screens.reader.ReaderProgressSnapshot
import com.qingyue.reader.ui.screens.reader.ReaderViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderViewModelTest {

    private class FakeReaderDataSource : ReaderDataSource {
        var cachedCatalogPages: Map<Int, BookDetail> = emptyMap()
        val inMemoryChapters = mutableMapOf<String, ChapterContent>()
        val firstPageResults = mutableMapOf<String, ChapterLoadResult>()
        val chapterContents = mutableMapOf<String, ChapterContent>()
        val bookDetailsByPage = mutableMapOf<Int, BookDetail>()
        var history: ReadingHistoryEntity? = null

        val firstPageCalls = mutableListOf<Pair<String, Boolean>>()
        val savedAsyncSnapshots = mutableListOf<String>()
        var stage2Gate: CompletableDeferred<ChapterContent>? = null

        override fun getCachedBookCatalogPages(bookId: String): Map<Int, BookDetail> = cachedCatalogPages

        override fun markChapterReadAsync(bookId: String, chapterId: String) = Unit

        override fun getCachedChapterInMemory(chapterId: String, baseUrl: String?): ChapterContent? =
            inMemoryChapters[chapterId]

        override suspend fun getHistoryForBook(bookId: String): ReadingHistoryEntity? = history

        override suspend fun getChapterFirstPage(chapterId: String, forceRefresh: Boolean): ChapterLoadResult {
            firstPageCalls.add(chapterId to forceRefresh)
            return firstPageResults[chapterId]
                ?: error("Missing firstPageResult for $chapterId")
        }

        override suspend fun fetchChapterRemainingPages(
            chapterId: String,
            activeBaseUrl: String,
            baseContent: ChapterContent,
            remainingPageUrls: List<String>
        ): ChapterContent {
            val gate = stage2Gate
            if (gate != null) {
                return gate.await()
            }
            return baseContent
        }

        override suspend fun getBookDetail(
            bookId: String,
            page: Int,
            explicitUrl: String?,
            forceRefresh: Boolean
        ): BookDetail = bookDetailsByPage[page]
            ?: error("Missing bookDetail for page $page")

        override suspend fun toggleChapterBookmark(
            bookId: String,
            chapterId: String,
            chapterTitle: String,
            chapterIndex: Int
        ): Boolean = true

        override suspend fun removeChapterBookmark(bookId: String, chapterId: String) = Unit

        override suspend fun getChapterContent(chapterId: String, forceRefresh: Boolean): ChapterContent =
            chapterContents[chapterId] ?: error("Missing chapterContent for $chapterId")

        override suspend fun prefetchChapter(chapterId: String) = Unit

        override suspend fun saveReadingProgress(
            bookId: String,
            title: String,
            author: String,
            category: String,
            coverUrl: String?,
            chapterId: String,
            chapterTitle: String,
            chapterIndex: Int,
            totalChapters: Int,
            scrollItemIndex: Int,
            scrollItemOffset: Int,
            progressPercent: Float
        ) {
            savedAsyncSnapshots.add("$chapterId:$scrollItemIndex:$scrollItemOffset")
        }

        override fun saveReadingProgressAsync(
            bookId: String,
            title: String,
            author: String,
            category: String,
            coverUrl: String?,
            chapterId: String,
            chapterTitle: String,
            chapterIndex: Int,
            totalChapters: Int,
            scrollItemIndex: Int,
            scrollItemOffset: Int,
            progressPercent: Float
        ) {
            savedAsyncSnapshots.add("$chapterId:$scrollItemIndex:$scrollItemOffset")
        }

        override suspend fun toggleBookmark(
            bookId: String,
            title: String,
            author: String,
            category: String,
            coverUrl: String?,
            intro: String
        ): Boolean = true
    }

    private fun makeChapter(
        id: String,
        paraCount: Int = 2,
        nextId: String? = null,
        prefix: String = "p"
    ): ChapterContent {
        val paragraphs = (0 until paraCount).map { idx ->
            ChapterParagraph(tokens = listOf(ParagraphToken.Text("$prefix-$id-$idx")))
        }
        return ChapterContent(
            chapterId = id,
            bookId = "book1",
            bookTitle = "测试小说",
            title = "章节 $id",
            prevChapterId = null,
            nextChapterId = nextId,
            paragraphs = paragraphs
        )
    }

    private fun makePageDetail(
        page: Int,
        totalPages: Int,
        chapterIds: List<String>
    ): BookDetail {
        return BookDetail(
            bookId = "book1",
            title = "测试小说",
            author = "作者",
            authorId = null,
            category = "都市",
            wordCount = "10万字",
            popularity = "999",
            status = "连载",
            isSerialized = true,
            coverUrl = null,
            updatedAt = "2026-12-07",
            intro = "简介",
            firstChapterId = chapterIds.firstOrNull(),
            latestChapters = emptyList(),
            chapters = chapterIds.map { ChapterItem(it, "章节 $it") },
            currentPage = page,
            totalPages = totalPages,
            nextPageUrl = null
        )
    }

    @Test
    fun twoStageLoad_rendersStage1ImmediatelyThenMergesStage2(): Unit = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val ds = FakeReaderDataSource()
            val stage1Chapter = makeChapter("ch1", paraCount = 1, prefix = "s1")
            val stage2Chapter = makeChapter("ch1", paraCount = 3, prefix = "s2")
            ds.firstPageResults["ch1"] = ChapterLoadResult(
                content = stage1Chapter,
                remainingPageUrls = listOf("https://source.example.com/view/ch1_2.html"),
                activeBaseUrl = "https://source.example.com"
            )
            ds.bookDetailsByPage[1] = makePageDetail(1, 1, listOf("ch1", "ch2"))
            val gate = CompletableDeferred<ChapterContent>()
            ds.stage2Gate = gate

            val vm = ReaderViewModel(ds, "book1", scope)
            val job = scope.launch {
                vm.initialize("ch1", restoreSavedOffset = false)
            }

            val midState = vm.uiState.value
            assertFalse(midState.isLoadingInitial)
            assertTrue(midState.isLoadingSubPages)
            assertEquals(1, midState.loadedChapters.single().paragraphs.size)

            gate.complete(stage2Chapter)
            job.join()

            val finalState = vm.uiState.value
            assertFalse(finalState.isLoadingSubPages)
            assertEquals(3, finalState.loadedChapters.single().paragraphs.size)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun appendNextChapter_trimsHeadBeyond6ChaptersWithRowCompensationUnlessActiveNearHead() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val ds = FakeReaderDataSource()
            val chapters = (1..7).map { idx ->
                makeChapter("ch$idx", paraCount = idx + 1, nextId = if (idx < 7) "ch${idx + 1}" else null)
            }
            ds.bookDetailsByPage[1] = makePageDetail(1, 1, chapters.map { it.chapterId })
            ds.cachedCatalogPages = mapOf(1 to ds.bookDetailsByPage[1]!!)
            ds.inMemoryChapters["ch1"] = chapters[0]
            chapters.forEach { ds.chapterContents[it.chapterId] = it }

            val vm = ReaderViewModel(ds, "book1", scope)
            vm.initialize("ch1", restoreSavedOffset = false)

            // Append chapters 2..6 (total 6 chapters -> no trim yet)
            for (idx in 2..6) {
                vm.appendNextChapter(activeChapterId = "ch${idx - 1}")
            }
            assertEquals(6, vm.uiState.value.loadedChapters.size)
            assertNull(vm.uiState.value.trimEvent)

            // When active chapter is head ("ch1"), head must NOT be trimmed
            vm.appendNextChapter(activeChapterId = "ch1")
            assertEquals(7, vm.uiState.value.loadedChapters.size)
            assertNull(vm.uiState.value.trimEvent)

            // Re-open fresh at ch1 -> load ch2..ch6 -> append ch7 while active at ch6 -> head trimmed
            val ds2 = FakeReaderDataSource()
            ds2.bookDetailsByPage[1] = ds.bookDetailsByPage[1]!!
            ds2.cachedCatalogPages = ds.cachedCatalogPages
            ds2.inMemoryChapters["ch1"] = chapters[0]
            chapters.forEach { ds2.chapterContents[it.chapterId] = it }

            val vm2 = ReaderViewModel(ds2, "book1", scope)
            vm2.initialize("ch1", restoreSavedOffset = false)
            for (idx in 2..7) {
                vm2.appendNextChapter(activeChapterId = "ch${idx - 1}")
            }
            val state = vm2.uiState.value
            assertEquals(6, state.loadedChapters.size)
            assertEquals("ch2", state.loadedChapters.first().chapterId)
            assertEquals("ch7", state.loadedChapters.last().chapterId)
            assertNotNull(state.trimEvent)
            // ch1 had 2 paragraphs + 1 header + 1 divider = 4 rows
            assertEquals(4, state.trimEvent?.removedRowCount)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun memoryHitSkipsNetworkAndForceRefreshBypassesCache() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val ds = FakeReaderDataSource()
            ds.inMemoryChapters["ch1"] = makeChapter("ch1", paraCount = 1, prefix = "cached")
            ds.firstPageResults["ch1"] = ChapterLoadResult(
                content = makeChapter("ch1", paraCount = 2, prefix = "fresh"),
                remainingPageUrls = emptyList(),
                activeBaseUrl = "https://source.example.com"
            )
            ds.bookDetailsByPage[1] = makePageDetail(1, 1, listOf("ch1"))

            val vm = ReaderViewModel(ds, "book1", scope)
            vm.initialize("ch1", restoreSavedOffset = false)
            assertEquals(0, ds.firstPageCalls.size)
            assertEquals("cached-ch1-0", vm.uiState.value.loadedChapters.single().paragraphs.first().plainText())

            vm.refreshCurrentChapter("ch1")
            assertEquals(listOf("ch1" to true), ds.firstPageCalls)
            assertEquals("fresh-ch1-0", vm.uiState.value.loadedChapters.single().paragraphs.first().plainText())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun locateCurrentChapterInCatalog_chasesMultiPageCatalogAndSelectsFoundPage() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val ds = FakeReaderDataSource()
            ds.bookDetailsByPage[1] = makePageDetail(1, 3, listOf("ch1", "ch2"))
            ds.bookDetailsByPage[2] = makePageDetail(2, 3, listOf("ch3", "ch4"))
            ds.bookDetailsByPage[3] = makePageDetail(3, 3, listOf("ch5", "ch6"))
            ds.cachedCatalogPages = mapOf(1 to ds.bookDetailsByPage[1]!!)
            ds.inMemoryChapters["ch1"] = makeChapter("ch1")

            val vm = ReaderViewModel(ds, "book1", scope)
            vm.initialize("ch1", restoreSavedOffset = false)

            vm.locateCurrentChapterInCatalog("ch6")
            val state = vm.uiState.value
            assertEquals(3, state.selectedCatalogPage)
            assertTrue(state.catalogTracker.hasChapter("ch6"))
            assertEquals(1, state.tocScrollTarget?.second)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun flushLatestProgressAsync_persistsLatestSnapshot() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val ds = FakeReaderDataSource()
            ds.inMemoryChapters["ch2"] = makeChapter("ch2")
            ds.bookDetailsByPage[1] = makePageDetail(1, 1, listOf("ch1", "ch2"))

            val vm = ReaderViewModel(ds, "book1", scope)
            vm.initialize("ch2", restoreSavedOffset = false)

            val snap = ReaderProgressSnapshot(
                chapter = makeChapter("ch2"),
                chapterIndex = 1,
                totalChapters = 2,
                scrollItemIndex = 4,
                scrollItemOffset = 120,
                progressPercent = 0.75f
            )
            vm.updateLatestProgressSnapshot(snap)
            vm.flushLatestProgressAsync()

            assertEquals(listOf("ch2:4:120"), ds.savedAsyncSnapshots)
        } finally {
            scope.cancel()
        }
    }
}
