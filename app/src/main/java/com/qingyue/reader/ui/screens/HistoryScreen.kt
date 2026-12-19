package com.qingyue.reader.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.qingyue.reader.data.local.BookmarkEntity
import com.qingyue.reader.data.local.FavoriteAuthorEntity
import com.qingyue.reader.data.local.FavoriteFolderEntity
import com.qingyue.reader.data.local.ReadingHistoryEntity
import com.qingyue.reader.data.model.SiteSourceKind
import com.qingyue.reader.data.remote.SiteParser
import com.qingyue.reader.data.repository.BookRepository
import com.qingyue.reader.ui.components.AppleBookCover
import com.qingyue.reader.ui.components.AppleDivider
import com.qingyue.reader.ui.components.AppleSegmentedControl
import com.qingyue.reader.ui.screens.history.BatchAssignFolderDialog
import com.qingyue.reader.ui.screens.history.BatchDeleteFavoritesDialog
import com.qingyue.reader.ui.screens.history.CollapsibleSectionHeader
import com.qingyue.reader.ui.screens.history.DeleteFolderConfirmDialog
import com.qingyue.reader.ui.screens.history.FavoriteAuthorRow
import com.qingyue.reader.ui.screens.history.FavoriteBookRow
import com.qingyue.reader.ui.screens.history.FavoriteCollectionOrganizer
import com.qingyue.reader.ui.screens.history.FavoriteFolderRow
import com.qingyue.reader.ui.screens.history.FavoriteSelectionActionBar
import com.qingyue.reader.ui.screens.history.FolderDetailHeaderBar
import com.qingyue.reader.ui.screens.history.FolderNameDialog
import com.qingyue.reader.ui.screens.history.FolderSummary
import com.qingyue.reader.ui.screens.history.MoveToFolderDialog
import com.qingyue.reader.ui.theme.LocalAppleColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private sealed interface MoveTarget {
    val label: String
    val currentFolderId: Long?

    data class Book(val bookmark: BookmarkEntity) : MoveTarget {
        override val label: String get() = bookmark.title
        override val currentFolderId: Long? get() = bookmark.folderId
    }

    data class Author(val author: FavoriteAuthorEntity) : MoveTarget {
        override val label: String get() = author.authorName
        override val currentFolderId: Long? get() = author.folderId
    }
}

private sealed interface HistoryBannerNotice {
    val message: String

    data class Info(override val message: String) : HistoryBannerNotice
    data class UndoHistory(
        val entity: ReadingHistoryEntity,
        val readChapters: List<com.qingyue.reader.data.local.ReadChapterEntity> = emptyList()
    ) : HistoryBannerNotice {
        override val message: String get() = "已删除《${entity.title}》的阅读记录"
    }

    data class UndoBook(val entity: BookmarkEntity) : HistoryBannerNotice {
        override val message: String get() = "已取消收藏《${entity.title}》"
    }

    data class UndoAuthor(val entity: FavoriteAuthorEntity) : HistoryBannerNotice {
        override val message: String get() = "已取消收藏作者「${entity.authorName}」"
    }
}

@Composable
fun HistoryScreen(
    repository: BookRepository,
    bottomInsetPadding: Dp,
    scrollToTopSignal: Int = 0,
    onContinueReading: (ReadingHistoryEntity) -> Unit,
    onOpenBook: (String) -> Unit,
    onOpenAuthor: (authorId: String?, authorName: String, sourceKind: SiteSourceKind?) -> Unit
) {
    val colors = LocalAppleColors.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val listState = rememberLazyListState()
    val historyList by repository.observeHistory().collectAsStateWithLifecycle(initialValue = emptyList())
    val bookmarks by repository.observeBookmarks().collectAsStateWithLifecycle(initialValue = emptyList())
    val favoriteAuthors by repository.observeFavoriteAuthors().collectAsStateWithLifecycle(initialValue = emptyList())
    val favoriteFolders by repository.observeFavoriteFolders().collectAsStateWithLifecycle(initialValue = emptyList())

    var selectedTab by rememberSaveable { mutableIntStateOf(0) } // 0: 最近阅读, 1: 收藏
    var activeFolderId by rememberSaveable { mutableStateOf<Long?>(null) }
    var filterQuery by rememberSaveable { mutableStateOf("") }
    var showFilterBar by rememberSaveable { mutableStateOf(false) }

    var isFoldersCollapsed by rememberSaveable { mutableStateOf(false) }
    var isAuthorsCollapsed by rememberSaveable { mutableStateOf(false) }
    var isBooksCollapsed by rememberSaveable { mutableStateOf(false) }
    var isFolderAuthorsCollapsed by rememberSaveable { mutableStateOf(false) }
    var isFolderBooksCollapsed by rememberSaveable { mutableStateOf(false) }

    var isSelectionMode by remember { mutableStateOf(false) }
    var selectedBookIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedAuthorKeys by remember { mutableStateOf<Set<String>>(emptySet()) }

    var showClearDialog by remember { mutableStateOf(false) }
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var renamingFolder by remember { mutableStateOf<FavoriteFolderEntity?>(null) }
    var deletingFolderSummary by remember { mutableStateOf<FolderSummary?>(null) }
    var batchAssignFolder by remember { mutableStateOf<FavoriteFolderEntity?>(null) }
    var movingTarget by remember { mutableStateOf<MoveTarget?>(null) }
    var pendingMoveTargetAfterCreate by remember { mutableStateOf<MoveTarget?>(null) }
    var showBatchMoveDialog by remember { mutableStateOf(false) }
    var showBatchDeleteDialog by remember { mutableStateOf(false) }
    var pendingBatchMoveAfterCreate by remember { mutableStateOf(false) }
    var bannerNotice by remember { mutableStateOf<HistoryBannerNotice?>(null) }

    LaunchedEffect(bannerNotice) {
        val current = bannerNotice ?: return@LaunchedEffect
        val duration = if (current is HistoryBannerNotice.Info) 2800L else 4800L
        delay(duration)
        if (bannerNotice === current) {
            bannerNotice = null
        }
    }

    var lastScrollSignal by remember { mutableIntStateOf(scrollToTopSignal) }
    LaunchedEffect(scrollToTopSignal) {
        if (scrollToTopSignal != lastScrollSignal) {
            lastScrollSignal = scrollToTopSignal
            listState.animateScrollToItem(0)
        }
    }

    fun exitSelectionMode() {
        isSelectionMode = false
        selectedBookIds = emptySet()
        selectedAuthorKeys = emptySet()
        showBatchMoveDialog = false
        showBatchDeleteDialog = false
        pendingBatchMoveAfterCreate = false
    }

    LaunchedEffect(selectedTab, favoriteFolders) {
        if (selectedTab != 1) {
            activeFolderId = null
            exitSelectionMode()
        } else {
            val currentId = activeFolderId
            if (currentId != null && favoriteFolders.none { it.id == currentId }) {
                activeFolderId = null
                exitSelectionMode()
            }
        }
    }

    LaunchedEffect(activeFolderId) {
        exitSelectionMode()
    }

    LaunchedEffect(bookmarks, favoriteAuthors) {
        if (isSelectionMode) {
            val validBookIds = bookmarks.mapTo(HashSet()) { it.bookId }
            val validAuthorKeys = favoriteAuthors.mapTo(HashSet()) { it.authorKey }
            selectedBookIds = selectedBookIds.filterTo(HashSet()) { it in validBookIds }
            selectedAuthorKeys = selectedAuthorKeys.filterTo(HashSet()) { it in validAuthorKeys }
        }
    }

    BackHandler(enabled = selectedTab == 1 && activeFolderId != null) {
        activeFolderId = null
    }
    BackHandler(enabled = selectedTab == 1 && isSelectionMode) {
        exitSelectionMode()
    }

    val normalizedQuery = filterQuery.trim()
    val filteredHistory = remember(historyList, normalizedQuery) {
        if (normalizedQuery.isEmpty()) {
            historyList
        } else {
            historyList.filter { item ->
                item.title.contains(normalizedQuery, ignoreCase = true) ||
                    item.author.contains(normalizedQuery, ignoreCase = true) ||
                    item.lastChapterTitle.contains(normalizedQuery, ignoreCase = true)
            }
        }
    }

    val snapshot = remember(favoriteFolders, favoriteAuthors, bookmarks) {
        FavoriteCollectionOrganizer.organize(
            folders = favoriteFolders,
            authors = favoriteAuthors,
            books = bookmarks
        )
    }
    val openSummary = activeFolderId?.let { id ->
        snapshot.folderSummaries.firstOrNull { it.folder.id == id }
    }
    val openFolderItems = remember(openSummary?.folder?.id, favoriteAuthors, bookmarks) {
        openSummary?.let { summary ->
            FavoriteCollectionOrganizer.itemsInFolder(
                folderId = summary.folder.id,
                authors = favoriteAuthors,
                books = bookmarks
            )
        }
    }

    val displayedFolders = remember(snapshot.folderSummaries, normalizedQuery) {
        if (normalizedQuery.isEmpty()) {
            snapshot.folderSummaries
        } else {
            snapshot.folderSummaries.filter { it.folder.name.contains(normalizedQuery, ignoreCase = true) }
        }
    }
    val displayedRootAuthors = remember(snapshot.unfiledAuthors, favoriteAuthors, normalizedQuery) {
        if (normalizedQuery.isEmpty()) {
            snapshot.unfiledAuthors
        } else {
            favoriteAuthors.filter { it.authorName.contains(normalizedQuery, ignoreCase = true) }
        }
    }
    val displayedRootBooks = remember(snapshot.unfiledBooks, bookmarks, normalizedQuery) {
        if (normalizedQuery.isEmpty()) {
            snapshot.unfiledBooks
        } else {
            bookmarks.filter { bm ->
                bm.title.contains(normalizedQuery, ignoreCase = true) ||
                    bm.author.contains(normalizedQuery, ignoreCase = true) ||
                    bm.category.contains(normalizedQuery, ignoreCase = true)
            }
        }
    }
    val displayedFolderAuthors = remember(openFolderItems?.authors, normalizedQuery) {
        val raw = openFolderItems?.authors.orEmpty()
        if (normalizedQuery.isEmpty()) raw else raw.filter { it.authorName.contains(normalizedQuery, ignoreCase = true) }
    }
    val displayedFolderBooks = remember(openFolderItems?.books, normalizedQuery) {
        val raw = openFolderItems?.books.orEmpty()
        if (normalizedQuery.isEmpty()) {
            raw
        } else {
            raw.filter { bm ->
                bm.title.contains(normalizedQuery, ignoreCase = true) ||
                    bm.author.contains(normalizedQuery, ignoreCase = true) ||
                    bm.category.contains(normalizedQuery, ignoreCase = true)
            }
        }
    }

    val effectiveRootAuthorsCollapsed = isAuthorsCollapsed && normalizedQuery.isEmpty()
    val effectiveRootBooksCollapsed = isBooksCollapsed && normalizedQuery.isEmpty()
    val effectiveFolderAuthorsCollapsed = isFolderAuthorsCollapsed && normalizedQuery.isEmpty()
    val effectiveFolderBooksCollapsed = isFolderBooksCollapsed && normalizedQuery.isEmpty()

    val visibleAuthors = if (openSummary != null) {
        if (effectiveFolderAuthorsCollapsed) emptyList() else displayedFolderAuthors
    } else {
        if (effectiveRootAuthorsCollapsed) emptyList() else displayedRootAuthors
    }
    val visibleBooks = if (openSummary != null) {
        if (effectiveFolderBooksCollapsed) emptyList() else displayedFolderBooks
    } else {
        if (effectiveRootBooksCollapsed) emptyList() else displayedRootBooks
    }
    val visibleAuthorKeys = remember(visibleAuthors) { visibleAuthors.map { it.authorKey } }
    val visibleBookIds = remember(visibleBooks) { visibleBooks.map { it.bookId } }

    // 防止筛选条件变化后残留不可见的已选项导致误删/误移
    LaunchedEffect(visibleBookIds, visibleAuthorKeys, isSelectionMode) {
        if (isSelectionMode) {
            val visBookSet = visibleBookIds.toHashSet()
            val visAuthorSet = visibleAuthorKeys.toHashSet()
            selectedBookIds = selectedBookIds.filterTo(HashSet()) { it in visBookSet }
            selectedAuthorKeys = selectedAuthorKeys.filterTo(HashSet()) { it in visAuthorSet }
        }
    }
    val selectedCount = selectedAuthorKeys.size + selectedBookIds.size
    val allVisibleSelected = FavoriteCollectionOrganizer.isAllSelected(
        selectedAuthorKeys = selectedAuthorKeys,
        selectedBookIds = selectedBookIds,
        visibleAuthorKeys = visibleAuthorKeys,
        visibleBookIds = visibleBookIds
    )
    val existingFolderNames = remember(favoriteFolders) { favoriteFolders.map { it.name } }

    fun toggleBookSelection(bookId: String) {
        selectedBookIds = if (bookId in selectedBookIds) selectedBookIds - bookId else selectedBookIds + bookId
    }

    fun toggleAuthorSelection(authorKey: String) {
        selectedAuthorKeys = if (authorKey in selectedAuthorKeys) {
            selectedAuthorKeys - authorKey
        } else {
            selectedAuthorKeys + authorKey
        }
    }

    fun startSelectionWithBook(bookId: String) {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        isSelectionMode = true
        selectedBookIds = selectedBookIds + bookId
    }

    fun startSelectionWithAuthor(authorKey: String) {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        isSelectionMode = true
        selectedAuthorKeys = selectedAuthorKeys + authorKey
    }

    fun handleDeleteHistory(entity: ReadingHistoryEntity) {
        scope.launch {
            val savedReads = repository.deleteHistory(entity.bookId)
            bannerNotice = HistoryBannerNotice.UndoHistory(entity, savedReads)
        }
    }

    fun handleRemoveBook(bm: BookmarkEntity) {
        scope.launch {
            repository.removeBookmark(bm.bookId)
            bannerNotice = HistoryBannerNotice.UndoBook(bm)
        }
    }

    fun handleRemoveAuthor(fa: FavoriteAuthorEntity) {
        scope.launch {
            repository.removeFavoriteAuthor(fa.authorKey)
            bannerNotice = HistoryBannerNotice.UndoAuthor(fa)
        }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("清空阅读历史？") },
            text = { Text("清空后将不再保留最近阅读章节、已读标记和本地简介缓存记录。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearDialog = false
                        scope.launch {
                            repository.clearHistory()
                            bannerNotice = HistoryBannerNotice.Info("已清空全部阅读历史")
                        }
                    }
                ) {
                    Text("清空", color = colors.accent)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text("取消")
                }
            }
        )
    }

    if (showCreateFolderDialog) {
        val pendingSingleTarget = pendingMoveTargetAfterCreate
        val pendingBatch = pendingBatchMoveAfterCreate
        val isMovingAfterCreate = pendingSingleTarget != null || pendingBatch
        FolderNameDialog(
            title = if (isMovingAfterCreate) "新建文件夹并移入" else "新建收藏文件夹",
            initialName = "",
            confirmLabel = if (isMovingAfterCreate) "创建并移入" else "创建",
            existingNames = existingFolderNames,
            onDismiss = {
                showCreateFolderDialog = false
                pendingMoveTargetAfterCreate = null
                pendingBatchMoveAfterCreate = false
            },
            onConfirm = { newName ->
                showCreateFolderDialog = false
                val targetToMove = pendingMoveTargetAfterCreate
                val moveBatch = pendingBatchMoveAfterCreate
                pendingMoveTargetAfterCreate = null
                pendingBatchMoveAfterCreate = false
                val booksSnapshot = selectedBookIds.toList()
                val authorsSnapshot = selectedAuthorKeys.toList()
                scope.launch {
                    repository.createFavoriteFolder(newName)
                        .onSuccess { createdId ->
                            if (moveBatch) {
                                repository.assignItemsToFolder(createdId, booksSnapshot, authorsSnapshot)
                                exitSelectionMode()
                            } else if (targetToMove != null) {
                                when (targetToMove) {
                                    is MoveTarget.Book -> repository.moveBookmarkToFolder(targetToMove.bookmark.bookId, createdId)
                                    is MoveTarget.Author -> repository.moveAuthorToFolder(targetToMove.author.authorKey, createdId)
                                }
                            }
                        }
                        .onFailure { err ->
                            bannerNotice = HistoryBannerNotice.Info(err.message ?: "新建文件夹失败")
                        }
                }
            }
        )
    }

    renamingFolder?.let { folder ->
        FolderNameDialog(
            title = "重命名文件夹",
            initialName = folder.name,
            confirmLabel = "保存",
            existingNames = existingFolderNames,
            ignoreName = folder.name,
            onDismiss = { renamingFolder = null },
            onConfirm = { newName ->
                renamingFolder = null
                scope.launch {
                    repository.renameFavoriteFolder(folder.id, newName)
                        .onFailure { err ->
                            bannerNotice = HistoryBannerNotice.Info(err.message ?: "重命名失败")
                        }
                }
            }
        )
    }

    deletingFolderSummary?.let { summary ->
        DeleteFolderConfirmDialog(
            folderName = summary.folder.name,
            itemCount = summary.totalCount,
            onDismiss = { deletingFolderSummary = null },
            onConfirm = {
                deletingFolderSummary = null
                if (activeFolderId == summary.folder.id) {
                    activeFolderId = null
                }
                scope.launch { repository.deleteFavoriteFolder(summary.folder.id) }
            }
        )
    }

    batchAssignFolder?.let { folder ->
        BatchAssignFolderDialog(
            folderName = folder.name,
            folderId = folder.id,
            allFolders = favoriteFolders,
            allAuthors = favoriteAuthors,
            allBooks = bookmarks,
            onDismiss = { batchAssignFolder = null },
            onConfirm = { bookIds, authorKeys ->
                batchAssignFolder = null
                scope.launch { repository.assignItemsToFolder(folder.id, bookIds, authorKeys) }
            }
        )
    }

    movingTarget?.let { target ->
        MoveToFolderDialog(
            itemLabel = target.label,
            currentFolderId = target.currentFolderId,
            folders = snapshot.folderSummaries,
            showMoveToDefaultOption = target.currentFolderId != null,
            onDismiss = { movingTarget = null },
            onSelectFolder = { destinationId ->
                movingTarget = null
                scope.launch {
                    when (target) {
                        is MoveTarget.Book -> repository.moveBookmarkToFolder(target.bookmark.bookId, destinationId)
                        is MoveTarget.Author -> repository.moveAuthorToFolder(target.author.authorKey, destinationId)
                    }
                }
            },
            onCreateNewAndMove = {
                pendingMoveTargetAfterCreate = target
                movingTarget = null
                showCreateFolderDialog = true
            }
        )
    }

    if (showBatchMoveDialog) {
        val summaryText = FavoriteCollectionOrganizer.buildBatchSelectionSummary(
            authorCount = selectedAuthorKeys.size,
            bookCount = selectedBookIds.size
        )
        val hasSelectedFiledItem = selectedBookIds.any { id ->
            bookmarks.firstOrNull { it.bookId == id }?.folderId != null
        } || selectedAuthorKeys.any { key ->
            favoriteAuthors.firstOrNull { it.authorKey == key }?.folderId != null
        }
        MoveToFolderDialog(
            itemLabel = "已选 $summaryText",
            currentFolderId = openSummary?.folder?.id,
            folders = snapshot.folderSummaries,
            showMoveToDefaultOption = openSummary != null || hasSelectedFiledItem,
            onDismiss = { showBatchMoveDialog = false },
            onSelectFolder = { destinationId ->
                showBatchMoveDialog = false
                val booksSnapshot = selectedBookIds.toList()
                val authorsSnapshot = selectedAuthorKeys.toList()
                scope.launch {
                    repository.assignItemsToFolder(destinationId, booksSnapshot, authorsSnapshot)
                    exitSelectionMode()
                }
            },
            onCreateNewAndMove = {
                showBatchMoveDialog = false
                pendingBatchMoveAfterCreate = true
                showCreateFolderDialog = true
            }
        )
    }

    if (showBatchDeleteDialog) {
        val summaryText = FavoriteCollectionOrganizer.buildBatchSelectionSummary(
            authorCount = selectedAuthorKeys.size,
            bookCount = selectedBookIds.size
        )
        BatchDeleteFavoritesDialog(
            summaryText = summaryText,
            totalCount = selectedCount,
            onDismiss = { showBatchDeleteDialog = false },
            onConfirm = {
                showBatchDeleteDialog = false
                val booksSnapshot = selectedBookIds.toList()
                val authorsSnapshot = selectedAuthorKeys.toList()
                scope.launch {
                    repository.removeFavoritesBatch(booksSnapshot, authorsSnapshot)
                    exitSelectionMode()
                }
            }
        )
    }

    val effectiveBottomPadding = if (selectedTab == 1 && isSelectionMode) {
        bottomInsetPadding + 88.dp
    } else {
        bottomInsetPadding + 24.dp
    }
    val hasSearchableContent = if (selectedTab == 0) {
        historyList.isNotEmpty()
    } else {
        bookmarks.isNotEmpty() || favoriteAuthors.isNotEmpty() || favoriteFolders.isNotEmpty()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 20.dp,
                end = 20.dp,
                top = 16.dp,
                bottom = effectiveBottomPadding
            )
        ) {
            item(key = "history_top_header") {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "足迹",
                                style = MaterialTheme.typography.displaySmall,
                                color = colors.primaryText
                            )
                            if (selectedTab == 1 && isSelectionMode) {
                                Text(
                                    text = "已选 $selectedCount 项",
                                    color = colors.accent,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (hasSearchableContent && !(selectedTab == 1 && isSelectionMode)) {
                                IconButton(
                                    onClick = {
                                        showFilterBar = !showFilterBar
                                        if (!showFilterBar) filterQuery = ""
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Search,
                                        contentDescription = "筛选本地记录",
                                        tint = if (showFilterBar || normalizedQuery.isNotEmpty()) colors.accent else colors.secondaryText
                                    )
                                }
                            }
                            if (selectedTab == 0 && historyList.isNotEmpty()) {
                                IconButton(onClick = { showClearDialog = true }) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "清空历史",
                                        tint = colors.secondaryText
                                    )
                                }
                            } else if (selectedTab == 1 && isSelectionMode) {
                                Surface(
                                    shape = CircleShape,
                                    color = colors.pillFill,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable {
                                            if (allVisibleSelected) {
                                                selectedAuthorKeys = emptySet()
                                                selectedBookIds = emptySet()
                                            } else {
                                                selectedAuthorKeys = visibleAuthorKeys.toSet()
                                                selectedBookIds = visibleBookIds.toSet()
                                            }
                                        }
                                ) {
                                    Text(
                                        text = if (allVisibleSelected) "取消全选" else "全选",
                                        color = colors.primaryText,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(4.dp))
                                Surface(
                                    shape = CircleShape,
                                    color = colors.accent,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable { exitSelectionMode() }
                                ) {
                                    Text(
                                        text = "完成",
                                        color = Color.White,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                    )
                                }
                            } else if (selectedTab == 1 && activeFolderId == null) {
                                Surface(
                                    shape = CircleShape,
                                    color = colors.pillFill,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable {
                                            pendingMoveTargetAfterCreate = null
                                            pendingBatchMoveAfterCreate = false
                                            showCreateFolderDialog = true
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.CreateNewFolder,
                                            contentDescription = null,
                                            tint = colors.primaryText,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Text(
                                            text = "新建文件夹",
                                            color = colors.primaryText,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    AppleSegmentedControl(
                        options = listOf("最近阅读 (${historyList.size})", "收藏 (${bookmarks.size + favoriteAuthors.size})"),
                        selectedIndex = selectedTab,
                        onSelected = { selectedTab = it },
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (showFilterBar && hasSearchableContent && !(selectedTab == 1 && isSelectionMode)) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = colors.pillFill,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = null,
                                    tint = colors.tertiaryText,
                                    modifier = Modifier.size(17.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Box(modifier = Modifier.weight(1f)) {
                                    if (filterQuery.isEmpty()) {
                                        Text(
                                            text = if (selectedTab == 0) "筛选最近阅读的书名或作者..." else "筛选收藏书籍、作者或文件夹...",
                                            color = colors.tertiaryText,
                                            fontSize = 13.5.sp
                                        )
                                    }
                                    BasicTextField(
                                        value = filterQuery,
                                        onValueChange = { filterQuery = it },
                                        singleLine = true,
                                        textStyle = TextStyle(color = colors.primaryText, fontSize = 14.sp),
                                        cursorBrush = SolidColor(colors.accent),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                if (filterQuery.isNotEmpty()) {
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .clickable { filterQuery = "" },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "清除筛选",
                                            tint = colors.secondaryText,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                }
            }

            if (selectedTab == 0) {
                historyRecentListItems(
                    historyList = filteredHistory,
                    isFilteredEmpty = historyList.isNotEmpty() && filteredHistory.isEmpty(),
                    onContinueReading = onContinueReading,
                    onOpenBook = onOpenBook,
                    onDeleteHistory = ::handleDeleteHistory
                )
            } else if (openSummary != null && openFolderItems != null) {
                folderDetailListItems(
                    summary = openSummary,
                    authors = displayedFolderAuthors,
                    books = displayedFolderBooks,
                    isFilteredEmpty = (openFolderItems.authors.isNotEmpty() || openFolderItems.books.isNotEmpty()) &&
                        displayedFolderAuthors.isEmpty() && displayedFolderBooks.isEmpty(),
                    selectionMode = isSelectionMode,
                    selectedAuthorKeys = selectedAuthorKeys,
                    selectedBookIds = selectedBookIds,
                    isAuthorsCollapsed = effectiveFolderAuthorsCollapsed,
                    isBooksCollapsed = effectiveFolderBooksCollapsed,
                    onToggleAuthors = { isFolderAuthorsCollapsed = !isFolderAuthorsCollapsed },
                    onToggleBooks = { isFolderBooksCollapsed = !isFolderBooksCollapsed },
                    onBack = { activeFolderId = null },
                    onAddItems = { batchAssignFolder = openSummary.folder },
                    onRenameFolder = { renamingFolder = openSummary.folder },
                    onDeleteFolder = { deletingFolderSummary = openSummary },
                    onAuthorClick = { fa ->
                        if (isSelectionMode) {
                            toggleAuthorSelection(fa.authorKey)
                        } else {
                            onOpenAuthor(fa.authorId, fa.authorName, SiteSourceKind.fromId(fa.sourceKind))
                        }
                    },
                    onAuthorLongClick = { fa -> startSelectionWithAuthor(fa.authorKey) },
                    onMoveAuthor = { movingTarget = MoveTarget.Author(it) },
                    onRemoveAuthor = ::handleRemoveAuthor,
                    onBookClick = { bm ->
                        if (isSelectionMode) {
                            toggleBookSelection(bm.bookId)
                        } else {
                            onOpenBook(bm.bookId)
                        }
                    },
                    onBookLongClick = { bm -> startSelectionWithBook(bm.bookId) },
                    onMoveBook = { movingTarget = MoveTarget.Book(it) },
                    onRemoveBook = ::handleRemoveBook
                )
            } else {
                favoritesRootListItems(
                    folders = displayedFolders,
                    authors = displayedRootAuthors,
                    books = displayedRootBooks,
                    filedAuthorCount = if (normalizedQuery.isEmpty()) snapshot.filedAuthorCount else 0,
                    filedBookCount = if (normalizedQuery.isEmpty()) snapshot.filedBookCount else 0,
                    totalFavoriteCount = snapshot.totalAuthorCount + snapshot.totalBookCount + snapshot.folderSummaries.size,
                    isFiltering = normalizedQuery.isNotEmpty(),
                    selectionMode = isSelectionMode,
                    selectedAuthorKeys = selectedAuthorKeys,
                    selectedBookIds = selectedBookIds,
                    isFoldersCollapsed = isFoldersCollapsed && normalizedQuery.isEmpty(),
                    isAuthorsCollapsed = effectiveRootAuthorsCollapsed,
                    isBooksCollapsed = effectiveRootBooksCollapsed,
                    onToggleFolders = { isFoldersCollapsed = !isFoldersCollapsed },
                    onToggleAuthors = { isAuthorsCollapsed = !isAuthorsCollapsed },
                    onToggleBooks = { isBooksCollapsed = !isBooksCollapsed },
                    onOpenFolder = { activeFolderId = it },
                    onBatchAddFolder = { batchAssignFolder = it },
                    onRenameFolder = { renamingFolder = it },
                    onDeleteFolder = { deletingFolderSummary = it },
                    onAuthorClick = { fa ->
                        if (isSelectionMode) {
                            toggleAuthorSelection(fa.authorKey)
                        } else {
                            onOpenAuthor(fa.authorId, fa.authorName, SiteSourceKind.fromId(fa.sourceKind))
                        }
                    },
                    onAuthorLongClick = { fa -> startSelectionWithAuthor(fa.authorKey) },
                    onMoveAuthor = { movingTarget = MoveTarget.Author(it) },
                    onRemoveAuthor = ::handleRemoveAuthor,
                    onBookClick = { bm ->
                        if (isSelectionMode) {
                            toggleBookSelection(bm.bookId)
                        } else {
                            onOpenBook(bm.bookId)
                        }
                    },
                    onBookLongClick = { bm -> startSelectionWithBook(bm.bookId) },
                    onMoveBook = { movingTarget = MoveTarget.Book(it) },
                    onRemoveBook = ::handleRemoveBook
                )
            }
        }

        AnimatedVisibility(
            visible = selectedTab == 1 && isSelectionMode,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = bottomInsetPadding + 10.dp)
        ) {
            FavoriteSelectionActionBar(
                selectedCount = selectedCount,
                moveActionLabel = if (openSummary != null) "移动至..." else "移入文件夹",
                onMoveToFolder = {
                    if (selectedCount > 0) {
                        showBatchMoveDialog = true
                    }
                },
                onBatchDelete = {
                    if (selectedCount > 0) {
                        showBatchDeleteDialog = true
                    }
                }
            )
        }

        AnimatedVisibility(
            visible = bannerNotice != null && !(selectedTab == 1 && isSelectionMode),
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(start = 20.dp, end = 20.dp, bottom = bottomInsetPadding + 14.dp)
        ) {
            val currentNotice = bannerNotice
            if (currentNotice != null) {
                Surface(
                    shape = CircleShape,
                    color = colors.primaryText.copy(alpha = 0.94f),
                    shadowElevation = 6.dp
                ) {
                    Row(
                        modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = currentNotice.message,
                            color = colors.card,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (currentNotice !is HistoryBannerNotice.Info) {
                            TextButton(
                                onClick = {
                                    val undoTarget = currentNotice
                                    bannerNotice = null
                                    scope.launch {
                                        when (undoTarget) {
                                            is HistoryBannerNotice.UndoHistory ->
                                                repository.restoreHistory(undoTarget.entity, undoTarget.readChapters)
                                            is HistoryBannerNotice.UndoBook -> repository.restoreBookmark(undoTarget.entity)
                                            is HistoryBannerNotice.UndoAuthor -> repository.restoreFavoriteAuthor(undoTarget.entity)
                                            is HistoryBannerNotice.Info -> Unit
                                        }
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "撤销",
                                    color = Color(0xFFFF9F9A),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        } else {
                            Spacer(modifier = Modifier.width(6.dp))
                        }
                    }
                }
            }
        }
    }
}

private fun groupedCardShape(index: Int, totalCount: Int): RoundedCornerShape = when {
    totalCount <= 1 -> RoundedCornerShape(14.dp)
    index == 0 -> RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp)
    index == totalCount - 1 -> RoundedCornerShape(bottomStart = 14.dp, bottomEnd = 14.dp)
    else -> RoundedCornerShape(0.dp)
}

private fun LazyListScope.historyRecentListItems(
    historyList: List<ReadingHistoryEntity>,
    isFilteredEmpty: Boolean,
    onContinueReading: (ReadingHistoryEntity) -> Unit,
    onOpenBook: (String) -> Unit,
    onDeleteHistory: (ReadingHistoryEntity) -> Unit
) {
    if (historyList.isEmpty()) {
        item(key = "history_empty") {
            val colors = LocalAppleColors.current
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 84.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = null,
                        tint = colors.tertiaryText,
                        modifier = Modifier.size(40.dp)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = if (isFilteredEmpty) "没有匹配的阅读记录" else "还没有阅读足迹，去发现页挑一篇读吧",
                        color = colors.secondaryText,
                        fontSize = 14.sp
                    )
                }
            }
        }
        return
    }

    itemsIndexed(historyList, key = { _, item -> "hist_${item.bookId}" }) { idx, item ->
        val colors = LocalAppleColors.current
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = colors.card,
            shape = groupedCardShape(idx, historyList.size)
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onContinueReading(item) }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AppleBookCover(
                        bookId = item.bookId,
                        title = item.title,
                        author = item.author,
                        coverUrl = item.coverUrl,
                        modifier = Modifier
                            .width(50.dp)
                            .height(68.dp)
                            .clickable { onOpenBook(item.bookId) },
                        cornerRadius = 7.dp
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.title,
                            color = colors.primaryText,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = SiteParser.cleanChapterTitle(item.lastChapterTitle, item.title),
                            color = colors.secondaryText,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            LinearProgressIndicator(
                                progress = { item.progressPercent.coerceIn(0.03f, 1f) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(3.dp)
                                    .clip(RoundedCornerShape(2.dp)),
                                color = colors.accent,
                                trackColor = colors.pillFill,
                                drawStopIndicator = {}
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "${(item.progressPercent * 100f).toInt().coerceIn(0, 100)}% · ${formatRelativeTime(item.lastReadAt)}",
                                color = colors.tertiaryText,
                                fontSize = 11.sp
                            )
                        }
                    }
                    IconButton(onClick = { onOpenBook(item.bookId) }) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = "书籍详情",
                            tint = colors.accentBlue.copy(alpha = 0.8f),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(onClick = { onDeleteHistory(item) }) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "删除记录",
                            tint = colors.tertiaryText,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                if (idx < historyList.lastIndex) {
                    AppleDivider(indent = 76.dp)
                }
            }
        }
    }
}

private fun LazyListScope.favoritesRootListItems(
    folders: List<FolderSummary>,
    authors: List<FavoriteAuthorEntity>,
    books: List<BookmarkEntity>,
    filedAuthorCount: Int,
    filedBookCount: Int,
    totalFavoriteCount: Int,
    isFiltering: Boolean,
    selectionMode: Boolean,
    selectedAuthorKeys: Set<String>,
    selectedBookIds: Set<String>,
    isFoldersCollapsed: Boolean,
    isAuthorsCollapsed: Boolean,
    isBooksCollapsed: Boolean,
    onToggleFolders: () -> Unit,
    onToggleAuthors: () -> Unit,
    onToggleBooks: () -> Unit,
    onOpenFolder: (Long) -> Unit,
    onBatchAddFolder: (FavoriteFolderEntity) -> Unit,
    onRenameFolder: (FavoriteFolderEntity) -> Unit,
    onDeleteFolder: (FolderSummary) -> Unit,
    onAuthorClick: (FavoriteAuthorEntity) -> Unit,
    onAuthorLongClick: (FavoriteAuthorEntity) -> Unit,
    onMoveAuthor: (FavoriteAuthorEntity) -> Unit,
    onRemoveAuthor: (FavoriteAuthorEntity) -> Unit,
    onBookClick: (BookmarkEntity) -> Unit,
    onBookLongClick: (BookmarkEntity) -> Unit,
    onMoveBook: (BookmarkEntity) -> Unit,
    onRemoveBook: (BookmarkEntity) -> Unit
) {
    if (totalFavoriteCount == 0 || (isFiltering && folders.isEmpty() && authors.isEmpty() && books.isEmpty())) {
        item(key = "fav_empty") {
            val colors = LocalAppleColors.current
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 84.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Rounded.BookmarkBorder,
                        contentDescription = null,
                        tint = colors.tertiaryText,
                        modifier = Modifier.size(40.dp)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = if (isFiltering) {
                            "没有匹配的收藏书籍、作者或文件夹"
                        } else {
                            "暂无收藏书籍或作者，可在详情页、阅读时或作者作品集点击收藏"
                        },
                        color = colors.secondaryText,
                        fontSize = 14.sp
                    )
                }
            }
        }
        return
    }

    if (folders.isNotEmpty()) {
        item(key = "fav_folders_header") {
            CollapsibleSectionHeader(
                title = "文件夹 (${folders.size})",
                collapsed = isFoldersCollapsed,
                onToggle = onToggleFolders
            )
        }
        if (!isFoldersCollapsed) {
            itemsIndexed(folders, key = { _, s -> "folder_${s.folder.id}" }) { idx, summary ->
                val colors = LocalAppleColors.current
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = colors.card,
                    shape = groupedCardShape(idx, folders.size)
                ) {
                    Column {
                        FavoriteFolderRow(
                            summary = summary,
                            enabled = !selectionMode,
                            onClick = { onOpenFolder(summary.folder.id) },
                            onBatchAdd = { onBatchAddFolder(summary.folder) },
                            onRename = { onRenameFolder(summary.folder) },
                            onDelete = { onDeleteFolder(summary) }
                        )
                        if (idx < folders.lastIndex) {
                            AppleDivider(indent = 66.dp)
                        }
                    }
                }
            }
        }
    }

    if (authors.isNotEmpty()) {
        if (folders.isNotEmpty()) {
            item(key = "fav_authors_spacer") {
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
        item(key = "fav_authors_header") {
            val hint = if (filedAuthorCount > 0) "文件夹中 $filedAuthorCount 位" else null
            CollapsibleSectionHeader(
                title = "收藏作者 (${authors.size})",
                collapsed = isAuthorsCollapsed,
                onToggle = onToggleAuthors,
                subtitle = hint
            )
        }
        if (!isAuthorsCollapsed) {
            itemsIndexed(authors, key = { _, fa -> "root_author_${fa.authorKey}" }) { idx, fa ->
                val colors = LocalAppleColors.current
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = colors.card,
                    shape = groupedCardShape(idx, authors.size)
                ) {
                    Column {
                        FavoriteAuthorRow(
                            author = fa,
                            selectionMode = selectionMode,
                            selected = fa.authorKey in selectedAuthorKeys,
                            onOpenAuthor = { onAuthorClick(fa) },
                            onLongClick = { onAuthorLongClick(fa) },
                            onMoveToFolder = { onMoveAuthor(fa) },
                            onRemove = { onRemoveAuthor(fa) }
                        )
                        if (idx < authors.lastIndex) {
                            AppleDivider(indent = if (selectionMode) 102.dp else 68.dp)
                        }
                    }
                }
            }
        }
    }

    if (books.isNotEmpty()) {
        if (folders.isNotEmpty() || authors.isNotEmpty()) {
            item(key = "fav_books_spacer") {
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
        item(key = "fav_books_header") {
            val hint = if (filedBookCount > 0) "文件夹中 $filedBookCount 本" else null
            CollapsibleSectionHeader(
                title = "收藏书籍 (${books.size})",
                collapsed = isBooksCollapsed,
                onToggle = onToggleBooks,
                subtitle = hint
            )
        }
        if (!isBooksCollapsed) {
            itemsIndexed(books, key = { _, bm -> "root_book_${bm.bookId}" }) { idx, bm ->
                val colors = LocalAppleColors.current
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = colors.card,
                    shape = groupedCardShape(idx, books.size)
                ) {
                    Column {
                        FavoriteBookRow(
                            bookmark = bm,
                            selectionMode = selectionMode,
                            selected = bm.bookId in selectedBookIds,
                            onOpenBook = { onBookClick(bm) },
                            onLongClick = { onBookLongClick(bm) },
                            onMoveToFolder = { onMoveBook(bm) },
                            onRemove = { onRemoveBook(bm) }
                        )
                        if (idx < books.lastIndex) {
                            AppleDivider(indent = if (selectionMode) 110.dp else 76.dp)
                        }
                    }
                }
            }
        }
    }

    if (!isFiltering && folders.isNotEmpty() && authors.isEmpty() && books.isEmpty() && (filedAuthorCount > 0 || filedBookCount > 0)) {
        item(key = "all_filed_hint") {
            val colors = LocalAppleColors.current
            Text(
                text = "全部收藏均已归入文件夹",
                color = colors.tertiaryText,
                fontSize = 12.sp,
                modifier = Modifier.padding(start = 6.dp, top = 14.dp)
            )
        }
    }
}

private fun LazyListScope.folderDetailListItems(
    summary: FolderSummary,
    authors: List<FavoriteAuthorEntity>,
    books: List<BookmarkEntity>,
    isFilteredEmpty: Boolean,
    selectionMode: Boolean,
    selectedAuthorKeys: Set<String>,
    selectedBookIds: Set<String>,
    isAuthorsCollapsed: Boolean,
    isBooksCollapsed: Boolean,
    onToggleAuthors: () -> Unit,
    onToggleBooks: () -> Unit,
    onBack: () -> Unit,
    onAddItems: () -> Unit,
    onRenameFolder: () -> Unit,
    onDeleteFolder: () -> Unit,
    onAuthorClick: (FavoriteAuthorEntity) -> Unit,
    onAuthorLongClick: (FavoriteAuthorEntity) -> Unit,
    onMoveAuthor: (FavoriteAuthorEntity) -> Unit,
    onRemoveAuthor: (FavoriteAuthorEntity) -> Unit,
    onBookClick: (BookmarkEntity) -> Unit,
    onBookLongClick: (BookmarkEntity) -> Unit,
    onMoveBook: (BookmarkEntity) -> Unit,
    onRemoveBook: (BookmarkEntity) -> Unit
) {
    item(key = "folder_detail_header_${summary.folder.id}") {
        FolderDetailHeaderBar(
            folderName = summary.folder.name,
            authorCount = summary.authorCount,
            bookCount = summary.bookCount,
            selectionMode = selectionMode,
            onBack = onBack,
            onAddItems = onAddItems,
            onRename = onRenameFolder,
            onDelete = onDeleteFolder
        )
        Spacer(modifier = Modifier.height(10.dp))
    }

    if (authors.isEmpty() && books.isEmpty()) {
        item(key = "folder_empty_${summary.folder.id}") {
            val colors = LocalAppleColors.current
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 72.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Rounded.FolderOpen,
                        contentDescription = null,
                        tint = colors.tertiaryText,
                        modifier = Modifier.size(42.dp)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = if (isFilteredEmpty) "当前文件夹内没有匹配项" else "文件夹内暂无收藏",
                        color = colors.secondaryText,
                        fontSize = 14.sp
                    )
                    if (!isFilteredEmpty) {
                        Spacer(modifier = Modifier.height(8.dp))
                        TextButton(onClick = onAddItems) {
                            Text("添加收藏", color = colors.accent, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }
        return
    }

    if (authors.isNotEmpty()) {
        item(key = "folder_authors_header") {
            CollapsibleSectionHeader(
                title = "收藏作者 (${authors.size})",
                collapsed = isAuthorsCollapsed,
                onToggle = onToggleAuthors
            )
        }
        if (!isAuthorsCollapsed) {
            itemsIndexed(authors, key = { _, fa -> "folder_author_${fa.authorKey}" }) { idx, fa ->
                val colors = LocalAppleColors.current
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = colors.card,
                    shape = groupedCardShape(idx, authors.size)
                ) {
                    Column {
                        FavoriteAuthorRow(
                            author = fa,
                            selectionMode = selectionMode,
                            selected = fa.authorKey in selectedAuthorKeys,
                            onOpenAuthor = { onAuthorClick(fa) },
                            onLongClick = { onAuthorLongClick(fa) },
                            onMoveToFolder = { onMoveAuthor(fa) },
                            onRemove = { onRemoveAuthor(fa) }
                        )
                        if (idx < authors.lastIndex) {
                            AppleDivider(indent = if (selectionMode) 102.dp else 68.dp)
                        }
                    }
                }
            }
        }
    }

    if (books.isNotEmpty()) {
        if (authors.isNotEmpty()) {
            item(key = "folder_books_spacer") {
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
        item(key = "folder_books_header") {
            CollapsibleSectionHeader(
                title = "收藏书籍 (${books.size})",
                collapsed = isBooksCollapsed,
                onToggle = onToggleBooks
            )
        }
        if (!isBooksCollapsed) {
            itemsIndexed(books, key = { _, bm -> "folder_book_${bm.bookId}" }) { idx, bm ->
                val colors = LocalAppleColors.current
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = colors.card,
                    shape = groupedCardShape(idx, books.size)
                ) {
                    Column {
                        FavoriteBookRow(
                            bookmark = bm,
                            selectionMode = selectionMode,
                            selected = bm.bookId in selectedBookIds,
                            onOpenBook = { onBookClick(bm) },
                            onLongClick = { onBookLongClick(bm) },
                            onMoveToFolder = { onMoveBook(bm) },
                            onRemove = { onRemoveBook(bm) }
                        )
                        if (idx < books.lastIndex) {
                            AppleDivider(indent = if (selectionMode) 110.dp else 76.dp)
                        }
                    }
                }
            }
        }
    }
}

private val monthDayFormatLock = Any()
private val monthDayFormatter = SimpleDateFormat("MM-dd", Locale.getDefault())

private fun formatRelativeTime(timestampMs: Long): String {
    val diff = System.currentTimeMillis() - timestampMs
    return when {
        diff < 60_000 -> "刚刚"
        diff < 3_600_000 -> "${diff / 60_000}分钟前"
        diff < 86_400_000 -> "${diff / 3_600_000}小时前"
        else -> synchronized(monthDayFormatLock) { monthDayFormatter.format(Date(timestampMs)) }
    }
}
