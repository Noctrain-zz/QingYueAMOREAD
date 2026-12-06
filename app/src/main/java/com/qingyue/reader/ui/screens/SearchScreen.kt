package com.qingyue.reader.ui.screens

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingyue.reader.data.model.BookSummary
import com.qingyue.reader.data.repository.BookRepository
import com.qingyue.reader.ui.components.AppleDivider
import com.qingyue.reader.ui.components.AppleErrorView
import com.qingyue.reader.ui.components.AppleLoadingView
import com.qingyue.reader.ui.components.ApplePaginationBar
import com.qingyue.reader.ui.theme.LocalAppleColors
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    repository: BookRepository,
    onBack: () -> Unit,
    onOpenBook: (String) -> Unit,
    onOpenAuthor: (authorId: String?, authorName: String) -> Unit
) {
    val colors = LocalAppleColors.current
    val scope = rememberCoroutineScope()
    val prefs by repository.preferences.preferencesFlow.collectAsState(initial = null)
    val recentSearches = prefs?.recentSearches.orEmpty()

    var query by remember { mutableStateOf("") }
    var submittedQuery by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<BookSummary>>(emptyList()) }
    var currentPage by remember { mutableIntStateOf(1) }
    var totalPages by remember { mutableIntStateOf(1) }
    var prevPageUrl by remember { mutableStateOf<String?>(null) }
    var nextPageUrl by remember { mutableStateOf<String?>(null) }
    var pageUrls by remember { mutableStateOf<Map<Int, String>>(emptyMap()) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val listState = rememberLazyListState()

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

    fun runSearch(keyword: String, page: Int = 1, explicitUrl: String? = null) {
        val trimmed = keyword.trim()
        if (trimmed.isEmpty()) return
        query = trimmed
        submittedQuery = trimmed
        keyboard?.hide()

        scope.launch {
            isLoading = true
            errorMessage = null
            runCatching {
                repository.search(trimmed, page, explicitUrl)
            }.onSuccess { paged ->
                results = paged.books
                currentPage = paged.currentPage
                totalPages = paged.totalPages
                prevPageUrl = paged.prevPageUrl
                nextPageUrl = paged.nextPageUrl
                pageUrls = paged.pageUrls
                listState.scrollToItem(0)
            }.onFailure {
                errorMessage = it.message ?: "搜索失败"
            }
            isLoading = false
        }
    }

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.navBarGlass)
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "返回",
                    tint = colors.accentBlue
                )
            }

            Surface(
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp),
                shape = RoundedCornerShape(12.dp),
                color = colors.pillFill
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = colors.secondaryText,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) {
                            Text(
                                text = "输入书名或作者关键词",
                                color = colors.secondaryText,
                                fontSize = 15.sp
                            )
                        }
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            textStyle = TextStyle(
                                color = colors.primaryText,
                                fontSize = 15.sp
                            ),
                            cursorBrush = SolidColor(colors.accent),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { runSearch(query, 1) }),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(focusRequester)
                        )
                    }
                    if (query.isNotEmpty()) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "清空",
                            tint = colors.secondaryText,
                            modifier = Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .clickable {
                                    query = ""
                                    submittedQuery = ""
                                    results = emptyList()
                                    errorMessage = null
                                }
                        )
                    }
                }
            }

            TextButton(onClick = { runSearch(query, 1) }) {
                Text(
                    text = "搜索",
                    color = colors.accentBlue,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp
                )
            }
        }

        when {
            submittedQuery.isEmpty() -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(20.dp)
                ) {
                    if (recentSearches.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "最近搜索",
                                color = colors.primaryText,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            IconButton(
                                onClick = {
                                    scope.launch { repository.preferences.clearRecentSearches() }
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "清除历史",
                                    tint = colors.secondaryText,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            recentSearches.forEach { term ->
                                Surface(
                                    shape = CircleShape,
                                    color = colors.card,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable { runSearch(term, 1) }
                                ) {
                                    Text(
                                        text = term,
                                        color = colors.primaryText,
                                        fontSize = 13.sp,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                                    )
                                }
                            }
                        }
                    } else {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "支持书名或作者关键词检索（自动兼容 UTF-8 / GBK）",
                                color = colors.secondaryText,
                                fontSize = 14.sp
                            )
                        }
                    }
                }
            }
            isLoading && results.isEmpty() -> AppleLoadingView("正在检索 “$submittedQuery”...")
            errorMessage != null && results.isEmpty() -> AppleErrorView(
                errorMessage = errorMessage!!,
                onRetry = { runSearch(submittedQuery, currentPage, null) }
            )
            results.isEmpty() -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "未找到与 “$submittedQuery” 相关的书籍",
                        color = colors.secondaryText,
                        fontSize = 15.sp
                    )
                }
            }
            else -> {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp)
                ) {
                    item {
                        Text(
                            text = "找到相关作品 · 第 $currentPage/$totalPages 页",
                            color = colors.secondaryText,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(bottom = 10.dp)
                        )
                    }
                    itemsIndexed(results, key = { idx, b -> "${currentPage}_${b.bookId}_$idx" }) { idx, book ->
                        val shape = when {
                            results.size == 1 -> RoundedCornerShape(14.dp)
                            idx == 0 -> RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp)
                            idx == results.lastIndex -> RoundedCornerShape(bottomStart = 14.dp, bottomEnd = 14.dp)
                            else -> RoundedCornerShape(0.dp)
                        }
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = colors.card,
                            shape = shape
                        ) {
                            Column {
                                UpdateBookRow(
                                    book = book,
                                    onClick = { onOpenBook(book.bookId) },
                                    onAuthorClick = { aId, aName -> onOpenAuthor(aId, aName) }
                                )
                                if (idx < results.lastIndex) {
                                    AppleDivider(indent = 16.dp)
                                }
                            }
                        }
                    }

                    if (totalPages > 1 || nextPageUrl != null || prevPageUrl != null) {
                        item {
                            ApplePaginationBar(
                                currentPage = currentPage,
                                totalPages = totalPages,
                                hasPrev = currentPage > 1 || prevPageUrl != null,
                                hasNext = currentPage < totalPages || nextPageUrl != null,
                                isLoading = isLoading,
                                onPrev = {
                                    val target = (currentPage - 1).coerceAtLeast(1)
                                    runSearch(submittedQuery, target, resolveTargetPageUrl(target))
                                },
                                onNext = {
                                    val target = currentPage + 1
                                    runSearch(submittedQuery, target, resolveTargetPageUrl(target))
                                },
                                onJumpToPage = { target ->
                                    runSearch(submittedQuery, target, resolveTargetPageUrl(target))
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
