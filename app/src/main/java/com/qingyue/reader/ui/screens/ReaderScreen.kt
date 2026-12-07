package com.qingyue.reader.ui.screens

import android.app.Activity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.qingyue.reader.data.local.UserPreferences
import com.qingyue.reader.data.model.SiteSourceKind
import com.qingyue.reader.data.model.SourceIds
import com.qingyue.reader.data.remote.SiteParser
import com.qingyue.reader.data.repository.BookRepository
import com.qingyue.reader.ui.components.ChapterSwipeDirection
import com.qingyue.reader.ui.components.ChapterSwipeOutcome
import com.qingyue.reader.ui.components.ReaderSwipeGuideOverlay
import com.qingyue.reader.ui.components.evaluateChapterSwipe
import com.qingyue.reader.ui.components.isHorizontalChapterGesture
import com.qingyue.reader.ui.components.isVerticalScrollGesture
import com.qingyue.reader.ui.screens.history.FavoritePickerBottomSheet
import com.qingyue.reader.ui.screens.reader.ChapterSwipeEdgePill
import com.qingyue.reader.ui.screens.reader.ReaderBottomControls
import com.qingyue.reader.ui.screens.reader.ReaderContentList
import com.qingyue.reader.ui.screens.reader.ReaderErrorPlaceholder
import com.qingyue.reader.ui.screens.reader.ReaderLoadingPlaceholder
import com.qingyue.reader.ui.screens.reader.ReaderProgressSnapshot
import com.qingyue.reader.ui.screens.reader.ReaderRow
import com.qingyue.reader.ui.screens.reader.ReaderToastBanner
import com.qingyue.reader.ui.screens.reader.ReaderTocSheet
import com.qingyue.reader.ui.screens.reader.ReaderTopBar
import com.qingyue.reader.ui.screens.reader.ReaderViewModel
import com.qingyue.reader.ui.theme.readerPaletteFor
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlin.math.abs

@OptIn(FlowPreview::class)
@Composable
fun ReaderScreen(
    bookId: String,
    initialChapterId: String,
    restoreSavedOffset: Boolean,
    repository: BookRepository,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val readerViewModel: ReaderViewModel = viewModel(
        key = bookId,
        factory = remember(repository, bookId) { ReaderViewModel.factory(repository, bookId) }
    )
    val uiState by readerViewModel.uiState.collectAsStateWithLifecycle()
    val prefs by repository.preferences.preferencesFlow.collectAsStateWithLifecycle(initialValue = UserPreferences())
    val hasSeenSwipeGuide by repository.preferences.hasSeenReaderSwipeGuideFlow.collectAsStateWithLifecycle(initialValue = true)
    val verificationVersion by repository.verificationVersion.collectAsStateWithLifecycle()
    val bookmarkEntity by repository.observeBookmark(bookId).collectAsStateWithLifecycle(initialValue = null)
    val isBookmarked = bookmarkEntity != null
    val readChapterIds by repository.observeReadChapterIds(bookId).collectAsStateWithLifecycle(initialValue = emptySet())
    val chapterBookmarks by repository.observeChapterBookmarks(bookId).collectAsStateWithLifecycle(initialValue = emptyList())
    val palette = readerPaletteFor(prefs.readerTheme)

    var showControls by remember { mutableStateOf(false) }
    var showTocSheet by remember { mutableStateOf(false) }
    var showFavoriteSheet by remember { mutableStateOf(false) }
    var showSwipeGuide by remember { mutableStateOf(false) }
    var guideTriggeredThisSession by remember { mutableStateOf(false) }
    var swipeDragPx by remember { mutableFloatStateOf(0f) }
    var isHorizontalSwiping by remember { mutableStateOf(false) }
    var boundaryTip by remember { mutableStateOf<String?>(null) }

    val listState = rememberLazyListState()
    val tocListState = rememberLazyListState()
    val imageAspectRatios = remember { mutableStateMapOf<String, Float>() }

    LaunchedEffect(bookId, initialChapterId) {
        readerViewModel.initialize(initialChapterId, restoreSavedOffset)
    }

    var lastVerifyVersion by remember { mutableIntStateOf(verificationVersion) }
    LaunchedEffect(verificationVersion) {
        if (verificationVersion != lastVerifyVersion) {
            lastVerifyVersion = verificationVersion
            readerViewModel.onVerificationUpdated()
        }
    }

    val activeToast = boundaryTip ?: uiState.toastMessage
    LaunchedEffect(activeToast) {
        if (activeToast != null) {
            delay(1800L)
            boundaryTip = null
            readerViewModel.clearToast()
        }
    }

    LaunchedEffect(hasSeenSwipeGuide, uiState.isLoadingInitial, uiState.loadedChapters.isNotEmpty()) {
        if (!hasSeenSwipeGuide && !guideTriggeredThisSession && !uiState.isLoadingInitial && uiState.loadedChapters.isNotEmpty()) {
            delay(350L)
            guideTriggeredThisSession = true
            showSwipeGuide = true
        }
    }

    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress && showControls) {
            showControls = false
        }
    }

    DisposableEffect(showControls, palette.isDark) {
        val window = (view.context as? Activity)?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, view)
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.isAppearanceLightStatusBars = !palette.isDark
            controller.isAppearanceLightNavigationBars = !palette.isDark
            if (showControls) {
                controller.show(WindowInsetsCompat.Type.systemBars())
            } else {
                controller.hide(WindowInsetsCompat.Type.statusBars())
            }
        }
        onDispose {
            val windowOnExit = (view.context as? Activity)?.window
            if (windowOnExit != null) {
                WindowCompat.getInsetsController(windowOnExit, view)
                    .show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    val catalogChapters = uiState.catalogChapters
    val rows: List<ReaderRow> by remember(uiState.loadedChapters, uiState.catalogTracker) {
        derivedStateOf {
            buildList {
                uiState.loadedChapters.forEachIndexed { listIdx, chapter ->
                    val chIdx = uiState.catalogTracker.locateChapter(chapter.chapterId)?.globalIndex ?: 0
                    add(ReaderRow.ChapterHeader(chapter.chapterId, chapter.title, chIdx))
                    chapter.paragraphs.forEachIndexed { paraIdx, para ->
                        add(
                            ReaderRow.ParagraphRow(
                                chapterId = chapter.chapterId,
                                chapterTitle = chapter.title,
                                chapterIndex = chIdx,
                                paragraphIndex = paraIdx,
                                paragraph = para
                            )
                        )
                    }
                    val hasNext = ReaderViewModel.resolveNextChapterId(chapter, catalogChapters) != null
                    add(ReaderRow.ChapterEndDivider(chapter.chapterId, hasNext || listIdx < uiState.loadedChapters.lastIndex))
                }
            }
        }
    }

    var lastHandledScrollReset by remember { mutableIntStateOf(uiState.scrollResetSignal) }
    LaunchedEffect(uiState.scrollResetSignal) {
        if (uiState.scrollResetSignal != lastHandledScrollReset) {
            lastHandledScrollReset = uiState.scrollResetSignal
            listState.scrollToItem(0, 0)
        }
    }

    LaunchedEffect(rows.size, uiState.pendingRestoreOffset) {
        val target = uiState.pendingRestoreOffset
        if (target != null && rows.isNotEmpty()) {
            val safeIndex = target.first.coerceIn(0, rows.lastIndex)
            listState.scrollToItem(safeIndex, target.second)
            readerViewModel.consumePendingRestoreOffset()
        }
    }

    LaunchedEffect(uiState.trimEvent?.id) {
        val event = uiState.trimEvent ?: return@LaunchedEffect
        val targetIdx = (listState.firstVisibleItemIndex - event.removedRowCount).coerceAtLeast(0)
        listState.scrollToItem(targetIdx, listState.firstVisibleItemScrollOffset)
        readerViewModel.consumeTrimEvent(event.id)
    }

    val activeRowMeta by remember(rows, uiState.loadedChapters, uiState.catalogTracker) {
        derivedStateOf {
            val firstIdx = listState.firstVisibleItemIndex.coerceIn(0, maxOf(0, rows.lastIndex))
            when (val r = rows.getOrNull(firstIdx)) {
                is ReaderRow.ChapterHeader -> Triple(r.chapterId, r.title, r.chapterIndex)
                is ReaderRow.ParagraphRow -> Triple(r.chapterId, r.chapterTitle, r.chapterIndex)
                is ReaderRow.ChapterEndDivider -> {
                    val ch = uiState.loadedChapters.firstOrNull { it.chapterId == r.chapterId }
                    val chIdx = uiState.catalogTracker.locateChapter(r.chapterId)?.globalIndex ?: 0
                    Triple(r.chapterId, ch?.title ?: "", chIdx)
                }
                null -> Triple(initialChapterId, uiState.loadedChapters.firstOrNull()?.title ?: "", 0)
            }
        }
    }

    val activeChapterProgress by remember(rows, activeRowMeta) {
        derivedStateOf {
            val currentId = activeRowMeta.first
            val startIdx = rows.indexOfFirst {
                it is ReaderRow.ChapterHeader && it.chapterId == currentId
            }.coerceAtLeast(0)
            val count = rows.count {
                (it is ReaderRow.ChapterHeader && it.chapterId == currentId) ||
                    (it is ReaderRow.ParagraphRow && it.chapterId == currentId)
            }.coerceAtLeast(1)
            val endIdx = (startIdx + count - 1).coerceAtLeast(startIdx)
            val isAtBottom = !listState.canScrollForward && rows.isNotEmpty() &&
                (listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= endIdx
            val fraction = if (isAtBottom || count <= 1) {
                if (isAtBottom) 1f else 0f
            } else {
                val localRow = (listState.firstVisibleItemIndex - startIdx).coerceAtLeast(0)
                (localRow.toFloat() / (count - 1).coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
            }
            Triple(startIdx, count, fraction)
        }
    }

    val activeChapter = uiState.loadedChapters.firstOrNull { it.chapterId == activeRowMeta.first }
        ?: uiState.loadedChapters.firstOrNull()
    val bookDisplayTitle = uiState.bookDetail?.title ?: activeChapter?.bookTitle.orEmpty()
    val activePosition = activeChapter?.let { uiState.catalogTracker.locateChapter(it.chapterId) }

    val currentActiveChapterState = rememberUpdatedState(activeChapter)
    val currentActivePositionState = rememberUpdatedState(activePosition)
    val currentCatalogSizeState = rememberUpdatedState(catalogChapters.size)
    val currentActiveRowMetaState = rememberUpdatedState(activeRowMeta)
    val currentActiveChapterProgressState = rememberUpdatedState(activeChapterProgress)

    fun buildProgressSnapshot(): ReaderProgressSnapshot? {
        val current = currentActiveChapterState.value ?: return null
        val position = currentActivePositionState.value
        val rowMeta = currentActiveRowMetaState.value
        val chapterProgress = currentActiveChapterProgressState.value
        val chIdx = position?.globalIndex ?: rowMeta.third
        val total = position?.estimatedTotalChapters ?: maxOf(currentCatalogSizeState.value, 1)
        val inChapterFraction = chapterProgress.third
        val totalPercent = if (total > 1) {
            ((chIdx + inChapterFraction) / total.toFloat()).coerceIn(0f, 1f)
        } else {
            inChapterFraction
        }
        val relativeScrollIndex = (listState.firstVisibleItemIndex - chapterProgress.first).coerceAtLeast(0)
        return ReaderProgressSnapshot(
            chapter = current,
            chapterIndex = chIdx,
            totalChapters = total,
            scrollItemIndex = relativeScrollIndex,
            scrollItemOffset = listState.firstVisibleItemScrollOffset,
            progressPercent = totalPercent
        )
    }

    LaunchedEffect(rows.isNotEmpty()) {
        if (rows.isEmpty()) return@LaunchedEffect
        snapshotFlow { buildProgressSnapshot() }
            .filterNotNull()
            .distinctUntilChanged()
            .onEach { snap -> readerViewModel.updateLatestProgressSnapshot(snap) }
            .debounce(800L)
            .collect { snap ->
                readerViewModel.persistProgress(snap)
            }
    }

    DisposableEffect(Unit) {
        onDispose {
            val snap = buildProgressSnapshot()
            if (snap != null) {
                readerViewModel.saveProgressAsync(snap)
            } else {
                readerViewModel.flushLatestProgressAsync()
            }
        }
    }

    val shouldAppendNext by remember(rows, uiState.isLoadingInitial, uiState.isAppendingNext, uiState.appendNextError) {
        derivedStateOf {
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            rows.isNotEmpty() &&
                !uiState.isLoadingInitial &&
                !uiState.isAppendingNext &&
                uiState.appendNextError == null &&
                lastVisible >= rows.size - 8
        }
    }
    LaunchedEffect(shouldAppendNext, uiState.loadedChapters) {
        if (shouldAppendNext) {
            readerViewModel.appendNextChapter(activeChapter?.chapterId)
        }
    }

    val prevChapterId = activeChapter?.let { ReaderViewModel.resolvePrevChapterId(it, catalogChapters) }
    val nextChapterId = activeChapter?.let { ReaderViewModel.resolveNextChapterId(it, catalogChapters) }
    val prevChapterTitle = remember(prevChapterId, catalogChapters, bookDisplayTitle) {
        prevChapterId?.let { id ->
            catalogChapters.firstOrNull { it.chapterId == id }
                ?.let { SiteParser.cleanChapterTitle(it.title, bookDisplayTitle) }
        }
    }
    val nextChapterTitle = remember(nextChapterId, catalogChapters, bookDisplayTitle) {
        nextChapterId?.let { id ->
            catalogChapters.firstOrNull { it.chapterId == id }
                ?.let { SiteParser.cleanChapterTitle(it.title, bookDisplayTitle) }
        }
    }

    LaunchedEffect(activeChapter?.chapterId, uiState.isLoadingInitial, uiState.isLoadingSubPages, nextChapterId, prevChapterId) {
        activeChapter?.let { ch ->
            readerViewModel.markChapterRead(ch.chapterId)
            readerViewModel.ensureChapterInCatalog(ch.chapterId)
        }
        readerViewModel.scheduleAdjacentPrefetch(activeChapter?.chapterId, prevChapterId, nextChapterId)
    }

    val currentPrevIdState = rememberUpdatedState(prevChapterId)
    val currentNextIdState = rememberUpdatedState(nextChapterId)
    val currentShowControlsState = rememberUpdatedState(showControls)
    val currentShowTocState = rememberUpdatedState(showTocSheet)
    val currentShowGuideState = rememberUpdatedState(showSwipeGuide)
    val currentCanSwipeState = rememberUpdatedState(!uiState.isLoadingInitial && uiState.loadedChapters.isNotEmpty())

    val edgeExclusionPx = remember(density) { with(density) { 24.dp.toPx() } }
    val swipeThresholdPx = remember(density) { with(density) { 76.dp.toPx() } }
    val swipeHintStartPx = remember(density) { with(density) { 14.dp.toPx() } }
    val maxVisualShiftPx = remember(density) { with(density) { 26.dp.toPx() } }

    val animatedTranslationXState = animateFloatAsState(
        targetValue = if (isHorizontalSwiping) {
            (swipeDragPx * 0.24f).coerceIn(-maxVisualShiftPx, maxVisualShiftPx)
        } else {
            0f
        },
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "readerSwipeTranslationX"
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
            .background(palette.background)
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = {
                        if (!showSwipeGuide) {
                            showControls = !showControls
                        }
                    }
                )
            }
            .pointerInput(edgeExclusionPx, swipeThresholdPx) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val canHandle = currentCanSwipeState.value &&
                        !currentShowControlsState.value &&
                        !currentShowTocState.value &&
                        !currentShowGuideState.value &&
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
                        if (change.changedToUpIgnoreConsumed()) break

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
                                hasPrev = currentPrevIdState.value != null,
                                hasNext = currentNextIdState.value != null
                            )
                        ) {
                            is ChapterSwipeOutcome.Switch -> {
                                when (outcome.direction) {
                                    ChapterSwipeDirection.PREV -> {
                                        currentPrevIdState.value?.let { readerViewModel.openChapterFresh(it, false) }
                                    }
                                    ChapterSwipeDirection.NEXT -> {
                                        currentNextIdState.value?.let { readerViewModel.openChapterFresh(it, false) }
                                    }
                                }
                            }
                            is ChapterSwipeOutcome.Boundary -> {
                                boundaryTip = when (outcome.direction) {
                                    ChapterSwipeDirection.PREV -> "已是第一章"
                                    ChapterSwipeDirection.NEXT -> "已是最新章节"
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
        when {
            uiState.isLoadingInitial -> {
                ReaderLoadingPlaceholder(
                    isRefreshingChapter = uiState.isRefreshingChapter,
                    palette = palette
                )
            }
            uiState.errorMessage != null && uiState.loadedChapters.isEmpty() -> {
                ReaderErrorPlaceholder(
                    errorMessage = uiState.errorMessage ?: "加载失败",
                    isChallengeError = uiState.isChallengeError,
                    palette = palette,
                    onVerify = {
                        val targetBase = if (SourceIds.kindOf(uiState.lastFailedChapterId) == SiteSourceKind.PRIMARY_BRANCH) {
                            prefs.primaryBaseUrl
                        } else {
                            prefs.backupBaseUrl
                        }
                        repository.requestManualVerification(targetBase)
                    },
                    onRetry = {
                        readerViewModel.openChapterFresh(uiState.lastFailedChapterId, restoreSavedOffset)
                    },
                    onBack = onBack
                )
            }
            else -> {
                val cleanFooterTitle = activeChapter?.let {
                    SiteParser.cleanChapterTitle(it.title, bookDisplayTitle)
                }.orEmpty()
                val percentInt = (activeChapterProgress.third * 100f).toInt().coerceIn(0, 100)
                val progressLabel = when {
                    activeChapter == null -> ""
                    activePosition != null && activePosition.estimatedTotalChapters > 1 -> {
                        val totalMark = if (activePosition.isTotalExact) {
                            "${activePosition.estimatedTotalChapters}"
                        } else {
                            "~${activePosition.estimatedTotalChapters}"
                        }
                        "${activePosition.globalIndex + 1}/$totalMark" + "章 · $percentInt%"
                    }
                    else -> "$percentInt%"
                }
                ReaderContentList(
                    rows = rows,
                    listState = listState,
                    translationX = animatedTranslationXState.value,
                    bookDisplayTitle = bookDisplayTitle,
                    fontSizeSp = prefs.fontSizeSp,
                    lineHeightMultiplier = prefs.lineHeightMultiplier,
                    imageAspectRatios = imageAspectRatios,
                    palette = palette,
                    isAppendingNext = uiState.isAppendingNext,
                    appendNextError = uiState.appendNextError,
                    showFooter = !showControls && activeChapter != null,
                    cleanFooterTitle = cleanFooterTitle,
                    isLoadingSubPages = uiState.isLoadingSubPages,
                    progressLabel = progressLabel,
                    onBack = onBack,
                    onCheckForUpdates = { readerViewModel.checkForUpdates() },
                    onRetryAppendNext = { readerViewModel.retryAppendNext() }
                )
            }
        }

        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn() + slideInVertically { -it },
            exit = fadeOut() + slideOutVertically { -it },
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            val activeChapterStarred = activeChapter != null &&
                chapterBookmarks.any { it.chapterId == activeChapter.chapterId }
            ReaderTopBar(
                chapterTitle = activeChapter?.let { SiteParser.cleanChapterTitle(it.title, bookDisplayTitle) } ?: "",
                bookTitle = bookDisplayTitle,
                isBookmarked = isBookmarked,
                isChapterBookmarked = activeChapterStarred,
                isRefreshing = uiState.isRefreshingChapter || uiState.isLoadingInitial,
                palette = palette,
                onBack = onBack,
                onRefreshChapter = {
                    showControls = false
                    readerViewModel.refreshCurrentChapter(activeChapter?.chapterId)
                },
                onToggleChapterBookmark = {
                    activeChapter?.let { ch ->
                        val cleanTitle = SiteParser.cleanChapterTitle(ch.title, bookDisplayTitle)
                        val idx = activePosition?.globalIndex ?: activeRowMeta.third
                        readerViewModel.toggleChapterBookmark(ch.chapterId, cleanTitle, idx)
                    }
                },
                onToggleBookmark = {
                    showControls = false
                    showFavoriteSheet = true
                }
            )
        }

        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn() + slideInVertically { it },
            exit = fadeOut() + slideOutVertically { it },
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            val (chStartIdx, chRowCount, currentFraction) = activeChapterProgress
            ReaderBottomControls(
                chStartIdx = chStartIdx,
                chRowCount = chRowCount,
                currentFraction = currentFraction,
                maxRowIndex = rows.lastIndex,
                readerTheme = prefs.readerTheme,
                fontSizeSp = prefs.fontSizeSp,
                lineHeightMultiplier = prefs.lineHeightMultiplier,
                prevChapterId = prevChapterId,
                nextChapterId = nextChapterId,
                palette = palette,
                onJumpToRow = { targetRow ->
                    scope.launch { listState.scrollToItem(targetRow, 0) }
                },
                onSelectTheme = { theme ->
                    scope.launch { repository.preferences.setReaderTheme(theme) }
                },
                onChangeFontSize = { nextSize ->
                    scope.launch { repository.preferences.setFontSizeSp(nextSize) }
                },
                onChangeLineHeight = { mult ->
                    scope.launch { repository.preferences.setLineHeightMultiplier(mult) }
                },
                onPrevChapter = { id ->
                    showControls = false
                    readerViewModel.openChapterFresh(id, false)
                },
                onOpenToc = {
                    readerViewModel.syncTocSelectionOnOpen(activeChapter?.chapterId)
                    showTocSheet = true
                },
                onNextChapter = { id ->
                    showControls = false
                    readerViewModel.openChapterFresh(id, false)
                }
            )
        }

        AnimatedVisibility(
            visible = showRightSwipeHint,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 14.dp)
        ) {
            ChapterSwipeEdgePill(
                isPrev = true,
                ready = swipeReady,
                hasTarget = prevChapterId != null,
                targetTitle = prevChapterTitle,
                palette = palette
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
            ChapterSwipeEdgePill(
                isPrev = false,
                ready = swipeReady,
                hasTarget = nextChapterId != null,
                targetTitle = nextChapterTitle,
                palette = palette
            )
        }

        ReaderToastBanner(
            toastMessage = activeToast,
            palette = palette,
            modifier = Modifier.align(Alignment.BottomCenter)
        )

        ReaderSwipeGuideOverlay(
            visible = showSwipeGuide,
            palette = palette,
            onDismiss = {
                showSwipeGuide = false
                scope.launch { repository.preferences.markReaderSwipeGuideSeen() }
            }
        )
    }

    if (showTocSheet) {
        ReaderTocSheet(
            catalogTracker = uiState.catalogTracker,
            selectedPage = uiState.selectedCatalogPage,
            isReversed = uiState.isCatalogReversed,
            isLoadingPage = uiState.isLoadingCatalogPage,
            tocScrollTarget = uiState.tocScrollTarget,
            activeChapterId = activeChapter?.chapterId,
            bookDisplayTitle = bookDisplayTitle,
            readChapterIds = readChapterIds,
            chapterBookmarks = chapterBookmarks,
            tocListState = tocListState,
            palette = palette,
            onDismiss = { showTocSheet = false },
            onSelectPage = { page -> readerViewModel.selectCatalogPage(page) },
            onToggleReverse = { readerViewModel.toggleCatalogReverse(activeChapter?.chapterId) },
            onLocateCurrent = { readerViewModel.locateCurrentChapterInCatalog(activeChapter?.chapterId) },
            onJumpToChapterNumber = { num -> readerViewModel.jumpToChapterNumber(num) },
            onConsumeScrollTarget = { seqId -> readerViewModel.consumeTocScrollTarget(seqId) },
            onSelectChapter = { chapterId ->
                showTocSheet = false
                showControls = false
                readerViewModel.openChapterFresh(chapterId, false)
            },
            onToggleChapterBookmark = { cId, title, idx ->
                readerViewModel.toggleChapterBookmark(cId, title, idx)
            },
            onRemoveChapterBookmark = { cId ->
                readerViewModel.removeChapterBookmark(cId)
            }
        )
    }

    FavoritePickerBottomSheet(
        visible = showFavoriteSheet,
        repository = repository,
        itemTitle = bookDisplayTitle.ifBlank { "书籍 $bookId" },
        itemKindLabel = "书籍",
        isAlreadyFavorited = isBookmarked,
        currentFolderId = bookmarkEntity?.folderId,
        onDismiss = { showFavoriteSheet = false },
        onConfirmSave = { targetFolderId ->
            val detail = uiState.bookDetail
            val currentChapter = activeChapter
            scope.launch {
                repository.saveBookmark(
                    bookId = bookId,
                    title = detail?.title ?: currentChapter?.bookTitle ?: "书籍 $bookId",
                    author = detail?.author.orEmpty(),
                    category = detail?.category.orEmpty(),
                    coverUrl = detail?.coverUrl,
                    intro = detail?.intro.orEmpty(),
                    folderId = targetFolderId
                )
            }
        },
        onRemoveFavorite = {
            scope.launch {
                repository.removeBookmark(bookId)
            }
        }
    )
}
