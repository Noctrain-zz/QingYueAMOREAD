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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.qingyue.reader.data.model.BookSummary
import com.qingyue.reader.data.model.HomeData
import com.qingyue.reader.data.model.SiteCatalog
import com.qingyue.reader.data.model.SiteSourceKind
import com.qingyue.reader.data.remote.SiteClient
import com.qingyue.reader.data.remote.SiteParser
import com.qingyue.reader.data.repository.BookRepository
import com.qingyue.reader.ui.components.AppleBookCover
import com.qingyue.reader.ui.components.AppleDivider
import com.qingyue.reader.ui.components.AppleErrorView
import com.qingyue.reader.ui.components.AppleInsetGroupedCard
import com.qingyue.reader.ui.components.AppleScrollToTopButton
import com.qingyue.reader.ui.components.AppleLoadingView
import com.qingyue.reader.ui.theme.LocalAppleColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DiscoverUiState(
    val homeData: HomeData? = null,
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val errorMessage: String? = null,
    val isChallengeError: Boolean = false,
    val loadedSourceKind: SiteSourceKind? = null,
    val loadedBaseUrl: String? = null
)

class DiscoverViewModel(private val repository: BookRepository) : ViewModel() {
    private val _uiState = MutableStateFlow(DiscoverUiState())
    val uiState: StateFlow<DiscoverUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null

    fun ensureLoaded(sourceKind: SiteSourceKind, currentBaseUrl: String) {
        val state = _uiState.value
        if (state.homeData != null &&
            state.loadedSourceKind == sourceKind &&
            state.loadedBaseUrl == currentBaseUrl
        ) {
            return
        }
        val sourceChanged = state.loadedSourceKind != null && state.loadedSourceKind != sourceKind
        loadHome(sourceKind = sourceKind, currentBaseUrl = currentBaseUrl, refresh = false, clearExisting = sourceChanged)
    }

    fun refresh(sourceKind: SiteSourceKind, currentBaseUrl: String) {
        loadHome(sourceKind = sourceKind, currentBaseUrl = currentBaseUrl, refresh = true, clearExisting = false)
    }

    private fun loadHome(
        sourceKind: SiteSourceKind,
        currentBaseUrl: String,
        refresh: Boolean,
        clearExisting: Boolean
    ) {
        loadJob?.cancel()
        _uiState.update { state ->
            val retainedHome = if (clearExisting) null else state.homeData
            state.copy(
                homeData = retainedHome,
                isLoading = if (refresh) false else retainedHome == null,
                isRefreshing = refresh,
                errorMessage = null,
                isChallengeError = false
            )
        }
        loadJob = viewModelScope.launch {
            runCatching { repository.getHome() }
                .onSuccess { home ->
                    _uiState.update {
                        it.copy(
                            homeData = home,
                            isLoading = false,
                            isRefreshing = false,
                            errorMessage = null,
                            isChallengeError = false,
                            loadedSourceKind = sourceKind,
                            loadedBaseUrl = currentBaseUrl
                        )
                    }
                }
                .onFailure { err ->
                    if (err is CancellationException) throw err
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isRefreshing = false,
                            isChallengeError = err is SiteClient.ChallengeRequiredException ||
                                err.message?.contains("人机验证") == true,
                            errorMessage = err.message ?: "网络连接失败，请检查域名设置"
                        )
                    }
                }
        }
    }

    companion object {
        fun factory(repository: BookRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return DiscoverViewModel(repository) as T
                }
            }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiscoverScreen(
    repository: BookRepository,
    bottomInsetPadding: Dp,
    scrollToTopSignal: Int = 0,
    onOpenSearch: () -> Unit,
    onOpenBook: (String) -> Unit,
    onOpenAuthor: (authorId: String?, authorName: String) -> Unit,
    onOpenBrowseCategory: (categoryId: String, order: String) -> Unit,
    onOpenSettings: () -> Unit
) {
    val colors = LocalAppleColors.current
    val discoverViewModel: DiscoverViewModel = viewModel(
        factory = remember(repository) { DiscoverViewModel.factory(repository) }
    )
    val uiState by discoverViewModel.uiState.collectAsStateWithLifecycle()
    val prefs by repository.preferences.preferencesFlow.collectAsStateWithLifecycle(initialValue = null)
    val verificationVersion by repository.verificationVersion.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val showScrollToTop by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex >= 3 ||
                (listState.firstVisibleItemIndex >= 2 && listState.firstVisibleItemScrollOffset > 200)
        }
    }
    var lastHandledScrollTopSignal by rememberSaveable { mutableIntStateOf(scrollToTopSignal) }
    var lastHandledVerifyVersion by rememberSaveable { mutableIntStateOf(verificationVersion) }

    val activeKind = prefs?.activeSourceKind
    val activeBaseUrl = prefs?.baseUrl
    LaunchedEffect(activeKind, activeBaseUrl) {
        if (activeKind != null && activeBaseUrl != null) {
            discoverViewModel.ensureLoaded(activeKind, activeBaseUrl)
        }
    }

    LaunchedEffect(verificationVersion) {
        if (verificationVersion != lastHandledVerifyVersion) {
            lastHandledVerifyVersion = verificationVersion
            if (activeKind != null && activeBaseUrl != null && (uiState.homeData == null || uiState.errorMessage != null)) {
                discoverViewModel.refresh(activeKind, activeBaseUrl)
            }
        }
    }

    LaunchedEffect(scrollToTopSignal) {
        if (scrollToTopSignal != lastHandledScrollTopSignal) {
            lastHandledScrollTopSignal = scrollToTopSignal
            listState.animateScrollToItem(0)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        val resolvedKind = activeKind ?: SiteCatalog.DEFAULT_SOURCE_KIND
        when {
            uiState.isLoading && uiState.homeData == null -> AppleLoadingView("正在连接书城...")
            uiState.errorMessage != null && uiState.homeData == null -> AppleErrorView(
                errorMessage = uiState.errorMessage!!,
                onRetry = { discoverViewModel.refresh(resolvedKind, activeBaseUrl.orEmpty()) },
                onOpenSettings = onOpenSettings,
                verifyActionLabel = if (uiState.isChallengeError || uiState.errorMessage?.contains("人机验证") == true) {
                    "打开网页验证"
                } else {
                    null
                },
                onVerifyAction = {
                    repository.requestManualVerification(activeBaseUrl.orEmpty())
                }
            )
            else -> {
                val data = uiState.homeData ?: return@Column
                PullToRefreshBox(
                    isRefreshing = uiState.isRefreshing,
                    onRefresh = { discoverViewModel.refresh(resolvedKind, activeBaseUrl.orEmpty()) },
                    modifier = Modifier.fillMaxSize()
                ) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = bottomInsetPadding + 74.dp)
                    ) {
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 20.dp, end = 12.dp, top = 16.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "发现",
                                    style = MaterialTheme.typography.displaySmall,
                                    color = colors.primaryText
                                )
                                IconButton(onClick = { discoverViewModel.refresh(resolvedKind, activeBaseUrl.orEmpty()) }) {
                                    Icon(
                                        imageVector = Icons.Rounded.Refresh,
                                        contentDescription = "刷新",
                                        tint = colors.secondaryText
                                    )
                                }
                            }
                        }

                        if (uiState.errorMessage != null) {
                            item(key = "discover_refresh_error") {
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp, vertical = 4.dp),
                                    shape = RoundedCornerShape(12.dp),
                                    color = colors.card
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = "刷新失败：${uiState.errorMessage}",
                                            color = colors.accent,
                                            fontSize = 12.5.sp,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (uiState.isChallengeError || uiState.errorMessage?.contains("人机验证") == true) {
                                            TextButton(
                                                onClick = { repository.requestManualVerification(activeBaseUrl.orEmpty()) }
                                            ) {
                                                Text("去验证", color = colors.accent, fontSize = 12.5.sp)
                                            }
                                        }
                                        TextButton(
                                            onClick = { discoverViewModel.refresh(resolvedKind, activeBaseUrl.orEmpty()) }
                                        ) {
                                            Text("重试", color = colors.accentBlue, fontSize = 12.5.sp)
                                        }
                                    }
                                }
                            }
                        }

                        // Apple-style Search Capsule
                        item {
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 6.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable(onClick = onOpenSearch),
                                shape = RoundedCornerShape(12.dp),
                                color = colors.pillFill
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Search,
                                        contentDescription = null,
                                        tint = colors.secondaryText,
                                        modifier = Modifier.size(19.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "搜索书名、作者或简介...",
                                        color = colors.secondaryText,
                                        fontSize = 15.sp
                                    )
                                }
                            }
                        }

                        // Quick category pills
                        item {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val quickCats = if (resolvedKind == SiteSourceKind.PRIMARY_BRANCH) {
                                    listOf(
                                        "1" to "玄幻奇幻",
                                        "2" to "仙侠武侠",
                                        "3" to "都市言情",
                                        "4" to "穿越历史",
                                        "5" to "科幻灵异",
                                        "6" to "藏经阁"
                                    )
                                } else {
                                    listOf(
                                        "8" to "其他精选",
                                        "2" to "都市言情",
                                        "3" to "仙侠武侠",
                                        "4" to "玄幻奇幻",
                                        "1" to "穿越历史"
                                    )
                                }
                                val defaultOrder = SiteCatalog.defaultOrderFor(resolvedKind)
                                items(quickCats) { (catId, label) ->
                                    Surface(
                                        shape = CircleShape,
                                        color = colors.card,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .clickable { onOpenBrowseCategory(catId, defaultOrder) }
                                    ) {
                                        Text(
                                            text = label,
                                            color = colors.primaryText,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Medium,
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                                        )
                                    }
                                }
                            }
                        }

                        // Featured horizontal shelf
                        val shelfBooks = (data.featuredBanners + data.finishedBooks)
                            .distinctBy { it.bookId }
                            .take(12)
                        if (shelfBooks.isNotEmpty()) {
                            item {
                                SectionHeader(title = "编辑精选", subtitle = "站内精选推荐")
                            }
                            item {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    items(shelfBooks, key = { it.bookId }) { book ->
                                        Column(
                                            modifier = Modifier
                                                .width(114.dp)
                                                .clickable { onOpenBook(book.bookId) }
                                        ) {
                                            AppleBookCover(
                                                bookId = book.bookId,
                                                title = book.title,
                                                author = book.author,
                                                coverUrl = book.coverUrl,
                                                modifier = Modifier
                                                    .width(114.dp)
                                                    .height(154.dp),
                                                cornerRadius = 10.dp
                                            )
                                            Spacer(modifier = Modifier.height(8.dp))
                                            Text(
                                                text = book.title,
                                                color = colors.primaryText,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                lineHeight = 17.sp
                                            )
                                            if (book.author.isNotBlank()) {
                                                Text(
                                                    text = book.author,
                                                    color = colors.secondaryText,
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

                        // Hot recommendations list (including the leading featured book)
                        val hotBooks = (listOfNotNull(data.hotFeatured) + data.hotList)
                            .distinctBy { it.bookId }
                        if (hotBooks.isNotEmpty()) {
                            item {
                                Spacer(modifier = Modifier.height(14.dp))
                                SectionHeader(
                                    title = "人气推荐",
                                    subtitle = "书友热读短篇与连载",
                                    actionLabel = "更多与翻页 ›",
                                    onActionClick = {
                                        onOpenBrowseCategory(
                                            "",
                                            if (resolvedKind == SiteSourceKind.PRIMARY_BRANCH) "monthvisit" else "2"
                                        )
                                    }
                                )
                            }
                            item {
                                CompactBookCard(
                                    books = hotBooks,
                                    onOpenBook = onOpenBook,
                                    onOpenAuthor = onOpenAuthor
                                )
                            }
                        }

                        // New books recommendations list
                        val newBooks = data.newBooks.distinctBy { it.bookId }
                        if (newBooks.isNotEmpty()) {
                            item {
                                Spacer(modifier = Modifier.height(14.dp))
                                SectionHeader(
                                    title = "新书推荐",
                                    subtitle = "近期新入库作品",
                                    actionLabel = "更多与翻页 ›",
                                    onActionClick = {
                                        onOpenBrowseCategory(
                                            "",
                                            if (resolvedKind == SiteSourceKind.PRIMARY_BRANCH) "postdate" else "3"
                                        )
                                    }
                                )
                            }
                            item {
                                CompactBookCard(
                                    books = newBooks,
                                    onOpenBook = onOpenBook,
                                    onOpenAuthor = onOpenAuthor
                                )
                            }
                        }

                        // Recent updates feed
                        if (data.recentUpdates.isNotEmpty()) {
                            item {
                                Spacer(modifier = Modifier.height(16.dp))
                                SectionHeader(
                                    title = "最近更新",
                                    subtitle = "实时同步最新章节",
                                    actionLabel = "全部更新翻页 ›",
                                    onActionClick = {
                                        onOpenBrowseCategory("", SiteCatalog.defaultOrderFor(resolvedKind))
                                    }
                                )
                            }
                            item {
                                AppleInsetGroupedCard(
                                    modifier = Modifier.padding(horizontal = 20.dp)
                                ) {
                                    data.recentUpdates.forEachIndexed { idx, book ->
                                        UpdateBookRow(
                                            book = book,
                                            onClick = { onOpenBook(book.bookId) },
                                            onAuthorClick = { authorId, authorName ->
                                                onOpenAuthor(authorId, authorName)
                                            }
                                        )
                                        if (idx < data.recentUpdates.lastIndex) {
                                            AppleDivider(indent = 16.dp)
                                        }
                                    }
                                }
                            }
                            item {
                                Spacer(modifier = Modifier.height(12.dp))
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable {
                                            onOpenBrowseCategory("", SiteCatalog.defaultOrderFor(resolvedKind))
                                        },
                                    shape = RoundedCornerShape(14.dp),
                                    color = colors.card
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 14.dp),
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "查看全部更新与翻页",
                                            color = colors.accentBlue,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Icon(
                                            imageVector = Icons.Rounded.ChevronRight,
                                            contentDescription = null,
                                            tint = colors.accentBlue,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    AppleScrollToTopButton(
                        visible = showScrollToTop,
                        onClick = { scope.launch { listState.animateScrollToItem(0) } },
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 18.dp, bottom = bottomInsetPadding + 14.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(
    title: String,
    subtitle: String? = null,
    actionLabel: String? = null,
    onActionClick: (() -> Unit)? = null
) {
    val colors = LocalAppleColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Bottom
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                color = colors.primaryText
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    color = colors.secondaryText,
                    fontSize = 13.sp
                )
            }
        }
        if (actionLabel != null && onActionClick != null) {
            TextButton(onClick = onActionClick) {
                Text(
                    text = actionLabel,
                    color = colors.accentBlue,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

@Composable
private fun CompactBookCard(
    books: List<BookSummary>,
    onOpenBook: (String) -> Unit,
    onOpenAuthor: (authorId: String?, authorName: String) -> Unit
) {
    AppleInsetGroupedCard(
        modifier = Modifier.padding(horizontal = 20.dp)
    ) {
        books.forEachIndexed { idx, book ->
            CompactBookRow(
                book = book,
                onClick = { onOpenBook(book.bookId) },
                onAuthorClick = {
                    onOpenAuthor(book.authorId, book.author)
                }
            )
            if (idx < books.lastIndex) {
                AppleDivider(indent = 16.dp)
            }
        }
    }
}

@Composable
private fun CompactBookRow(
    book: BookSummary,
    onClick: () -> Unit,
    onAuthorClick: () -> Unit
) {
    val colors = LocalAppleColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val compactCat = book.category
            .trim()
            .takeIf { it.isNotBlank() && !it.contains("其他") && !it.contains("综合") }
            ?.substringBefore("·")
            ?.take(2)
        if (!compactCat.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = colors.pillFill
            ) {
                Text(
                    text = compactCat,
                    color = colors.secondaryText,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
        }
        Text(
            text = book.title,
            color = colors.primaryText,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (book.author.isNotBlank()) {
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = book.author,
                color = colors.accentBlue,
                fontSize = 13.sp,
                maxLines = 1,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClick = onAuthorClick)
                    .padding(horizontal = 8.dp, vertical = 5.dp)
            )
        }
        Spacer(modifier = Modifier.width(4.dp))
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = colors.tertiaryText,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
fun UpdateBookRow(
    book: BookSummary,
    onClick: () -> Unit,
    onAuthorClick: ((authorId: String?, authorName: String) -> Unit)? = null,
    showSummary: Boolean = false
) {
    val colors = LocalAppleColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = book.title,
                color = colors.primaryText,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            val rightMeta = book.updatedAt.ifBlank { book.status }
            if (rightMeta.isNotBlank()) {
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = rightMeta,
                    color = colors.secondaryText,
                    fontSize = 12.sp
                )
            }
        }
        if (book.latestChapterTitle.isNotBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = SiteParser.cleanChapterTitle(book.latestChapterTitle, book.title),
                color = colors.secondaryText,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (showSummary && book.summary.isNotBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = book.summary,
                color = colors.secondaryText,
                fontSize = 12.5.sp,
                lineHeight = 18.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.height(5.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (book.author.isNotBlank()) {
                if (onAuthorClick != null) {
                    Text(
                        text = book.author,
                        color = colors.accentBlue,
                        fontSize = 12.sp,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onAuthorClick(book.authorId, book.author) }
                            .padding(horizontal = 6.dp, vertical = 4.dp)
                    )
                } else {
                    Text(
                        text = book.author,
                        color = colors.tertiaryText,
                        fontSize = 12.sp,
                        maxLines = 1
                    )
                }
            }
            if (book.wordCount.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(5.dp),
                    color = colors.pillFill
                ) {
                    Text(
                        text = SiteParser.formatWordCount(book.wordCount),
                        color = colors.secondaryText,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        }
    }
}
