package com.qingyue.reader.ui.screens.browse

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.qingyue.reader.data.local.BrowseMemoryState
import com.qingyue.reader.data.model.BookSummary
import com.qingyue.reader.data.model.RankItem
import com.qingyue.reader.data.model.SiteCatalog
import com.qingyue.reader.data.model.SiteSourceKind
import com.qingyue.reader.data.remote.SiteClient
import com.qingyue.reader.data.repository.BookRepository
import kotlinx.coroutines.CancellationException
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

    private var syncJob: Job? = null
    private var libraryJob: Job? = null
    private var rankJob: Job? = null

    private fun persistBrowseMemory() {
        val state = _uiState.value
        val kind = state.activeSourceKind
        val snapshot = BrowseMemoryState(
            selectedSegment = state.selectedSegment,
            categoryId = state.selectedCategoryId,
            order = state.selectedOrder,
            finishedOnly = state.finishedOnly,
            libraryPage = state.currentPage.coerceAtLeast(1),
            rankKindIndex = state.selectedRankKindIndex.coerceAtLeast(0),
            rankPage = state.rankCurrentPage.coerceAtLeast(1)
        )
        viewModelScope.launch {
            runCatching { repository.preferences.saveBrowseMemory(kind, snapshot) }
        }
    }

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
        val validOrders = SiteCatalog.sortOptionsFor(sourceKind).map { it.order }.toSet()
        val validCats = SiteCatalog.categoriesFor(sourceKind).map { it.id }.toSet()
        val rankOptions = rankKindOptionsFor(sourceKind)

        // 从发现页点击快捷分类跳转过来时优先跳转目标分类；目标一致则保留当前页码
        if (browseNavVersion > 0 && navChanged) {
            syncJob?.cancel()
            val resolvedOrder = if (initialOrder in validOrders) initialOrder else SiteCatalog.defaultOrderFor(sourceKind)
            val resolvedCat = if (initialCategoryId in validCats) initialCategoryId else ""
            val sameTargetAlreadyLoaded = !sourceChanged &&
                state.books.isNotEmpty() &&
                state.selectedCategoryId == resolvedCat &&
                state.selectedOrder == resolvedOrder &&
                !state.finishedOnly

            _uiState.update {
                it.copy(
                    activeSourceKind = sourceKind,
                    loadedBaseUrl = baseUrl,
                    selectedSegment = 0,
                    selectedCategoryId = resolvedCat,
                    selectedOrder = resolvedOrder,
                    finishedOnly = false,
                    books = if (sourceChanged) emptyList() else it.books,
                    rankBooks = if (sourceChanged) emptyList() else it.rankBooks,
                    recommendItems = if (sourceChanged) emptyList() else it.recommendItems,
                    selectedRankKindIndex = if (sourceChanged) 0 else it.selectedRankKindIndex,
                    rankCurrentPage = if (sourceChanged) 1 else it.rankCurrentPage,
                    hasLoadedRanksOnce = if (sourceChanged) false else it.hasLoadedRanksOnce,
                    lastAppliedNavVersion = browseNavVersion,
                    hasLoadedLibraryOnce = true
                )
            }
            if (sameTargetAlreadyLoaded) {
                persistBrowseMemory()
            } else {
                loadLibrary(page = 1, explicitUrl = null, isPullRefresh = false)
            }
            return
        }

        // 首次进入书库或切换书源：从 DataStore 恢复上次浏览的分栏、筛选条件与页码
        syncJob?.cancel()
        libraryJob?.cancel()
        rankJob?.cancel()
        _uiState.update {
            it.copy(
                activeSourceKind = sourceKind,
                loadedBaseUrl = baseUrl,
                books = if (sourceChanged) emptyList() else it.books,
                rankBooks = if (sourceChanged) emptyList() else it.rankBooks,
                recommendItems = if (sourceChanged) emptyList() else it.recommendItems,
                isLoadingLibrary = true,
                libraryError = null,
                libraryIsChallengeError = false,
                hasLoadedRanksOnce = if (sourceChanged) false else it.hasLoadedRanksOnce,
                lastAppliedNavVersion = browseNavVersion,
                hasLoadedLibraryOnce = true
            )
        }
        syncJob = viewModelScope.launch {
            val saved = runCatching { repository.preferences.getBrowseMemory(sourceKind) }.getOrNull()
            val restoredSegment = saved?.selectedSegment?.coerceIn(0, 1) ?: 0
            val restoredCat = saved?.categoryId?.takeIf { it in validCats } ?: ""
            val restoredOrder = saved?.order?.takeIf { it in validOrders } ?: SiteCatalog.defaultOrderFor(sourceKind)
            val restoredFinished = saved?.finishedOnly ?: false
            val restoredLibraryPage = saved?.libraryPage?.coerceAtLeast(1) ?: 1
            val restoredRankIdx = saved?.rankKindIndex?.takeIf { it in rankOptions.indices } ?: 0
            val restoredRankPage = saved?.rankPage?.coerceAtLeast(1) ?: 1

            _uiState.update {
                it.copy(
                    activeSourceKind = sourceKind,
                    loadedBaseUrl = baseUrl,
                    selectedSegment = restoredSegment,
                    selectedCategoryId = restoredCat,
                    selectedOrder = restoredOrder,
                    finishedOnly = restoredFinished,
                    currentPage = restoredLibraryPage,
                    totalPages = maxOf(1, restoredLibraryPage),
                    selectedRankKindIndex = restoredRankIdx,
                    rankCurrentPage = restoredRankPage,
                    rankTotalPages = maxOf(1, restoredRankPage),
                    isLoadingLibrary = restoredSegment == 0,
                    isLoadingRanks = restoredSegment == 1,
                    hasLoadedRanksOnce = false
                )
            }
            if (restoredSegment == 1) {
                loadRankPage(rankKindIdx = restoredRankIdx, page = restoredRankPage)
            } else {
                loadLibrary(page = restoredLibraryPage, explicitUrl = null, isPullRefresh = false)
            }
        }
    }

    fun selectSegment(segment: Int) {
        val current = _uiState.value
        if (current.selectedSegment == segment) return
        _uiState.update { it.copy(selectedSegment = segment) }
        if (segment == 0 && current.books.isEmpty() && !current.isLoadingLibrary) {
            loadLibrary(page = current.currentPage.coerceAtLeast(1), explicitUrl = null)
        } else if (segment == 1 && !current.hasLoadedRanksOnce && !current.isLoadingRanks) {
            loadRankPage(current.selectedRankKindIndex, page = current.rankCurrentPage.coerceAtLeast(1))
        }
        persistBrowseMemory()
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
                // 记忆页码超出站点当前总页数时自动回退至真实末页，避免陈旧页码显示空白
                if (page > 1 && paged.books.isEmpty() && paged.totalPages in 1 until page) {
                    loadLibrary(page = paged.totalPages, explicitUrl = null, isPullRefresh = isPullRefresh)
                    return@launch
                }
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
                persistBrowseMemory()
            }.onFailure { err ->
                if (err is CancellationException) throw err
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
                    if (page > 1 && paged.books.isEmpty() && paged.totalPages in 1 until page) {
                        loadRankPage(rankKindIdx = rankKindIdx, page = paged.totalPages, explicitUrl = null, isPullRefresh = isPullRefresh)
                        return@launch
                    }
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
                    persistBrowseMemory()
                }.onFailure { err ->
                    if (err is CancellationException) throw err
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
                        persistBrowseMemory()
                    }.onFailure { err ->
                        if (err is CancellationException) throw err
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
