package com.qingyue.reader.ui.screens.history

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.qingyue.reader.data.repository.BookRepository
import com.qingyue.reader.ui.components.AppleDivider
import com.qingyue.reader.ui.components.AppleInsetGroupedCard
import com.qingyue.reader.ui.theme.LocalAppleColors
import kotlinx.coroutines.launch

/**
 * 与情阅整体 Apple Books 风格一致的底部收藏弹窗，支持在「默认收藏」与自定义文件夹间选择归类、
 * 弹窗内即时新建文件夹并自动选中，以及对已收藏条目的位置调整与取消收藏。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FavoritePickerBottomSheet(
    visible: Boolean,
    repository: BookRepository,
    itemTitle: String,
    itemKindLabel: String,
    isAlreadyFavorited: Boolean,
    currentFolderId: Long?,
    onDismiss: () -> Unit,
    onConfirmSave: (targetFolderId: Long?) -> Unit,
    onRemoveFavorite: () -> Unit
) {
    if (!visible) return

    val colors = LocalAppleColors.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val folders by repository.observeFavoriteFolders().collectAsStateWithLifecycle(initialValue = emptyList())
    val authors by repository.observeFavoriteAuthors().collectAsStateWithLifecycle(initialValue = emptyList())
    val books by repository.observeBookmarks().collectAsStateWithLifecycle(initialValue = emptyList())
    val prefsOrNull by repository.preferences.preferencesFlow.collectAsStateWithLifecycle(initialValue = null)

    val snapshot = remember(folders, authors, books) {
        FavoriteCollectionOrganizer.organize(folders, authors, books)
    }

    var selectedFolderId by remember { mutableStateOf<Long?>(null) }
    var selectionInitialized by remember { mutableStateOf(false) }
    var showCreateFolderDialog by remember { mutableStateOf(false) }

    LaunchedEffect(visible, isAlreadyFavorited, currentFolderId, prefsOrNull != null) {
        if (!visible) {
            selectionInitialized = false
            return@LaunchedEffect
        }
        if (!selectionInitialized) {
            if (isAlreadyFavorited) {
                selectedFolderId = currentFolderId
                selectionInitialized = true
            } else {
                val prefs = prefsOrNull ?: return@LaunchedEffect
                selectedFolderId = prefs.lastFavoriteFolderId
                selectionInitialized = true
            }
        }
    }

    if (showCreateFolderDialog) {
        FolderNameDialog(
            title = "新建文件夹",
            initialName = "",
            confirmLabel = "创建并选中",
            existingNames = folders.map { it.name },
            onDismiss = { showCreateFolderDialog = false },
            onConfirm = { newName ->
                showCreateFolderDialog = false
                scope.launch {
                    val createdId = repository.createFavoriteFolder(newName).getOrNull()
                    if (createdId != null) {
                        selectedFolderId = createdId
                    }
                }
            }
        )
    }

    val currentLocationName = FavoriteCollectionOrganizer.resolveFolderDisplayName(currentFolderId, folders)
    val primaryActionLabel = FavoriteCollectionOrganizer.buildPickerPrimaryActionLabel(
        isAlreadyFavorited = isAlreadyFavorited,
        currentFolderId = currentFolderId,
        selectedFolderId = selectedFolderId,
        folders = folders
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.background,
        dragHandle = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(32.dp)
                        .height(3.5.dp)
                        .clip(CircleShape)
                        .background(colors.tertiaryText.copy(alpha = 0.4f))
                )
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isAlreadyFavorited) "管理收藏" else "加入收藏",
                        color = colors.primaryText,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    val displaySubject = if (itemKindLabel == "书籍" && itemTitle.isNotBlank()) {
                        "《$itemTitle》"
                    } else if (itemTitle.isNotBlank()) {
                        "$itemKindLabel · $itemTitle"
                    } else {
                        itemKindLabel
                    }
                    val subText = if (isAlreadyFavorited) {
                        "$displaySubject · 当前在「$currentLocationName」"
                    } else {
                        displaySubject
                    }
                    Text(
                        text = subText,
                        color = colors.secondaryText,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Surface(
                    shape = CircleShape,
                    color = colors.pillFill,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { showCreateFolderDialog = true }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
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

            Spacer(modifier = Modifier.height(14.dp))

            val defaultSummaryText = buildString {
                append("收藏页默认列表")
                val totalUnfiled = snapshot.unfiledAuthors.size + snapshot.unfiledBooks.size
                if (totalUnfiled > 0) {
                    append(" · ")
                    if (snapshot.unfiledAuthors.isNotEmpty()) append("${snapshot.unfiledAuthors.size} 位作者")
                    if (snapshot.unfiledAuthors.isNotEmpty() && snapshot.unfiledBooks.isNotEmpty()) append(" · ")
                    if (snapshot.unfiledBooks.isNotEmpty()) append("${snapshot.unfiledBooks.size} 本书")
                }
            }

            val isDefaultSelected = selectedFolderId == null ||
                folders.none { it.id == selectedFolderId }

            AppleInsetGroupedCard(
                modifier = Modifier.weight(1f, fill = false)
            ) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 340.dp)
                ) {
                    item(key = "default_collection_option") {
                        PickerDestinationRow(
                            icon = Icons.Rounded.Bookmark,
                            iconTint = colors.accent,
                            iconContainerColor = colors.pillFill,
                            title = FavoriteCollectionOrganizer.DEFAULT_COLLECTION_LABEL,
                            subtitle = defaultSummaryText,
                            selected = isDefaultSelected,
                            onClick = { selectedFolderId = null }
                        )
                        AppleDivider(indent = 64.dp)
                    }

                    itemsIndexed(snapshot.folderSummaries, key = { _, it -> "picker_folder_${it.folder.id}" }) { _, summary ->
                        val folderSub = buildList {
                            if (summary.authorCount > 0) add("${summary.authorCount} 位作者")
                            if (summary.bookCount > 0) add("${summary.bookCount} 本书")
                        }.ifEmpty { listOf("空文件夹") }.joinToString(" · ")

                        PickerDestinationRow(
                            icon = Icons.Rounded.Folder,
                            iconTint = colors.accent,
                            iconContainerColor = colors.accent.copy(alpha = 0.10f),
                            title = summary.folder.name,
                            subtitle = folderSub,
                            selected = selectedFolderId == summary.folder.id,
                            onClick = { selectedFolderId = summary.folder.id }
                        )
                        AppleDivider(indent = 64.dp)
                    }

                    item(key = "quick_create_folder_row") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showCreateFolderDialog = true }
                                .padding(horizontal = 14.dp, vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(colors.pillFill),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CreateNewFolder,
                                    contentDescription = null,
                                    tint = colors.accent,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = "新建文件夹",
                                color = colors.accent,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isAlreadyFavorited) {
                    OutlinedButton(
                        onClick = {
                            onRemoveFavorite()
                            onDismiss()
                        },
                        shape = CircleShape,
                        border = BorderStroke(0.8.dp, colors.separator),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.accent),
                        modifier = Modifier
                            .weight(0.40f)
                            .height(46.dp)
                    ) {
                        Text(
                            text = "取消收藏",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1
                        )
                    }
                }

                Button(
                    onClick = {
                        val validTargetId = selectedFolderId?.takeIf { id -> folders.any { it.id == id } }
                        onConfirmSave(validTargetId)
                        onDismiss()
                    },
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.accent,
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .weight(if (isAlreadyFavorited) 0.60f else 1f)
                        .height(46.dp)
                ) {
                    Text(
                        text = primaryActionLabel,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun PickerDestinationRow(
    icon: ImageVector,
    iconTint: Color,
    iconContainerColor: Color,
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colors = LocalAppleColors.current
    val bgColor = if (selected) colors.accent.copy(alpha = 0.06f) else Color.Transparent

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(bgColor)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(iconContainerColor),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = colors.primaryText,
                fontSize = 15.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                color = colors.secondaryText,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Icon(
            imageVector = if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
            contentDescription = if (selected) "已选中" else null,
            tint = if (selected) colors.accent else colors.tertiaryText,
            modifier = Modifier.size(20.dp)
        )
    }
}
