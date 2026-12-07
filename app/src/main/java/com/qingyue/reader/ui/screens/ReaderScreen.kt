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
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.qingyue.reader.data.local.UserPreferences
import com.qingyue.reader.data.model.BookDetail
import com.qingyue.reader.data.model.ChapterContent
import com.qingyue.reader.data.model.ChapterItem
import com.qingyue.reader.data.model.ChapterParagraph
import com.qingyue.reader.data.model.ParagraphToken
import com.qingyue.reader.data.model.ReaderTheme
import com.qingyue.reader.data.model.SiteSourceKind
import com.qingyue.reader.data.model.SourceIds
import com.qingyue.reader.data.remote.SiteClient
import com.qingyue.reader.data.remote.SiteParser
import com.qingyue.reader.data.repository.BookRepository
import com.qingyue.reader.ui.components.ChapterSwipeDirection
import com.qingyue.reader.ui.components.ChapterSwipeOutcome
import com.qingyue.reader.ui.components.ReaderSwipeGuideOverlay
import com.qingyue.reader.ui.components.evaluateChapterSwipe
import com.qingyue.reader.ui.components.isHorizontalChapterGesture
import com.qingyue.reader.ui.components.isVerticalScrollGesture
import com.qingyue.reader.ui.reader.InkTintTransformation
import com.qingyue.reader.ui.theme.ReaderPalette
import com.qingyue.reader.ui.theme.readerPaletteFor
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlin.math.abs

private sealed interface ReaderRow {
    data class ChapterHeader(
        val chapterId: String,
        val title: String,
        val chapterIndex: Int
    ) : ReaderRow

    data class ParagraphRow(
        val chapterId: String,
        val chapterTitle: String,
        val chapterIndex: Int,
        val paragraph: ChapterParagraph
    ) : ReaderRow

    data class ChapterEndDivider(
        val chapterId: String,
        val hasNext: Boolean
    ) : ReaderRow
}

@OptIn(ExperimentalMaterial3Api::class, FlowPreview::class)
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
    val prefs by repository.preferences.preferencesFlow.collectAsState(initial = UserPreferences())
    val hasSeenSwipeGuide by repository.preferences.hasSeenReaderSwipeGuideFlow.collectAsState(initial = true)
    val verificationVersion by repository.verificationVersion.collectAsState()
    val palette = readerPaletteFor(prefs.readerTheme)
    val isBookmarked by repository.observeIsBookmarked(bookId).collectAsState(initial = false)

    var bookDetail by remember { mutableStateOf<BookDetail?>(null) }
    var catalogChapters by remember { mutableStateOf<List<ChapterItem>>(emptyList()) }
    var catalogCurrentPage by remember { mutableIntStateOf(1) }
    var catalogTotalPages by remember { mutableIntStateOf(1) }
    var catalogNextUrl by remember { mutableStateOf<String?>(null) }
    var isLoadingMoreCatalog by remember { mutableStateOf(false) }

    var loadedChapters by remember { mutableStateOf<List<ChapterContent>>(emptyList()) }
    var isLoadingInitial by remember { mutableStateOf(true) }
    var isLoadingSubPages by remember { mutableStateOf(false) }
    var isAppendingNext by remember { mutableStateOf(false) }
    var appendNextError by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isChallengeError by remember { mutableStateOf(false) }
    var lastFailedChapterId by remember { mutableStateOf(initialChapterId) }

    var showControls by remember { mutableStateOf(false) }
    var showTocSheet by remember { mutableStateOf(false) }
    var showSwipeGuide by remember { mutableStateOf(false) }
    var guideTriggeredThisSession by remember { mutableStateOf(false) }
    var pendingRestoreOffset by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var chapterLoadJob by remember { mutableStateOf<Job?>(null) }
    var bookDetailJob by remember { mutableStateOf<Job?>(null) }

    var swipeDragPx by remember { mutableFloatStateOf(0f) }
    var isHorizontalSwiping by remember { mutableStateOf(false) }
    var boundaryTip by remember { mutableStateOf<String?>(null) }

    val listState = rememberLazyListState()
    val tocListState = rememberLazyListState()
    val imageAspectRatios = remember { mutableStateMapOf<String, Float>() }

    LaunchedEffect(boundaryTip) {
        if (boundaryTip != null) {
            delay(1800L)
            boundaryTip = null
        }
    }

    LaunchedEffect(hasSeenSwipeGuide, isLoadingInitial, loadedChapters.isNotEmpty()) {
        if (!hasSeenSwipeGuide && !guideTriggeredThisSession && !isLoadingInitial && loadedChapters.isNotEmpty()) {
            delay(350L)
            guideTriggeredThisSession = true
            showSwipeGuide = true
        }
    }

    val dismissSwipeGuide: () -> Unit = {
        showSwipeGuide = false
        scope.launch { repository.preferences.markReaderSwipeGuideSeen() }
    }

    // Auto-hide reader controls as soon as user starts scrolling
    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress && showControls) {
            showControls = false
        }
    }

    // Sync system bars with reader immersion & theme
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

    fun resolveChapterIndex(chapterId: String, chapters: List<ChapterItem>): Int {
        val idx = chapters.indexOfFirst { it.chapterId == chapterId }
        return if (idx >= 0) idx else 0
    }

    fun ensureBookDetailLoadedAsync() {
        if (bookDetail != null || bookDetailJob?.isActive == true) return
        bookDetailJob = scope.launch {
            val detail = runCatching { repository.getBookDetail(bookId, 1) }.getOrNull()
            if (detail != null) {
                bookDetail = detail
                catalogChapters = detail.chapters
                catalogCurrentPage = detail.currentPage
                catalogTotalPages = detail.totalPages
                catalogNextUrl = detail.nextPageUrl
            }
        }
    }

    fun openChapterFresh(targetChapterId: String, restoreOffset: Boolean) {
        chapterLoadJob?.cancel()
        appendNextError = null
        errorMessage = null
        isChallengeError = false
        lastFailedChapterId = targetChapterId

        val inMemory = loadedChapters.firstOrNull {
            it.chapterId == targetChapterId && it.paragraphs.isNotEmpty()
        } ?: repository.getCachedChapterInMemory(targetChapterId)

        if (inMemory != null && inMemory.paragraphs.isNotEmpty()) {
            loadedChapters = listOf(inMemory)
            isLoadingInitial = false
            isLoadingSubPages = false
            chapterLoadJob = scope.launch {
                if (restoreOffset) {
                    val saved = repository.getHistoryForBook(bookId)
                    if (saved != null && saved.lastChapterId == targetChapterId) {
                        val safeIdx = saved.scrollItemIndex.coerceAtLeast(0)
                        pendingRestoreOffset = safeIdx to saved.scrollItemOffset
                    } else {
                        pendingRestoreOffset = null
                        listState.scrollToItem(0, 0)
                    }
                } else {
                    pendingRestoreOffset = null
                    listState.scrollToItem(0, 0)
                }
                ensureBookDetailLoadedAsync()
            }
            return
        }

        chapterLoadJob = scope.launch {
            isLoadingInitial = true
            isLoadingSubPages = false
            if (restoreOffset) {
                val saved = repository.getHistoryForBook(bookId)
                if (saved != null && saved.lastChapterId == targetChapterId) {
                    pendingRestoreOffset = saved.scrollItemIndex to saved.scrollItemOffset
                }
            } else {
                pendingRestoreOffset = null
            }

            val stage1Result = runCatching {
                repository.getChapterFirstPage(targetChapterId)
            }

            stage1Result.onSuccess { stage1 ->
                loadedChapters = listOf(stage1.content)
                isLoadingInitial = false
                if (pendingRestoreOffset == null) {
                    listState.scrollToItem(0, 0)
                }
                ensureBookDetailLoadedAsync()

                if (stage1.remainingPageUrls.isNotEmpty()) {
                    isLoadingSubPages = true
                    runCatching {
                        repository.fetchChapterRemainingPages(
                            chapterId = targetChapterId,
                            activeBaseUrl = stage1.activeBaseUrl,
                            baseContent = stage1.content,
                            remainingPageUrls = stage1.remainingPageUrls
                        )
                    }.onSuccess { fullChapter ->
                        loadedChapters = loadedChapters.map { ch ->
                            if (ch.chapterId == fullChapter.chapterId) fullChapter else ch
                        }
                    }
                    isLoadingSubPages = false
                }
            }.onFailure { err ->
                isChallengeError = err is SiteClient.ChallengeRequiredException ||
                    err.message?.contains("人机验证") == true
                errorMessage = err.message ?: "章节加载失败"
                isLoadingInitial = false
                ensureBookDetailLoadedAsync()
            }
        }
    }

    LaunchedEffect(bookId, initialChapterId) {
        openChapterFresh(initialChapterId, restoreSavedOffset)
    }

    var lastVerifyVersion by remember { mutableIntStateOf(verificationVersion) }
    LaunchedEffect(verificationVersion) {
        if (verificationVersion != lastVerifyVersion) {
            lastVerifyVersion = verificationVersion
            if (loadedChapters.isEmpty() && errorMessage != null) {
                openChapterFresh(lastFailedChapterId, restoreSavedOffset)
            }
        }
    }

    val rows: List<ReaderRow> by remember(loadedChapters, catalogChapters) {
        derivedStateOf {
            buildList {
                loadedChapters.forEachIndexed { listIdx, chapter ->
                    val chIdx = resolveChapterIndex(chapter.chapterId, catalogChapters)
                    add(ReaderRow.ChapterHeader(chapter.chapterId, chapter.title, chIdx))
                    chapter.paragraphs.forEach { para ->
                        add(
                            ReaderRow.ParagraphRow(
                                chapterId = chapter.chapterId,
                                chapterTitle = chapter.title,
                                chapterIndex = chIdx,
                                paragraph = para
                            )
                        )
                    }
                    val hasNext = resolveNextChapterId(chapter, catalogChapters) != null
                    add(ReaderRow.ChapterEndDivider(chapter.chapterId, hasNext || listIdx < loadedChapters.lastIndex))
                }
            }
        }
    }

    // Restore saved scroll offset after initial rows render
    LaunchedEffect(rows.size, pendingRestoreOffset) {
        val target = pendingRestoreOffset
        if (target != null && rows.isNotEmpty()) {
            val safeIndex = target.first.coerceIn(0, rows.lastIndex)
            listState.scrollToItem(safeIndex, target.second)
            pendingRestoreOffset = null
        }
    }

    val activeRowMeta by remember {
        derivedStateOf {
            val firstIdx = listState.firstVisibleItemIndex.coerceIn(0, maxOf(0, rows.lastIndex))
            when (val r = rows.getOrNull(firstIdx)) {
                is ReaderRow.ChapterHeader -> Triple(r.chapterId, r.title, r.chapterIndex)
                is ReaderRow.ParagraphRow -> Triple(r.chapterId, r.chapterTitle, r.chapterIndex)
                is ReaderRow.ChapterEndDivider -> {
                    val ch = loadedChapters.firstOrNull { it.chapterId == r.chapterId }
                    Triple(
                        r.chapterId,
                        ch?.title ?: "",
                        resolveChapterIndex(r.chapterId, catalogChapters)
                    )
                }
                null -> Triple(initialChapterId, loadedChapters.firstOrNull()?.title ?: "", 0)
            }
        }
    }

    val activeChapterProgress by remember {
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

    fun buildProgressSnapshot(): Triple<ChapterContent, Int, Float>? {
        val current = loadedChapters.firstOrNull { it.chapterId == activeRowMeta.first }
            ?: loadedChapters.firstOrNull()
            ?: return null
        val total = maxOf(catalogChapters.size, 1)
        val chIdx = activeRowMeta.third
        val inChapterFraction = activeChapterProgress.third
        val totalPercent = if (catalogChapters.size > 1) {
            ((chIdx + inChapterFraction) / total.toFloat()).coerceIn(0f, 1f)
        } else {
            inChapterFraction
        }
        return Triple(current, chIdx, totalPercent)
    }

    suspend fun persistCurrentProgress() {
        val (current, chIdx, totalPercent) = buildProgressSnapshot() ?: return
        val total = maxOf(catalogChapters.size, 1)
        repository.saveReadingProgress(
            bookId = bookId,
            title = bookDetail?.title ?: current.bookTitle ?: "未知书名",
            author = bookDetail?.author.orEmpty(),
            category = bookDetail?.category.orEmpty(),
            coverUrl = bookDetail?.coverUrl,
            chapterId = current.chapterId,
            chapterTitle = current.title,
            chapterIndex = chIdx,
            totalChapters = total,
            scrollItemIndex = listState.firstVisibleItemIndex,
            scrollItemOffset = listState.firstVisibleItemScrollOffset,
            progressPercent = totalPercent
        )
    }

    // Throttled auto-save progress while scrolling
    LaunchedEffect(rows) {
        if (rows.isEmpty()) return@LaunchedEffect
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .debounce(800L)
            .collect {
                persistCurrentProgress()
            }
    }

    DisposableEffect(Unit) {
        onDispose {
            val snapshot = buildProgressSnapshot()
            if (snapshot != null) {
                val (current, chIdx, totalPercent) = snapshot
                val total = maxOf(catalogChapters.size, 1)
                repository.saveReadingProgressAsync(
                    bookId = bookId,
                    title = bookDetail?.title ?: current.bookTitle ?: "未知书名",
                    author = bookDetail?.author.orEmpty(),
                    category = bookDetail?.category.orEmpty(),
                    coverUrl = bookDetail?.coverUrl,
                    chapterId = current.chapterId,
                    chapterTitle = current.title,
                    chapterIndex = chIdx,
                    totalChapters = total,
                    scrollItemIndex = listState.firstVisibleItemIndex,
                    scrollItemOffset = listState.firstVisibleItemScrollOffset,
                    progressPercent = totalPercent
                )
            }
        }
    }

    // Seamless auto-append next chapter when approaching bottom
    val shouldAppendNext by remember {
        derivedStateOf {
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            rows.isNotEmpty() &&
                !isLoadingInitial &&
                !isAppendingNext &&
                appendNextError == null &&
                lastVisible >= rows.size - 8
        }
    }
    LaunchedEffect(shouldAppendNext, loadedChapters) {
        if (!shouldAppendNext) return@LaunchedEffect
        val tail = loadedChapters.lastOrNull() ?: return@LaunchedEffect
        val nextId = resolveNextChapterId(tail, catalogChapters) ?: return@LaunchedEffect
        if (loadedChapters.any { it.chapterId == nextId }) return@LaunchedEffect

        isAppendingNext = true
        appendNextError = null
        runCatching { repository.getChapterContent(nextId) }
            .onSuccess { nextContent ->
                if (loadedChapters.none { it.chapterId == nextContent.chapterId }) {
                    loadedChapters = loadedChapters + nextContent
                }
            }
            .onFailure { err ->
                appendNextError = err.message ?: "下一章加载失败"
            }
        isAppendingNext = false
    }

    val activeChapter = loadedChapters.firstOrNull { it.chapterId == activeRowMeta.first }
        ?: loadedChapters.firstOrNull()
    val bookDisplayTitle = bookDetail?.title ?: activeChapter?.bookTitle.orEmpty()
    val prevChapterId = activeChapter?.let { ch ->
        resolvePrevChapterId(ch, catalogChapters)
    }
    val nextChapterId = activeChapter?.let { ch ->
        resolveNextChapterId(ch, catalogChapters)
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

    // Quietly prefetch adjacent chapters after current text renders smoothly
    LaunchedEffect(activeChapter?.chapterId, isLoadingInitial, isLoadingSubPages, nextChapterId, prevChapterId) {
        if (isLoadingInitial || isLoadingSubPages || activeChapter == null) return@LaunchedEffect
        delay(450L)
        nextChapterId?.let { repository.prefetchChapter(it) }
        prevChapterId?.let { repository.prefetchChapter(it) }
    }

    val currentPrevIdState = rememberUpdatedState(prevChapterId)
    val currentNextIdState = rememberUpdatedState(nextChapterId)
    val currentShowControlsState = rememberUpdatedState(showControls)
    val currentShowTocState = rememberUpdatedState(showTocSheet)
    val currentShowGuideState = rememberUpdatedState(showSwipeGuide)
    val currentCanSwipeState = rememberUpdatedState(!isLoadingInitial && loadedChapters.isNotEmpty())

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
                                hasPrev = currentPrevIdState.value != null,
                                hasNext = currentNextIdState.value != null
                            )
                        ) {
                            is ChapterSwipeOutcome.Switch -> {
                                when (outcome.direction) {
                                    ChapterSwipeDirection.PREV -> {
                                        currentPrevIdState.value?.let { openChapterFresh(it, false) }
                                    }
                                    ChapterSwipeDirection.NEXT -> {
                                        currentNextIdState.value?.let { openChapterFresh(it, false) }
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
            isLoadingInitial -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(
                            color = palette.secondaryText,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(26.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "正在排版章节...",
                            color = palette.secondaryText,
                            fontSize = 14.sp
                        )
                    }
                }
            }
            errorMessage != null && loadedChapters.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = errorMessage ?: "加载失败",
                            color = palette.text,
                            fontSize = 15.sp
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (isChallengeError || errorMessage?.contains("人机验证") == true) {
                                Button(
                                    onClick = {
                                        val targetBase = if (SourceIds.kindOf(lastFailedChapterId) == SiteSourceKind.PRIMARY_BRANCH) {
                                            prefs.primaryBaseUrl
                                        } else {
                                            prefs.backupBaseUrl
                                        }
                                        repository.requestManualVerification(targetBase)
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = palette.text)
                                ) {
                                    Text("打开网页验证", color = palette.background)
                                }
                                OutlinedButton(onClick = { openChapterFresh(lastFailedChapterId, restoreSavedOffset) }) {
                                    Text("重试", color = palette.text)
                                }
                            } else {
                                Button(
                                    onClick = { openChapterFresh(lastFailedChapterId, restoreSavedOffset) },
                                    colors = ButtonDefaults.buttonColors(containerColor = palette.text)
                                ) {
                                    Text("重试", color = palette.background)
                                }
                                OutlinedButton(onClick = onBack) {
                                    Text("返回", color = palette.text)
                                }
                            }
                        }
                    }
                }
            }
            else -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            translationX = animatedTranslationXState.value
                        }
                ) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentPadding = PaddingValues(
                            start = 22.dp,
                            end = 22.dp,
                            top = 48.dp,
                            bottom = 36.dp
                        )
                    ) {
                        itemsIndexed(
                            items = rows,
                            key = { index, row ->
                                when (row) {
                                    is ReaderRow.ChapterHeader -> "h_${row.chapterId}_$index"
                                    is ReaderRow.ParagraphRow -> "p_${row.chapterId}_$index"
                                    is ReaderRow.ChapterEndDivider -> "d_${row.chapterId}_$index"
                                }
                            }
                        ) { _, row ->
                            when (row) {
                                is ReaderRow.ChapterHeader -> {
                                    val cleanedHeader = SiteParser.cleanChapterTitle(row.title, bookDisplayTitle)
                                    Column(modifier = Modifier.padding(top = 12.dp, bottom = 24.dp)) {
                                        Text(
                                            text = cleanedHeader,
                                            color = palette.text,
                                            fontSize = (prefs.fontSizeSp + 4f).sp,
                                            lineHeight = ((prefs.fontSizeSp + 4f) * 1.35f).sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Spacer(modifier = Modifier.height(10.dp))
                                        Box(
                                            modifier = Modifier
                                                .width(36.dp)
                                                .height(2.dp)
                                                .clip(CircleShape)
                                                .background(palette.divider)
                                        )
                                    }
                                }
                                is ReaderRow.ParagraphRow -> {
                                    ReaderParagraphView(
                                        paragraph = row.paragraph,
                                        palette = palette,
                                        fontSizeSp = prefs.fontSizeSp,
                                        lineHeightMultiplier = prefs.lineHeightMultiplier,
                                        imageAspectRatios = imageAspectRatios
                                    )
                                }
                                is ReaderRow.ChapterEndDivider -> {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 32.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        HorizontalDivider(
                                            thickness = 0.6.dp,
                                            color = palette.divider
                                        )
                                        if (!row.hasNext) {
                                            Spacer(modifier = Modifier.height(14.dp))
                                            Text(
                                                text = "本章已是最新章节",
                                                color = palette.secondaryText,
                                                fontSize = 13.sp
                                            )
                                            Spacer(modifier = Modifier.height(10.dp))
                                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                                TextButton(onClick = onBack) {
                                                    Text("返回书籍详情", color = palette.secondaryText, fontSize = 13.sp)
                                                }
                                                TextButton(
                                                    onClick = {
                                                        scope.launch {
                                                            runCatching { repository.getBookDetail(bookId, 1) }
                                                                .onSuccess { d ->
                                                                    bookDetail = d
                                                                    catalogChapters = d.chapters
                                                                    catalogCurrentPage = d.currentPage
                                                                    catalogTotalPages = d.totalPages
                                                                    catalogNextUrl = d.nextPageUrl
                                                                }
                                                        }
                                                    }
                                                ) {
                                                    Text("检查更新", color = palette.text, fontSize = 13.sp)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (isAppendingNext) {
                            item {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 16.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(
                                        color = palette.secondaryText,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }

                        if (appendNextError != null) {
                            item {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 14.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        text = appendNextError ?: "下一章加载失败",
                                        color = palette.secondaryText,
                                        fontSize = 13.sp
                                    )
                                    TextButton(onClick = { appendNextError = null }) {
                                        Text("点击重试下一章", color = palette.text, fontSize = 13.sp)
                                    }
                                }
                            }
                        }
                    }

                    // Dedicated non-overlapping footer strip (stays allocated to avoid scroll jump)
                    val footerAlpha by animateFloatAsState(
                        targetValue = if (!showControls && activeChapter != null) 1f else 0f,
                        label = "readerFooterAlpha"
                    )
                    val cleanFooterTitle = activeChapter?.let {
                        SiteParser.cleanChapterTitle(it.title, bookDisplayTitle)
                    }.orEmpty()
                    val percentInt = (activeChapterProgress.third * 100f).toInt().coerceIn(0, 100)
                    val progressLabel = if (catalogChapters.size > 1) {
                        "${activeRowMeta.third + 1}/${catalogChapters.size}章 · $percentInt%"
                    } else {
                        "$percentInt%"
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.background)
                            .navigationBarsPadding()
                            .padding(start = 22.dp, end = 22.dp, top = 6.dp, bottom = 8.dp)
                            .alpha(footerAlpha)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (isLoadingSubPages && cleanFooterTitle.isNotEmpty()) {
                                    "$cleanFooterTitle · 正在补全分页"
                                } else {
                                    cleanFooterTitle
                                },
                                color = palette.secondaryText.copy(alpha = 0.72f),
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = if (activeChapter != null) progressLabel else "",
                                color = palette.secondaryText.copy(alpha = 0.72f),
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }
        }

        // Top floating bar
        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn() + slideInVertically { -it },
            exit = fadeOut() + slideOutVertically { -it },
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Surface(
                color = palette.barBackground,
                shadowElevation = 4.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "退出阅读",
                                tint = palette.text
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = activeChapter?.let { SiteParser.cleanChapterTitle(it.title, bookDisplayTitle) } ?: "",
                                color = palette.text,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (bookDisplayTitle.isNotBlank()) {
                                Text(
                                    text = bookDisplayTitle,
                                    color = palette.secondaryText,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        IconButton(
                            onClick = {
                                scope.launch {
                                    val detail = bookDetail
                                    repository.toggleBookmark(
                                        bookId = bookId,
                                        title = detail?.title ?: activeChapter?.bookTitle ?: "书籍 $bookId",
                                        author = detail?.author.orEmpty(),
                                        category = detail?.category.orEmpty(),
                                        coverUrl = detail?.coverUrl,
                                        intro = detail?.intro.orEmpty()
                                    )
                                }
                            }
                        ) {
                            Icon(
                                imageVector = if (isBookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                                contentDescription = "收藏",
                                tint = if (isBookmarked) Color(0xFFB84A44) else palette.text
                            )
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = palette.divider)
                }
            }
        }

        // Bottom minimal floating control sheet (Progress + Theme + Font Size + Line Height + TOC + Prev/Next)
        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn() + slideInVertically { it },
            exit = fadeOut() + slideOutVertically { it },
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Surface(
                color = palette.barBackground,
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                shadowElevation = 12.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    val (chStartIdx, chRowCount, currentFraction) = activeChapterProgress
                    if (chRowCount > 3) {
                        var isDragging by remember { mutableStateOf(false) }
                        var dragFraction by remember { mutableStateOf(currentFraction) }
                        val shownFraction = if (isDragging) dragFraction else currentFraction
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "本章进度",
                                color = palette.secondaryText,
                                fontSize = 12.sp
                            )
                            Slider(
                                value = shownFraction,
                                onValueChange = { value ->
                                    isDragging = true
                                    dragFraction = value
                                },
                                onValueChangeFinished = {
                                    val targetRow = (chStartIdx + ((chRowCount - 1) * dragFraction).toInt())
                                        .coerceIn(0, (rows.lastIndex).coerceAtLeast(0))
                                    isDragging = false
                                    scope.launch {
                                        listState.scrollToItem(targetRow, 0)
                                    }
                                },
                                colors = SliderDefaults.colors(
                                    thumbColor = palette.text,
                                    activeTrackColor = palette.text,
                                    inactiveTrackColor = palette.controlPill
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(28.dp)
                            )
                            Text(
                                text = "${(shownFraction * 100f).toInt()}%",
                                color = palette.secondaryText,
                                fontSize = 12.sp,
                                textAlign = TextAlign.End,
                                modifier = Modifier.width(34.dp)
                            )
                        }
                    }

                    // Theme selector: White, Eye-Care Green, Pure Black
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "阅读背景",
                            color = palette.secondaryText,
                            fontSize = 13.sp
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            ThemeCircleOption(
                                theme = ReaderTheme.WHITE,
                                swatchColor = Color(0xFFFFFFFF),
                                checkTint = Color(0xFF1D1D1F),
                                labelColor = palette.secondaryText,
                                selected = prefs.readerTheme == ReaderTheme.WHITE,
                                borderColor = palette.divider,
                                onClick = { scope.launch { repository.preferences.setReaderTheme(ReaderTheme.WHITE) } }
                            )
                            ThemeCircleOption(
                                theme = ReaderTheme.GREEN,
                                swatchColor = Color(0xFFE5EFE3),
                                checkTint = Color(0xFF1E2E22),
                                labelColor = palette.secondaryText,
                                selected = prefs.readerTheme == ReaderTheme.GREEN,
                                borderColor = palette.divider,
                                onClick = { scope.launch { repository.preferences.setReaderTheme(ReaderTheme.GREEN) } }
                            )
                            ThemeCircleOption(
                                theme = ReaderTheme.BLACK,
                                swatchColor = Color(0xFF000000),
                                checkTint = Color(0xFFFFFFFF),
                                labelColor = palette.secondaryText,
                                selected = prefs.readerTheme == ReaderTheme.BLACK,
                                borderColor = Color(0xFF3A3A3C),
                                onClick = { scope.launch { repository.preferences.setReaderTheme(ReaderTheme.BLACK) } }
                            )
                        }
                    }

                    // Font size + Line height
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            PillActionButton(
                                text = "A-",
                                bg = palette.controlPill,
                                fg = palette.text,
                                enabled = prefs.fontSizeSp > 14f,
                                onClick = {
                                    scope.launch {
                                        repository.preferences.setFontSizeSp(prefs.fontSizeSp - 1f)
                                    }
                                }
                            )
                            Text(
                                text = "${prefs.fontSizeSp.toInt()}",
                                color = palette.secondaryText,
                                fontSize = 13.sp,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.width(26.dp)
                            )
                            PillActionButton(
                                text = "A+",
                                bg = palette.controlPill,
                                fg = palette.text,
                                enabled = prefs.fontSizeSp < 30f,
                                onClick = {
                                    scope.launch {
                                        repository.preferences.setFontSizeSp(prefs.fontSizeSp + 1f)
                                    }
                                }
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            val spacings = listOf(1.55f to "紧凑", 1.75f to "适中", 2.0f to "舒展")
                            spacings.forEach { (mult, label) ->
                                val active = kotlin.math.abs(prefs.lineHeightMultiplier - mult) < 0.1f
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(if (active) palette.text else palette.controlPill)
                                        .clickable {
                                            scope.launch {
                                                repository.preferences.setLineHeightMultiplier(mult)
                                            }
                                        }
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = label,
                                        color = if (active) palette.background else palette.text,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(thickness = 0.5.dp, color = palette.divider)

                    // Prev / TOC / Next
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = {
                                if (prevChapterId != null) {
                                    showControls = false
                                    openChapterFresh(prevChapterId, false)
                                }
                            },
                            enabled = prevChapterId != null
                        ) {
                            Text(
                                text = "上一章",
                                color = if (prevChapterId != null) palette.text else palette.secondaryText.copy(alpha = 0.4f),
                                fontSize = 14.sp
                            )
                        }

                        TextButton(onClick = { showTocSheet = true }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.List,
                                contentDescription = null,
                                tint = palette.text,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "目录",
                                color = palette.text,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }

                        TextButton(
                            onClick = {
                                if (nextChapterId != null) {
                                    showControls = false
                                    openChapterFresh(nextChapterId, false)
                                }
                            },
                            enabled = nextChapterId != null
                        ) {
                            Text(
                                text = "下一章",
                                color = if (nextChapterId != null) palette.text else palette.secondaryText.copy(alpha = 0.4f),
                                fontSize = 14.sp
                            )
                        }
                    }
                }
            }
        }

        // Edge pill feedback during horizontal chapter swipe
        // Swiping right (dx > 0) pulls back to previous chapter on the left edge.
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

        // Swiping left (dx < 0) pulls in next chapter on the right edge.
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

        // Boundary toast pill
        AnimatedVisibility(
            visible = boundaryTip != null,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 44.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = palette.text.copy(alpha = 0.9f),
                shadowElevation = 6.dp
            ) {
                Text(
                    text = boundaryTip.orEmpty(),
                    color = palette.background,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
        }

        // First-time reader gesture guide overlay
        ReaderSwipeGuideOverlay(
            visible = showSwipeGuide,
            palette = palette,
            onDismiss = dismissSwipeGuide
        )
    }

    if (showTocSheet) {
        LaunchedEffect(showTocSheet, activeChapter?.chapterId, catalogChapters.size) {
            val activeIdx = catalogChapters.indexOfFirst { it.chapterId == activeChapter?.chapterId }
            if (activeIdx >= 0) {
                tocListState.scrollToItem((activeIdx - 2).coerceAtLeast(0))
            }
        }
        ModalBottomSheet(
            onDismissRequest = { showTocSheet = false },
            containerColor = palette.barBackground
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
            ) {
                Text(
                    text = "目录 (${catalogChapters.size}章)",
                    color = palette.text,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(bottom = 12.dp)
                )
                LazyColumn(
                    state = tocListState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(420.dp)
                ) {
                    itemsIndexed(catalogChapters, key = { _, ch -> ch.chapterId }) { _, ch ->
                        val isCurrent = ch.chapterId == activeChapter?.chapterId
                        val accentColor = if (palette.isDark) Color.White else Color(0xFFB84A44)
                        Column {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        showTocSheet = false
                                        showControls = false
                                        openChapterFresh(ch.chapterId, false)
                                    }
                                    .padding(vertical = 13.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (isCurrent) {
                                    Box(
                                        modifier = Modifier
                                            .width(3.dp)
                                            .height(16.dp)
                                            .clip(CircleShape)
                                            .background(accentColor)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                }
                                Text(
                                    text = SiteParser.cleanChapterTitle(ch.title, bookDisplayTitle),
                                    color = if (isCurrent) accentColor else palette.text,
                                    fontSize = 15.sp,
                                    fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            HorizontalDivider(thickness = 0.5.dp, color = palette.divider)
                        }
                    }
                    if (catalogNextUrl != null && catalogCurrentPage < catalogTotalPages) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !isLoadingMoreCatalog) {
                                        val nextUrl = catalogNextUrl ?: return@clickable
                                        scope.launch {
                                            isLoadingMoreCatalog = true
                                            runCatching {
                                                repository.getBookDetail(
                                                    bookId,
                                                    catalogCurrentPage + 1,
                                                    nextUrl
                                                )
                                            }.onSuccess { d ->
                                                catalogChapters = (catalogChapters + d.chapters).distinctBy { it.chapterId }
                                                catalogCurrentPage = d.currentPage
                                                catalogTotalPages = d.totalPages
                                                catalogNextUrl = d.nextPageUrl
                                            }
                                            isLoadingMoreCatalog = false
                                        }
                                    }
                                    .padding(vertical = 14.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (isLoadingMoreCatalog) "加载中..." else "加载更多章节 (${catalogCurrentPage + 1}/$catalogTotalPages)",
                                    color = palette.secondaryText,
                                    fontSize = 14.sp
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(20.dp))
            }
        }
    }
}

@Composable
private fun ReaderParagraphView(
    paragraph: ChapterParagraph,
    palette: ReaderPalette,
    fontSizeSp: Float,
    lineHeightMultiplier: Float,
    imageAspectRatios: MutableMap<String, Float>
) {
    val textStyle = TextStyle(
        color = palette.text,
        fontSize = fontSizeSp.sp,
        lineHeight = (fontSizeSp * lineHeightMultiplier).sp,
        letterSpacing = 0.3.sp,
        textAlign = TextAlign.Justify
    )

    if (paragraph.isPlainText) {
        Text(
            text = "\u3000\u3000${paragraph.plainText()}",
            style = textStyle,
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = (fontSizeSp * 0.72f).dp)
        )
        return
    }

    val context = LocalContext.current
    val targetArgb = palette.text.toArgb()
    val inlineContentMap = mutableMapOf<String, InlineTextContent>()

    val annotated = buildAnnotatedString {
        append("\u3000\u3000")
        paragraph.tokens.forEachIndexed { idx, token ->
            when (token) {
                is ParagraphToken.Text -> append(token.text)
                is ParagraphToken.InlineImage -> {
                    val key = "img_${idx}_${token.url.hashCode()}"
                    val hintRatio = if (token.widthHint != null && token.heightHint != null && token.heightHint > 0) {
                        (token.widthHint.toFloat() / token.heightHint.toFloat()).coerceIn(0.6f, 8f)
                    } else {
                        null
                    }
                    val ratio = imageAspectRatios[token.url] ?: hintRatio ?: 1.05f
                    val widthEm = (1.15f * ratio).coerceIn(1.05f, 9f)
                    val heightEm = 1.18f

                    appendInlineContent(id = key, alternateText = token.alt.ifBlank { "□" })
                    inlineContentMap[key] = InlineTextContent(
                        placeholder = Placeholder(
                            width = widthEm.em,
                            height = heightEm.em,
                            placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter
                        )
                    ) {
                        val request = remember(token.url, targetArgb) {
                            ImageRequest.Builder(context)
                                .data(token.url)
                                .transformations(InkTintTransformation(targetArgb))
                                .build()
                        }
                        AsyncImage(
                            model = request,
                            contentDescription = token.alt.ifBlank { "文字" },
                            contentScale = ContentScale.Fit,
                            onSuccess = { state ->
                                val d = state.result.drawable
                                if (d.intrinsicWidth > 0 && d.intrinsicHeight > 0) {
                                    val measuredRatio = (d.intrinsicWidth.toFloat() / d.intrinsicHeight.toFloat())
                                        .coerceIn(0.6f, 8f)
                                    val existing = imageAspectRatios[token.url]
                                    if (existing == null || kotlin.math.abs(existing - measuredRatio) > 0.05f) {
                                        imageAspectRatios[token.url] = measuredRatio
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }
    }

    Text(
        text = annotated,
        inlineContent = inlineContentMap,
        style = textStyle,
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = (fontSizeSp * 0.72f).dp)
    )
}

@Composable
private fun ThemeCircleOption(
    theme: ReaderTheme,
    swatchColor: Color,
    checkTint: Color,
    labelColor: Color,
    selected: Boolean,
    borderColor: Color,
    onClick: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(swatchColor)
                .border(
                    width = if (selected) 2.dp else 1.dp,
                    color = if (selected) Color(0xFFB84A44) else borderColor,
                    shape = CircleShape
                )
                .semantics { contentDescription = theme.label }
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            if (selected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = checkTint,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = theme.label,
            color = labelColor,
            fontSize = 10.sp
        )
    }
}

@Composable
private fun PillActionButton(
    text: String,
    bg: Color,
    fg: Color,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(if (enabled) bg else bg.copy(alpha = 0.55f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = if (enabled) fg else fg.copy(alpha = 0.35f),
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

private fun resolveNextChapterId(current: ChapterContent, catalog: List<ChapterItem>): String? {
    val idx = catalog.indexOfFirst { it.chapterId == current.chapterId }
    if (idx >= 0 && idx + 1 < catalog.size) {
        return catalog[idx + 1].chapterId
    }
    return current.nextChapterId
}

private fun resolvePrevChapterId(current: ChapterContent, catalog: List<ChapterItem>): String? {
    val idx = catalog.indexOfFirst { it.chapterId == current.chapterId }
    if (idx > 0) {
        return catalog[idx - 1].chapterId
    }
    return current.prevChapterId
}

@Composable
private fun ChapterSwipeEdgePill(
    isPrev: Boolean,
    ready: Boolean,
    hasTarget: Boolean,
    targetTitle: String?,
    palette: ReaderPalette
) {
    val accent = Color(0xFFB84A44)
    val bgColor = if (ready && hasTarget) accent else palette.barBackground.copy(alpha = 0.94f)
    val fgColor = if (ready && hasTarget) Color.White else palette.text
    val subColor = if (ready && hasTarget) Color.White.copy(alpha = 0.85f) else palette.secondaryText

    val headline = when {
        !hasTarget && isPrev -> "已是第一章"
        !hasTarget && !isPrev -> "已是最新章节"
        ready && isPrev -> "松手 · 上一章"
        ready && !isPrev -> "松手 · 下一章"
        isPrev -> "右滑 · 上一章"
        else -> "左滑 · 下一章"
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = bgColor,
        shadowElevation = 8.dp,
        modifier = Modifier
            .widthIn(max = 188.dp)
            .border(
                width = if (ready && hasTarget) 0.dp else 0.7.dp,
                color = palette.divider,
                shape = RoundedCornerShape(16.dp)
            )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (isPrev) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = null,
                    tint = fgColor,
                    modifier = Modifier.size(16.dp)
                )
            }
            Column(modifier = Modifier.weight(1f, fill = false)) {
                Text(
                    text = headline,
                    color = fgColor,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
                if (hasTarget && !targetTitle.isNullOrBlank()) {
                    Text(
                        text = targetTitle,
                        color = subColor,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (!isPrev) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                    contentDescription = null,
                    tint = fgColor,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}
