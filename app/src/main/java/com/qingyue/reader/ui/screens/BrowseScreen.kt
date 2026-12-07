package com.qingyue.reader.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.qingyue.reader.data.model.BookSummary
import com.qingyue.reader.data.model.RankItem
import com.qingyue.reader.data.model.SiteCatalog
import com.qingyue.reader.data.model.SiteSourceKind
import com.qingyue.reader.data.remote.SiteClient
import com.qingyue.reader.data.remote.SiteParser
import com.qingyue.reader.data.repository.BookRepository
import com.qingyue.reader.ui.components.AppleDivider
import com.qingyue.reader.ui.components.AppleErrorView
import com.qingyue.reader.ui.components.AppleInsetGroupedCard
import com.qingyue.reader.ui.components.AppleLoadingView
import com.qingyue.reader.ui.components.ApplePaginationBar
import com.qingyue.reader.ui.components.AppleSegmentedControl
import com.qingyue.reader.ui.components.ChapterSwipeDirection
import com.qingyue.reader.ui.components.ChapterSwipeOutcome
import com.qingyue.reader.ui.components.FilterChipPill
import com.qingyue.reader.ui.components.evaluateChapterSwipe
import com.qingyue.reader.ui.components.isHorizontalChapterGesture
import com.qingyue.reader.ui.components.isVerticalScrollGesture
import com.qingyue.reader.ui.theme.LocalAppleColors
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.abs

private data class RankKindOption(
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

private fun rankKindOptionsFor(kind: SiteSourceKind): List<RankKindOption> =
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowseScreen(
    repository: BookRepository,
    initialCategoryId: String,
    initialOrder: String,
    browseNavVersion: Int,
    bottomInsetPadding: Dp,
    scrollToTopSignal: Int = 0,
    onOpenBook: (String) -> Unit,
    onOpenAuthor: (authorId: String?, authorName: String) -> Unit,
    onOpenSettings: () -> Unit
) {
    val colors = LocalAppleColors.current
    val browseViewModel: BrowseViewModel = viewModel(
        factory = remember(repository) { BrowseViewModel.factory(repository) }
    )
    val uiState by browseViewModel.uiState.collectAsState()
    val prefs by repository.preferences.preferencesFlow.collectAsState(initial = null)
    val verificationVersion by repository.verificationVersion.collectAsState()

    val libraryListState = rememberLazyListState()
    val rankListState = rememberLazyListState()
    val categoryRowState = rememberLazyListState()

    var lastHandledLibraryReset by rememberSaveable { mutableIntStateOf(uiState.libraryScrollResetVersion) }
    var lastHandledRankReset by rememberSaveable { mutableIntStateOf(uiState.rankScrollResetVersion) }
    var lastHandledScrollTopSignal by rememberSaveable { mutableIntStateOf(scrollToTopSignal) }
    var lastHandledVerifyVersion by rememberSaveable { mutableIntStateOf(verificationVersion) }

    val activeKind = prefs?.activeSourceKind
    val activeBaseUrl = prefs?.baseUrl
    val categoriesForActive = SiteCatalog.categoriesFor(uiState.activeSourceKind)
    val sortOptionsForActive = SiteCatalog.sortOptionsFor(uiState.activeSourceKind)
    val rankOptionsForActive = rankKindOptionsFor(uiState.activeSourceKind)

    LaunchedEffect(activeKind, activeBaseUrl, initialCategoryId, initialOrder, browseNavVersion) {
        if (activeKind != null && activeBaseUrl != null) {
            browseViewModel.syncExternalNav(activeKind, activeBaseUrl, initialCategoryId, initialOrder, browseNavVersion)
        }
    }

    LaunchedEffect(verificationVersion) {
        if (verificationVersion != lastHandledVerifyVersion) {
            lastHandledVerifyVersion = verificationVersion
            if (uiState.libraryError != null || (uiState.selectedSegment == 1 && uiState.rankError != null)) {
                browseViewModel.refreshCurrent()
            }
        }
    }

    LaunchedEffect(uiState.selectedCategoryId, categoriesForActive) {
        val catIdx = categoriesForActive.indexOfFirst { it.id == uiState.selectedCategoryId }
        if (catIdx >= 0) {
            categoryRowState.animateScrollToItem(catIdx)
        }
    }

    LaunchedEffect(uiState.libraryScrollResetVersion) {
        if (uiState.libraryScrollResetVersion != lastHandledLibraryReset) {
            lastHandledLibraryReset = uiState.libraryScrollResetVersion
            libraryListState.scrollToItem(0)
        }
    }

    LaunchedEffect(uiState.rankScrollResetVersion) {
        if (uiState.rankScrollResetVersion != lastHandledRankReset) {
            lastHandledRankReset = uiState.rankScrollResetVersion
            rankListState.scrollToItem(0)
        }
    }

    LaunchedEffect(scrollToTopSignal) {
        if (scrollToTopSignal != lastHandledScrollTopSignal) {
            lastHandledScrollTopSignal = scrollToTopSignal
            if (uiState.selectedSegment == 0) {
                libraryListState.animateScrollToItem(0)
            } else {
                rankListState.animateScrollToItem(0)
            }
        }
    }

    val activeListState = if (uiState.selectedSegment == 0) libraryListState else rankListState
    val activeRankOption = rankOptionsForActive.getOrElse(uiState.selectedRankKindIndex) { rankOptionsForActive.first() }
    val isPagedRankSelected = activeRankOption.order != null
    val canSwipePage = if (uiState.selectedSegment == 0) {
        uiState.books.isNotEmpty() && !uiState.isLoadingLibrary && !uiState.isRefreshingLibrary
    } else {
        isPagedRankSelected && uiState.rankBooks.isNotEmpty() && !uiState.isLoadingRanks && !uiState.isRefreshingRanks
    }
    val activeCurrentPage = if (uiState.selectedSegment == 0) uiState.currentPage else uiState.rankCurrentPage
    val activeTotalPages = if (uiState.selectedSegment == 0) uiState.totalPages else uiState.rankTotalPages
    val hasPrevPage = if (uiState.selectedSegment == 0) {
        uiState.currentPage > 1 || uiState.prevPageUrl != null
    } else {
        uiState.rankCurrentPage > 1 || uiState.rankPrevPageUrl != null
    }
    val hasNextPage = if (uiState.selectedSegment == 0) {
        uiState.currentPage < uiState.totalPages || uiState.nextPageUrl != null
    } else {
        uiState.rankCurrentPage < uiState.rankTotalPages || uiState.rankNextPageUrl != null
    }

    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    var swipeDragPx by remember { mutableFloatStateOf(0f) }
    var isHorizontalSwiping by remember { mutableStateOf(false) }
    var boundaryTip by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(boundaryTip) {
        if (boundaryTip != null) {
            delay(1500L)
            boundaryTip = null
        }
    }

    val currentSegmentState = rememberUpdatedState(uiState.selectedSegment)
    val currentCanSwipeState = rememberUpdatedState(canSwipePage)
    val currentHasPrevState = rememberUpdatedState(hasPrevPage)
    val currentHasNextState = rememberUpdatedState(hasNextPage)
    val currentPageState = rememberUpdatedState(activeCurrentPage)

    val edgeExclusionPx = remember(density) { with(density) { 24.dp.toPx() } }
    val swipeThresholdPx = remember(density) { with(density) { 76.dp.toPx() } }
    val swipeHintStartPx = remember(density) { with(density) { 14.dp.toPx() } }
    val maxVisualShiftPx = remember(density) { with(density) { 26.dp.toPx() } }

    val animatedTranslationX by animateFloatAsState(
        targetValue = if (isHorizontalSwiping) {
            (swipeDragPx * 0.24f).coerceIn(-maxVisualShiftPx, maxVisualShiftPx)
        } else {
            0f
        },
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "browseSwipeTranslationX"
    )
    val showRightSwipeHint by remember(swipeHintStartPx) {
        derivedStateOf { isHorizontalSwiping && swipeDragPx > swipeHintStartPx }
    }
    val showLeftSwipeHint by remember(swipeHintStartPx) {
        derivedStateOf { isHorizontalSwiping && swipeDragPx < -swipeHintStartPx }
    }
    val swipeReady by remember(swipeThresholdPx) {
        derivedStateOf { abs(swipeDragPx) >= swipeThresholdPx }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .pointerInput(edgeExclusionPx, swipeThresholdPx) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val canHandle = currentCanSwipeState.value &&
                        down.position.x > edgeExclusionPx &&
                        down.position.x < (size.width - edgeExclusionPx)
                    if (!canHandle) return@awaitEachGesture

                    val pointerId = down.id
                    var totalDx = 0f
                    var totalDy = 0f
                    var lockedHorizontal = false
                    var reachedThresholdHaptic = false
                    val touchSlop = viewConfiguration.touchSlop

                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                        if (change.changedToUpIgnoreConsumed()) {
                            break
                        }

                        val delta = change.positionChange()
                        totalDx += delta.x
                        totalDy += delta.y

                        if (!lockedHorizontal) {
                            if (change.isConsumed || isVerticalScrollGesture(totalDx, totalDy, touchSlop)) {
                                break
                            }
                            if (isHorizontalChapterGesture(totalDx, totalDy, touchSlop)) {
                                lockedHorizontal = true
                                isHorizontalSwiping = true
                                change.consume()
                            }
                        } else {
                            change.consume()
                            swipeDragPx = totalDx
                            val crossed = abs(totalDx) >= swipeThresholdPx
                            if (crossed && !reachedThresholdHaptic) {
                                reachedThresholdHaptic = true
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            } else if (!crossed) {
                                reachedThresholdHaptic = false
                            }
                        }
                    }

                    if (lockedHorizontal) {
                        when (
                            val outcome = evaluateChapterSwipe(
                                dragOffsetPx = totalDx,
                                thresholdPx = swipeThresholdPx,
                                hasPrev = currentHasPrevState.value,
                                hasNext = currentHasNextState.value
                            )
                        ) {
                            is ChapterSwipeOutcome.Switch -> {
                                when (outcome.direction) {
                                    ChapterSwipeDirection.PREV -> {
                                        val target = (currentPageState.value - 1).coerceAtLeast(1)
                                        if (currentSegmentState.value == 0) {
                                            browseViewModel.loadLibraryPage(target)
                                        } else {
                                            browseViewModel.loadRankTargetPage(target)
                                        }
                                    }
                                    ChapterSwipeDirection.NEXT -> {
                                        val target = currentPageState.value + 1
                                        if (currentSegmentState.value == 0) {
                                            browseViewModel.loadLibraryPage(target)
                                        } else {
                                            browseViewModel.loadRankTargetPage(target)
                                        }
                                    }
                                }
                            }
                            is ChapterSwipeOutcome.Boundary -> {
                                boundaryTip = when (outcome.direction) {
                                    ChapterSwipeDirection.PREV -> "已是第一页"
                                    ChapterSwipeDirection.NEXT -> "已是最后一页"
                                }
                            }
                            ChapterSwipeOutcome.None -> Unit
                        }
                    }

                    swipeDragPx = 0f
                    isHorizontalSwiping = false
                }
            }
    ) {
        PullToRefreshBox(
            isRefreshing = if (uiState.selectedSegment == 0) uiState.isRefreshingLibrary else uiState.isRefreshingRanks,
            onRefresh = { browseViewModel.refreshCurrent() },
            modifier = Modifier.fillMaxSize()
        ) {
            LazyColumn(
                state = activeListState,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationX = animatedTranslationX
                    },
                contentPadding = PaddingValues(bottom = bottomInsetPadding + 16.dp)
            ) {
            item(key = "browse_header") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 8.dp)
                ) {
                    Text(
                        text = "书库与榜单",
                        style = MaterialTheme.typography.displaySmall,
                        color = colors.primaryText
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    AppleSegmentedControl(
                        options = listOf("分类书库", "排行榜"),
                        selectedIndex = uiState.selectedSegment,
                        onSelected = { browseViewModel.selectSegment(it) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            if (uiState.selectedSegment == 0) {
                item(key = "library_filters") {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        LazyRow(
                            state = categoryRowState,
                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 3.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(categoriesForActive) { cat ->
                                FilterChipPill(
                                    label = cat.label,
                                    selected = uiState.selectedCategoryId == cat.id,
                                    onClick = { browseViewModel.selectCategory(cat.id) }
                                )
                            }
                        }
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(sortOptionsForActive) { sort ->
                                FilterChipPill(
                                    label = sort.label,
                                    selected = uiState.selectedOrder == sort.order,
                                    onClick = { browseViewModel.selectOrder(sort.order) }
                                )
                            }
                            item {
                                FilterChipPill(
                                    label = "仅看完结",
                                    selected = uiState.finishedOnly,
                                    onClick = { browseViewModel.toggleFinishedOnly() }
                                )
                            }
                        }
                        if (uiState.isLoadingLibrary && uiState.books.isNotEmpty()) {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(2.dp),
                                color = colors.accent,
                                trackColor = colors.separator.copy(alpha = 0.4f)
                            )
                        } else {
                            Spacer(modifier = Modifier.height(4.dp))
                        }
                    }
                }

                when {
                    uiState.isLoadingLibrary && uiState.books.isEmpty() -> {
                        item(key = "library_loading") {
                            Box(
                                modifier = Modifier
                                    .fillParentMaxHeight(0.62f)
                                    .fillMaxWidth()
                            ) {
                                AppleLoadingView("正在加载书库...")
                            }
                        }
                    }
                    uiState.libraryError != null && uiState.books.isEmpty() -> {
                        item(key = "library_error") {
                            Box(
                                modifier = Modifier
                                    .fillParentMaxHeight(0.62f)
                                    .fillMaxWidth()
                            ) {
                                AppleErrorView(
                                    errorMessage = uiState.libraryError!!,
                                    onRetry = { browseViewModel.loadLibraryPage(uiState.currentPage) },
                                    onOpenSettings = onOpenSettings,
                                    verifyActionLabel = if (uiState.libraryIsChallengeError || uiState.libraryError?.contains("人机验证") == true) {
                                        "打开网页验证"
                                    } else {
                                        null
                                    },
                                    onVerifyAction = {
                                        repository.requestManualVerification(activeBaseUrl.orEmpty())
                                    }
                                )
                            }
                        }
                    }
                    uiState.books.isEmpty() -> {
                        item(key = "library_empty") {
                            Box(
                                modifier = Modifier
                                    .fillParentMaxHeight(0.62f)
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "该分类下暂无收录书籍，试试切换“全部”或“其他小说”",
                                    color = colors.secondaryText,
                                    fontSize = 14.sp
                                )
                            }
                        }
                    }
                    else -> {
                        itemsIndexed(
                            uiState.books,
                            key = { idx, b -> "${uiState.currentPage}_${b.bookId}_$idx" }
                        ) { idx, book ->
                            val shape = when {
                                uiState.books.size == 1 -> RoundedCornerShape(14.dp)
                                idx == 0 -> RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp)
                                idx == uiState.books.lastIndex -> RoundedCornerShape(bottomStart = 14.dp, bottomEnd = 14.dp)
                                else -> RoundedCornerShape(0.dp)
                            }
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp),
                                color = colors.card,
                                shape = shape
                            ) {
                                Column {
                                    UpdateBookRow(
                                        book = book,
                                        onClick = { onOpenBook(book.bookId) },
                                        onAuthorClick = { aId, aName -> onOpenAuthor(aId, aName) }
                                    )
                                    if (idx < uiState.books.lastIndex) {
                                        AppleDivider(indent = 16.dp)
                                    }
                                }
                            }
                        }

                        if (uiState.totalPages > 1 || uiState.nextPageUrl != null || uiState.prevPageUrl != null) {
                            item(key = "library_pagination") {
                                Box(modifier = Modifier.padding(horizontal = 20.dp)) {
                                    ApplePaginationBar(
                                        currentPage = uiState.currentPage,
                                        totalPages = uiState.totalPages,
                                        hasPrev = uiState.currentPage > 1 || uiState.prevPageUrl != null,
                                        hasNext = uiState.currentPage < uiState.totalPages || uiState.nextPageUrl != null,
                                        isLoading = uiState.isLoadingLibrary,
                                        onPrev = {
                                            val target = (uiState.currentPage - 1).coerceAtLeast(1)
                                            browseViewModel.loadLibraryPage(target)
                                        },
                                        onNext = {
                                            browseViewModel.loadLibraryPage(uiState.currentPage + 1)
                                        },
                                        onJumpToPage = { target ->
                                            browseViewModel.loadLibraryPage(target)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                item(key = "rank_filters") {
                    val isPagedKind = rankOptionsForActive.getOrNull(uiState.selectedRankKindIndex)?.order != null
                    val hasExistingData = if (isPagedKind) uiState.rankBooks.isNotEmpty() else uiState.recommendItems.isNotEmpty()
                    Column(modifier = Modifier.fillMaxWidth()) {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(rankOptionsForActive.size) { idx ->
                                FilterChipPill(
                                    label = rankOptionsForActive[idx].label,
                                    selected = idx == uiState.selectedRankKindIndex,
                                    onClick = { browseViewModel.selectRankKind(idx) }
                                )
                            }
                        }
                        if (uiState.isLoadingRanks && hasExistingData) {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(2.dp),
                                color = colors.accent,
                                trackColor = colors.separator.copy(alpha = 0.4f)
                            )
                        } else {
                            Spacer(modifier = Modifier.height(6.dp))
                        }
                    }
                }

                val activeOption = rankOptionsForActive.getOrElse(uiState.selectedRankKindIndex) { rankOptionsForActive.first() }
                val isPagedRank = activeOption.order != null
                val isRankEmpty = if (isPagedRank) uiState.rankBooks.isEmpty() else uiState.recommendItems.isEmpty()

                when {
                    uiState.isLoadingRanks && isRankEmpty -> {
                        item(key = "rank_loading") {
                            Box(
                                modifier = Modifier
                                    .fillParentMaxHeight(0.62f)
                                    .fillMaxWidth()
                            ) {
                                AppleLoadingView("正在获取${activeOption.label}...")
                            }
                        }
                    }
                    uiState.rankError != null && isRankEmpty -> {
                        item(key = "rank_error") {
                            Box(
                                modifier = Modifier
                                    .fillParentMaxHeight(0.62f)
                                    .fillMaxWidth()
                            ) {
                                AppleErrorView(
                                    errorMessage = uiState.rankError!!,
                                    onRetry = { browseViewModel.retryRanks() },
                                    onOpenSettings = onOpenSettings,
                                    verifyActionLabel = if (uiState.rankIsChallengeError || uiState.rankError?.contains("人机验证") == true) {
                                        "打开网页验证"
                                    } else {
                                        null
                                    },
                                    onVerifyAction = {
                                        repository.requestManualVerification(activeBaseUrl.orEmpty())
                                    }
                                )
                            }
                        }
                    }
                    isRankEmpty -> {
                        item(key = "rank_empty") {
                            Box(
                                modifier = Modifier
                                    .fillParentMaxHeight(0.62f)
                                    .fillMaxWidth(),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("暂无榜单数据", color = colors.secondaryText)
                            }
                        }
                    }
                    isPagedRank -> {
                        val rankOffset = (uiState.rankCurrentPage - 1) * uiState.rankPageSize.coerceAtLeast(1)
                        itemsIndexed(
                            uiState.rankBooks,
                            key = { idx, b -> "rank_${activeOption.id}_${uiState.rankCurrentPage}_${b.bookId}_$idx" }
                        ) { idx, book ->
                            val rankNum = rankOffset + idx + 1
                            val shape = when {
                                uiState.rankBooks.size == 1 -> RoundedCornerShape(14.dp)
                                idx == 0 -> RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp)
                                idx == uiState.rankBooks.lastIndex -> RoundedCornerShape(bottomStart = 14.dp, bottomEnd = 14.dp)
                                else -> RoundedCornerShape(0.dp)
                            }
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp),
                                color = colors.card,
                                shape = shape
                            ) {
                                Column {
                                    RankBookRow(
                                        rank = rankNum,
                                        title = book.title,
                                        author = book.author,
                                        authorId = book.authorId,
                                        wordCount = book.wordCount,
                                        updatedAt = book.updatedAt,
                                        onClick = { onOpenBook(book.bookId) },
                                        onAuthorClick = { aId, aName -> onOpenAuthor(aId, aName) }
                                    )
                                    if (idx < uiState.rankBooks.lastIndex) {
                                        AppleDivider(indent = 52.dp)
                                    }
                                }
                            }
                        }

                        if (uiState.rankTotalPages > 1 || uiState.rankNextPageUrl != null || uiState.rankPrevPageUrl != null) {
                            item(key = "rank_pagination") {
                                Box(modifier = Modifier.padding(horizontal = 20.dp)) {
                                    ApplePaginationBar(
                                        currentPage = uiState.rankCurrentPage,
                                        totalPages = uiState.rankTotalPages,
                                        hasPrev = uiState.rankCurrentPage > 1 || uiState.rankPrevPageUrl != null,
                                        hasNext = uiState.rankCurrentPage < uiState.rankTotalPages || uiState.rankNextPageUrl != null,
                                        isLoading = uiState.isLoadingRanks,
                                        onPrev = {
                                            val target = (uiState.rankCurrentPage - 1).coerceAtLeast(1)
                                            browseViewModel.loadRankTargetPage(target)
                                        },
                                        onNext = {
                                            browseViewModel.loadRankTargetPage(uiState.rankCurrentPage + 1)
                                        },
                                        onJumpToPage = { target ->
                                            browseViewModel.loadRankTargetPage(target)
                                        }
                                    )
                                }
                            }
                        }
                    }
                    else -> {
                        item(key = "rank_recommend_list") {
                            Box(modifier = Modifier.padding(horizontal = 20.dp)) {
                                AppleInsetGroupedCard {
                                    uiState.recommendItems.forEachIndexed { idx, item ->
                                        RankBookRow(
                                            rank = item.rank,
                                            title = item.title,
                                            author = item.author,
                                            authorId = null,
                                            wordCount = "",
                                            updatedAt = "",
                                            onClick = { onOpenBook(item.bookId) },
                                            onAuthorClick = { _, aName -> onOpenAuthor(null, aName) }
                                        )
                                        if (idx < uiState.recommendItems.lastIndex) {
                                            AppleDivider(indent = 52.dp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

        AnimatedVisibility(
            visible = showRightSwipeHint,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 14.dp)
        ) {
            BrowseSwipeEdgePill(
                isPrev = true,
                ready = swipeReady,
                hasTarget = hasPrevPage,
                targetPage = (activeCurrentPage - 1).coerceAtLeast(1),
                totalPages = activeTotalPages
            )
        }

        AnimatedVisibility(
            visible = showLeftSwipeHint,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 14.dp)
        ) {
            BrowseSwipeEdgePill(
                isPrev = false,
                ready = swipeReady,
                hasTarget = hasNextPage,
                targetPage = activeCurrentPage + 1,
                totalPages = activeTotalPages
            )
        }

        AnimatedVisibility(
            visible = boundaryTip != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = bottomInsetPadding + 18.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = colors.card,
                shadowElevation = 6.dp
            ) {
                Text(
                    text = boundaryTip.orEmpty(),
                    color = colors.primaryText,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun BrowseSwipeEdgePill(
    isPrev: Boolean,
    ready: Boolean,
    hasTarget: Boolean,
    targetPage: Int,
    totalPages: Int
) {
    val colors = LocalAppleColors.current
    val highlight = ready && hasTarget
    val pillBg = if (highlight) colors.accent else colors.card
    val pillFg = if (highlight) Color.White else colors.primaryText
    val label = when {
        !hasTarget -> if (isPrev) "已是第一页" else "已是最后一页"
        ready -> if (isPrev) "松开返回第 $targetPage 页" else "松开进入第 $targetPage 页"
        else -> if (isPrev) "右滑上一页" else "左滑下一页"
    }
    val subLabel = if (hasTarget && totalPages > 1) "$targetPage / $totalPages 页" else null

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = pillBg,
        shadowElevation = 6.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = if (isPrev) {
                    Icons.AutoMirrored.Rounded.ArrowBack
                } else {
                    Icons.AutoMirrored.Rounded.ArrowForward
                },
                contentDescription = null,
                tint = pillFg,
                modifier = Modifier.size(16.dp)
            )
            Column {
                Text(
                    text = label,
                    color = pillFg,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
                if (!subLabel.isNullOrBlank()) {
                    Text(
                        text = subLabel,
                        color = pillFg.copy(alpha = 0.78f),
                        fontSize = 11.sp,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun RankBookRow(
    rank: Int,
    title: String,
    author: String,
    authorId: String?,
    wordCount: String,
    updatedAt: String,
    onClick: () -> Unit,
    onAuthorClick: (authorId: String?, authorName: String) -> Unit
) {
    val colors = LocalAppleColors.current
    val badgeBg = when (rank) {
        1 -> Color(0xFFD94F45)
        2 -> Color(0xFFE07A38)
        3 -> Color(0xFFD4A037)
        else -> colors.pillFill
    }
    val badgeFg = if (rank <= 3) Color.White else colors.secondaryText

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .widthIn(min = 26.dp)
                .height(24.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(badgeBg)
                .padding(horizontal = 5.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = rank.toString(),
                color = badgeFg,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = colors.primaryText,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (author.isNotBlank() || wordCount.isNotBlank() || updatedAt.isNotBlank()) {
                Spacer(modifier = Modifier.height(3.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (author.isNotBlank()) {
                        Text(
                            text = author,
                            color = colors.accentBlue,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .clickable { onAuthorClick(authorId, author) }
                                .padding(vertical = 1.dp)
                        )
                    }
                    if (wordCount.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = colors.pillFill
                        ) {
                            Text(
                                text = SiteParser.formatWordCount(wordCount),
                                color = colors.secondaryText,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                    }
                    if (updatedAt.isNotBlank()) {
                        Text(
                            text = updatedAt,
                            color = colors.tertiaryText,
                            fontSize = 11.sp,
                            maxLines = 1
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.width(6.dp))
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = colors.tertiaryText,
            modifier = Modifier.size(18.dp)
        )
    }
}
