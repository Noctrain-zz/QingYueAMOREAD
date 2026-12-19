package com.qingyue.reader

import com.qingyue.reader.data.model.BookDetail
import com.qingyue.reader.data.model.ChapterItem
import com.qingyue.reader.data.remote.SiteClient
import com.qingyue.reader.ui.screens.detail.BookDetailDataSource
import com.qingyue.reader.ui.screens.detail.BookDetailViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BookDetailViewModelTest {

    private class FakeBookDetailDataSource : BookDetailDataSource {
        val pages = mutableMapOf<Int, BookDetail>()
        var cachedPages: Map<Int, BookDetail> = emptyMap()
        var nextError: Throwable? = null
        val requestedPages = mutableListOf<Int>()

        override suspend fun getBookDetail(
            bookId: String,
            page: Int,
            explicitUrl: String?,
            forceRefresh: Boolean
        ): BookDetail {
            requestedPages.add(page)
            nextError?.let { err ->
                nextError = null
                throw err
            }
            return pages[page] ?: error("Missing detail for page $page")
        }

        override fun getCachedBookCatalogPages(bookId: String): Map<Int, BookDetail> = cachedPages

        override suspend fun toggleBookmark(
            bookId: String,
            title: String,
            author: String,
            category: String,
            coverUrl: String?,
            intro: String
        ): Boolean = true

        override suspend fun toggleChapterBookmark(
            bookId: String,
            chapterId: String,
            chapterTitle: String,
            chapterIndex: Int
        ): Boolean = true

        override suspend fun removeChapterBookmark(bookId: String, chapterId: String) = Unit
    }

    private fun makeDetail(page: Int, totalPages: Int, chapterIds: List<String>): BookDetail {
        return BookDetail(
            bookId = "book_1",
            title = "测试作品",
            author = "测试作者",
            authorId = null,
            category = "都市",
            wordCount = "20万字",
            popularity = "1000",
            status = "连载",
            isSerialized = true,
            coverUrl = null,
            updatedAt = "2026-12-07",
            intro = "这是一段测试简介",
            firstChapterId = "ch1",
            latestChapters = listOf(ChapterItem("ch6", "第6章")),
            chapters = chapterIds.map { ChapterItem(it, "章节 $it") },
            currentPage = page,
            totalPages = totalPages,
            nextPageUrl = null
        )
    }

    @Test
    fun initialize_loadsOnceAndPreservesSelectedPageAcrossReinitialization() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val ds = FakeBookDetailDataSource()
            ds.pages[1] = makeDetail(1, 3, listOf("ch1", "ch2"))
            ds.pages[2] = makeDetail(2, 3, listOf("ch3", "ch4"))
            ds.pages[3] = makeDetail(3, 3, listOf("ch5", "ch6"))

            val vm = BookDetailViewModel(ds, "book_1", scope)
            vm.initialize()
            assertEquals(listOf(1), ds.requestedPages)
            assertEquals(1, vm.uiState.value.selectedCatalogPage)

            vm.selectCatalogPage(2)
            assertEquals(listOf(1, 2), ds.requestedPages)
            assertEquals(2, vm.uiState.value.selectedCatalogPage)

            // Re-entering composition after configuration change must keep page 2 without re-fetching
            vm.initialize()
            assertEquals(listOf(1, 2), ds.requestedPages)
            assertEquals(2, vm.uiState.value.selectedCatalogPage)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun selectCatalogPage_skipsNetworkWhenPageAlreadyLoaded() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val ds = FakeBookDetailDataSource()
            ds.pages[1] = makeDetail(1, 2, listOf("ch1", "ch2"))
            ds.pages[2] = makeDetail(2, 2, listOf("ch3", "ch4"))

            val vm = BookDetailViewModel(ds, "book_1", scope)
            vm.initialize()
            vm.selectCatalogPage(2)
            vm.selectCatalogPage(1, scrollLocalIdx = 1)

            assertEquals(listOf(1, 2), ds.requestedPages)
            assertEquals(1, vm.uiState.value.selectedCatalogPage)
            assertEquals(1, vm.uiState.value.pendingChapterScrollIndex)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun toggleReverseOrder_selectsLastPageOnReverseAndRestoresHistoryPageOnForward() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val ds = FakeBookDetailDataSource()
            ds.pages[1] = makeDetail(1, 3, listOf("ch1", "ch2"))
            ds.pages[2] = makeDetail(2, 3, listOf("ch3", "ch4"))
            ds.pages[3] = makeDetail(3, 3, listOf("ch5", "ch6"))

            val vm = BookDetailViewModel(ds, "book_1", scope)
            vm.initialize()
            vm.selectCatalogPage(2)
            vm.selectCatalogTab(1)

            vm.toggleReverseOrder(lastReadChapterId = "ch3")
            assertTrue(vm.uiState.value.reverseOrder)
            assertEquals(0, vm.uiState.value.selectedCatalogTab)
            assertEquals(3, vm.uiState.value.selectedCatalogPage)

            vm.toggleReverseOrder(lastReadChapterId = "ch3")
            assertFalse(vm.uiState.value.reverseOrder)
            assertEquals(2, vm.uiState.value.selectedCatalogPage)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun jumpToChapterNumber_resetsForwardOrderAndNavigatesToEstimatedPage() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val ds = FakeBookDetailDataSource()
            ds.pages[1] = makeDetail(1, 3, listOf("ch1", "ch2"))
            ds.pages[2] = makeDetail(2, 3, listOf("ch3", "ch4"))
            ds.pages[3] = makeDetail(3, 3, listOf("ch5", "ch6"))

            val vm = BookDetailViewModel(ds, "book_1", scope)
            vm.initialize()
            vm.toggleReverseOrder(lastReadChapterId = null)
            assertTrue(vm.uiState.value.reverseOrder)

            vm.jumpToChapterNumber(3)
            val state = vm.uiState.value
            assertFalse(state.reverseOrder)
            assertEquals(0, state.selectedCatalogTab)
            assertEquals(2, state.selectedCatalogPage)
            assertEquals(0, state.pendingChapterScrollIndex)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun onVerificationUpdated_retriesOnlyWhenInitialLoadFailed() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val ds = FakeBookDetailDataSource()
            ds.pages[1] = makeDetail(1, 1, listOf("ch1", "ch2"))
            ds.nextError = SiteClient.ChallengeRequiredException(
                challengeUrl = "https://source.example.com/book/1",
                host = "source.example.com"
            )

            val vm = BookDetailViewModel(ds, "book_1", scope)
            vm.initialize()
            assertNull(vm.uiState.value.detail)
            assertTrue(vm.uiState.value.isChallengeError)
            assertNotNull(vm.uiState.value.errorMessage)

            vm.onVerificationUpdated()
            assertNotNull(vm.uiState.value.detail)
            assertNull(vm.uiState.value.errorMessage)
            assertEquals(2, ds.requestedPages.size)

            // Subsequent verification updates must not reload an already loaded book
            vm.onVerificationUpdated()
            assertEquals(2, ds.requestedPages.size)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun selectCatalogPage_recordsErrorOnFailureAndRecoversOnVerificationUpdate() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val ds = FakeBookDetailDataSource()
            ds.pages[1] = makeDetail(1, 2, listOf("ch1", "ch2"))
            ds.pages[2] = makeDetail(2, 2, listOf("ch3", "ch4"))

            val vm = BookDetailViewModel(ds, "book_1", scope)
            vm.initialize()
            assertNotNull(vm.uiState.value.detail)

            ds.nextError = SiteClient.ChallengeRequiredException(
                challengeUrl = "https://source.example.com/book/1/2",
                host = "source.example.com"
            )
            vm.selectCatalogPage(2)
            assertEquals(2, vm.uiState.value.selectedCatalogPage)
            assertNotNull(vm.uiState.value.catalogPageError)
            assertTrue(vm.uiState.value.isCatalogPageChallengeError)

            vm.onVerificationUpdated()
            assertNull(vm.uiState.value.catalogPageError)
            assertFalse(vm.uiState.value.isCatalogPageChallengeError)
            assertEquals(listOf("ch3", "ch4"), vm.uiState.value.catalogTracker.loadedPages[2]?.map { it.chapterId })
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun refresh_forceRefreshesFirstPageAndUpdatesDetail() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val ds = FakeBookDetailDataSource()
            ds.pages[1] = makeDetail(1, 1, listOf("ch1", "ch2"))

            val vm = BookDetailViewModel(ds, "book_1", scope)
            vm.initialize()
            assertEquals(2, vm.uiState.value.catalogTracker.chapters.size)

            ds.pages[1] = makeDetail(1, 1, listOf("ch1", "ch2", "ch3"))
            vm.refresh()
            assertEquals(3, vm.uiState.value.catalogTracker.chapters.size)
            assertFalse(vm.uiState.value.isRefreshing)
        } finally {
            scope.cancel()
        }
    }
}
