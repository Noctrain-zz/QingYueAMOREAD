package com.qingyue.reader.ui.screens.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingyue.reader.data.model.BookSummary
import com.qingyue.reader.data.model.CategoryOption
import com.qingyue.reader.data.model.SortOption
import com.qingyue.reader.data.remote.SiteParser
import com.qingyue.reader.ui.components.AppleDivider
import com.qingyue.reader.ui.components.AppleSegmentedControl
import com.qingyue.reader.ui.components.FilterChipPill
import com.qingyue.reader.ui.screens.UpdateBookRow
import com.qingyue.reader.ui.theme.LocalAppleColors

@Composable
internal fun BrowseHeaderSection(
    selectedSegment: Int,
    onSelectSegment: (Int) -> Unit
) {
    val colors = LocalAppleColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 8.dp)
    ) {
        Text(
            text = "书库与榜单",
            style = MaterialTheme.typography.displaySmall,
            color = colors.primaryText
        )
        Spacer(modifier = Modifier.height(10.dp))
        AppleSegmentedControl(
            options = listOf("分类书库", "排行榜"),
            selectedIndex = selectedSegment,
            onSelected = onSelectSegment,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
internal fun BrowseLibraryFiltersSection(
    categoryRowState: LazyListState,
    categories: List<CategoryOption>,
    sortOptions: List<SortOption>,
    selectedCategoryId: String,
    selectedOrder: String,
    finishedOnly: Boolean,
    showLoadingIndicator: Boolean,
    onSelectCategory: (String) -> Unit,
    onSelectOrder: (String) -> Unit,
    onToggleFinishedOnly: () -> Unit
) {
    val colors = LocalAppleColors.current
    Column(modifier = Modifier.fillMaxWidth()) {
        LazyRow(
            state = categoryRowState,
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(categories) { cat ->
                FilterChipPill(
                    label = cat.label,
                    selected = selectedCategoryId == cat.id,
                    onClick = { onSelectCategory(cat.id) }
                )
            }
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(sortOptions) { sort ->
                FilterChipPill(
                    label = sort.label,
                    selected = selectedOrder == sort.order,
                    onClick = { onSelectOrder(sort.order) }
                )
            }
            item {
                FilterChipPill(
                    label = "仅看完结",
                    selected = finishedOnly,
                    onClick = onToggleFinishedOnly
                )
            }
        }
        if (showLoadingIndicator) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
                color = colors.accent,
                trackColor = colors.separator.copy(alpha = 0.4f)
            )
        } else {
            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}

@Composable
internal fun BrowseRankFiltersSection(
    rankOptions: List<RankKindOption>,
    selectedRankKindIndex: Int,
    showLoadingIndicator: Boolean,
    onSelectRankKind: (Int) -> Unit
) {
    val colors = LocalAppleColors.current
    Column(modifier = Modifier.fillMaxWidth()) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(rankOptions.size) { idx ->
                FilterChipPill(
                    label = rankOptions[idx].label,
                    selected = idx == selectedRankKindIndex,
                    onClick = { onSelectRankKind(idx) }
                )
            }
        }
        if (showLoadingIndicator) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
                color = colors.accent,
                trackColor = colors.separator.copy(alpha = 0.4f)
            )
        } else {
            Spacer(modifier = Modifier.height(6.dp))
        }
    }
}

@Composable
internal fun BrowseLibraryBookCardItem(
    book: BookSummary,
    index: Int,
    totalCount: Int,
    onOpenBook: () -> Unit,
    onOpenAuthor: (authorId: String?, authorName: String) -> Unit
) {
    BrowseBookCardContainer(index = index, totalCount = totalCount) {
        UpdateBookRow(
            book = book,
            onClick = onOpenBook,
            onAuthorClick = onOpenAuthor
        )
        if (index < totalCount - 1) {
            AppleDivider(indent = 16.dp)
        }
    }
}

@Composable
internal fun BrowseRankBookCardItem(
    rank: Int,
    book: BookSummary,
    index: Int,
    totalCount: Int,
    onOpenBook: () -> Unit,
    onOpenAuthor: (authorId: String?, authorName: String) -> Unit
) {
    BrowseBookCardContainer(index = index, totalCount = totalCount) {
        RankBookRow(
            rank = rank,
            title = book.title,
            author = book.author,
            authorId = book.authorId,
            wordCount = book.wordCount,
            updatedAt = book.updatedAt,
            onClick = onOpenBook,
            onAuthorClick = onOpenAuthor
        )
        if (index < totalCount - 1) {
            AppleDivider(indent = 52.dp)
        }
    }
}

@Composable
private fun BrowseBookCardContainer(
    index: Int,
    totalCount: Int,
    content: @Composable ColumnScope.() -> Unit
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
        Column(content = content)
    }
}

@Composable
internal fun BrowseSwipeEdgePill(
    isPrev: Boolean,
    ready: Boolean,
    hasTarget: Boolean,
    targetPage: Int,
    totalPages: Int
) {
    val colors = LocalAppleColors.current
    val highlight = ready && hasTarget
    val pillBg = if (highlight) colors.accent else colors.card
    val pillFg = if (highlight) Color.White else colors.primaryText
    val label = when {
        !hasTarget -> if (isPrev) "已是第一页" else "已是最后一页"
        ready -> if (isPrev) "松开返回第 $targetPage 页" else "松开进入第 $targetPage 页"
        else -> if (isPrev) "右滑上一页" else "左滑下一页"
    }
    val subLabel = if (hasTarget && totalPages > 1) "$targetPage / $totalPages 页" else null

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = pillBg,
        shadowElevation = 6.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = if (isPrev) {
                    Icons.AutoMirrored.Rounded.ArrowBack
                } else {
                    Icons.AutoMirrored.Rounded.ArrowForward
                },
                contentDescription = null,
                tint = pillFg,
                modifier = Modifier.size(16.dp)
            )
            Column {
                Text(
                    text = label,
                    color = pillFg,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
                if (!subLabel.isNullOrBlank()) {
                    Text(
                        text = subLabel,
                        color = pillFg.copy(alpha = 0.78f),
                        fontSize = 11.sp,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
internal fun RankBookRow(
    rank: Int,
    title: String,
    author: String,
    authorId: String?,
    wordCount: String,
    updatedAt: String,
    onClick: () -> Unit,
    onAuthorClick: (authorId: String?, authorName: String) -> Unit
) {
    val colors = LocalAppleColors.current
    val badgeBg = when (rank) {
        1 -> Color(0xFFD94F45)
        2 -> Color(0xFFE07A38)
        3 -> Color(0xFFD4A037)
        else -> colors.pillFill
    }
    val badgeFg = if (rank <= 3) Color.White else colors.secondaryText

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .widthIn(min = 26.dp)
                .height(24.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(badgeBg)
                .padding(horizontal = 5.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = rank.toString(),
                color = badgeFg,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = colors.primaryText,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (author.isNotBlank() || wordCount.isNotBlank() || updatedAt.isNotBlank()) {
                Spacer(modifier = Modifier.height(3.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (author.isNotBlank()) {
                        Text(
                            text = author,
                            color = colors.accentBlue,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .clickable { onAuthorClick(authorId, author) }
                                .padding(vertical = 1.dp)
                        )
                    }
                    if (wordCount.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = colors.pillFill
                        ) {
                            Text(
                                text = SiteParser.formatWordCount(wordCount),
                                color = colors.secondaryText,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                    }
                    if (updatedAt.isNotBlank()) {
                        Text(
                            text = updatedAt,
                            color = colors.tertiaryText,
                            fontSize = 11.sp,
                            maxLines = 1
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.width(6.dp))
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = colors.tertiaryText,
            modifier = Modifier.size(18.dp)
        )
    }
}
