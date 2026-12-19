package com.qingyue.reader.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.qingyue.reader.data.local.UserPreferences
import com.qingyue.reader.data.model.SiteSourceKind
import com.qingyue.reader.data.model.SourceIds
import com.qingyue.reader.data.remote.SiteParser
import com.qingyue.reader.data.repository.BookRepository
import com.qingyue.reader.ui.components.AppleErrorView
import com.qingyue.reader.ui.components.AppleInsetGroupedCard
import com.qingyue.reader.ui.components.AppleLoadingView
import com.qingyue.reader.ui.components.AppleSegmentedControl
import com.qingyue.reader.ui.screens.detail.BookDetailCatalogHeaderRow
import com.qingyue.reader.ui.screens.detail.BookDetailChapterBookmarkRow
import com.qingyue.reader.ui.screens.detail.BookDetailChapterRow
import com.qingyue.reader.ui.screens.detail.BookDetailHeaderCard
import com.qingyue.reader.ui.screens.detail.BookDetailIntroCard
import com.qingyue.reader.ui.screens.detail.BookDetailJumpDialog
import com.qingyue.reader.ui.screens.detail.BookDetailLatestChaptersCard
import com.qingyue.reader.ui.screens.detail.BookDetailRelatedBooksSection
import com.qingyue.reader.ui.screens.detail.BookDetailSegmentPagerBar
import com.qingyue.reader.ui.screens.detail.BookDetailSegmentPillsRow
import com.qingyue.reader.ui.screens.detail.BookDetailTopBar
import com.qingyue.reader.ui.screens.detail.BookDetailViewModel
import com.qingyue.reader.ui.screens.history.FavoritePickerBottomSheet
import com.qingyue.reader.ui.theme.LocalAppleColors
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookDetailScreen(
    bookId: String,
    repository: BookRepository,
    onBack: () -> Unit,
    onStartReading: (bookId: String, chapterId: String, restoreOffset: Boolean) -> Unit,
    onOpenAuthor: (authorId: String?, authorName: String) -> Unit,
    onOpenBook: (String) -> Unit,
    onOpenSettings: () -> Unit
) {
    val colors = LocalAppleColors.current
    val scope = rememberCoroutineScope()
    val detailViewModel: BookDetailViewModel = viewModel(
        key = bookId,
        factory = remember(repository, bookId) { BookDetailViewModel.factory(repository, bookId) }
    )
    val uiState by detailViewModel.uiState.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val segmentRowState = rememberLazyListState()

    val bookmarkEntity by repository.observeBookmark(bookId).collectAsStateWithLifecycle(initialValue = null)
    val isBookmarked = bookmarkEntity != null
    val history by repository.observeHistoryForBook(bookId).collectAsStateWithLifecycle(initialValue = null)
    val readChapterIds by repository.observeReadChapterIds(bookId).collectAsStateWithLifecycle(initialValue = emptySet())
    val cachedChapterIds by repository.observeCachedChapterIds(bookId).collectAsStateWithLifecycle(initialValue = emptySet())
    val offlineDownload by repository.offlineDownload.collectAsStateWithLifecycle()
    val chapterBookmarks by repository.observeChapterBookmarks(bookId).collectAsStateWithLifecycle(initialValue = emptyList())
    val prefs by repository.preferences.preferencesFlow.collectAsStateWithLifecycle(initialValue = UserPreferences())
    val verificationVersion by repository.verificationVersion.collectAsStateWithLifecycle()

    var showJumpDialog by rememberSaveable { mutableStateOf(false) }
    var jumpInput by rememberSaveable { mutableStateOf("") }
    var showFavoriteSheet by rememberSaveable { mutableStateOf(false) }

    val targetBaseUrl = if (SourceIds.kindOf(bookId) == SiteSourceKind.PRIMARY_BRANCH) {
        prefs.primaryBaseUrl
    } else {
        prefs.backupBaseUrl
    }

    LaunchedEffect(bookId) {
        detailViewModel.initialize()
    }

    var lastVerifyVersion by remember { mutableIntStateOf(verificationVersion) }
    LaunchedEffect(verificationVersion) {
        if (verificationVersion != lastVerifyVersion) {
            lastVerifyVersion = verificationVersion
            detailViewModel.onVerificationUpdated()
        }
    }

    val catalogTracker = uiState.catalogTracker
    val orderedPages = remember(catalogTracker.totalPages, uiState.reverseOrder) {
        catalogTracker.orderedPages(uiState.reverseOrder)
    }
    LaunchedEffect(uiState.selectedCatalogPage, orderedPages) {
        val pillIdx = orderedPages.indexOf(uiState.selectedCatalogPage)
        if (pillIdx >= 0 && orderedPages.size > 1) {
            segmentRowState.animateScrollToItem((pillIdx - 1).coerceAtLeast(0))
        }
    }

    val bookmarkedIdSet = remember(chapterBookmarks) {
        chapterBookmarks.mapTo(HashSet()) { it.chapterId }
    }
    val starColor = Color(0xFFD49B38)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        BookDetailTopBar(
            title = uiState.detail?.title,
            hasDetail = uiState.detail != null,
            isBookmarked = isBookmarked,
            isRefreshing = uiState.isRefreshing,
            onBack = onBack,
            onRefresh = { detailViewModel.refresh() },
            onToggleBookmark = { showFavoriteSheet = true }
        )

        when {
            uiState.isLoading -> AppleLoadingView("正在获取目录与简介...")
            uiState.errorMessage != null && uiState.detail == null -> AppleErrorView(
                errorMessage = uiState.errorMessage!!,
                onRetry = { detailViewModel.retryInitial() },
                onOpenSettings = onOpenSettings,
                verifyActionLabel = if (uiState.isChallengeError || uiState.errorMessage?.contains("人机验证") == true) {
                    "打开网页验证"
                } else {
                    null
                },
                onVerifyAction = {
                    repository.requestManualVerification(targetBaseUrl)
                }
            )
            else -> {
                val book = uiState.detail ?: return@Column
                val isMultiPage = catalogTracker.totalPages > 1
                val showLatestCard = isMultiPage && book.latestChapters.isNotEmpty()
                val showSegmentTabs = isMultiPage || chapterBookmarks.isNotEmpty()
                LaunchedEffect(showSegmentTabs, uiState.selectedCatalogTab) {
                    if (!showSegmentTabs && uiState.selectedCatalogTab != 0) {
                        detailViewModel.selectCatalogTab(0)
                    }
                }
                val effectiveCatalogTab = if (showSegmentTabs) uiState.selectedCatalogTab else 0
                val displayedChapters = catalogTracker.chaptersForPage(uiState.selectedCatalogPage, uiState.reverseOrder)
                val primaryChapterId = history?.lastChapterId
                    ?: book.firstChapterId
                    ?: catalogTracker.chapters.firstOrNull()?.chapterId

                val bookOffline = offlineDownload?.takeIf { it.bookId == book.bookId }
                val isCachingThisBook = bookOffline?.isRunning == true
                val hasStatusBanner = uiState.refreshErrorMessage != null || bookOffline?.statusMessage != null

                val chapterStartItemIndex = 1 +
                    (if (hasStatusBanner) 1 else 0) +
                    (if (book.intro.isNotBlank()) 1 else 0) +
                    (if (showLatestCard) 1 else 0) +
                    1 + // directory header
                    (if (showSegmentTabs) 1 else 0) +
                    (if (effectiveCatalogTab == 0 && isMultiPage) 1 else 0)

                LaunchedEffect(uiState.pendingChapterScrollIndex, displayedChapters.size, effectiveCatalogTab) {
                    val localIdx = uiState.pendingChapterScrollIndex ?: return@LaunchedEffect
                    if (effectiveCatalogTab == 0 && displayedChapters.isNotEmpty()) {
                        val safeLocal = localIdx.coerceIn(0, displayedChapters.lastIndex)
                        listState.animateScrollToItem(chapterStartItemIndex + safeLocal)
                        detailViewModel.consumePendingChapterScroll()
                    }
                }

                if (showJumpDialog) {
                    val estPerPage = maxOf(
                        catalogTracker.pageSizeEstimate,
                        catalogTracker.loadedPages[1]?.size ?: 0,
                        20
                    )
                    val estMax = maxOf(catalogTracker.chapters.size, catalogTracker.totalPages * estPerPage)
                    BookDetailJumpDialog(
                        estimatedMax = estMax,
                        jumpInput = jumpInput,
                        onInputChange = { jumpInput = it },
                        onConfirmJump = { num ->
                            showJumpDialog = false
                            detailViewModel.jumpToChapterNumber(num)
                        },
                        onDismiss = { showJumpDialog = false }
                    )
                }

                FavoritePickerBottomSheet(
                    visible = showFavoriteSheet,
                    repository = repository,
                    itemTitle = book.title,
                    itemKindLabel = "书籍",
                    isAlreadyFavorited = isBookmarked,
                    currentFolderId = bookmarkEntity?.folderId,
                    onDismiss = { showFavoriteSheet = false },
                    onConfirmSave = { targetFolderId ->
                        scope.launch {
                            repository.saveBookmark(
                                bookId = book.bookId,
                                title = book.title,
                                author = book.author,
                                category = book.category,
                                coverUrl = book.coverUrl,
                                intro = book.intro,
                                folderId = targetFolderId
                            )
                        }
                    },
                    onRemoveFavorite = {
                        scope.launch {
                            repository.removeBookmark(book.bookId)
                        }
                    }
                )

                PullToRefreshBox(
                    isRefreshing = uiState.isRefreshing,
                    onRefresh = { detailViewModel.refresh() },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .navigationBarsPadding(),
                        contentPadding = PaddingValues(bottom = 28.dp)
                    ) {
                        if (uiState.refreshErrorMessage != null) {
                            item(key = "detail_refresh_error_banner") {
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp, vertical = 6.dp),
                                    color = colors.card,
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = uiState.refreshErrorMessage.orEmpty(),
                                            color = colors.accent,
                                            fontSize = 12.5.sp,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (uiState.isChallengeError || uiState.refreshErrorMessage?.contains("人机验证") == true) {
                                            TextButton(onClick = { repository.requestManualVerification(targetBaseUrl) }) {
                                                Text("去验证", color = colors.accent, fontSize = 12.5.sp)
                                            }
                                        }
                                        TextButton(onClick = { detailViewModel.refresh() }) {
                                            Text("重试", color = colors.accentBlue, fontSize = 12.5.sp)
                                        }
                                        TextButton(onClick = { detailViewModel.clearRefreshError() }) {
                                            Text("关闭", color = colors.secondaryText, fontSize = 12.sp)
                                        }
                                    }
                                }
                            }
                        }

                        if (bookOffline != null) {
                            item(key = "detail_offline_banner") {
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp, vertical = 6.dp),
                                    color = colors.card,
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = bookOffline.statusMessage.orEmpty(),
                                            color = colors.primaryText,
                                            fontSize = 12.5.sp,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (isCachingThisBook) {
                                            TextButton(onClick = { repository.cancelOfflineCache() }) {
                                                Text("取消", color = colors.accent, fontSize = 12.5.sp)
                                            }
                                        } else {
                                            TextButton(onClick = { repository.clearOfflineDownloadStatus() }) {
                                                Text("知道了", color = colors.secondaryText, fontSize = 12.sp)
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        item(key = "detail_header") {
                            BookDetailHeaderCard(
                                book = book,
                                history = history,
                                primaryChapterId = primaryChapterId,
                                isBookmarked = isBookmarked,
                                onOpenAuthor = onOpenAuthor,
                                onStartReading = onStartReading,
                                onToggleBookmark = { showFavoriteSheet = true }
                            )
                        }

                        if (book.intro.isNotBlank()) {
                            item(key = "detail_intro") {
                                BookDetailIntroCard(
                                    intro = book.intro,
                                    expanded = uiState.introExpanded,
                                    onToggleExpand = { detailViewModel.toggleIntroExpanded() }
                                )
                            }
                        }

                        if (showLatestCard) {
                            item(key = "detail_latest_chapters") {
                                BookDetailLatestChaptersCard(
                                    bookTitle = book.title,
                                    updatedAt = book.updatedAt,
                                    latestChapters = book.latestChapters,
                                    onSelectChapter = { chId -> onStartReading(book.bookId, chId, false) }
                                )
                            }
                        }

                        item(key = "detail_catalog_header") {
                            BookDetailCatalogHeaderRow(
                                isMultiPage = isMultiPage,
                                totalPages = catalogTracker.totalPages,
                                displayedCount = displayedChapters.size,
                                reverseOrder = uiState.reverseOrder,
                                isCachingOffline = isCachingThisBook,
                                showCatalogActions = effectiveCatalogTab == 0,
                                onCacheCurrentPage = {
                                    if (isCachingThisBook) {
                                        repository.cancelOfflineCache()
                                    } else {
                                        val targetIds = displayedChapters.map { it.chapterId }
                                        repository.startOfflineCache(
                                            bookId = book.bookId,
                                            bookTitle = book.title,
                                            chapterIds = targetIds
                                        )
                                    }
                                },
                                onShowJumpDialog = {
                                    jumpInput = ""
                                    showJumpDialog = true
                                },
                                onToggleReverse = { detailViewModel.toggleReverseOrder(history?.lastChapterId) }
                            )
                        }

                        if (showSegmentTabs) {
                            item(key = "detail_catalog_tabs") {
                                AppleSegmentedControl(
                                    options = listOf("全部目录", "关键章 (${chapterBookmarks.size})"),
                                    selectedIndex = effectiveCatalogTab,
                                    onSelected = { detailViewModel.selectCatalogTab(it) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp, vertical = 6.dp)
                                )
                            }
                        }

                        if (effectiveCatalogTab == 0) {
                            if (isMultiPage) {
                                item(key = "detail_segment_pills") {
                                    BookDetailSegmentPillsRow(
                                        segmentRowState = segmentRowState,
                                        orderedPages = orderedPages,
                                        selectedCatalogPage = uiState.selectedCatalogPage,
                                        catalogTracker = catalogTracker,
                                        onSelectPage = { page -> detailViewModel.selectCatalogPage(page) }
                                    )
                                }
                            }

                            if (uiState.isLoadingCatalogPage && displayedChapters.isEmpty()) {
                                item(key = "detail_catalog_loading") {
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 20.dp),
                                        color = colors.card,
                                        shape = RoundedCornerShape(14.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 36.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            CircularProgressIndicator(
                                                color = colors.accent,
                                                strokeWidth = 2.dp,
                                                modifier = Modifier.size(24.dp)
                                            )
                                        }
                                    }
                                }
                            } else if (uiState.catalogPageError != null && displayedChapters.isEmpty()) {
                                item(key = "detail_catalog_error") {
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 20.dp),
                                        color = colors.card,
                                        shape = RoundedCornerShape(14.dp)
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 20.dp, vertical = 24.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally
                                        ) {
                                            Text(
                                                text = uiState.catalogPageError.orEmpty(),
                                                color = colors.secondaryText,
                                                fontSize = 13.sp
                                            )
                                            Spacer(modifier = Modifier.height(8.dp))
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                if (uiState.isCatalogPageChallengeError ||
                                                    uiState.catalogPageError?.contains("人机验证") == true
                                                ) {
                                                    TextButton(onClick = { repository.requestManualVerification(targetBaseUrl) }) {
                                                        Text("打开网页验证", color = colors.accent, fontSize = 13.sp)
                                                    }
                                                }
                                                TextButton(
                                                    onClick = {
                                                        detailViewModel.selectCatalogPage(
                                                            page = uiState.selectedCatalogPage,
                                                            forceRetry = true
                                                        )
                                                    }
                                                ) {
                                                    Text("重试本页", color = colors.accentBlue, fontSize = 13.sp)
                                                }
                                            }
                                        }
                                    }
                                }
                            } else {
                                itemsIndexed(
                                    displayedChapters,
                                    key = { idx, ch -> "${uiState.selectedCatalogPage}_${idx}_${ch.chapterId}" }
                                ) { idx, chapter ->
                                    val isLastRead = history?.lastChapterId == chapter.chapterId
                                    val isRead = !isLastRead && chapter.chapterId in readChapterIds
                                    val isCached = chapter.chapterId in cachedChapterIds
                                    val isStarred = chapter.chapterId in bookmarkedIdSet
                                    val cleanTitle = SiteParser.cleanChapterTitle(chapter.title, book.title)
                                    BookDetailChapterRow(
                                        chapter = chapter,
                                        cleanTitle = cleanTitle,
                                        index = idx,
                                        totalCount = displayedChapters.size,
                                        hasBottomPager = isMultiPage,
                                        isLastRead = isLastRead,
                                        isRead = isRead,
                                        isCached = isCached,
                                        isStarred = isStarred,
                                        starColor = starColor,
                                        onOpenChapter = { onStartReading(book.bookId, chapter.chapterId, false) },
                                        onToggleStar = {
                                            val perPage = maxOf(
                                                catalogTracker.pageSizeEstimate,
                                                displayedChapters.size,
                                                1
                                            )
                                            val localPos = if (uiState.reverseOrder) displayedChapters.lastIndex - idx else idx
                                            val approxIndex = catalogTracker.locateChapter(chapter.chapterId)?.globalIndex
                                                ?: ((uiState.selectedCatalogPage - 1) * perPage + localPos)
                                            detailViewModel.toggleChapterBookmark(
                                                chapterId = chapter.chapterId,
                                                cleanTitle = cleanTitle,
                                                approxIndex = approxIndex
                                            )
                                        }
                                    )
                                }

                                if (isMultiPage) {
                                    item(key = "detail_segment_pager") {
                                        BookDetailSegmentPagerBar(
                                            orderedPages = orderedPages,
                                            selectedCatalogPage = uiState.selectedCatalogPage,
                                            catalogTracker = catalogTracker,
                                            onSelectPage = { page -> detailViewModel.selectCatalogPage(page) }
                                        )
                                    }
                                }
                            }
                        } else {
                            if (chapterBookmarks.isEmpty()) {
                                item(key = "detail_bookmarks_empty") {
                                    AppleInsetGroupedCard(modifier = Modifier.padding(horizontal = 20.dp)) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 20.dp, vertical = 28.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = "暂无关键章书签，可在目录右侧或阅读器顶部点星标收藏",
                                                color = colors.secondaryText,
                                                fontSize = 13.sp
                                            )
                                        }
                                    }
                                }
                            } else {
                                itemsIndexed(chapterBookmarks, key = { _, bm -> "bm_${bm.chapterId}" }) { idx, bm ->
                                    BookDetailChapterBookmarkRow(
                                        bookmark = bm,
                                        bookTitle = book.title,
                                        index = idx,
                                        totalCount = chapterBookmarks.size,
                                        starColor = starColor,
                                        onOpenChapter = { onStartReading(book.bookId, bm.chapterId, false) },
                                        onRemove = { detailViewModel.removeChapterBookmark(bm.chapterId) }
                                    )
                                }
                            }
                        }

                        if (book.relatedBooks.isNotEmpty()) {
                            item(key = "detail_related_books") {
                                BookDetailRelatedBooksSection(
                                    relatedBooks = book.relatedBooks,
                                    onOpenBook = onOpenBook
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
