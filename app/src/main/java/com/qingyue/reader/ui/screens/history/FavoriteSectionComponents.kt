package com.qingyue.reader.ui.screens.history

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingyue.reader.data.local.BookmarkEntity
import com.qingyue.reader.data.local.FavoriteAuthorEntity
import com.qingyue.reader.data.model.SiteSourceKind
import com.qingyue.reader.ui.components.AppleBookCover
import com.qingyue.reader.ui.components.AppleInsetGroupedCard
import com.qingyue.reader.ui.theme.LocalAppleColors

/**
 * 可点击折叠/展开的收藏分组标题栏，支持展示附注提示与折叠状态箭头旋转。
 */
@Composable
fun CollapsibleSectionHeader(
    title: String,
    collapsed: Boolean,
    onToggle: () -> Unit,
    subtitle: String? = null,
    modifier: Modifier = Modifier
) {
    val colors = LocalAppleColors.current
    val arrowRotation by animateFloatAsState(
        targetValue = if (collapsed) -90f else 0f,
        label = "sectionArrowRotation"
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onToggle)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            color = colors.secondaryText,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium
        )
        if (!subtitle.isNullOrBlank()) {
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = subtitle,
                color = colors.tertiaryText,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
        }
        Spacer(modifier = Modifier.weight(1f))
        if (collapsed) {
            Text(
                text = "已折叠",
                color = colors.tertiaryText,
                fontSize = 11.sp
            )
            Spacer(modifier = Modifier.width(2.dp))
        }
        Icon(
            imageVector = Icons.Rounded.KeyboardArrowDown,
            contentDescription = if (collapsed) "展开$title" else "折叠$title",
            tint = colors.secondaryText,
            modifier = Modifier
                .size(18.dp)
                .rotate(arrowRotation)
        )
    }
}

/**
 * 文件夹卡片内的单行，展示名称、内含作者与书籍统计及快捷管理菜单。
 */
@Composable
fun FavoriteFolderRow(
    summary: FolderSummary,
    enabled: Boolean = true,
    onClick: () -> Unit,
    onBatchAdd: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    val colors = LocalAppleColors.current
    var showMenu by remember { mutableStateOf(false) }

    val countText = buildFolderCountLabel(summary.authorCount, summary.bookCount)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.52f)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(colors.accent.copy(alpha = 0.10f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Folder,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(22.dp)
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = summary.folder.name,
                color = colors.primaryText,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = countText,
                color = colors.secondaryText,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Box {
            IconButton(
                enabled = enabled,
                onClick = { showMenu = true }
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreHoriz,
                    contentDescription = "文件夹操作",
                    tint = colors.secondaryText,
                    modifier = Modifier.size(20.dp)
                )
            }
            DropdownMenu(
                expanded = enabled && showMenu,
                onDismissRequest = { showMenu = false }
            ) {
                DropdownMenuItem(
                    text = { Text("添加收藏") },
                    onClick = {
                        showMenu = false
                        onBatchAdd()
                    }
                )
                DropdownMenuItem(
                    text = { Text("重命名") },
                    onClick = {
                        showMenu = false
                        onRename()
                    }
                )
                DropdownMenuItem(
                    text = { Text("删除文件夹", color = colors.accent) },
                    onClick = {
                        showMenu = false
                        onDelete()
                    }
                )
            }
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = colors.tertiaryText,
            modifier = Modifier.size(18.dp)
        )
    }
}

/**
 * 收藏作者条目行，支持点击查看作品集、长按进入多选模式以及单条移入/取消收藏。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FavoriteAuthorRow(
    author: FavoriteAuthorEntity,
    selectionMode: Boolean = false,
    selected: Boolean = false,
    onOpenAuthor: () -> Unit,
    onLongClick: () -> Unit = {},
    onMoveToFolder: () -> Unit,
    onRemove: () -> Unit
) {
    val colors = LocalAppleColors.current
    val sourceLabel = SiteSourceKind.fromId(author.sourceKind).label
    val subText = if (author.bookCount > 0) {
        "已收录 ${author.bookCount} 部作品 · $sourceLabel"
    } else {
        "点击查看作者全部作品 · $sourceLabel"
    }
    val rowBg = if (selectionMode && selected) colors.accent.copy(alpha = 0.06f) else Color.Transparent

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(rowBg)
            .combinedClickable(
                onClick = onOpenAuthor,
                onLongClick = if (selectionMode) null else onLongClick
            )
            .padding(
                start = 14.dp,
                end = if (selectionMode) 14.dp else 4.dp,
                top = 12.dp,
                bottom = 12.dp
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selectionMode) {
            Icon(
                imageVector = if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                contentDescription = if (selected) "已选中" else "未选中",
                tint = if (selected) colors.accent else colors.tertiaryText,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
        }
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(colors.pillFill),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = author.authorName.trim().take(1).ifEmpty { "作" },
                color = colors.accent,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = author.authorName,
                color = colors.primaryText,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subText,
                color = colors.secondaryText,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (!selectionMode) {
            IconButton(onClick = onMoveToFolder) {
                Icon(
                    imageVector = Icons.Rounded.FolderOpen,
                    contentDescription = "移入文件夹",
                    tint = colors.secondaryText,
                    modifier = Modifier.size(18.dp)
                )
            }
            IconButton(onClick = onRemove) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "取消收藏作者",
                    tint = colors.tertiaryText,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

/**
 * 收藏书籍条目行，支持打开书籍详情、长按进入多选模式以及单条移入/取消收藏。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FavoriteBookRow(
    bookmark: BookmarkEntity,
    selectionMode: Boolean = false,
    selected: Boolean = false,
    onOpenBook: () -> Unit,
    onLongClick: () -> Unit = {},
    onMoveToFolder: () -> Unit,
    onRemove: () -> Unit
) {
    val colors = LocalAppleColors.current
    val rowBg = if (selectionMode && selected) colors.accent.copy(alpha = 0.06f) else Color.Transparent

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(rowBg)
            .combinedClickable(
                onClick = onOpenBook,
                onLongClick = if (selectionMode) null else onLongClick
            )
            .padding(
                start = 14.dp,
                end = if (selectionMode) 14.dp else 4.dp,
                top = 12.dp,
                bottom = 12.dp
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selectionMode) {
            Icon(
                imageVector = if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                contentDescription = if (selected) "已选中" else "未选中",
                tint = if (selected) colors.accent else colors.tertiaryText,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
        }
        AppleBookCover(
            bookId = bookmark.bookId,
            title = bookmark.title,
            author = bookmark.author,
            coverUrl = bookmark.coverUrl,
            modifier = Modifier
                .width(50.dp)
                .height(68.dp),
            cornerRadius = 7.dp
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = bookmark.title,
                color = colors.primaryText,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (bookmark.author.isNotBlank()) {
                Text(
                    text = bookmark.author,
                    color = colors.secondaryText,
                    fontSize = 12.sp
                )
            }
            if (bookmark.intro.isNotBlank()) {
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = bookmark.intro,
                    color = colors.tertiaryText,
                    fontSize = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (!selectionMode) {
            IconButton(onClick = onMoveToFolder) {
                Icon(
                    imageVector = Icons.Rounded.FolderOpen,
                    contentDescription = "移入文件夹",
                    tint = colors.secondaryText,
                    modifier = Modifier.size(18.dp)
                )
            }
            IconButton(onClick = onRemove) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "取消收藏",
                    tint = colors.tertiaryText,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

/**
 * 文件夹内部导航头：与全站分组卡片视觉同源，支持返回默认收藏页、添加收藏及管理操作。
 */
@Composable
fun FolderDetailHeaderBar(
    folderName: String,
    authorCount: Int,
    bookCount: Int,
    selectionMode: Boolean = false,
    onBack: () -> Unit,
    onAddItems: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    val colors = LocalAppleColors.current
    var showMenu by remember { mutableStateOf(false) }

    AppleInsetGroupedCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "返回收藏首页",
                    tint = colors.primaryText
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = folderName,
                    color = colors.primaryText,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = buildFolderCountLabel(authorCount, bookCount),
                    color = colors.secondaryText,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (!selectionMode) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = colors.pillFill,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(onClick = onAddItems)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = "添加收藏到文件夹",
                                tint = colors.primaryText,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "添加",
                                color = colors.primaryText,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                    Box {
                        IconButton(onClick = { showMenu = true }) {
                            Icon(
                                imageVector = Icons.Rounded.MoreHoriz,
                                contentDescription = "文件夹管理",
                                tint = colors.secondaryText
                            )
                        }
                        DropdownMenu(
                            expanded = showMenu,
                            onDismissRequest = { showMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("重命名") },
                                onClick = {
                                    showMenu = false
                                    onRename()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("删除文件夹", color = colors.accent) },
                                onClick = {
                                    showMenu = false
                                    onDelete()
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 多选模式底部悬浮批量操作栏，与「继续阅读」浮条保持同一视觉语言。
 */
@Composable
fun FavoriteSelectionActionBar(
    selectedCount: Int,
    moveActionLabel: String,
    onMoveToFolder: () -> Unit,
    onBatchDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalAppleColors.current
    val enabled = selectedCount > 0

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .shadow(
                elevation = 10.dp,
                shape = RoundedCornerShape(16.dp),
                ambientColor = Color.Black.copy(alpha = 0.12f),
                spotColor = Color.Black.copy(alpha = 0.12f)
            ),
        shape = RoundedCornerShape(16.dp),
        color = colors.card,
        border = BorderStroke(0.5.dp, colors.separator),
        tonalElevation = 0.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = CircleShape,
                color = colors.pillFill,
                modifier = Modifier
                    .weight(1f)
                    .height(42.dp)
                    .alpha(if (enabled) 1f else 0.45f)
                    .clip(CircleShape)
                    .clickable(enabled = enabled, onClick = onMoveToFolder)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier.padding(horizontal = 12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FolderOpen,
                        contentDescription = null,
                        tint = colors.primaryText,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = moveActionLabel,
                        color = colors.primaryText,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Surface(
                shape = CircleShape,
                color = if (enabled) colors.accent else colors.accent.copy(alpha = 0.4f),
                modifier = Modifier
                    .weight(1f)
                    .height(42.dp)
                    .clip(CircleShape)
                    .clickable(enabled = enabled, onClick = onBatchDelete)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier.padding(horizontal = 12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (selectedCount > 0) "取消收藏 ($selectedCount)" else "取消收藏",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

private fun buildFolderCountLabel(authorCount: Int, bookCount: Int): String {
    val parts = buildList {
        if (authorCount > 0) add("$authorCount 位作者")
        if (bookCount > 0) add("$bookCount 本书")
    }
    return if (parts.isEmpty()) "空文件夹" else parts.joinToString(" · ")
}
