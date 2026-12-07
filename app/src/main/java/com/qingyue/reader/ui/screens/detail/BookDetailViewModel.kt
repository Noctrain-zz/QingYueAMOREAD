package com.qingyue.reader.ui.screens.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.qingyue.reader.data.model.BookDetail
import com.qingyue.reader.data.remote.SiteClient
import com.qingyue.reader.data.repository.BookRepository
import com.qingyue.reader.ui.screens.reader.ReaderCatalogTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal interface BookDetailDataSource {
    suspend fun getBookDetail(
        bookId: String,
        page: Int = 1,
        explicitUrl: String? = null,
        forceRefresh: Boolean = false
    ): BookDetail

    fun getCachedBookCatalogPages(bookId: String): Map<Int, BookDetail>

    suspend fun toggleBookmark(
        bookId: String,
        title: String,
        author: String,
        category: String,
        coverUrl: String?,
        intro: String
    ): Boolean

    suspend fun toggleChapterBookmark(
        bookId: String,
        chapterId: String,
        chapterTitle: String,
        chapterIndex: Int
    ): Boolean

    suspend fun removeChapterBookmark(bookId: String, chapterId: String)
}

private class RepositoryBookDetailDataSource(
    private val repo: BookRepository
) : BookDetailDataSource {
    override suspend fun getBookDetail(
        bookId: String,
        page: Int,
        explicitUrl: String?,
        forceRefresh: Boolean
    ): BookDetail = repo.getBookDetail(bookId, page, explicitUrl, forceRefresh)

    override fun getCachedBookCatalogPages(bookId: String): Map<Int, BookDetail> =
        repo.getCachedBookCatalogPages(bookId)

    override suspend fun toggleBookmark(
        bookId: String,
        title: String,
        author: String,
        category: String,
        coverUrl: String?,
        intro: String
    ): Boolean = repo.toggleBookmark(bookId, title, author, category, coverUrl, intro)

    override suspend fun toggleChapterBookmark(
        bookId: String,
        chapterId: String,
        chapterTitle: String,
        chapterIndex: Int
    ): Boolean = repo.toggleChapterBookmark(bookId, chapterId, chapterTitle, chapterIndex)

    override suspend fun removeChapterBookmark(bookId: String, chapterId: String) =
        repo.removeChapterBookmark(bookId, chapterId)
}

data class BookDetailUiState(
    val detail: BookDetail? = null,
    val catalogTracker: ReaderCatalogTracker = ReaderCatalogTracker(),
    val selectedCatalogPage: Int = 1,
    val isLoading: Boolean = true,
    val isLoadingCatalogPage: Boolean = false,
    val errorMessage: String? = null,
    val isChallengeError: Boolean = false,
    val reverseOrder: Boolean = false,
    val selectedCatalogTab: Int = 0,
    val introExpanded: Boolean = false,
    val pendingChapterScrollIndex: Int? = null
)

class BookDetailViewModel internal constructor(
    private val dataSource: BookDetailDataSource,
    private val bookId: String,
    private val customScope: CoroutineScope? = null
) : ViewModel() {

    constructor(repository: BookRepository, bookId: String) : this(
        dataSource = RepositoryBookDetailDataSource(repository),
        bookId = bookId,
        customScope = null
    )

    private val vmScope: CoroutineScope
        get() = customScope ?: viewModelScope

    private val _uiState = MutableStateFlow(BookDetailUiState())
    val uiState: StateFlow<BookDetailUiState> = _uiState.asStateFlow()

    private var hasInitialized = false
    private var loadJob: Job? = null
    private var pageJob: Job? = null

    fun initialize() {
        val state = _uiState.value
        if (hasInitialized && (state.detail != null || loadJob?.isActive == true)) {
            return
        }
        hasInitialized = true
        loadInitial()
    }

    fun retryInitial() {
        hasInitialized = true
        loadInitial()
    }

    fun onVerificationUpdated() {
        val state = _uiState.value
        if (state.detail == null && state.errorMessage != null) {
            loadInitial()
        }
    }

    private fun loadInitial() {
        loadJob?.cancel()
        _uiState.update {
            it.copy(
                isLoading = true,
                errorMessage = null,
                isChallengeError = false
            )
        }
        loadJob = vmScope.launch {
            runCatching { dataSource.getBookDetail(bookId, 1) }
                .onSuccess { d ->
                    val cached = dataSource.getCachedBookCatalogPages(bookId)
                    val tracker = if (cached.isNotEmpty()) {
                        ReaderCatalogTracker().seedFromCachedDetails(cached)
                    } else {
                        ReaderCatalogTracker().withPage(
                            page = d.currentPage,
                            pageChapters = d.chapters,
                            reportedTotalPages = d.totalPages,
                            nextPageUrl = d.nextPageUrl,
                            reportedPageUrls = d.pageUrls
                        )
                    }
                    _uiState.update {
                        it.copy(
                            detail = d,
                            catalogTracker = tracker,
                            selectedCatalogPage = d.currentPage,
                            isLoading = false,
                            errorMessage = null,
                            isChallengeError = false
                        )
                    }
                }
                .onFailure { err ->
                    val challenge = err is SiteClient.ChallengeRequiredException ||
                        err.message?.contains("人机验证") == true
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isChallengeError = challenge,
                            errorMessage = err.message ?: "加载书籍详情失败"
                        )
                    }
                }
        }
    }

    fun selectCatalogPage(page: Int, scrollLocalIdx: Int? = null) {
        val state = _uiState.value
        val tracker = state.catalogTracker
        val safePage = page.coerceIn(1, tracker.totalPages.coerceAtLeast(1))
        if (tracker.loadedPages.containsKey(safePage)) {
            pageJob?.cancel()
            _uiState.update {
                it.copy(
                    selectedCatalogPage = safePage,
                    isLoadingCatalogPage = false,
                    pendingChapterScrollIndex = scrollLocalIdx ?: it.pendingChapterScrollIndex
                )
            }
            return
        }
        pageJob?.cancel()
        pageJob = vmScope.launch {
            _uiState.update {
                it.copy(
                    selectedCatalogPage = safePage,
                    isLoadingCatalogPage = true
                )
            }
            val explicitUrl = _uiState.value.catalogTracker.pageUrlFor(safePage)
            runCatching {
                dataSource.getBookDetail(bookId, safePage, explicitUrl)
            }.onSuccess { nextDetail ->
                _uiState.update { cur ->
                    val updatedTracker = cur.catalogTracker.withPage(
                        page = safePage,
                        pageChapters = nextDetail.chapters,
                        reportedTotalPages = nextDetail.totalPages,
                        nextPageUrl = nextDetail.nextPageUrl,
                        reportedPageUrls = nextDetail.pageUrls
                    )
                    cur.copy(
                        catalogTracker = updatedTracker,
                        isLoadingCatalogPage = false,
                        pendingChapterScrollIndex = scrollLocalIdx ?: cur.pendingChapterScrollIndex
                    )
                }
            }.onFailure {
                _uiState.update { it.copy(isLoadingCatalogPage = false) }
            }
        }
    }

    fun toggleReverseOrder(lastReadChapterId: String?) {
        val cur = _uiState.value
        val nextRev = !cur.reverseOrder
        val tracker = cur.catalogTracker
        val isMultiPage = tracker.totalPages > 1
        _uiState.update {
            it.copy(
                reverseOrder = nextRev,
                selectedCatalogTab = 0
            )
        }
        if (nextRev && isMultiPage) {
            selectCatalogPage(tracker.totalPages)
        } else if (!nextRev && isMultiPage) {
            val target = lastReadChapterId?.let { tracker.pageOfChapter(it) } ?: 1
            selectCatalogPage(target)
        }
    }

    fun selectCatalogTab(tab: Int) {
        _uiState.update { it.copy(selectedCatalogTab = tab) }
    }

    fun toggleIntroExpanded() {
        _uiState.update { it.copy(introExpanded = !it.introExpanded) }
    }

    fun consumePendingChapterScroll() {
        _uiState.update { it.copy(pendingChapterScrollIndex = null) }
    }

    fun jumpToChapterNumber(oneBasedNumber: Int) {
        if (oneBasedNumber <= 0) return
        val tracker = _uiState.value.catalogTracker
        _uiState.update {
            it.copy(
                selectedCatalogTab = 0,
                reverseOrder = false
            )
        }
        val (targetPage, localIdx) = tracker.estimatePageForChapterNumber(oneBasedNumber)
        selectCatalogPage(targetPage, scrollLocalIdx = localIdx)
    }

    fun toggleBookmark() {
        val d = _uiState.value.detail ?: return
        vmScope.launch {
            dataSource.toggleBookmark(
                bookId = d.bookId,
                title = d.title,
                author = d.author,
                category = d.category,
                coverUrl = d.coverUrl,
                intro = d.intro
            )
        }
    }

    fun toggleChapterBookmark(chapterId: String, cleanTitle: String, approxIndex: Int) {
        val d = _uiState.value.detail ?: return
        vmScope.launch {
            dataSource.toggleChapterBookmark(
                bookId = d.bookId,
                chapterId = chapterId,
                chapterTitle = cleanTitle,
                chapterIndex = approxIndex
            )
        }
    }

    fun removeChapterBookmark(chapterId: String) {
        val d = _uiState.value.detail ?: return
        vmScope.launch {
            dataSource.removeChapterBookmark(d.bookId, chapterId)
        }
    }

    companion object {
        fun factory(repository: BookRepository, bookId: String): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return BookDetailViewModel(repository, bookId) as T
                }
            }
    }
}
