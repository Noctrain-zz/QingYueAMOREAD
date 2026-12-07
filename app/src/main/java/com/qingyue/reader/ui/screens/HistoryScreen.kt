package com.qingyue.reader.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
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
import com.qingyue.reader.data.remote.SiteParser
import com.qingyue.reader.data.repository.BookRepository
import com.qingyue.reader.ui.components.AppleBookCover
import com.qingyue.reader.ui.components.AppleDivider
import com.qingyue.reader.ui.components.AppleInsetGroupedCard
import com.qingyue.reader.ui.components.AppleSegmentedControl
import com.qingyue.reader.ui.screens.history.BatchAssignFolderDialog
import com.qingyue.reader.ui.screens.history.BatchDeleteFavoritesDialog
import com.qingyue.reader.ui.screens.history.CollapsibleSectionHeader
import com.qingyue.reader.ui.screens.history.DeleteFolderConfirmDialog
import com.qingyue.reader.ui.screens.history.FavoriteAuthorRow
import com.qingyue.reader.ui.screens.history.FavoriteBookRow
import com.qingyue.reader.ui.screens.history.FavoriteCollectionOrganizer
import com.qingyue.reader.ui.screens.history.FavoriteCollectionSnapshot
import com.qingyue.reader.ui.screens.history.FavoriteFolderRow
import com.qingyue.reader.ui.screens.history.FavoriteSelectionActionBar
import com.qingyue.reader.ui.screens.history.FolderDetailHeaderBar
import com.qingyue.reader.ui.screens.history.FolderNameDialog
import com.qingyue.reader.ui.screens.history.FolderSummary
import com.qingyue.reader.ui.screens.history.MoveToFolderDialog
import com.qingyue.reader.ui.theme.LocalAppleColors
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

@Composable
fun HistoryScreen(
    repository: BookRepository,
    bottomInsetPadding: Dp,
    onContinueReading: (ReadingHistoryEntity) -> Unit,
    onOpenBook: (String) -> Unit,
    onOpenAuthor: (authorId: String?, authorName: String) -> Unit
) {
    val colors = LocalAppleColors.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val historyList by repository.observeHistory().collectAsStateWithLifecycle(initialValue = emptyList())
    val bookmarks by repository.observeBookmarks().collectAsStateWithLifecycle(initialValue = emptyList())
    val favoriteAuthors by repository.observeFavoriteAuthors().collectAsStateWithLifecycle(initialValue = emptyList())
    val favoriteFolders by repository.observeFavoriteFolders().collectAsStateWithLifecycle(initialValue = emptyList())

    var selectedTab by rememberSaveable { mutableIntStateOf(0) } // 0: 最近阅读, 1: 收藏
    var activeFolderId by rememberSaveable { mutableStateOf<Long?>(null) }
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
    val visibleAuthors = openFolderItems?.authors ?: snapshot.unfiledAuthors
    val visibleBooks = openFolderItems?.books ?: snapshot.unfiledBooks
    val visibleAuthorKeys = remember(visibleAuthors) { visibleAuthors.map { it.authorKey } }
    val visibleBookIds = remember(visibleBooks) { visibleBooks.map { it.bookId } }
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

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("清空阅读历史？") },
            text = { Text("清空后将不再保留最近阅读章节和滚动位置记录。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearDialog = false
                        scope.launch { repository.clearHistory() }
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
                    val createdId = repository.createFavoriteFolder(newName).getOrNull()
                    if (createdId != null) {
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
                scope.launch { repository.renameFavoriteFolder(folder.id, newName) }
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
        MoveToFolderDialog(
            itemLabel = "已选 $summaryText",
            currentFolderId = openSummary?.folder?.id,
            folders = snapshot.folderSummaries,
            showMoveToDefaultOption = openSummary != null,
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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 14.dp, top = 16.dp, bottom = 10.dp)
            ) {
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

                    if (selectedTab == 0 && historyList.isNotEmpty()) {
                        IconButton(onClick = { showClearDialog = true }) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "清空历史",
                                tint = colors.secondaryText
                            )
                        }
                    } else if (selectedTab == 1 && isSelectionMode) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(end = 6.dp)
                        ) {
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
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                            Surface(
                                shape = CircleShape,
                                color = colors.accent,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable { exitSelectionMode() }
                            ) {
                                Text(
                                    text = "完成",
                                    color = androidx.compose.ui.graphics.Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 13.dp, vertical = 6.dp)
                                )
                            }
                        }
                    } else if (selectedTab == 1 && activeFolderId == null) {
                        Surface(
                            shape = CircleShape,
                            color = colors.pillFill,
                            modifier = Modifier
                                .padding(end = 6.dp)
                                .clip(CircleShape)
                                .clickable {
                                    pendingMoveTargetAfterCreate = null
                                    pendingBatchMoveAfterCreate = false
                                    showCreateFolderDialog = true
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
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
                Spacer(modifier = Modifier.height(10.dp))
                AppleSegmentedControl(
                    options = listOf("最近阅读 (${historyList.size})", "收藏 (${bookmarks.size + favoriteAuthors.size})"),
                    selectedIndex = selectedTab,
                    onSelected = { selectedTab = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = 6.dp)
                )
            }

            if (selectedTab == 0) {
                HistoryRecentTabContent(
                    historyList = historyList,
                    bottomInsetPadding = bottomInsetPadding,
                    onContinueReading = onContinueReading,
                    onOpenBook = onOpenBook,
                    onDeleteHistory = { bookId -> scope.launch { repository.deleteHistory(bookId) } }
                )
            } else {
                val effectiveBottomPadding = if (isSelectionMode) {
                    bottomInsetPadding + 88.dp
                } else {
                    bottomInsetPadding + 20.dp
                }

                if (openSummary != null && openFolderItems != null) {
                    FolderDetailContent(
                        summary = openSummary,
                        authors = openFolderItems.authors,
                        books = openFolderItems.books,
                        selectionMode = isSelectionMode,
                        selectedAuthorKeys = selectedAuthorKeys,
                        selectedBookIds = selectedBookIds,
                        isAuthorsCollapsed = isFolderAuthorsCollapsed,
                        isBooksCollapsed = isFolderBooksCollapsed,
                        contentBottomPadding = effectiveBottomPadding,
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
                                onOpenAuthor(fa.authorId, fa.authorName)
                            }
                        },
                        onAuthorLongClick = { fa -> startSelectionWithAuthor(fa.authorKey) },
                        onMoveAuthor = { movingTarget = MoveTarget.Author(it) },
                        onRemoveAuthor = { authorKey -> scope.launch { repository.removeFavoriteAuthor(authorKey) } },
                        onBookClick = { bm ->
                            if (isSelectionMode) {
                                toggleBookSelection(bm.bookId)
                            } else {
                                onOpenBook(bm.bookId)
                            }
                        },
                        onBookLongClick = { bm -> startSelectionWithBook(bm.bookId) },
                        onMoveBook = { movingTarget = MoveTarget.Book(it) },
                        onRemoveBook = { bm ->
                            scope.launch {
                                repository.removeBookmark(bm.bookId)
                            }
                        }
                    )
                } else {
                    FavoritesRootTabContent(
                        snapshot = snapshot,
                        selectionMode = isSelectionMode,
                        selectedAuthorKeys = selectedAuthorKeys,
                        selectedBookIds = selectedBookIds,
                        isFoldersCollapsed = isFoldersCollapsed,
                        isAuthorsCollapsed = isAuthorsCollapsed,
                        isBooksCollapsed = isBooksCollapsed,
                        contentBottomPadding = effectiveBottomPadding,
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
                                onOpenAuthor(fa.authorId, fa.authorName)
                            }
                        },
                        onAuthorLongClick = { fa -> startSelectionWithAuthor(fa.authorKey) },
                        onMoveAuthor = { movingTarget = MoveTarget.Author(it) },
                        onRemoveAuthor = { authorKey -> scope.launch { repository.removeFavoriteAuthor(authorKey) } },
                        onBookClick = { bm ->
                            if (isSelectionMode) {
                                toggleBookSelection(bm.bookId)
                            } else {
                                onOpenBook(bm.bookId)
                            }
                        },
                        onBookLongClick = { bm -> startSelectionWithBook(bm.bookId) },
                        onMoveBook = { movingTarget = MoveTarget.Book(it) },
                        onRemoveBook = { bm ->
                            scope.launch {
                                repository.removeBookmark(bm.bookId)
                            }
                        }
                    )
                }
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
    }
}

@Composable
private fun HistoryRecentTabContent(
    historyList: List<ReadingHistoryEntity>,
    bottomInsetPadding: Dp,
    onContinueReading: (ReadingHistoryEntity) -> Unit,
    onOpenBook: (String) -> Unit,
    onDeleteHistory: (String) -> Unit
) {
    val colors = LocalAppleColors.current
    if (historyList.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    imageVector = Icons.Rounded.History,
                    contentDescription = null,
                    tint = colors.tertiaryText,
                    modifier = Modifier.size(40.dp)
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "还没有阅读足迹，去发现页挑一篇读吧",
                    color = colors.secondaryText,
                    fontSize = 14.sp
                )
            }
        }
        return
    }

    LazyColumn(
        contentPadding = PaddingValues(
            start = 20.dp,
            end = 20.dp,
            top = 8.dp,
            bottom = bottomInsetPadding + 20.dp
        )
    ) {
        item(key = "history_card") {
            AppleInsetGroupedCard {
                historyList.forEachIndexed { idx, item ->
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
                        IconButton(onClick = { onDeleteHistory(item.bookId) }) {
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
}

@Composable
private fun FavoritesRootTabContent(
    snapshot: FavoriteCollectionSnapshot,
    selectionMode: Boolean,
    selectedAuthorKeys: Set<String>,
    selectedBookIds: Set<String>,
    isFoldersCollapsed: Boolean,
    isAuthorsCollapsed: Boolean,
    isBooksCollapsed: Boolean,
    contentBottomPadding: Dp,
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
    onRemoveAuthor: (String) -> Unit,
    onBookClick: (BookmarkEntity) -> Unit,
    onBookLongClick: (BookmarkEntity) -> Unit,
    onMoveBook: (BookmarkEntity) -> Unit,
    onRemoveBook: (BookmarkEntity) -> Unit
) {
    val colors = LocalAppleColors.current

    if (snapshot.folderSummaries.isEmpty() && snapshot.totalAuthorCount == 0 && snapshot.totalBookCount == 0) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(horizontal = 28.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.BookmarkBorder,
                    contentDescription = null,
                    tint = colors.tertiaryText,
                    modifier = Modifier.size(40.dp)
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "暂无收藏书籍或作者，可在详情页、阅读时或作者作品集点击收藏",
                    color = colors.secondaryText,
                    fontSize = 14.sp
                )
            }
        }
        return
    }

    LazyColumn(
        contentPadding = PaddingValues(
            start = 20.dp,
            end = 20.dp,
            top = 4.dp,
            bottom = contentBottomPadding
        )
    ) {
        if (snapshot.folderSummaries.isNotEmpty()) {
            item(key = "fav_folders_header") {
                CollapsibleSectionHeader(
                    title = "文件夹 (${snapshot.folderSummaries.size})",
                    collapsed = isFoldersCollapsed,
                    onToggle = onToggleFolders
                )
            }
            item(key = "fav_folders_card") {
                AnimatedVisibility(
                    visible = !isFoldersCollapsed,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    AppleInsetGroupedCard(modifier = Modifier.padding(top = 2.dp)) {
                        snapshot.folderSummaries.forEachIndexed { idx, summary ->
                            FavoriteFolderRow(
                                summary = summary,
                                enabled = !selectionMode,
                                onClick = { onOpenFolder(summary.folder.id) },
                                onBatchAdd = { onBatchAddFolder(summary.folder) },
                                onRename = { onRenameFolder(summary.folder) },
                                onDelete = { onDeleteFolder(summary) }
                            )
                            if (idx < snapshot.folderSummaries.lastIndex) {
                                AppleDivider(indent = 66.dp)
                            }
                        }
                    }
                }
            }
        }

        if (snapshot.unfiledAuthors.isNotEmpty()) {
            if (snapshot.folderSummaries.isNotEmpty()) {
                item(key = "fav_authors_spacer") {
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
            item(key = "fav_authors_header") {
                val hint = if (snapshot.filedAuthorCount > 0) "文件夹中 ${snapshot.filedAuthorCount} 位" else null
                CollapsibleSectionHeader(
                    title = "收藏作者 (${snapshot.unfiledAuthors.size})",
                    collapsed = isAuthorsCollapsed,
                    onToggle = onToggleAuthors,
                    subtitle = hint
                )
            }
            item(key = "fav_authors_card") {
                AnimatedVisibility(
                    visible = !isAuthorsCollapsed,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    AppleInsetGroupedCard(modifier = Modifier.padding(top = 2.dp)) {
                        snapshot.unfiledAuthors.forEachIndexed { idx, fa ->
                            FavoriteAuthorRow(
                                author = fa,
                                selectionMode = selectionMode,
                                selected = fa.authorKey in selectedAuthorKeys,
                                onOpenAuthor = { onAuthorClick(fa) },
                                onLongClick = { onAuthorLongClick(fa) },
                                onMoveToFolder = { onMoveAuthor(fa) },
                                onRemove = { onRemoveAuthor(fa.authorKey) }
                            )
                            if (idx < snapshot.unfiledAuthors.lastIndex) {
                                AppleDivider(indent = if (selectionMode) 102.dp else 68.dp)
                            }
                        }
                    }
                }
            }
        }

        if (snapshot.unfiledBooks.isNotEmpty()) {
            if (snapshot.folderSummaries.isNotEmpty() || snapshot.unfiledAuthors.isNotEmpty()) {
                item(key = "fav_books_spacer") {
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
            item(key = "fav_books_header") {
                val hint = if (snapshot.filedBookCount > 0) "文件夹中 ${snapshot.filedBookCount} 本" else null
                CollapsibleSectionHeader(
                    title = "收藏书籍 (${snapshot.unfiledBooks.size})",
                    collapsed = isBooksCollapsed,
                    onToggle = onToggleBooks,
                    subtitle = hint
                )
            }
            item(key = "fav_books_card") {
                AnimatedVisibility(
                    visible = !isBooksCollapsed,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    AppleInsetGroupedCard(modifier = Modifier.padding(top = 2.dp)) {
                        snapshot.unfiledBooks.forEachIndexed { idx, bm ->
                            FavoriteBookRow(
                                bookmark = bm,
                                selectionMode = selectionMode,
                                selected = bm.bookId in selectedBookIds,
                                onOpenBook = { onBookClick(bm) },
                                onLongClick = { onBookLongClick(bm) },
                                onMoveToFolder = { onMoveBook(bm) },
                                onRemove = { onRemoveBook(bm) }
                            )
                            if (idx < snapshot.unfiledBooks.lastIndex) {
                                AppleDivider(indent = if (selectionMode) 110.dp else 76.dp)
                            }
                        }
                    }
                }
            }
        }

        if (snapshot.folderSummaries.isNotEmpty() &&
            snapshot.unfiledAuthors.isEmpty() &&
            snapshot.unfiledBooks.isEmpty() &&
            (snapshot.totalAuthorCount > 0 || snapshot.totalBookCount > 0)
        ) {
            item(key = "all_filed_hint") {
                Text(
                    text = "全部收藏均已归入文件夹",
                    color = colors.tertiaryText,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(start = 6.dp, top = 14.dp)
                )
            }
        }
    }
}

@Composable
private fun FolderDetailContent(
    summary: FolderSummary,
    authors: List<FavoriteAuthorEntity>,
    books: List<BookmarkEntity>,
    selectionMode: Boolean,
    selectedAuthorKeys: Set<String>,
    selectedBookIds: Set<String>,
    isAuthorsCollapsed: Boolean,
    isBooksCollapsed: Boolean,
    contentBottomPadding: Dp,
    onToggleAuthors: () -> Unit,
    onToggleBooks: () -> Unit,
    onBack: () -> Unit,
    onAddItems: () -> Unit,
    onRenameFolder: () -> Unit,
    onDeleteFolder: () -> Unit,
    onAuthorClick: (FavoriteAuthorEntity) -> Unit,
    onAuthorLongClick: (FavoriteAuthorEntity) -> Unit,
    onMoveAuthor: (FavoriteAuthorEntity) -> Unit,
    onRemoveAuthor: (String) -> Unit,
    onBookClick: (BookmarkEntity) -> Unit,
    onBookLongClick: (BookmarkEntity) -> Unit,
    onMoveBook: (BookmarkEntity) -> Unit,
    onRemoveBook: (BookmarkEntity) -> Unit
) {
    val colors = LocalAppleColors.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp)
    ) {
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
        Spacer(modifier = Modifier.height(8.dp))

        if (authors.isEmpty() && books.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Rounded.FolderOpen,
                        contentDescription = null,
                        tint = colors.tertiaryText,
                        modifier = Modifier.size(42.dp)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "文件夹内暂无收藏",
                        color = colors.secondaryText,
                        fontSize = 14.sp
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    TextButton(onClick = onAddItems) {
                        Text("添加收藏", color = colors.accent, fontWeight = FontWeight.Medium)
                    }
                }
            }
            return
        }

        LazyColumn(
            contentPadding = PaddingValues(top = 4.dp, bottom = contentBottomPadding)
        ) {
            if (authors.isNotEmpty()) {
                item(key = "folder_authors_header") {
                    CollapsibleSectionHeader(
                        title = "收藏作者 (${authors.size})",
                        collapsed = isAuthorsCollapsed,
                        onToggle = onToggleAuthors
                    )
                }
                item(key = "folder_authors_card") {
                    AnimatedVisibility(
                        visible = !isAuthorsCollapsed,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut()
                    ) {
                        AppleInsetGroupedCard(modifier = Modifier.padding(top = 2.dp)) {
                            authors.forEachIndexed { idx, fa ->
                                FavoriteAuthorRow(
                                    author = fa,
                                    selectionMode = selectionMode,
                                    selected = fa.authorKey in selectedAuthorKeys,
                                    onOpenAuthor = { onAuthorClick(fa) },
                                    onLongClick = { onAuthorLongClick(fa) },
                                    onMoveToFolder = { onMoveAuthor(fa) },
                                    onRemove = { onRemoveAuthor(fa.authorKey) }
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
                item(key = "folder_books_card") {
                    AnimatedVisibility(
                        visible = !isBooksCollapsed,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut()
                    ) {
                        AppleInsetGroupedCard(modifier = Modifier.padding(top = 2.dp)) {
                            books.forEachIndexed { idx, bm ->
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
    }
}

private fun formatRelativeTime(timestampMs: Long): String {
    val diff = System.currentTimeMillis() - timestampMs
    return when {
        diff < 60_000 -> "刚刚"
        diff < 3_600_000 -> "${diff / 60_000}分钟前"
        diff < 86_400_000 -> "${diff / 3_600_000}小时前"
        else -> SimpleDateFormat("MM-dd", Locale.getDefault()).format(Date(timestampMs))
    }
}
