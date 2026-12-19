package com.qingyue.reader.ui.screens

import android.app.Activity
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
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
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.qingyue.reader.VolumeKeyPagingBridge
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
import com.qingyue.reader.ui.screens.reader.AutoScrollControlBar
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
import com.qingyue.reader.ui.screens.reader.stableKey
import com.qingyue.reader.ui.theme.readerPaletteFor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.isActive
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
    val pendingChallenge by repository.pendingChallenge.collectAsStateWithLifecycle()
    val hasPendingChallenge = pendingChallenge != null
    val bookmarkEntity by repository.observeBookmark(bookId).collectAsStateWithLifecycle(initialValue = null)
    val isBookmarked = bookmarkEntity != null
    val readChapterIds by repository.observeReadChapterIds(bookId).collectAsStateWithLifecycle(initialValue = emptySet())
    val cachedChapterIds by repository.observeCachedChapterIds(bookId).collectAsStateWithLifecycle(initialValue = emptySet())
    val offlineDownload by repository.offlineDownload.collectAsStateWithLifecycle()
    val chapterBookmarks by repository.observeChapterBookmarks(bookId).collectAsStateWithLifecycle(initialValue = emptyList())
    val palette = readerPaletteFor(prefs.readerTheme)

    var showControls by remember { mutableStateOf(false) }
    var showTocSheet by remember { mutableStateOf(false) }
    var showFavoriteSheet by remember { mutableStateOf(false) }
    var showSwipeGuide by remember { mutableStateOf(false) }
    var isAutoScrolling by remember { mutableStateOf(false) }
    var isAutoScrollPaused by remember { mutableStateOf(false) }
    var pageAnimationCount by remember { mutableIntStateOf(0) }
    val isPageAnimating = pageAnimationCount > 0
    var previewBrightness by remember { mutableStateOf<Float?>(null) }
    var guideTriggeredThisSession by remember { mutableStateOf(false) }
    var swipeDragPx by remember { mutableFloatStateOf(0f) }
    var isHorizontalSwiping by remember { mutableStateOf(false) }
    var boundaryTip by remember { mutableStateOf<String?>(null) }

    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        if (isAutoScrolling && !isAutoScrollPaused) {
            isAutoScrollPaused = true
        }
    }

    val listState = rememberLazyListState()
    val tocListState = rememberLazyListState()
    val imageAspectRatios = remember { mutableStateMapOf<String, Float>() }

    BackHandler(enabled = showSwipeGuide || isAutoScrolling || showControls) {
        when {
            showSwipeGuide -> {
                showSwipeGuide = false
                scope.launch { repository.preferences.markReaderSwipeGuideSeen() }
            }
            isAutoScrolling -> {
                isAutoScrolling = false
                isAutoScrollPaused = false
            }
            showControls -> {
                showControls = false
            }
        }
    }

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

    val bookOfflineStatus = offlineDownload?.takeIf { it.bookId == bookId }?.statusMessage
    val isBookOfflineRunning = offlineDownload?.bookId == bookId && offlineDownload?.isRunning == true
    val activeToast = boundaryTip ?: uiState.toastMessage ?: bookOfflineStatus
    val isShowingRunningOfflineToast = isBookOfflineRunning &&
        boundaryTip == null &&
        uiState.toastMessage == null &&
        activeToast == bookOfflineStatus
    LaunchedEffect(activeToast, isShowingRunningOfflineToast) {
        if (activeToast != null && !isShowingRunningOfflineToast) {
            delay(2000L)
            boundaryTip = null
            readerViewModel.clearToast()
            if (offlineDownload?.bookId == bookId && offlineDownload?.isRunning == false) {
                repository.clearOfflineDownloadStatus()
            }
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

    // 系统栏切换与退出恢复分离，避免切换阅读主题或显隐菜单时先 show 再 hide 引发状态栏闪烁；
    // 验证弹层显示期间交由 QingYueApp 控制状态栏可见性与书城极性，关闭后立即恢复阅读器状态栏设定
    LaunchedEffect(showControls, palette.isDark, hasPendingChallenge) {
        if (hasPendingChallenge) return@LaunchedEffect
        val window = (view.context as? Activity)?.window ?: return@LaunchedEffect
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

    DisposableEffect(Unit) {
        onDispose {
            val windowOnExit = (view.context as? Activity)?.window
            if (windowOnExit != null) {
                WindowCompat.getInsetsController(windowOnExit, view)
                    .show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    // 常亮与独立亮度改为 LaunchedEffect 响应变化 + 独立 DisposableEffect(Unit) 仅退出时恢复，彻底消除拖动亮度闪烁
    val effectiveKeepScreenOn = prefs.keepScreenOn || (isAutoScrolling && !isAutoScrollPaused && !hasPendingChallenge)
    LaunchedEffect(effectiveKeepScreenOn) {
        val window = (view.context as? Activity)?.window ?: return@LaunchedEffect
        if (effectiveKeepScreenOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    val effectiveBrightness = previewBrightness ?: prefs.readerBrightness
    LaunchedEffect(prefs.readerBrightness) {
        val preview = previewBrightness ?: return@LaunchedEffect
        val matched = (preview < 0f && prefs.readerBrightness < 0f) ||
            (preview >= 0f && prefs.readerBrightness >= 0f && abs(preview - prefs.readerBrightness) < 0.005f)
        if (matched) {
            previewBrightness = null
        }
    }
    LaunchedEffect(effectiveBrightness) {
        val window = (view.context as? Activity)?.window ?: return@LaunchedEffect
        val lp = window.attributes
        val next = if (effectiveBrightness < 0f) {
            WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        } else {
            effectiveBrightness.coerceIn(0.02f, 1f)
        }
        if (lp.screenBrightness != next) {
            lp.screenBrightness = next
            window.attributes = lp
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            val win = (view.context as? Activity)?.window ?: return@onDispose
            win.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            val lp = win.attributes
            if (lp.screenBrightness != WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE) {
                lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                win.attributes = lp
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
                    val hasNext = ReaderViewModel.resolveNextChapterId(chapter, uiState.catalogTracker) != null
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

    LaunchedEffect(rows.size, uiState.pendingRestoreOffset, uiState.isLoadingSubPages) {
        val target = uiState.pendingRestoreOffset
        if (target != null && rows.isNotEmpty()) {
            // 两段式加载：保存的位置若落在尚未拉取的后续分页内，等 Stage 2 完成后再恢复，避免被截断到第 1 页末尾
            if (uiState.isLoadingSubPages && target.first > rows.lastIndex) return@LaunchedEffect
            val safeIndex = target.first.coerceIn(0, rows.lastIndex)
            listState.scrollToItem(safeIndex, target.second)
            readerViewModel.consumePendingRestoreOffset()
        }
    }

    // 等待恢复期间读者已主动滑动，则放弃延迟恢复，绝不在读者滑动后突然跳位
    val isUserDragging by listState.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(isUserDragging) {
        if (isUserDragging && uiState.pendingRestoreOffset != null) {
            readerViewModel.consumePendingRestoreOffset()
        }
    }

    // 数据变更（追加/裁剪章节、分页合并）时，按当前首个可见行的稳定 key 精确保持阅读位置。
    // LazyColumn 内建的 key 追踪只在约 100 行范围内生效，长章裁剪时会失效导致跳位；
    // SideEffect 在本帧布局前执行，此时 firstVisibleItemIndex 仍对应旧列表。
    val rowsAnchor = remember { ReaderRowsAnchor() }
    SideEffect {
        val previous = rowsAnchor.lastRows
        if (previous !== rows) {
            rowsAnchor.lastRows = rows
            if (previous != null && !uiState.isLoadingInitial && rows.isNotEmpty()) {
                val oldIndex = listState.firstVisibleItemIndex
                val anchorKey = previous.getOrNull(oldIndex)?.stableKey
                if (anchorKey != null) {
                    val newIndex = rows.indexOfFirst { it.stableKey == anchorKey }
                    // 小幅位移交给 LazyColumn 内建 key 追踪（不打断惯性滑动），大幅位移才显式重定位
                    if (newIndex >= 0 && abs(newIndex - oldIndex) > BUILTIN_KEY_TRACK_SAFE_DELTA) {
                        listState.requestScrollToItem(newIndex, listState.firstVisibleItemScrollOffset)
                    }
                }
            }
        }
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

    // 预计算每章在 rows 中的起始下标与正文行数，避免滚动时每帧对全表做两次 O(N) 扫描
    val chapterRowRanges: Map<String, Pair<Int, Int>> = remember(rows) {
        val map = LinkedHashMap<String, Pair<Int, Int>>()
        var i = 0
        while (i < rows.size) {
            val row = rows[i]
            if (row is ReaderRow.ChapterHeader) {
                val startIdx = i
                var count = 1
                var j = i + 1
                while (j < rows.size) {
                    val next = rows[j]
                    if (next is ReaderRow.ParagraphRow && next.chapterId == row.chapterId) {
                        count++
                        j++
                    } else {
                        break
                    }
                }
                map[row.chapterId] = startIdx to count
                i = j
            } else {
                i++
            }
        }
        map
    }

    val activeChapterProgress by remember(rows, chapterRowRanges, activeRowMeta) {
        derivedStateOf {
            val currentId = activeRowMeta.first
            val (startIdx, count) = chapterRowRanges[currentId] ?: (0 to 1)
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
        snapshotFlow {
            // 等待 Stage 2 恢复偏移期间禁止采集，避免把 (0,0) 覆写进数据库；仅在停滚时采集快照
            if (listState.isScrollInProgress || uiState.isLoadingInitial || uiState.pendingRestoreOffset != null) {
                null
            } else {
                buildProgressSnapshot()
            }
        }
            .filterNotNull()
            .distinctUntilChanged()
            .onEach { snap -> readerViewModel.updateLatestProgressSnapshot(snap) }
            .debounce(500L)
            .collect { snap ->
                readerViewModel.persistProgress(snap)
            }
    }

    // 自动阅读运行期间持续持有 listState.scroll 会话，isScrollInProgress 恒为 true；定期 + 换章保底落盘
    LaunchedEffect(isAutoScrolling, isAutoScrollPaused, activeChapter?.chapterId) {
        if (!isAutoScrolling) return@LaunchedEffect
        if (!uiState.isLoadingInitial && uiState.pendingRestoreOffset == null) {
            buildProgressSnapshot()?.let { snap ->
                readerViewModel.updateLatestProgressSnapshot(snap)
                readerViewModel.persistProgress(snap)
            }
        }
        if (isAutoScrollPaused) return@LaunchedEffect
        while (isActive) {
            delay(10_000L)
            if (!uiState.isLoadingInitial && uiState.pendingRestoreOffset == null) {
                buildProgressSnapshot()?.let { snap ->
                    readerViewModel.updateLatestProgressSnapshot(snap)
                    readerViewModel.persistProgress(snap)
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (!uiState.isLoadingInitial && uiState.pendingRestoreOffset == null) {
                val snap = buildProgressSnapshot()
                if (snap != null) {
                    readerViewModel.saveProgressAsync(snap)
                } else {
                    readerViewModel.flushLatestProgressAsync()
                }
            }
        }
    }

    val prevChapterId = activeChapter?.let { ReaderViewModel.resolvePrevChapterId(it, uiState.catalogTracker) }
    val nextChapterId = activeChapter?.let { ReaderViewModel.resolveNextChapterId(it, uiState.catalogTracker) }
    val tailChapter = uiState.loadedChapters.lastOrNull()
    val tailNextChapterId = tailChapter?.let { ReaderViewModel.resolveNextChapterId(it, uiState.catalogTracker) }

    val shouldAppendNext by remember(rows, uiState.isLoadingInitial, uiState.isLoadingSubPages, uiState.isAppendingNext, uiState.appendNextError) {
        derivedStateOf {
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            rows.isNotEmpty() &&
                !uiState.isLoadingInitial &&
                !uiState.isLoadingSubPages &&
                !uiState.isAppendingNext &&
                uiState.appendNextError == null &&
                lastVisible >= rows.size - 16
        }
    }
    LaunchedEffect(
        shouldAppendNext,
        uiState.loadedChapters,
        tailNextChapterId,
        uiState.catalogTracker,
        uiState.isLoadingSubPages,
        uiState.appendNextError
    ) {
        if (shouldAppendNext && tailNextChapterId != null) {
            readerViewModel.appendNextChapter(activeChapter?.chapterId)
        }
    }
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
    val currentTailNextIdState = rememberUpdatedState(tailNextChapterId)
    val currentShowControlsState = rememberUpdatedState(showControls)
    val currentShowTocState = rememberUpdatedState(showTocSheet)
    val currentShowGuideState = rememberUpdatedState(showSwipeGuide)
    val currentShowFavoriteState = rememberUpdatedState(showFavoriteSheet)
    val currentHasChallengeState = rememberUpdatedState(hasPendingChallenge)
    val currentTapToScrollState = rememberUpdatedState(prefs.tapToScrollEnabled)
    val currentCanSwipeState = rememberUpdatedState(!uiState.isLoadingInitial && uiState.loadedChapters.isNotEmpty())
    val currentUiStateRef = rememberUpdatedState(uiState)

    fun scrollViewportPage(down: Boolean) {
        val viewport = listState.layoutInfo.viewportSize.height
        if (viewport <= 0) return
        val delta = viewport * 0.82f * (if (down) 1f else -1f)
        scope.launch {
            pageAnimationCount++
            try {
                listState.animateScrollBy(delta)
            } finally {
                pageAnimationCount = (pageAnimationCount - 1).coerceAtLeast(0)
            }
        }
    }

    // 音量键上下翻页桥接：仅阅读器前台且无弹层/人机验证遮挡时消费事件，onDispose 校验引用避免误清
    DisposableEffect(prefs.volumeKeyPagingEnabled) {
        val myHandler: ((Boolean) -> Boolean)? = if (prefs.volumeKeyPagingEnabled) {
            { isVolumeDown ->
                val canPage = currentCanSwipeState.value &&
                    !currentShowControlsState.value &&
                    !currentShowTocState.value &&
                    !currentShowFavoriteState.value &&
                    !currentShowGuideState.value &&
                    !currentHasChallengeState.value
                if (canPage) {
                    scrollViewportPage(down = isVolumeDown)
                    true
                } else {
                    false
                }
            }
        } else {
            null
        }
        VolumeKeyPagingBridge.handler = myHandler
        onDispose {
            if (myHandler != null && VolumeKeyPagingBridge.handler === myHandler) {
                VolumeKeyPagingBridge.handler = null
            }
        }
    }

    // 丝滑自动阅读：单次持有 listState.scroll 会话驱动帧滚动，消除 60~120Hz isScrollInProgress 翻转与翻页动画互掐
    val autoScrollSpeedPxPerSec = remember(prefs.autoScrollSpeedLevel, density) {
        val dpPerSec = when (prefs.autoScrollSpeedLevel.coerceIn(1, 5)) {
            1 -> 26f
            2 -> 42f
            3 -> 62f
            4 -> 88f
            else -> 120f
        }
        with(density) { dpPerSec.dp.toPx() }
    }
    LaunchedEffect(
        isAutoScrolling,
        isAutoScrollPaused,
        isPageAnimating,
        autoScrollSpeedPxPerSec,
        isUserDragging,
        isHorizontalSwiping,
        showControls,
        showTocSheet,
        showFavoriteSheet,
        showSwipeGuide,
        hasPendingChallenge,
        uiState.isLoadingInitial,
        uiState.loadedChapters.isEmpty()
    ) {
        if (!isAutoScrolling ||
            isAutoScrollPaused ||
            isPageAnimating ||
            isUserDragging ||
            isHorizontalSwiping ||
            showControls ||
            showTocSheet ||
            showFavoriteSheet ||
            showSwipeGuide ||
            hasPendingChallenge ||
            uiState.isLoadingInitial ||
            uiState.loadedChapters.isEmpty()
        ) {
            return@LaunchedEffect
        }
        while (isActive) {
            // 等待惯性 Fling 或其他动画停稳后再启动自动滚动会话
            if (listState.isScrollInProgress) {
                snapshotFlow { listState.isScrollInProgress }.first { !it }
            }
            var reachedEnd = false
            var waitingForMore = false
            try {
                listState.scroll(MutatePriority.Default) {
                    var lastFrameNanos = 0L
                    while (isActive) {
                        val frameNanos = withFrameNanos { it }
                        if (lastFrameNanos != 0L) {
                            val dtSec = ((frameNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0f, 0.08f)
                            val step = autoScrollSpeedPxPerSec * dtSec
                            if (step > 0f) {
                                val consumed = scrollBy(step)
                                if (consumed < 0.05f && !listState.canScrollForward) {
                                    val st = currentUiStateRef.value
                                    val hasMorePending = st.isLoadingSubPages ||
                                        st.isAppendingNext ||
                                        (currentTailNextIdState.value != null && st.appendNextError == null)
                                    if (hasMorePending) {
                                        waitingForMore = true
                                    } else {
                                        reachedEnd = true
                                    }
                                    break
                                }
                            }
                        }
                        lastFrameNanos = frameNanos
                    }
                }
            } catch (e: CancellationException) {
                if (!isActive) throw e
                // 被更高优先级的用户触摸/Fling 打断时等待滚动停稳后自动恢复
                delay(120L)
                continue
            }
            if (reachedEnd) {
                isAutoScrolling = false
                isAutoScrollPaused = false
                boundaryTip = "已滚动至当前末尾"
                break
            }
            if (waitingForMore) {
                delay(240L)
            }
        }
    }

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
                    onTap = { offset ->
                        if (currentShowGuideState.value) return@detectTapGestures
                        if (currentShowControlsState.value) {
                            showControls = false
                            return@detectTapGestures
                        }
                        if (currentTapToScrollState.value && currentCanSwipeState.value && size.height > 0) {
                            val ratioY = offset.y / size.height.toFloat()
                            when {
                                ratioY < 0.28f -> scrollViewportPage(down = false)
                                ratioY > 0.72f -> scrollViewportPage(down = true)
                                else -> showControls = true
                            }
                        } else {
                            showControls = true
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

                    try {
                        while (true) {
                            val event = awaitPointerEvent(
                                if (lockedHorizontal) PointerEventPass.Initial else PointerEventPass.Main
                            )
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
                    } finally {
                        swipeDragPx = 0f
                        isHorizontalSwiping = false
                    }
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
                    translationXProvider = { animatedTranslationXState.value },
                    bookDisplayTitle = bookDisplayTitle,
                    fontSizeSp = prefs.fontSizeSp,
                    lineHeightMultiplier = prefs.lineHeightMultiplier,
                    imageAspectRatios = imageAspectRatios,
                    palette = palette,
                    isAppendingNext = uiState.isAppendingNext,
                    isCheckingUpdates = uiState.isCheckingUpdates,
                    hasTailNextChapter = tailNextChapterId != null,
                    appendNextError = uiState.appendNextError,
                    appendNextIsChallengeError = uiState.appendNextIsChallengeError,
                    showFooter = !showControls && activeChapter != null,
                    cleanFooterTitle = cleanFooterTitle,
                    isLoadingSubPages = uiState.isLoadingSubPages,
                    progressLabel = progressLabel,
                    onBack = onBack,
                    onCheckForUpdates = { readerViewModel.checkForUpdates() },
                    onVerifyAppendNext = {
                        val targetId = tailNextChapterId ?: activeChapter?.chapterId ?: uiState.lastFailedChapterId
                        val targetBase = if (SourceIds.kindOf(targetId) == SiteSourceKind.PRIMARY_BRANCH) {
                            prefs.primaryBaseUrl
                        } else {
                            prefs.backupBaseUrl
                        }
                        repository.requestManualVerification(targetBase)
                    },
                    onRetryAppendNext = { readerViewModel.retryAppendNext(activeChapter?.chapterId) },
                    onManualAppendNext = { readerViewModel.appendNextChapter(activeChapter?.chapterId) }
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
            val isCachingThisBook = offlineDownload?.bookId == bookId && offlineDownload?.isRunning == true
            ReaderBottomControls(
                chStartIdx = chStartIdx,
                chRowCount = chRowCount,
                currentFraction = currentFraction,
                maxRowIndex = rows.lastIndex,
                readerTheme = prefs.readerTheme,
                fontSizeSp = prefs.fontSizeSp,
                lineHeightMultiplier = prefs.lineHeightMultiplier,
                readerBrightness = prefs.readerBrightness,
                keepScreenOn = prefs.keepScreenOn,
                tapToScrollEnabled = prefs.tapToScrollEnabled,
                volumeKeyPagingEnabled = prefs.volumeKeyPagingEnabled,
                isAutoScrolling = isAutoScrolling,
                isCachingOffline = isCachingThisBook,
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
                onPreviewBrightness = { draft ->
                    previewBrightness = draft
                },
                onChangeBrightness = { nextBrightness ->
                    previewBrightness = nextBrightness
                    scope.launch {
                        try {
                            repository.preferences.setReaderBrightness(nextBrightness)
                        } finally {
                            if (previewBrightness == nextBrightness) {
                                previewBrightness = null
                            }
                        }
                    }
                },
                onToggleKeepScreenOn = {
                    val next = !prefs.keepScreenOn
                    scope.launch { repository.preferences.setKeepScreenOn(next) }
                    boundaryTip = if (next) "已开启阅读屏幕常亮" else "已关闭屏幕常亮"
                },
                onToggleTapToScroll = {
                    val next = !prefs.tapToScrollEnabled
                    scope.launch { repository.preferences.setTapToScrollEnabled(next) }
                    boundaryTip = if (next) "点屏幕上下区可翻页，点中间呼出菜单" else "已切回全屏轻点呼出菜单"
                },
                onToggleVolumeKeyPaging = {
                    val next = !prefs.volumeKeyPagingEnabled
                    scope.launch { repository.preferences.setVolumeKeyPagingEnabled(next) }
                    boundaryTip = if (next) "已开启音量键上下翻页" else "已关闭音量键翻页"
                },
                onToggleAutoScroll = {
                    isAutoScrolling = !isAutoScrolling
                    isAutoScrollPaused = false
                    if (isAutoScrolling) {
                        showControls = false
                    }
                },
                onCacheUpcomingChapters = {
                    val currentId = activeChapter?.chapterId
                    val contiguousIds = currentId?.let {
                        uiState.catalogTracker.upcomingContiguousChapterIds(it, 20)
                    }.orEmpty()
                    val upcomingIds = when {
                        contiguousIds.isNotEmpty() -> contiguousIds
                        currentId != null -> listOfNotNull(currentId, nextChapterId)
                        else -> emptyList()
                    }
                    showControls = false
                    if (upcomingIds.isEmpty()) {
                        boundaryTip = "目录尚未就绪，请稍后再试"
                    } else {
                        repository.startOfflineCache(
                            bookId = bookId,
                            bookTitle = bookDisplayTitle.ifBlank { "书籍 $bookId" },
                            chapterIds = upcomingIds
                        )
                    }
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

        val showAutoScrollBar = isAutoScrolling && !showControls && !showTocSheet && !showFavoriteSheet
        AnimatedVisibility(
            visible = showAutoScrollBar,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            AutoScrollControlBar(
                speedLevel = prefs.autoScrollSpeedLevel,
                isPaused = isAutoScrollPaused,
                palette = palette,
                onTogglePause = { isAutoScrollPaused = !isAutoScrollPaused },
                onSlower = {
                    scope.launch {
                        repository.preferences.setAutoScrollSpeedLevel((prefs.autoScrollSpeedLevel - 1).coerceAtLeast(1))
                    }
                },
                onFaster = {
                    scope.launch {
                        repository.preferences.setAutoScrollSpeedLevel((prefs.autoScrollSpeedLevel + 1).coerceAtMost(5))
                    }
                },
                onExit = {
                    isAutoScrolling = false
                    isAutoScrollPaused = false
                }
            )
        }

        ReaderToastBanner(
            toastMessage = activeToast,
            palette = palette,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = if (showAutoScrollBar) 56.dp else 0.dp)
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
            pageError = uiState.catalogPageError,
            tocScrollTarget = uiState.tocScrollTarget,
            activeChapterId = activeChapter?.chapterId,
            bookDisplayTitle = bookDisplayTitle,
            readChapterIds = readChapterIds,
            cachedChapterIds = cachedChapterIds,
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

/** 记录上一帧渲染的行列表引用，用于数据变更时按锚点行重新定位阅读位置（非 State，避免触发重组）。 */
private class ReaderRowsAnchor {
    var lastRows: List<ReaderRow>? = null
}

/** LazyColumn 内建 key 追踪的可靠搜索窗口约为首可见项附近 100 行，取保守值。 */
private const val BUILTIN_KEY_TRACK_SAFE_DELTA = 48
