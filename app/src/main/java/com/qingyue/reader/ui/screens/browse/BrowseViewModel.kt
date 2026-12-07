package com.qingyue.reader.ui.screens.browse

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.qingyue.reader.data.model.BookSummary
import com.qingyue.reader.data.model.RankItem
import com.qingyue.reader.data.model.SiteCatalog
import com.qingyue.reader.data.model.SiteSourceKind
import com.qingyue.reader.data.remote.SiteClient
import com.qingyue.reader.data.repository.BookRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class RankKindOption(
    val id: String,
    val label: String,
    val order: String?
)

private val PrimaryRankKindOptions = listOf(
    RankKindOption("allvisit", "总点击榜", "allvisit"),
    RankKindOption("monthvisit", "月点击榜", "monthvisit"),
    RankKindOption("postdate", "新书榜", "postdate"),
    RankKindOption("size", "字数榜", "size"),
    RankKindOption("lastupdate", "最近更新", "lastupdate")
)

private val BackupRankKindOptions = listOf(
    RankKindOption("total_pop", "总人气榜", "1"),
    RankKindOption("month_pop", "月人气榜", "2"),
    RankKindOption("new_books", "新书榜", "3"),
    RankKindOption("word_count", "字数榜", "4"),
    RankKindOption("recommend", "推荐榜", null)
)

internal fun rankKindOptionsFor(kind: SiteSourceKind): List<RankKindOption> =
    if (kind == SiteSourceKind.PRIMARY_BRANCH) PrimaryRankKindOptions else BackupRankKindOptions

data class BrowseUiState(
    val activeSourceKind: SiteSourceKind = SiteCatalog.DEFAULT_SOURCE_KIND,
    val loadedBaseUrl: String = "",
    val selectedSegment: Int = 0, // 0: 分类书库, 1: 排行榜
    val selectedCategoryId: String = "",
    val selectedOrder: String = SiteCatalog.defaultOrderFor(SiteCatalog.DEFAULT_SOURCE_KIND),
    val finishedOnly: Boolean = false,
    val books: List<BookSummary> = emptyList(),
    val currentPage: Int = 1,
    val totalPages: Int = 1,
    val prevPageUrl: String? = null,
    val nextPageUrl: String? = null,
    val pageUrls: Map<Int, String> = emptyMap(),
    val isLoadingLibrary: Boolean = true,
    val isRefreshingLibrary: Boolean = false,
    val libraryError: String? = null,
    val libraryIsChallengeError: Boolean = false,
    val libraryScrollResetVersion: Int = 0,
    val hasLoadedLibraryOnce: Boolean = false,
    val lastAppliedNavVersion: Int = -1,
    // Ranking state
    val selectedRankKindIndex: Int = 0,
    val rankBooks: List<BookSummary> = emptyList(),
    val rankCurrentPage: Int = 1,
    val rankTotalPages: Int = 1,
    val rankPageSize: Int = 20,
    val rankPrevPageUrl: String? = null,
    val rankNextPageUrl: String? = null,
    val rankPageUrls: Map<Int, String> = emptyMap(),
    val recommendItems: List<RankItem> = emptyList(),
    val isLoadingRanks: Boolean = false,
    val isRefreshingRanks: Boolean = false,
    val rankError: String? = null,
    val rankIsChallengeError: Boolean = false,
    val rankScrollResetVersion: Int = 0,
    val hasLoadedRanksOnce: Boolean = false
)

private fun resolvePagedUrl(
    targetPage: Int,
    currentPage: Int,
    prevPageUrl: String?,
    nextPageUrl: String?,
    pageUrls: Map<Int, String>
): String? {
    pageUrls[targetPage]?.let { return it }
    if (targetPage == currentPage + 1 && nextPageUrl != null) return nextPageUrl
    if (targetPage == currentPage - 1 && prevPageUrl != null) return prevPageUrl
    val sample = nextPageUrl ?: prevPageUrl ?: pageUrls.values.firstOrNull() ?: return null
    if (sample.contains("pageno=")) {
        return sample.replace(Regex("pageno=\\d+"), "pageno=$targetPage")
    }
    if (sample.contains("/shuku/", ignoreCase = true)) {
        val shukuReplaced = sample.replace(Regex("-\\d+\\.html(?:[?#].*)?$"), "-$targetPage.html")
        if (shukuReplaced != sample) return shukuReplaced
    }
    val replaced = sample.replace(Regex("_\\d+\\.html(?:[?#].*)?$"), "_$targetPage.html")
    return if (replaced != sample) replaced else null
}

class BrowseViewModel(private val repository: BookRepository) : ViewModel() {
    private val _uiState = MutableStateFlow(BrowseUiState())
    val uiState: StateFlow<BrowseUiState> = _uiState.asStateFlow()

    private var libraryJob: Job? = null
    private var rankJob: Job? = null

    fun syncExternalNav(
        sourceKind: SiteSourceKind,
        baseUrl: String,
        initialCategoryId: String,
        initialOrder: String,
        browseNavVersion: Int
    ) {
        val state = _uiState.value
        val sourceChanged = state.hasLoadedLibraryOnce &&
            (state.activeSourceKind != sourceKind || state.loadedBaseUrl != baseUrl)
        val navChanged = browseNavVersion != state.lastAppliedNavVersion
        if (!sourceChanged && !navChanged && state.hasLoadedLibraryOnce) {
            return
        }
        val shouldSwitchToLibrary = browseNavVersion > 0 && navChanged
        val validOrders = SiteCatalog.sortOptionsFor(sourceKind).map { it.order }.toSet()
        val resolvedOrder = when {
            navChanged && initialOrder in validOrders -> initialOrder
            sourceChanged -> SiteCatalog.defaultOrderFor(sourceKind)
            state.selectedOrder in validOrders -> state.selectedOrder
            else -> SiteCatalog.defaultOrderFor(sourceKind)
        }
        val validCats = SiteCatalog.categoriesFor(sourceKind).map { it.id }.toSet()
        val resolvedCat = when {
            navChanged && initialCategoryId in validCats -> initialCategoryId
            sourceChanged -> ""
            state.selectedCategoryId in validCats -> state.selectedCategoryId
            else -> ""
        }

        _uiState.update {
            it.copy(
                activeSourceKind = sourceKind,
                loadedBaseUrl = baseUrl,
                selectedSegment = if (shouldSwitchToLibrary) 0 else it.selectedSegment,
                selectedCategoryId = resolvedCat,
                selectedOrder = resolvedOrder,
                finishedOnly = if (shouldSwitchToLibrary || sourceChanged) false else it.finishedOnly,
                books = if (sourceChanged) emptyList() else it.books,
                rankBooks = if (sourceChanged) emptyList() else it.rankBooks,
                recommendItems = if (sourceChanged) emptyList() else it.recommendItems,
                selectedRankKindIndex = if (sourceChanged) 0 else it.selectedRankKindIndex,
                hasLoadedRanksOnce = if (sourceChanged) false else it.hasLoadedRanksOnce,
                lastAppliedNavVersion = browseNavVersion,
                hasLoadedLibraryOnce = true
            )
        }
        loadLibrary(page = 1, explicitUrl = null, isPullRefresh = false)
        if (sourceChanged && _uiState.value.selectedSegment == 1) {
            loadRankPage(rankKindIdx = 0, page = 1)
        }
    }

    fun selectSegment(segment: Int) {
        val current = _uiState.value
        if (current.selectedSegment == segment) return
        _uiState.update { it.copy(selectedSegment = segment) }
        if (segment == 1 && !current.hasLoadedRanksOnce && !current.isLoadingRanks) {
            loadRankPage(current.selectedRankKindIndex, page = 1)
        }
    }

    fun selectCategory(categoryId: String) {
        val current = _uiState.value
        if (current.selectedCategoryId == categoryId && current.books.isNotEmpty()) return
        _uiState.update { it.copy(selectedCategoryId = categoryId) }
        loadLibrary(page = 1, explicitUrl = null)
    }

    fun selectOrder(order: String) {
        val current = _uiState.value
        if (current.selectedOrder == order && current.books.isNotEmpty()) return
        _uiState.update { it.copy(selectedOrder = order) }
        loadLibrary(page = 1, explicitUrl = null)
    }

    fun toggleFinishedOnly() {
        _uiState.update { it.copy(finishedOnly = !it.finishedOnly) }
        loadLibrary(page = 1, explicitUrl = null)
    }

    fun loadLibraryPage(targetPage: Int) {
        val state = _uiState.value
        val url = resolvePagedUrl(
            targetPage = targetPage,
            currentPage = state.currentPage,
            prevPageUrl = state.prevPageUrl,
            nextPageUrl = state.nextPageUrl,
            pageUrls = state.pageUrls
        )
        loadLibrary(page = targetPage, explicitUrl = url)
    }

    fun refreshCurrent() {
        val state = _uiState.value
        if (state.selectedSegment == 0) {
            val url = resolvePagedUrl(
                targetPage = state.currentPage,
                currentPage = state.currentPage,
                prevPageUrl = state.prevPageUrl,
                nextPageUrl = state.nextPageUrl,
                pageUrls = state.pageUrls
            )
            loadLibrary(page = state.currentPage, explicitUrl = url, isPullRefresh = true)
        } else {
            val rankOptions = rankKindOptionsFor(state.activeSourceKind)
            val url = if (rankOptions.getOrNull(state.selectedRankKindIndex)?.order != null) {
                resolvePagedUrl(
                    targetPage = state.rankCurrentPage,
                    currentPage = state.rankCurrentPage,
                    prevPageUrl = state.rankPrevPageUrl,
                    nextPageUrl = state.rankNextPageUrl,
                    pageUrls = state.rankPageUrls
                )
            } else {
                null
            }
            loadRankPage(
                rankKindIdx = state.selectedRankKindIndex,
                page = state.rankCurrentPage,
                explicitUrl = url,
                isPullRefresh = true
            )
        }
    }

    fun selectRankKind(idx: Int) {
        val current = _uiState.value
        if (current.selectedRankKindIndex == idx &&
            (current.rankBooks.isNotEmpty() || current.recommendItems.isNotEmpty())
        ) {
            return
        }
        _uiState.update {
            it.copy(
                selectedRankKindIndex = idx,
                rankBooks = emptyList(),
                recommendItems = emptyList(),
                rankCurrentPage = 1,
                rankTotalPages = 1,
                rankPrevPageUrl = null,
                rankNextPageUrl = null,
                rankPageUrls = emptyMap(),
                rankError = null
            )
        }
        loadRankPage(rankKindIdx = idx, page = 1)
    }

    fun loadRankTargetPage(targetPage: Int) {
        val state = _uiState.value
        val url = resolvePagedUrl(
            targetPage = targetPage,
            currentPage = state.rankCurrentPage,
            prevPageUrl = state.rankPrevPageUrl,
            nextPageUrl = state.rankNextPageUrl,
            pageUrls = state.rankPageUrls
        )
        loadRankPage(
            rankKindIdx = state.selectedRankKindIndex,
            page = targetPage,
            explicitUrl = url
        )
    }

    fun retryRanks() {
        val state = _uiState.value
        val rankOptions = rankKindOptionsFor(state.activeSourceKind)
        val url = if (rankOptions.getOrNull(state.selectedRankKindIndex)?.order != null && state.rankCurrentPage > 1) {
            resolvePagedUrl(
                targetPage = state.rankCurrentPage,
                currentPage = state.rankCurrentPage,
                prevPageUrl = state.rankPrevPageUrl,
                nextPageUrl = state.rankNextPageUrl,
                pageUrls = state.rankPageUrls
            )
        } else {
            null
        }
        loadRankPage(state.selectedRankKindIndex, state.rankCurrentPage, url)
    }

    private fun loadLibrary(page: Int, explicitUrl: String? = null, isPullRefresh: Boolean = false) {
        libraryJob?.cancel()
        val snapshot = _uiState.value
        _uiState.update {
            it.copy(
                isLoadingLibrary = !isPullRefresh,
                isRefreshingLibrary = isPullRefresh,
                libraryError = null,
                libraryIsChallengeError = false
            )
        }
        libraryJob = viewModelScope.launch {
            runCatching {
                repository.getShuku(
                    categoryId = snapshot.selectedCategoryId,
                    order = snapshot.selectedOrder,
                    finishedOnly = snapshot.finishedOnly,
                    page = page,
                    explicitUrl = explicitUrl
                )
            }.onSuccess { paged ->
                _uiState.update {
                    it.copy(
                        books = paged.books,
                        currentPage = paged.currentPage,
                        totalPages = paged.totalPages,
                        prevPageUrl = paged.prevPageUrl,
                        nextPageUrl = paged.nextPageUrl,
                        pageUrls = paged.pageUrls,
                        isLoadingLibrary = false,
                        isRefreshingLibrary = false,
                        libraryError = null,
                        libraryIsChallengeError = false,
                        hasLoadedLibraryOnce = true,
                        libraryScrollResetVersion = if (isPullRefresh) it.libraryScrollResetVersion else it.libraryScrollResetVersion + 1
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLoadingLibrary = false,
                        isRefreshingLibrary = false,
                        libraryIsChallengeError = err is SiteClient.ChallengeRequiredException ||
                            err.message?.contains("人机验证") == true,
                        libraryError = err.message ?: "加载书库失败"
                    )
                }
            }
        }
    }

    private fun loadRankPage(
        rankKindIdx: Int,
        page: Int,
        explicitUrl: String? = null,
        isPullRefresh: Boolean = false
    ) {
        rankJob?.cancel()
        val rankOptions = rankKindOptionsFor(_uiState.value.activeSourceKind)
        val option = rankOptions.getOrElse(rankKindIdx) { rankOptions.first() }
        _uiState.update {
            it.copy(
                isLoadingRanks = !isPullRefresh,
                isRefreshingRanks = isPullRefresh,
                rankError = null,
                rankIsChallengeError = false,
                hasLoadedRanksOnce = true
            )
        }
        rankJob = viewModelScope.launch {
            if (option.order != null) {
                runCatching {
                    repository.getShuku(
                        categoryId = "",
                        order = option.order,
                        finishedOnly = false,
                        page = page,
                        explicitUrl = explicitUrl
                    )
                }.onSuccess { paged ->
                    _uiState.update {
                        it.copy(
                            rankBooks = paged.books,
                            rankCurrentPage = paged.currentPage,
                            rankTotalPages = paged.totalPages,
                            rankPageSize = if (paged.currentPage == 1 && paged.books.isNotEmpty()) {
                                paged.books.size
                            } else {
                                it.rankPageSize
                            },
                            rankPrevPageUrl = paged.prevPageUrl,
                            rankNextPageUrl = paged.nextPageUrl,
                            rankPageUrls = paged.pageUrls,
                            isLoadingRanks = false,
                            isRefreshingRanks = false,
                            rankError = null,
                            rankIsChallengeError = false,
                            rankScrollResetVersion = if (isPullRefresh) it.rankScrollResetVersion else it.rankScrollResetVersion + 1
                        )
                    }
                }.onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isLoadingRanks = false,
                            isRefreshingRanks = false,
                            rankIsChallengeError = err is SiteClient.ChallengeRequiredException ||
                                err.message?.contains("人机验证") == true,
                            rankError = err.message ?: "加载排行榜失败"
                        )
                    }
                }
            } else {
                runCatching { repository.getTopRanks() }
                    .onSuccess { boards ->
                        val allTabs = boards.flatMap { it.tabs }
                        val recTab = allTabs.firstOrNull { it.title.contains("推荐") }
                            ?: allTabs.firstOrNull { it.items.isNotEmpty() }
                        _uiState.update {
                            it.copy(
                                recommendItems = recTab?.items.orEmpty(),
                                rankCurrentPage = 1,
                                rankTotalPages = 1,
                                rankPrevPageUrl = null,
                                rankNextPageUrl = null,
                                rankPageUrls = emptyMap(),
                                isLoadingRanks = false,
                                isRefreshingRanks = false,
                                rankError = null,
                                rankIsChallengeError = false,
                                rankScrollResetVersion = if (isPullRefresh) it.rankScrollResetVersion else it.rankScrollResetVersion + 1
                            )
                        }
                    }.onFailure { err ->
                        _uiState.update {
                            it.copy(
                                isLoadingRanks = false,
                                isRefreshingRanks = false,
                                rankIsChallengeError = err is SiteClient.ChallengeRequiredException ||
                                    err.message?.contains("人机验证") == true,
                                rankError = err.message ?: "加载排行榜失败"
                            )
                        }
                    }
            }
        }
    }

    companion object {
        fun factory(repository: BookRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return BrowseViewModel(repository) as T
                }
            }
    }
}
