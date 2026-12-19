package com.qingyue.reader.ui.screens.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingyue.reader.data.local.ChapterBookmarkEntity
import com.qingyue.reader.data.local.ReadingHistoryEntity
import com.qingyue.reader.data.model.BookDetail
import com.qingyue.reader.data.model.BookSummary
import com.qingyue.reader.data.model.ChapterItem
import com.qingyue.reader.data.remote.SiteParser
import com.qingyue.reader.ui.components.AppleBookCover
import com.qingyue.reader.ui.components.AppleDivider
import com.qingyue.reader.ui.components.AppleInsetGroupedCard
import com.qingyue.reader.ui.screens.reader.ReaderCatalogTracker
import com.qingyue.reader.ui.theme.LocalAppleColors

@Composable
internal fun BookDetailTopBar(
    title: String?,
    hasDetail: Boolean,
    isBookmarked: Boolean,
    isRefreshing: Boolean,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onToggleBookmark: () -> Unit
) {
    val colors = LocalAppleColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.navBarGlass)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        IconButton(onClick = onBack) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "返回",
                tint = colors.accentBlue
            )
        }
        Text(
            text = title ?: "书籍详情",
            color = colors.primaryText,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 8.dp)
        )
        if (hasDetail) {
            IconButton(
                onClick = onRefresh,
                enabled = !isRefreshing
            ) {
                if (isRefreshing) {
                    CircularProgressIndicator(
                        color = colors.accentBlue,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp)
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "刷新目录",
                        tint = colors.accentBlue
                    )
                }
            }
            IconButton(onClick = onToggleBookmark) {
                Icon(
                    imageVector = if (isBookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                    contentDescription = "收藏",
                    tint = if (isBookmarked) colors.accent else colors.secondaryText
                )
            }
        }
    }
}

@Composable
internal fun BookDetailJumpDialog(
    estimatedMax: Int,
    jumpInput: String,
    onInputChange: (String) -> Unit,
    onConfirmJump: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalAppleColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("跳转至指定章节") },
        text = {
            Column {
                Text(
                    text = "请输入目标章号（参考范围 1 ~ $estimatedMax）",
                    color = colors.secondaryText,
                    fontSize = 12.sp
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = jumpInput,
                    onValueChange = { raw ->
                        onInputChange(raw.filter { it.isDigit() }.take(5))
                    },
                    singleLine = true,
                    label = { Text("章节序号") },
                    placeholder = { Text("例如 120") },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            val num = jumpInput.toIntOrNull()
                            if (num != null && num > 0) {
                                onConfirmJump(num)
                            }
                        }
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            val parsedJump = jumpInput.toIntOrNull()
            val canJump = parsedJump != null && parsedJump > 0
            TextButton(
                enabled = canJump,
                onClick = {
                    if (parsedJump != null && parsedJump > 0) {
                        onConfirmJump(parsedJump)
                    }
                }
            ) {
                Text("跳转", color = if (canJump) colors.accent else colors.tertiaryText)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BookDetailHeaderCard(
    book: BookDetail,
    history: ReadingHistoryEntity?,
    primaryChapterId: String?,
    isBookmarked: Boolean,
    onOpenAuthor: (authorId: String?, authorName: String) -> Unit,
    onStartReading: (bookId: String, chapterId: String, restoreOffset: Boolean) -> Unit,
    onToggleBookmark: () -> Unit
) {
    val colors = LocalAppleColors.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        colors.accent.copy(alpha = 0.08f),
                        colors.background
                    )
                )
            )
            .padding(horizontal = 20.dp, vertical = 18.dp)
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppleBookCover(
                    bookId = book.bookId,
                    title = book.title,
                    author = book.author,
                    coverUrl = book.coverUrl,
                    modifier = Modifier
                        .width(104.dp)
                        .height(142.dp),
                    cornerRadius = 11.dp
                )
                Spacer(modifier = Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = book.title,
                        style = MaterialTheme.typography.headlineSmall,
                        color = colors.primaryText
                    )
                    if (book.author.isNotBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Surface(
                            shape = CircleShape,
                            color = colors.accentBlue.copy(alpha = 0.1f),
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable { onOpenAuthor(book.authorId, book.author) }
                        ) {
                            Text(
                                text = "${book.author} · 历史作品 ›",
                                color = colors.accentBlue,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (book.category.isNotBlank()) {
                            MetaPill(book.category)
                        }
                        if (book.status.isNotBlank()) {
                            MetaPill(book.status)
                        }
                        if (book.wordCount.isNotBlank()) {
                            MetaPill(SiteParser.formatWordCount(book.wordCount))
                        }
                        if (book.updatedAt.isNotBlank()) {
                            MetaPill("更新 ${book.updatedAt}")
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = {
                        if (primaryChapterId != null) {
                            onStartReading(book.bookId, primaryChapterId, history != null)
                        }
                    },
                    enabled = primaryChapterId != null,
                    modifier = Modifier
                        .weight(1f)
                        .height(46.dp),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent)
                ) {
                    val btnLabel = history?.let { h ->
                        "继续阅读 · ${SiteParser.cleanChapterTitle(h.lastChapterTitle, book.title)}"
                    } ?: "开始阅读"
                    Text(
                        text = btnLabel,
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = onToggleBookmark,
                    modifier = Modifier.height(46.dp),
                    shape = CircleShape
                ) {
                    Text(
                        text = if (isBookmarked) "已收藏" else "收藏",
                        color = if (isBookmarked) colors.accent else colors.primaryText,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}

@Composable
internal fun BookDetailIntroCard(
    intro: String,
    expanded: Boolean,
    onToggleExpand: () -> Unit
) {
    val colors = LocalAppleColors.current
    AppleInsetGroupedCard(
        modifier = Modifier.padding(horizontal = 20.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggleExpand)
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "简介",
                    color = colors.primaryText,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
                if (intro.length > 72) {
                    Text(
                        text = if (expanded) "收起 ⌃" else "展开全文 ⌄",
                        color = colors.accentBlue,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = intro,
                color = colors.secondaryText,
                fontSize = 14.sp,
                lineHeight = 21.sp,
                maxLines = if (expanded) Int.MAX_VALUE else 4,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
    Spacer(modifier = Modifier.height(16.dp))
}

@Composable
internal fun BookDetailLatestChaptersCard(
    bookTitle: String,
    updatedAt: String,
    latestChapters: List<ChapterItem>,
    onSelectChapter: (String) -> Unit
) {
    val colors = LocalAppleColors.current
    AppleInsetGroupedCard(
        modifier = Modifier.padding(horizontal = 20.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 11.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "最新章节直达",
                    color = colors.primaryText,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
                if (updatedAt.isNotBlank()) {
                    Text(
                        text = updatedAt,
                        color = colors.tertiaryText,
                        fontSize = 11.sp
                    )
                }
            }
            latestChapters.take(3).forEach { latest ->
                AppleDivider(indent = 16.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectChapter(latest.chapterId) }
                        .padding(horizontal = 16.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = SiteParser.cleanChapterTitle(latest.title, bookTitle),
                        color = colors.accentBlue,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (latest.updatedAt.isNotBlank()) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = latest.updatedAt,
                            color = colors.tertiaryText,
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }
    }
    Spacer(modifier = Modifier.height(16.dp))
}

@Composable
internal fun BookDetailCatalogHeaderRow(
    isMultiPage: Boolean,
    totalPages: Int,
    displayedCount: Int,
    reverseOrder: Boolean,
    isCachingOffline: Boolean,
    showCatalogActions: Boolean = true,
    onCacheCurrentPage: () -> Unit,
    onShowJumpDialog: () -> Unit,
    onToggleReverse: () -> Unit
) {
    val colors = LocalAppleColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 16.dp, top = 8.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = if (isMultiPage) "目录 · 共${totalPages}页" else "目录 ($displayedCount)",
            color = colors.primaryText,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
        if (showCatalogActions) {
            Spacer(modifier = Modifier.width(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (displayedCount > 0) {
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(onClick = onCacheCurrentPage)
                            .padding(horizontal = 6.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = null,
                            tint = if (isCachingOffline) colors.accent else colors.accentBlue,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(2.dp))
                        Text(
                            text = if (isCachingOffline) "停止" else "缓存本页",
                            color = if (isCachingOffline) colors.accent else colors.accentBlue,
                            fontSize = 12.5.sp,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
                if (totalPages >= 3) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(onClick = onShowJumpDialog)
                            .padding(horizontal = 6.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = "跳章",
                            color = colors.accentBlue,
                            fontSize = 12.5.sp,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(onClick = onToggleReverse)
                        .padding(horizontal = 6.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SwapVert,
                        contentDescription = null,
                        tint = colors.accentBlue,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(2.dp))
                    Text(
                        text = if (reverseOrder) "倒序" else "正序",
                        color = colors.accentBlue,
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

@Composable
internal fun BookDetailSegmentPillsRow(
    segmentRowState: LazyListState,
    orderedPages: List<Int>,
    selectedCatalogPage: Int,
    catalogTracker: ReaderCatalogTracker,
    onSelectPage: (Int) -> Unit
) {
    val colors = LocalAppleColors.current
    LazyRow(
        state = segmentRowState,
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(orderedPages, key = { it }) { page ->
            val isSelected = page == selectedCatalogPage
            val isLoaded = catalogTracker.loadedPages.containsKey(page)
            val bg = when {
                isSelected -> colors.primaryText
                isLoaded -> colors.pillFill
                else -> colors.pillFill.copy(alpha = 0.55f)
            }
            val fg = when {
                isSelected -> colors.card
                isLoaded -> colors.primaryText
                else -> colors.secondaryText
            }
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(bg)
                    .clickable { onSelectPage(page) }
                    .padding(horizontal = 13.dp, vertical = 6.dp)
            ) {
                Text(
                    text = catalogTracker.segmentLabel(page),
                    color = fg,
                    fontSize = 12.sp,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                )
            }
        }
    }
}

@Composable
internal fun BookDetailChapterRow(
    chapter: ChapterItem,
    cleanTitle: String,
    index: Int,
    totalCount: Int,
    hasBottomPager: Boolean,
    isLastRead: Boolean,
    isRead: Boolean,
    isCached: Boolean,
    isStarred: Boolean,
    starColor: Color,
    onOpenChapter: () -> Unit,
    onToggleStar: () -> Unit
) {
    val colors = LocalAppleColors.current
    val shape = when {
        totalCount == 1 && !hasBottomPager -> RoundedCornerShape(14.dp)
        index == 0 -> RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp)
        index == totalCount - 1 && !hasBottomPager ->
            RoundedCornerShape(bottomStart = 14.dp, bottomEnd = 14.dp)
        else -> RoundedCornerShape(0.dp)
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        color = colors.card,
        shape = shape
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenChapter)
                    .padding(start = 16.dp, end = 8.dp, top = 11.dp, bottom = 11.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = cleanTitle,
                    color = when {
                        isLastRead -> colors.accent
                        isRead -> colors.secondaryText.copy(alpha = 0.72f)
                        else -> colors.primaryText
                    },
                    fontSize = 15.sp,
                    fontWeight = if (isLastRead) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (isCached) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "已缓存",
                        color = colors.accentBlue.copy(alpha = 0.78f),
                        fontSize = 10.sp
                    )
                }
                when {
                    isLastRead -> {
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "上次读到",
                            color = colors.accent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    isRead -> {
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "已读",
                            color = colors.tertiaryText,
                            fontSize = 11.sp
                        )
                    }
                    chapter.updatedAt.isNotBlank() -> {
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = chapter.updatedAt,
                            color = colors.tertiaryText,
                            fontSize = 12.sp
                        )
                    }
                }
                IconButton(
                    onClick = onToggleStar,
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = if (isStarred) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                        contentDescription = "标记关键章",
                        tint = if (isStarred) starColor else colors.tertiaryText,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            if (index < totalCount - 1) {
                AppleDivider(indent = 16.dp)
            }
        }
    }
}

@Composable
internal fun BookDetailSegmentPagerBar(
    orderedPages: List<Int>,
    selectedCatalogPage: Int,
    catalogTracker: ReaderCatalogTracker,
    onSelectPage: (Int) -> Unit
) {
    val colors = LocalAppleColors.current
    val curOrderIdx = orderedPages.indexOf(selectedCatalogPage)
    val prevSegPage = if (curOrderIdx > 0) orderedPages[curOrderIdx - 1] else null
    val nextSegPage = if (curOrderIdx >= 0 && curOrderIdx < orderedPages.lastIndex) {
        orderedPages[curOrderIdx + 1]
    } else {
        null
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        color = colors.card,
        shape = RoundedCornerShape(bottomStart = 14.dp, bottomEnd = 14.dp)
    ) {
        Column {
            AppleDivider(indent = 0.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = { prevSegPage?.let(onSelectPage) },
                    enabled = prevSegPage != null
                ) {
                    Text(
                        text = prevSegPage?.let { "‹ ${catalogTracker.segmentLabel(it)}" } ?: "已是首段",
                        color = if (prevSegPage != null) colors.accentBlue else colors.tertiaryText,
                        fontSize = 13.sp
                    )
                }
                Text(
                    text = "第 $selectedCatalogPage/${catalogTracker.totalPages} 页",
                    color = colors.secondaryText,
                    fontSize = 12.sp
                )
                TextButton(
                    onClick = { nextSegPage?.let(onSelectPage) },
                    enabled = nextSegPage != null
                ) {
                    Text(
                        text = nextSegPage?.let { "${catalogTracker.segmentLabel(it)} ›" } ?: "已是末段",
                        color = if (nextSegPage != null) colors.accentBlue else colors.tertiaryText,
                        fontSize = 13.sp
                    )
                }
            }
        }
    }
}

@Composable
internal fun BookDetailChapterBookmarkRow(
    bookmark: ChapterBookmarkEntity,
    bookTitle: String,
    index: Int,
    totalCount: Int,
    starColor: Color,
    onOpenChapter: () -> Unit,
    onRemove: () -> Unit
) {
    val colors = LocalAppleColors.current
    val shape = when {
        totalCount == 1 -> RoundedCornerShape(14.dp)
        index == 0 -> RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp)
        index == totalCount - 1 -> RoundedCornerShape(bottomStart = 14.dp, bottomEnd = 14.dp)
        else -> RoundedCornerShape(0.dp)
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        color = colors.card,
        shape = shape
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenChapter)
                    .padding(start = 16.dp, end = 8.dp, top = 11.dp, bottom = 11.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Star,
                    contentDescription = null,
                    tint = starColor,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = SiteParser.cleanChapterTitle(bookmark.chapterTitle, bookTitle),
                        color = colors.primaryText,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (bookmark.chapterIndex >= 0) {
                        Text(
                            text = "第 ${bookmark.chapterIndex + 1} 章",
                            color = colors.tertiaryText,
                            fontSize = 11.sp
                        )
                    }
                }
                IconButton(
                    onClick = onRemove,
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "取消关键章标记",
                        tint = colors.tertiaryText,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }
            if (index < totalCount - 1) {
                AppleDivider(indent = 40.dp)
            }
        }
    }
}

@Composable
internal fun BookDetailRelatedBooksSection(
    relatedBooks: List<BookSummary>,
    onOpenBook: (String) -> Unit
) {
    val colors = LocalAppleColors.current
    Spacer(modifier = Modifier.height(18.dp))
    Text(
        text = "类似推荐",
        color = colors.primaryText,
        fontSize = 18.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
    )
    LazyRow(
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(relatedBooks, key = { it.bookId }) { rel ->
            Column(
                modifier = Modifier
                    .width(96.dp)
                    .clickable { onOpenBook(rel.bookId) }
            ) {
                AppleBookCover(
                    bookId = rel.bookId,
                    title = rel.title,
                    coverUrl = rel.coverUrl,
                    modifier = Modifier
                        .width(96.dp)
                        .height(130.dp),
                    cornerRadius = 8.dp
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = rel.title,
                    color = colors.primaryText,
                    fontSize = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun MetaPill(text: String) {
    val colors = LocalAppleColors.current
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = colors.card.copy(alpha = 0.85f)
    ) {
        Text(
            text = text,
            color = colors.secondaryText,
            fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}
