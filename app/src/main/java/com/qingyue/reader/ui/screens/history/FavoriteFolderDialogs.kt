package com.qingyue.reader.ui.screens.history

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkRemove
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingyue.reader.data.local.BookmarkEntity
import com.qingyue.reader.data.local.FavoriteAuthorEntity
import com.qingyue.reader.data.local.FavoriteFolderEntity
import com.qingyue.reader.ui.components.AppleDivider
import com.qingyue.reader.ui.theme.LocalAppleColors

/**
 * 新建或重命名收藏文件夹弹窗，保持与情阅设置/跳章弹窗一致的圆角与酒红操作色调。
 */
@Composable
fun FolderNameDialog(
    title: String,
    initialName: String,
    confirmLabel: String,
    existingNames: List<String>,
    ignoreName: String? = null,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val colors = LocalAppleColors.current
    var nameInput by remember(initialName) { mutableStateOf(initialName) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.card,
        shape = RoundedCornerShape(18.dp),
        title = { Text(title, color = colors.primaryText) },
        text = {
            Column {
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { next ->
                        nameInput = next
                        errorMessage = null
                    },
                    label = { Text("文件夹名称") },
                    placeholder = { Text("例如：长篇精品、常看作者") },
                    singleLine = true,
                    isError = errorMessage != null,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = errorMessage ?: "最多 ${FavoriteCollectionOrganizer.MAX_FOLDER_NAME_LENGTH} 个字",
                    color = if (errorMessage != null) colors.accent else colors.secondaryText,
                    fontSize = 12.sp
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val err = FavoriteCollectionOrganizer.validateFolderName(
                        rawName = nameInput,
                        existingNames = existingNames,
                        ignoreName = ignoreName
                    )
                    if (err != null) {
                        errorMessage = err
                    } else {
                        onConfirm(nameInput.trim())
                    }
                }
            ) {
                Text(confirmLabel, color = colors.accent, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = colors.secondaryText)
            }
        }
    )
}

/**
 * 单条收藏移入/移出文件夹弹窗，统一情阅酒红高亮与简洁阅读器文案。
 */
@Composable
fun MoveToFolderDialog(
    itemLabel: String,
    currentFolderId: Long?,
    folders: List<FolderSummary>,
    showMoveToDefaultOption: Boolean = currentFolderId != null,
    onDismiss: () -> Unit,
    onSelectFolder: (Long?) -> Unit,
    onCreateNewAndMove: () -> Unit
) {
    val colors = LocalAppleColors.current

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.card,
        shape = RoundedCornerShape(18.dp),
        title = {
            Column {
                Text("移入文件夹", color = colors.primaryText)
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = itemLabel,
                    color = colors.secondaryText,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 280.dp)
                ) {
                    if (showMoveToDefaultOption) {
                        item(key = "remove_from_folder") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onSelectFolder(null) }
                                    .padding(horizontal = 8.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.BookmarkRemove,
                                    contentDescription = null,
                                    tint = colors.accent,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = "移出文件夹（回到默认收藏）",
                                    color = colors.accent,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                            AppleDivider(indent = 0.dp)
                        }
                    }

                    if (folders.isEmpty()) {
                        item(key = "empty_folders") {
                            Text(
                                text = "还没有自定义文件夹，可点击下方新建",
                                color = colors.secondaryText,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(vertical = 12.dp, horizontal = 4.dp)
                            )
                        }
                    } else {
                        items(folders, key = { it.folder.id }) { summary ->
                            val isCurrent = summary.folder.id == currentFolderId
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable(enabled = !isCurrent) {
                                        onSelectFolder(summary.folder.id)
                                    }
                                    .padding(horizontal = 8.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Folder,
                                    contentDescription = null,
                                    tint = if (isCurrent) colors.accent else colors.secondaryText,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = summary.folder.name,
                                        color = if (isCurrent) colors.accent else colors.primaryText,
                                        fontSize = 14.sp,
                                        fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${summary.authorCount} 位作者 · ${summary.bookCount} 本书",
                                        color = colors.tertiaryText,
                                        fontSize = 11.sp
                                    )
                                }
                                if (isCurrent) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = "当前所在文件夹",
                                        tint = colors.accent,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))
                AppleDivider(indent = 0.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onCreateNewAndMove)
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CreateNewFolder,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "新建文件夹并移入",
                        color = colors.accent,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭", color = colors.secondaryText)
            }
        }
    )
}

/**
 * 文件夹内批量勾选移入弹窗，采用苹果风格圆形选择指示器与酒红主色确认操作。
 */
@Composable
fun BatchAssignFolderDialog(
    folderName: String,
    folderId: Long,
    allFolders: List<FavoriteFolderEntity>,
    allAuthors: List<FavoriteAuthorEntity>,
    allBooks: List<BookmarkEntity>,
    onDismiss: () -> Unit,
    onConfirm: (selectedBookIds: List<String>, selectedAuthorKeys: List<String>) -> Unit
) {
    val colors = LocalAppleColors.current
    val folderNameMap = remember(allFolders) { allFolders.associate { it.id to it.name } }
    val candidateAuthors = remember(allAuthors, folderId) {
        allAuthors.filter { it.folderId != folderId }
    }
    val candidateBooks = remember(allBooks, folderId) {
        allBooks.filter { it.folderId != folderId }
    }
    val selectedBooks = remember(folderId) { mutableStateMapOf<String, Boolean>() }
    val selectedAuthors = remember(folderId) { mutableStateMapOf<String, Boolean>() }

    val selectedCount = selectedBooks.values.count { it } + selectedAuthors.values.count { it }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.card,
        shape = RoundedCornerShape(18.dp),
        title = {
            Column {
                Text("添加至「$folderName」", color = colors.primaryText)
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "勾选要移入此文件夹的作者或书籍",
                    color = colors.secondaryText,
                    fontSize = 12.sp
                )
            }
        },
        text = {
            if (candidateAuthors.isEmpty() && candidateBooks.isEmpty()) {
                Row(
                    modifier = Modifier.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FolderOpen,
                        contentDescription = null,
                        tint = colors.tertiaryText,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "暂无可移入的其他收藏书籍或作者",
                        color = colors.secondaryText,
                        fontSize = 13.sp
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    if (candidateAuthors.isNotEmpty()) {
                        item(key = "batch_authors_title") {
                            Text(
                                text = "收藏作者 (${candidateAuthors.size})",
                                color = colors.secondaryText,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(vertical = 4.dp)
                            )
                        }
                        items(candidateAuthors, key = { "ba_${it.authorKey}" }) { author ->
                            val checked = selectedAuthors[author.authorKey] == true
                            val currentFolderLabel = author.folderId?.let { folderNameMap[it] }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { selectedAuthors[author.authorKey] = !checked }
                                    .padding(horizontal = 4.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (checked) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                    contentDescription = null,
                                    tint = if (checked) colors.accent else colors.tertiaryText,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = author.authorName,
                                        color = colors.primaryText,
                                        fontSize = 14.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (!currentFolderLabel.isNullOrBlank()) {
                                        Text(
                                            text = "当前在：$currentFolderLabel",
                                            color = colors.tertiaryText,
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (candidateBooks.isNotEmpty()) {
                        item(key = "batch_books_title") {
                            Text(
                                text = "收藏书籍 (${candidateBooks.size})",
                                color = colors.secondaryText,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
                            )
                        }
                        items(candidateBooks, key = { "bb_${it.bookId}" }) { book ->
                            val checked = selectedBooks[book.bookId] == true
                            val currentFolderLabel = book.folderId?.let { folderNameMap[it] }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { selectedBooks[book.bookId] = !checked }
                                    .padding(horizontal = 4.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (checked) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                    contentDescription = null,
                                    tint = if (checked) colors.accent else colors.tertiaryText,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = book.title,
                                        color = colors.primaryText,
                                        fontSize = 14.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val sub = buildString {
                                        if (book.author.isNotBlank()) append(book.author)
                                        if (!currentFolderLabel.isNullOrBlank()) {
                                            if (isNotEmpty()) append(" · ")
                                            append("当前在：$currentFolderLabel")
                                        }
                                    }
                                    if (sub.isNotEmpty()) {
                                        Text(
                                            text = sub,
                                            color = colors.tertiaryText,
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = selectedCount > 0,
                onClick = {
                    onConfirm(
                        selectedBooks.filterValues { it }.keys.toList(),
                        selectedAuthors.filterValues { it }.keys.toList()
                    )
                }
            ) {
                Text(
                    text = if (selectedCount > 0) "移入 ($selectedCount)" else "移入",
                    color = if (selectedCount > 0) colors.accent else colors.tertiaryText,
                    fontWeight = FontWeight.SemiBold
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = colors.secondaryText)
            }
        }
    )
}

/**
 * 删除文件夹确认弹窗，明确告知不会取消任何作者/书籍的收藏。
 */
@Composable
fun DeleteFolderConfirmDialog(
    folderName: String,
    itemCount: Int,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val colors = LocalAppleColors.current
    val message = if (itemCount > 0) {
        "文件夹内的 $itemCount 项收藏不会被取消，将自动回到默认收藏列表。"
    } else {
        "将移除该空文件夹，不会影响你的任何收藏书籍或作者。"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.card,
        shape = RoundedCornerShape(18.dp),
        title = { Text("删除「$folderName」？", color = colors.primaryText) },
        text = { Text(message, color = colors.secondaryText) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("删除", color = colors.accent, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = colors.secondaryText)
            }
        }
    )
}

/**
 * 多选批量取消收藏确认弹窗，明确告知待取消条目总数与构成。
 */
@Composable
fun BatchDeleteFavoritesDialog(
    summaryText: String,
    totalCount: Int,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val colors = LocalAppleColors.current
    val detail = if (summaryText.isNotBlank()) {
        "将取消所选 $summaryText 的收藏记录，操作后可在详情页或作者页重新收藏。"
    } else {
        "将取消所选 $totalCount 项收藏记录。"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.card,
        shape = RoundedCornerShape(18.dp),
        title = { Text("取消所选收藏？", color = colors.primaryText) },
        text = { Text(detail, color = colors.secondaryText) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("取消收藏", color = colors.accent, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("保留", color = colors.secondaryText)
            }
        }
    )
}
