package com.qingyue.reader.ui.screens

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
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.qingyue.reader.data.local.ReadingHistoryEntity
import com.qingyue.reader.data.model.SiteSourceKind
import com.qingyue.reader.data.remote.SiteParser
import com.qingyue.reader.data.repository.BookRepository
import com.qingyue.reader.ui.components.AppleBookCover
import com.qingyue.reader.ui.components.AppleDivider
import com.qingyue.reader.ui.components.AppleInsetGroupedCard
import com.qingyue.reader.ui.components.AppleSegmentedControl
import com.qingyue.reader.ui.theme.LocalAppleColors
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
    val historyList by repository.observeHistory().collectAsStateWithLifecycle(initialValue = emptyList())
    val bookmarks by repository.observeBookmarks().collectAsStateWithLifecycle(initialValue = emptyList())
    val favoriteAuthors by repository.observeFavoriteAuthors().collectAsStateWithLifecycle(initialValue = emptyList())

    var selectedTab by remember { mutableIntStateOf(0) } // 0: 最近阅读, 1: 收藏
    var showClearDialog by remember { mutableStateOf(false) }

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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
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
                Text(
                    text = "足迹",
                    style = MaterialTheme.typography.displaySmall,
                    color = colors.primaryText
                )
                if (selectedTab == 0 && historyList.isNotEmpty()) {
                    IconButton(onClick = { showClearDialog = true }) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "清空历史",
                            tint = colors.secondaryText
                        )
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
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(
                        start = 20.dp,
                        end = 20.dp,
                        top = 8.dp,
                        bottom = bottomInsetPadding + 20.dp
                    )
                ) {
                    item {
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
                                    IconButton(
                                        onClick = { onOpenBook(item.bookId) }
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Info,
                                            contentDescription = "书籍详情",
                                            tint = colors.accentBlue.copy(alpha = 0.8f),
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    IconButton(
                                        onClick = { scope.launch { repository.deleteHistory(item.bookId) } }
                                    ) {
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
        } else {
            if (bookmarks.isEmpty() && favoriteAuthors.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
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
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(
                        start = 20.dp,
                        end = 20.dp,
                        top = 8.dp,
                        bottom = bottomInsetPadding + 20.dp
                    )
                ) {
                    if (favoriteAuthors.isNotEmpty()) {
                        item(key = "fav_authors_header") {
                            Text(
                                text = "收藏作者 (${favoriteAuthors.size})",
                                color = colors.secondaryText,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
                            )
                        }
                        item(key = "fav_authors_card") {
                            AppleInsetGroupedCard {
                                favoriteAuthors.forEachIndexed { idx, fa ->
                                    val sourceLabel = SiteSourceKind.fromId(fa.sourceKind).label
                                    val subText = if (fa.bookCount > 0) {
                                        "已收录 ${fa.bookCount} 部作品 · $sourceLabel"
                                    } else {
                                        "点击查看作者全部作品 · $sourceLabel"
                                    }
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onOpenAuthor(fa.authorId, fa.authorName) }
                                            .padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(42.dp)
                                                .clip(CircleShape)
                                                .background(colors.pillFill),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = fa.authorName.trim().take(1).ifEmpty { "作" },
                                                color = colors.accent,
                                                fontSize = 16.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = fa.authorName,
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
                                        Icon(
                                            imageVector = Icons.Rounded.ChevronRight,
                                            contentDescription = null,
                                            tint = colors.tertiaryText,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        IconButton(
                                            onClick = {
                                                scope.launch {
                                                    repository.removeFavoriteAuthor(fa.authorKey)
                                                }
                                            }
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Close,
                                                contentDescription = "取消收藏作者",
                                                tint = colors.tertiaryText,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                    if (idx < favoriteAuthors.lastIndex) {
                                        AppleDivider(indent = 68.dp)
                                    }
                                }
                            }
                        }
                    }

                    if (bookmarks.isNotEmpty()) {
                        if (favoriteAuthors.isNotEmpty()) {
                            item(key = "fav_books_spacer") {
                                Spacer(modifier = Modifier.height(16.dp))
                            }
                        }
                        item(key = "fav_books_header") {
                            Text(
                                text = "收藏书籍 (${bookmarks.size})",
                                color = colors.secondaryText,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
                            )
                        }
                        item(key = "fav_books_card") {
                            AppleInsetGroupedCard {
                                bookmarks.forEachIndexed { idx, bm ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onOpenBook(bm.bookId) }
                                            .padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        AppleBookCover(
                                            bookId = bm.bookId,
                                            title = bm.title,
                                            author = bm.author,
                                            coverUrl = bm.coverUrl,
                                            modifier = Modifier
                                                .width(50.dp)
                                                .height(68.dp),
                                            cornerRadius = 7.dp
                                        )
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = bm.title,
                                                color = colors.primaryText,
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (bm.author.isNotBlank()) {
                                                Text(
                                                    text = bm.author,
                                                    color = colors.secondaryText,
                                                    fontSize = 12.sp
                                                )
                                            }
                                            if (bm.intro.isNotBlank()) {
                                                Spacer(modifier = Modifier.height(3.dp))
                                                Text(
                                                    text = bm.intro,
                                                    color = colors.tertiaryText,
                                                    fontSize = 12.sp,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        IconButton(
                                            onClick = {
                                                scope.launch {
                                                    repository.toggleBookmark(
                                                        bm.bookId,
                                                        bm.title,
                                                        bm.author,
                                                        bm.category,
                                                        bm.coverUrl,
                                                        bm.intro
                                                    )
                                                }
                                            }
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Close,
                                                contentDescription = "取消收藏",
                                                tint = colors.tertiaryText,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                    if (idx < bookmarks.lastIndex) {
                                        AppleDivider(indent = 76.dp)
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

private fun formatRelativeTime(timestampMs: Long): String {
    val diff = System.currentTimeMillis() - timestampMs
    return when {
        diff < 60_000 -> "刚刚"
        diff < 3_600_000 -> "${diff / 60_000}分钟前"
        diff < 86_400_000 -> "${diff / 3_600_000}小时前"
        else -> SimpleDateFormat("MM-dd", Locale.getDefault()).format(Date(timestampMs))
    }
}
