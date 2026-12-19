package com.qingyue.reader.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.qingyue.reader.data.model.SiteCatalog
import com.qingyue.reader.data.repository.BookRepository
import com.qingyue.reader.ui.components.AppleDivider
import com.qingyue.reader.ui.components.AppleErrorView
import com.qingyue.reader.ui.components.AppleInsetGroupedCard
import com.qingyue.reader.ui.components.AppleLoadingView
import com.qingyue.reader.ui.components.ApplePaginationBar
import com.qingyue.reader.ui.components.AppleScrollToTopButton
import com.qingyue.reader.ui.components.ChapterSwipeDirection
import com.qingyue.reader.ui.components.ChapterSwipeOutcome
import com.qingyue.reader.ui.components.evaluateChapterSwipe
import com.qingyue.reader.ui.components.isHorizontalChapterGesture
import com.qingyue.reader.ui.components.isVerticalScrollGesture
import com.qingyue.reader.ui.screens.browse.BrowseHeaderSection
import com.qingyue.reader.ui.screens.browse.BrowseLibraryBookCardItem
import com.qingyue.reader.ui.screens.browse.BrowseLibraryFiltersSection
import com.qingyue.reader.ui.screens.browse.BrowseRankBookCardItem
import com.qingyue.reader.ui.screens.browse.BrowseRankFiltersSection
import com.qingyue.reader.ui.screens.browse.BrowseSwipeEdgePill
import com.qingyue.reader.ui.screens.browse.BrowseViewModel
import com.qingyue.reader.ui.screens.browse.RankBookRow
import com.qingyue.reader.ui.screens.browse.rankKindOptionsFor
import com.qingyue.reader.ui.theme.LocalAppleColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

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
    val uiState by browseViewModel.uiState.collectAsStateWithLifecycle()
    val prefs by repository.preferences.preferencesFlow.collectAsStateWithLifecycle(initialValue = null)
    val verificationVersion by repository.verificationVersion.collectAsStateWithLifecycle()

    val libraryListState = rememberLazyListState()
    val rankListState = rememberLazyListState()
    val categoryRowState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val activeBrowseListState = if (uiState.selectedSegment == 0) libraryListState else rankListState
    val hasBrowseListItems = if (uiState.selectedSegment == 0) {
        uiState.books.isNotEmpty()
    } else {
        uiState.rankBooks.isNotEmpty()
    }
    val showScrollToTop by remember(activeBrowseListState, hasBrowseListItems) {
        derivedStateOf {
            hasBrowseListItems && (
                activeBrowseListState.firstVisibleItemIndex >= 4 ||
                    (activeBrowseListState.firstVisibleItemIndex >= 3 && activeBrowseListState.firstVisibleItemScrollOffset > 160)
                )
        }
    }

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

                    try {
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
                                    val target = when (outcome.direction) {
                                        ChapterSwipeDirection.PREV -> (currentPageState.value - 1).coerceAtLeast(1)
                                        ChapterSwipeDirection.NEXT -> currentPageState.value + 1
                                    }
                                    if (currentSegmentState.value == 0) {
                                        browseViewModel.loadLibraryPage(target)
                                    } else {
                                        browseViewModel.loadRankTargetPage(target)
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
                    } finally {
                        swipeDragPx = 0f
                        isHorizontalSwiping = false
                    }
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
                contentPadding = PaddingValues(bottom = bottomInsetPadding + 74.dp)
            ) {
                item(key = "browse_header") {
                    BrowseHeaderSection(
                        selectedSegment = uiState.selectedSegment,
                        onSelectSegment = { browseViewModel.selectSegment(it) }
                    )
                }

                if (uiState.selectedSegment == 0) {
                    item(key = "library_filters") {
                        BrowseLibraryFiltersSection(
                            categoryRowState = categoryRowState,
                            categories = categoriesForActive,
                            sortOptions = sortOptionsForActive,
                            selectedCategoryId = uiState.selectedCategoryId,
                            selectedOrder = uiState.selectedOrder,
                            finishedOnly = uiState.finishedOnly,
                            showLoadingIndicator = uiState.isLoadingLibrary && uiState.books.isNotEmpty(),
                            onSelectCategory = { browseViewModel.selectCategory(it) },
                            onSelectOrder = { browseViewModel.selectOrder(it) },
                            onToggleFinishedOnly = { browseViewModel.toggleFinishedOnly() }
                        )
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
                            if (uiState.libraryError != null) {
                                item(key = "library_inline_error") {
                                    BrowseInlineErrorBanner(
                                        message = uiState.libraryError!!,
                                        showVerify = uiState.libraryIsChallengeError ||
                                            uiState.libraryError?.contains("人机验证") == true,
                                        onVerify = { repository.requestManualVerification(activeBaseUrl.orEmpty()) },
                                        onRetry = { browseViewModel.refreshCurrent() }
                                    )
                                }
                            }
                            itemsIndexed(
                                uiState.books,
                                key = { idx, b -> "${uiState.currentPage}_${b.bookId}_$idx" }
                            ) { idx, book ->
                                BrowseLibraryBookCardItem(
                                    book = book,
                                    index = idx,
                                    totalCount = uiState.books.size,
                                    onOpenBook = { onOpenBook(book.bookId) },
                                    onOpenAuthor = onOpenAuthor
                                )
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
                        BrowseRankFiltersSection(
                            rankOptions = rankOptionsForActive,
                            selectedRankKindIndex = uiState.selectedRankKindIndex,
                            showLoadingIndicator = uiState.isLoadingRanks && hasExistingData,
                            onSelectRankKind = { browseViewModel.selectRankKind(it) }
                        )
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
                            if (uiState.rankError != null) {
                                item(key = "rank_inline_error") {
                                    BrowseInlineErrorBanner(
                                        message = uiState.rankError!!,
                                        showVerify = uiState.rankIsChallengeError ||
                                            uiState.rankError?.contains("人机验证") == true,
                                        onVerify = { repository.requestManualVerification(activeBaseUrl.orEmpty()) },
                                        onRetry = { browseViewModel.refreshCurrent() }
                                    )
                                }
                            }
                            val rankOffset = (uiState.rankCurrentPage - 1) * uiState.rankPageSize.coerceAtLeast(1)
                            itemsIndexed(
                                uiState.rankBooks,
                                key = { idx, b -> "rank_${activeOption.id}_${uiState.rankCurrentPage}_${b.bookId}_$idx" }
                            ) { idx, book ->
                                BrowseRankBookCardItem(
                                    rank = rankOffset + idx + 1,
                                    book = book,
                                    index = idx,
                                    totalCount = uiState.rankBooks.size,
                                    onOpenBook = { onOpenBook(book.bookId) },
                                    onOpenAuthor = onOpenAuthor
                                )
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
                            if (uiState.rankError != null) {
                                item(key = "rank_recommend_inline_error") {
                                    BrowseInlineErrorBanner(
                                        message = uiState.rankError!!,
                                        showVerify = uiState.rankIsChallengeError ||
                                            uiState.rankError?.contains("人机验证") == true,
                                        onVerify = { repository.requestManualVerification(activeBaseUrl.orEmpty()) },
                                        onRetry = { browseViewModel.refreshCurrent() }
                                    )
                                }
                            }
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

        AppleScrollToTopButton(
            visible = showScrollToTop && !isHorizontalSwiping,
            onClick = { scope.launch { activeBrowseListState.animateScrollToItem(0) } },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 18.dp, bottom = bottomInsetPadding + 14.dp)
        )
    }
}

@Composable
private fun BrowseInlineErrorBanner(
    message: String,
    showVerify: Boolean,
    onVerify: () -> Unit,
    onRetry: () -> Unit
) {
    val colors = LocalAppleColors.current
    Surface(
        color = colors.card,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = message,
                color = colors.secondaryText,
                fontSize = 12.sp,
                modifier = Modifier.weight(1f)
            )
            if (showVerify) {
                TextButton(onClick = onVerify) {
                    Text("去验证", color = colors.accent, fontSize = 12.sp)
                }
            }
            TextButton(onClick = onRetry) {
                Text("重试", color = colors.accentBlue, fontSize = 12.sp)
            }
        }
    }
}
