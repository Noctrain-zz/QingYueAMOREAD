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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingyue.reader.data.model.BookSummary
import com.qingyue.reader.data.model.RankBoard
import com.qingyue.reader.data.model.SiteCatalog
import com.qingyue.reader.data.repository.BookRepository
import com.qingyue.reader.ui.components.AppleDivider
import com.qingyue.reader.ui.components.AppleErrorView
import com.qingyue.reader.ui.components.AppleInsetGroupedCard
import com.qingyue.reader.ui.components.AppleLoadingView
import com.qingyue.reader.ui.components.ApplePaginationBar
import com.qingyue.reader.ui.components.AppleSegmentedControl
import com.qingyue.reader.ui.components.FilterChipPill
import com.qingyue.reader.ui.theme.LocalAppleColors
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowseScreen(
    repository: BookRepository,
    initialCategoryId: String,
    initialOrder: String,
    browseNavVersion: Int,
    bottomInsetPadding: Dp,
    scrollToTopSignal: Int = 0,
    onOpenBook: (String) -> Unit,
    onOpenAuthor: (authorId: String?, authorName: String) -> Unit,
    onOpenSettings: () -> Unit
) {
    val colors = LocalAppleColors.current
    val scope = rememberCoroutineScope()

    var selectedSegment by remember { mutableIntStateOf(0) } // 0: 分类书库, 1: 排行榜
    var selectedCategoryId by remember(browseNavVersion) { mutableStateOf(initialCategoryId) }
    var selectedOrder by remember(browseNavVersion) { mutableStateOf(initialOrder) }
    var finishedOnly by remember { mutableStateOf(false) }

    var books by remember { mutableStateOf<List<BookSummary>>(emptyList()) }
    var currentPage by remember { mutableIntStateOf(1) }
    var totalPages by remember { mutableIntStateOf(1) }
    var prevPageUrl by remember { mutableStateOf<String?>(null) }
    var nextPageUrl by remember { mutableStateOf<String?>(null) }
    var pageUrls by remember { mutableStateOf<Map<Int, String>>(emptyMap()) }
    var isLoadingLibrary by remember { mutableStateOf(true) }
    var isRefreshingLibrary by remember { mutableStateOf(false) }
    var libraryError by remember { mutableStateOf<String?>(null) }

    var rankBoards by remember { mutableStateOf<List<RankBoard>>(emptyList()) }
    var selectedBoardIndex by remember { mutableIntStateOf(0) }
    var selectedTabIndex by remember { mutableIntStateOf(0) }
    var isLoadingRanks by remember { mutableStateOf(false) }
    var isRefreshingRanks by remember { mutableStateOf(false) }
    var rankError by remember { mutableStateOf<String?>(null) }

    val listState = rememberLazyListState()
    val categoryRowState = rememberLazyListState()

    LaunchedEffect(scrollToTopSignal) {
        if (scrollToTopSignal > 0) {
            listState.animateScrollToItem(0)
        }
    }

    fun resolveTargetPageUrl(targetPage: Int): String? {
        pageUrls[targetPage]?.let { return it }
        if (targetPage == currentPage + 1 && nextPageUrl != null) return nextPageUrl
        if (targetPage == currentPage - 1 && prevPageUrl != null) return prevPageUrl
        val sample = nextPageUrl ?: prevPageUrl ?: pageUrls.values.firstOrNull() ?: return null
        if (sample.contains("pageno=")) {
            return sample.replace(Regex("pageno=\\d+"), "pageno=$targetPage")
        }
        val replaced = sample.replace(Regex("_\\d+\\.html(?:[?#].*)?$"), "_$targetPage.html")
        return if (replaced != sample) replaced else null
    }

    fun loadLibrary(page: Int, explicitUrl: String? = null, isPullRefresh: Boolean = false) {
        scope.launch {
            if (isPullRefresh) isRefreshingLibrary = true else isLoadingLibrary = true
            libraryError = null
            runCatching {
                repository.getShuku(
                    categoryId = selectedCategoryId,
                    order = selectedOrder,
                    finishedOnly = finishedOnly,
                    page = page,
                    explicitUrl = explicitUrl
                )
            }.onSuccess { paged ->
                books = paged.books
                currentPage = paged.currentPage
                totalPages = paged.totalPages
                prevPageUrl = paged.prevPageUrl
                nextPageUrl = paged.nextPageUrl
                pageUrls = paged.pageUrls
                listState.scrollToItem(0)
            }.onFailure {
                libraryError = it.message ?: "加载书库失败"
            }
            isLoadingLibrary = false
            isRefreshingLibrary = false
        }
    }

    fun loadRanks(isPullRefresh: Boolean = false) {
        scope.launch {
            if (isPullRefresh) isRefreshingRanks = true else isLoadingRanks = true
            rankError = null
            runCatching { repository.getTopRanks() }
                .onSuccess {
                    rankBoards = it
                    if (!isPullRefresh) {
                        selectedBoardIndex = 0
                        selectedTabIndex = 0
                    }
                }
                .onFailure { rankError = it.message ?: "加载排行榜失败" }
            isLoadingRanks = false
            isRefreshingRanks = false
        }
    }

    LaunchedEffect(selectedCategoryId, selectedOrder, finishedOnly, browseNavVersion) {
        selectedSegment = 0
        val catIdx = SiteCatalog.categories.indexOfFirst { it.id == selectedCategoryId }
        if (catIdx >= 0) {
            categoryRowState.animateScrollToItem(catIdx)
        }
        loadLibrary(1, null)
    }

    LaunchedEffect(selectedSegment) {
        listState.scrollToItem(0)
        if (selectedSegment == 1 && rankBoards.isEmpty() && !isLoadingRanks) {
            loadRanks()
        }
    }

    PullToRefreshBox(
        isRefreshing = if (selectedSegment == 0) isRefreshingLibrary else isRefreshingRanks,
        onRefresh = {
            if (selectedSegment == 0) {
                loadLibrary(currentPage, resolveTargetPageUrl(currentPage), isPullRefresh = true)
            } else {
                loadRanks(isPullRefresh = true)
            }
        },
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = bottomInsetPadding + 16.dp)
        ) {
            // Top bar inside scrollable list: visible at top, scrolls away cleanly as user reads down
            item(key = "browse_header") {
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
                        onSelected = { selectedSegment = it },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            if (selectedSegment == 0) {
                item(key = "library_filters") {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        LazyRow(
                            state = categoryRowState,
                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 3.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(SiteCatalog.categories) { cat ->
                                FilterChipPill(
                                    label = cat.label,
                                    selected = selectedCategoryId == cat.id,
                                    onClick = { selectedCategoryId = cat.id }
                                )
                            }
                        }
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(SiteCatalog.sortOptions) { sort ->
                                FilterChipPill(
                                    label = sort.label,
                                    selected = selectedOrder == sort.order,
                                    onClick = { selectedOrder = sort.order }
                                )
                            }
                            item {
                                FilterChipPill(
                                    label = "仅看完结",
                                    selected = finishedOnly,
                                    onClick = { finishedOnly = !finishedOnly }
                                )
                            }
                        }
                        if (isLoadingLibrary && books.isNotEmpty()) {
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

                when {
                    isLoadingLibrary && books.isEmpty() -> {
                        item(key = "library_loading") {
                            Box(
                                modifier = Modifier
                                    .fillParentMaxHeight(0.62f)
                                    .fillMaxWidth()
                            ) {
                                AppleLoadingView("正在加载书库...")
                            }
                        }
                    }
                    libraryError != null && books.isEmpty() -> {
                        item(key = "library_error") {
                            Box(
                                modifier = Modifier
                                    .fillParentMaxHeight(0.62f)
                                    .fillMaxWidth()
                            ) {
                                AppleErrorView(
                                    errorMessage = libraryError!!,
                                    onRetry = { loadLibrary(currentPage, null) },
                                    onOpenSettings = onOpenSettings
                                )
                            }
                        }
                    }
                    books.isEmpty() -> {
                        item(key = "library_empty") {
                            Box(
                                modifier = Modifier
                                    .fillParentMaxHeight(0.62f)
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "该分类下暂无收录书籍，试试切换“全部”或“其他小说”",
                                    color = colors.secondaryText,
                                    fontSize = 14.sp
                                )
                            }
                        }
                    }
                    else -> {
                        itemsIndexed(books, key = { idx, b -> "${currentPage}_${b.bookId}_$idx" }) { idx, book ->
                            val shape = when {
                                books.size == 1 -> RoundedCornerShape(14.dp)
                                idx == 0 -> RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp)
                                idx == books.lastIndex -> RoundedCornerShape(bottomStart = 14.dp, bottomEnd = 14.dp)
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
                                    UpdateBookRow(
                                        book = book,
                                        onClick = { onOpenBook(book.bookId) },
                                        onAuthorClick = { aId, aName -> onOpenAuthor(aId, aName) }
                                    )
                                    if (idx < books.lastIndex) {
                                        AppleDivider(indent = 16.dp)
                                    }
                                }
                            }
                        }

                        if (totalPages > 1 || nextPageUrl != null || prevPageUrl != null) {
                            item(key = "library_pagination") {
                                Box(modifier = Modifier.padding(horizontal = 20.dp)) {
                                    ApplePaginationBar(
                                        currentPage = currentPage,
                                        totalPages = totalPages,
                                        hasPrev = currentPage > 1 || prevPageUrl != null,
                                        hasNext = currentPage < totalPages || nextPageUrl != null,
                                        isLoading = isLoadingLibrary,
                                        onPrev = {
                                            val target = (currentPage - 1).coerceAtLeast(1)
                                            loadLibrary(target, resolveTargetPageUrl(target))
                                        },
                                        onNext = {
                                            val target = currentPage + 1
                                            loadLibrary(target, resolveTargetPageUrl(target))
                                        },
                                        onJumpToPage = { target ->
                                            loadLibrary(target, resolveTargetPageUrl(target))
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                when {
                    isLoadingRanks && rankBoards.isEmpty() -> {
                        item(key = "rank_loading") {
                            Box(
                                modifier = Modifier
                                    .fillParentMaxHeight(0.62f)
                                    .fillMaxWidth()
                            ) {
                                AppleLoadingView("正在获取排行榜...")
                            }
                        }
                    }
                    rankError != null && rankBoards.isEmpty() -> {
                        item(key = "rank_error") {
                            Box(
                                modifier = Modifier
                                    .fillParentMaxHeight(0.62f)
                                    .fillMaxWidth()
                            ) {
                                AppleErrorView(
                                    errorMessage = rankError!!,
                                    onRetry = { loadRanks() },
                                    onOpenSettings = onOpenSettings
                                )
                            }
                        }
                    }
                    rankBoards.isEmpty() -> {
                        item(key = "rank_empty") {
                            Box(
                                modifier = Modifier
                                    .fillParentMaxHeight(0.62f)
                                    .fillMaxWidth(),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("暂无榜单数据", color = colors.secondaryText)
                            }
                        }
                    }
                    else -> {
                        val activeBoard = rankBoards.getOrElse(selectedBoardIndex) { rankBoards.first() }
                        val activeTab = activeBoard.tabs.getOrElse(selectedTabIndex) { activeBoard.tabs.first() }

                        item(key = "rank_filters") {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                if (rankBoards.size > 1) {
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 3.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        items(rankBoards.size) { idx ->
                                            FilterChipPill(
                                                label = rankBoards[idx].boardTitle,
                                                selected = idx == selectedBoardIndex,
                                                onClick = {
                                                    selectedBoardIndex = idx
                                                    selectedTabIndex = 0
                                                }
                                            )
                                        }
                                    }
                                }
                                if (activeBoard.tabs.size > 1) {
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 4.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        items(activeBoard.tabs.size) { idx ->
                                            FilterChipPill(
                                                label = activeBoard.tabs[idx].title,
                                                selected = idx == selectedTabIndex,
                                                onClick = { selectedTabIndex = idx }
                                            )
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                            }
                        }

                        item(key = "rank_list_${selectedBoardIndex}_${selectedTabIndex}") {
                            Box(modifier = Modifier.padding(horizontal = 20.dp)) {
                                AppleInsetGroupedCard {
                                    activeTab.items.forEachIndexed { idx, item ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { onOpenBook(item.bookId) }
                                                .padding(horizontal = 16.dp, vertical = 13.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            val badgeBg = when (item.rank) {
                                                1 -> Color(0xFFD94F45)
                                                2 -> Color(0xFFE07A38)
                                                3 -> Color(0xFFD4A037)
                                                else -> colors.pillFill
                                            }
                                            val badgeFg = if (item.rank <= 3) Color.White else colors.secondaryText
                                            Box(
                                                modifier = Modifier
                                                    .size(24.dp)
                                                    .clip(RoundedCornerShape(7.dp))
                                                    .background(badgeBg),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = item.rank.toString(),
                                                    color = badgeFg,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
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
                                                if (item.author.isNotBlank()) {
                                                    Text(
                                                        text = item.author,
                                                        color = colors.accentBlue,
                                                        fontSize = 12.sp,
                                                        maxLines = 1,
                                                        modifier = Modifier
                                                            .clickable { onOpenAuthor(null, item.author) }
                                                            .padding(vertical = 1.dp)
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
                                        if (idx < activeTab.items.lastIndex) {
                                            AppleDivider(indent = 44.dp)
                                        }
                                    }
                                }
                            }
                        }

                        item(key = "rank_footer") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 12.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                TextButton(
                                    onClick = {
                                        selectedCategoryId = ""
                                        selectedOrder = when {
                                            activeTab.title.contains("字数") -> "4"
                                            activeTab.title.contains("推荐") || activeTab.title.contains("点击") -> "2"
                                            else -> "0"
                                        }
                                        selectedSegment = 0
                                    }
                                ) {
                                    Text(
                                        text = "榜单展示前 ${activeTab.items.size} 名 · 去分类书库翻页浏览完整榜单 ›",
                                        color = colors.accentBlue,
                                        fontSize = 13.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
