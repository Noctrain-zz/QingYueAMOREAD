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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.qingyue.reader.data.model.BookSummary
import com.qingyue.reader.data.model.SiteSourceKind
import com.qingyue.reader.data.remote.SiteClient
import com.qingyue.reader.data.repository.BookRepository
import com.qingyue.reader.ui.components.AppleDivider
import com.qingyue.reader.ui.components.AppleErrorView
import com.qingyue.reader.ui.components.AppleLoadingView
import com.qingyue.reader.ui.components.ApplePaginationBar
import com.qingyue.reader.ui.theme.LocalAppleColors
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SearchUiState(
    val query: String = "",
    val submittedQuery: String = "",
    val results: List<BookSummary> = emptyList(),
    val currentPage: Int = 1,
    val totalPages: Int = 1,
    val prevPageUrl: String? = null,
    val nextPageUrl: String? = null,
    val pageUrls: Map<Int, String> = emptyMap(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val isChallengeError: Boolean = false,
    val loadedSourceKind: SiteSourceKind? = null,
    val scrollResetVersion: Int = 0
)

class SearchViewModel(private val repository: BookRepository) : ViewModel() {
    private val _uiState = MutableStateFlow(SearchUiState())
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    private var searchJob: Job? = null

    fun syncSourceKind(kind: SiteSourceKind) {
        val prev = _uiState.value.loadedSourceKind
        if (prev != null && prev != kind) {
            searchJob?.cancel()
            _uiState.update {
                SearchUiState(loadedSourceKind = kind, scrollResetVersion = it.scrollResetVersion)
            }
        } else if (prev == null) {
            _uiState.update { it.copy(loadedSourceKind = kind) }
        }
    }

    fun onQueryChange(value: String) {
        _uiState.update { it.copy(query = value) }
    }

    fun clearSearch() {
        searchJob?.cancel()
        _uiState.update {
            SearchUiState(
                loadedSourceKind = it.loadedSourceKind,
                scrollResetVersion = it.scrollResetVersion
            )
        }
    }

    fun clearRecentSearches() {
        viewModelScope.launch {
            repository.preferences.clearRecentSearches()
        }
    }

    fun resolveTargetPageUrl(targetPage: Int): String? {
        val state = _uiState.value
        state.pageUrls[targetPage]?.let { return it }
        if (targetPage == state.currentPage + 1 && state.nextPageUrl != null) return state.nextPageUrl
        if (targetPage == state.currentPage - 1 && state.prevPageUrl != null) return state.prevPageUrl
        val sample = state.nextPageUrl ?: state.prevPageUrl ?: state.pageUrls.values.firstOrNull() ?: return null
        if (sample.contains("pageno=")) {
            return sample.replace(Regex("pageno=\\d+"), "pageno=$targetPage")
        }
        val replaced = sample.replace(Regex("_\\d+\\.html(?:[?#].*)?$"), "_$targetPage.html")
        return if (replaced != sample) replaced else null
    }

    fun search(keyword: String, page: Int = 1, explicitUrl: String? = null) {
        val trimmed = keyword.trim()
        if (trimmed.isEmpty()) return

        searchJob?.cancel()
        val isNewQueryOrFirstPage = page <= 1 || trimmed != _uiState.value.submittedQuery
        _uiState.update {
            it.copy(
                query = trimmed,
                submittedQuery = trimmed,
                results = if (isNewQueryOrFirstPage) emptyList() else it.results,
                currentPage = if (isNewQueryOrFirstPage) 1 else it.currentPage,
                totalPages = if (isNewQueryOrFirstPage) 1 else it.totalPages,
                prevPageUrl = if (isNewQueryOrFirstPage) null else it.prevPageUrl,
                nextPageUrl = if (isNewQueryOrFirstPage) null else it.nextPageUrl,
                pageUrls = if (isNewQueryOrFirstPage) emptyMap() else it.pageUrls,
                isLoading = true,
                errorMessage = null,
                isChallengeError = false
            )
        }

        searchJob = viewModelScope.launch {
            runCatching {
                repository.search(trimmed, page, explicitUrl)
            }.onSuccess { paged ->
                _uiState.update {
                    it.copy(
                        results = paged.books,
                        currentPage = paged.currentPage,
                        totalPages = paged.totalPages,
                        prevPageUrl = paged.prevPageUrl,
                        nextPageUrl = paged.nextPageUrl,
                        pageUrls = paged.pageUrls,
                        isLoading = false,
                        errorMessage = null,
                        isChallengeError = false,
                        scrollResetVersion = it.scrollResetVersion + 1
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        isChallengeError = err is SiteClient.ChallengeRequiredException ||
                            err.message?.contains("人机验证") == true,
                        errorMessage = err.message ?: "搜索失败"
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
                    return SearchViewModel(repository) as T
                }
            }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    repository: BookRepository,
    onBack: () -> Unit,
    onOpenBook: (String) -> Unit,
    onOpenAuthor: (authorId: String?, authorName: String) -> Unit
) {
    val colors = LocalAppleColors.current
    val searchViewModel: SearchViewModel = viewModel(
        factory = remember(repository) { SearchViewModel.factory(repository) }
    )
    val uiState by searchViewModel.uiState.collectAsStateWithLifecycle()
    val prefs by repository.preferences.preferencesFlow.collectAsStateWithLifecycle(initialValue = null)
    val verificationVersion by repository.verificationVersion.collectAsStateWithLifecycle()
    val recentSearches = prefs?.recentSearches.orEmpty()

    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val listState = rememberLazyListState()
    var lastHandledResetVersion by rememberSaveable { mutableIntStateOf(uiState.scrollResetVersion) }
    var lastHandledVerifyVersion by rememberSaveable { mutableIntStateOf(verificationVersion) }

    fun submitSearch(keyword: String, page: Int = 1, explicitUrl: String? = null) {
        val clean = keyword.replace("\r", "").replace("\n", "").trim()
        if (clean.isEmpty()) return
        keyboard?.hide()
        focusManager.clearFocus()
        searchViewModel.search(clean, page, explicitUrl)
    }

    LaunchedEffect(prefs?.activeSourceKind) {
        prefs?.activeSourceKind?.let { searchViewModel.syncSourceKind(it) }
    }

    LaunchedEffect(verificationVersion) {
        if (verificationVersion != lastHandledVerifyVersion) {
            lastHandledVerifyVersion = verificationVersion
            if (uiState.errorMessage != null && uiState.submittedQuery.isNotBlank()) {
                submitSearch(uiState.submittedQuery, uiState.currentPage, null)
            }
        }
    }

    // Only auto-focus empty search input on fresh entry; preserve view & avoid popping keyboard on back return
    LaunchedEffect(Unit) {
        if (uiState.query.isEmpty() && uiState.submittedQuery.isEmpty()) {
            focusRequester.requestFocus()
        }
    }

    LaunchedEffect(uiState.scrollResetVersion) {
        if (uiState.scrollResetVersion != lastHandledResetVersion) {
            lastHandledResetVersion = uiState.scrollResetVersion
            listState.scrollToItem(0)
        }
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
                        BasicTextField(
                            value = uiState.query,
                            onValueChange = { incoming ->
                                val hasNewline = incoming.contains('\n') || incoming.contains('\r')
                                val sanitized = incoming.replace("\r", "").replace("\n", "")
                                searchViewModel.onQueryChange(sanitized)
                                if (hasNewline && sanitized.isNotBlank()) {
                                    submitSearch(sanitized, 1)
                                }
                            },
                            singleLine = true,
                            textStyle = TextStyle(
                                color = colors.primaryText,
                                fontSize = 15.sp
                            ),
                            cursorBrush = SolidColor(colors.accent),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(
                                onSearch = { submitSearch(uiState.query, 1) },
                                onDone = { submitSearch(uiState.query, 1) },
                                onGo = { submitSearch(uiState.query, 1) },
                                onSend = { submitSearch(uiState.query, 1) }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(focusRequester)
                                .onPreviewKeyEvent { event ->
                                    if (event.key == Key.Enter || event.key == Key.NumPadEnter) {
                                        if (event.type == KeyEventType.KeyUp) {
                                            submitSearch(uiState.query, 1)
                                        }
                                        true
                                    } else {
                                        false
                                    }
                                }
                        )
                    }
                    if (uiState.query.isNotEmpty()) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "清空",
                            tint = colors.secondaryText,
                            modifier = Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .clickable { searchViewModel.clearSearch() }
                        )
                    }
                }
            }

            TextButton(onClick = { submitSearch(uiState.query, 1) }) {
                Text(
                    text = "搜索",
                    color = colors.accentBlue,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp
                )
            }
        }

        when {
            uiState.submittedQuery.isEmpty() -> {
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
                            IconButton(onClick = { searchViewModel.clearRecentSearches() }) {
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
                                        .clickable { submitSearch(term, 1) }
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
                                text = "支持书名、作者与已收录简介关键词检索（自动兼容 UTF-8 / GBK）",
                                color = colors.secondaryText,
                                fontSize = 14.sp
                            )
                        }
                    }
                }
            }
            uiState.isLoading && uiState.results.isEmpty() -> AppleLoadingView("正在检索 “${uiState.submittedQuery}”...")
            uiState.errorMessage != null && uiState.results.isEmpty() -> AppleErrorView(
                errorMessage = uiState.errorMessage!!,
                onRetry = { submitSearch(uiState.submittedQuery, uiState.currentPage, null) },
                verifyActionLabel = if (uiState.isChallengeError || uiState.errorMessage?.contains("人机验证") == true) {
                    "打开网页验证"
                } else {
                    null
                },
                onVerifyAction = {
                    repository.requestManualVerification(prefs?.baseUrl.orEmpty())
                }
            )
            uiState.results.isEmpty() -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "未找到与 “${uiState.submittedQuery}” 相关的书籍",
                        color = colors.secondaryText,
                        fontSize = 15.sp
                    )
                }
            }
            else -> {
                Column(modifier = Modifier.fillMaxSize()) {
                    if (uiState.isLoading && uiState.results.isNotEmpty()) {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.dp),
                            color = colors.accent,
                            trackColor = colors.separator.copy(alpha = 0.4f)
                        )
                    }
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp)
                    ) {
                    item {
                        Text(
                            text = "找到相关作品 · 第 ${uiState.currentPage}/${uiState.totalPages} 页",
                            color = colors.secondaryText,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(bottom = 10.dp)
                        )
                    }
                    itemsIndexed(uiState.results, key = { idx, b -> "${uiState.currentPage}_${b.bookId}_$idx" }) { idx, book ->
                        val shape = when {
                            uiState.results.size == 1 -> RoundedCornerShape(14.dp)
                            idx == 0 -> RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp)
                            idx == uiState.results.lastIndex -> RoundedCornerShape(bottomStart = 14.dp, bottomEnd = 14.dp)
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
                                    onAuthorClick = { aId, aName -> onOpenAuthor(aId, aName) },
                                    showSummary = true
                                )
                                if (idx < uiState.results.lastIndex) {
                                    AppleDivider(indent = 16.dp)
                                }
                            }
                        }
                    }

                    if (uiState.totalPages > 1 || uiState.nextPageUrl != null || uiState.prevPageUrl != null) {
                        item {
                            ApplePaginationBar(
                                currentPage = uiState.currentPage,
                                totalPages = uiState.totalPages,
                                hasPrev = uiState.currentPage > 1 || uiState.prevPageUrl != null,
                                hasNext = uiState.currentPage < uiState.totalPages || uiState.nextPageUrl != null,
                                isLoading = uiState.isLoading,
                                onPrev = {
                                    val target = (uiState.currentPage - 1).coerceAtLeast(1)
                                    submitSearch(
                                        uiState.submittedQuery,
                                        target,
                                        searchViewModel.resolveTargetPageUrl(target)
                                    )
                                },
                                onNext = {
                                    val target = uiState.currentPage + 1
                                    submitSearch(
                                        uiState.submittedQuery,
                                        target,
                                        searchViewModel.resolveTargetPageUrl(target)
                                    )
                                },
                                onJumpToPage = { target ->
                                    submitSearch(
                                        uiState.submittedQuery,
                                        target,
                                        searchViewModel.resolveTargetPageUrl(target)
                                    )
                                }
                            )
                        }
                    }
                }
                }
            }
        }
    }
}
