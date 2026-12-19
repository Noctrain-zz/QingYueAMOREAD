package com.qingyue.reader.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.qingyue.reader.data.local.UserPreferences
import com.qingyue.reader.data.local.UserPreferencesRepository
import com.qingyue.reader.data.model.BookSummary
import com.qingyue.reader.data.model.SiteSourceKind
import com.qingyue.reader.data.remote.SiteClient
import com.qingyue.reader.data.repository.BookRepository
import com.qingyue.reader.ui.components.AppleDivider
import com.qingyue.reader.ui.components.AppleErrorView
import com.qingyue.reader.ui.components.AppleLoadingView
import com.qingyue.reader.ui.components.ApplePaginationBar
import com.qingyue.reader.ui.components.AppleScrollToTopButton
import com.qingyue.reader.ui.components.ChapterSwipeDirection
import com.qingyue.reader.ui.components.ChapterSwipeOutcome
import com.qingyue.reader.ui.components.evaluateChapterSwipe
import com.qingyue.reader.ui.components.isHorizontalChapterGesture
import com.qingyue.reader.ui.components.isVerticalScrollGesture
import com.qingyue.reader.ui.screens.browse.BrowseSwipeEdgePill
import com.qingyue.reader.ui.theme.LocalAppleColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.abs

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
    val lastRequestedPage: Int = 1,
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

    fun removeRecentSearch(keyword: String) {
        viewModelScope.launch {
            repository.preferences.removeRecentSearch(keyword)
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

    fun resolveSavedPage(keyword: String, prefs: UserPreferences?): Int {
        val trimmed = keyword.trim()
        if (trimmed.isEmpty() || prefs == null) return 1
        val kind = _uiState.value.loadedSourceKind ?: prefs.activeSourceKind
        val key = UserPreferencesRepository.searchHistoryKey(kind, trimmed)
        return prefs.searchPageHistory[key]?.coerceAtLeast(1) ?: 1
    }

    fun search(keyword: String, page: Int = 1, explicitUrl: String? = null) {
        val trimmed = keyword.trim()
        if (trimmed.isEmpty()) return

        searchJob?.cancel()
        val safePage = page.coerceAtLeast(1)
        val isNewQuery = trimmed != _uiState.value.submittedQuery
        val resetListing = safePage <= 1 || isNewQuery
        _uiState.update {
            it.copy(
                query = trimmed,
                submittedQuery = trimmed,
                results = if (resetListing) emptyList() else it.results,
                currentPage = if (isNewQuery) safePage else if (safePage <= 1) 1 else it.currentPage,
                totalPages = if (isNewQuery) maxOf(1, safePage) else if (safePage <= 1) 1 else it.totalPages,
                prevPageUrl = if (resetListing) null else it.prevPageUrl,
                nextPageUrl = if (resetListing) null else it.nextPageUrl,
                pageUrls = if (resetListing) emptyMap() else it.pageUrls,
                isLoading = true,
                errorMessage = null,
                isChallengeError = false,
                lastRequestedPage = safePage
            )
        }

        searchJob = viewModelScope.launch {
            runCatching {
                repository.search(trimmed, safePage, explicitUrl)
            }.onSuccess { paged ->
                // 记忆页码超出当前结果总页数时自动回退至真实末页
                if (safePage > 1 && paged.books.isEmpty() && paged.totalPages in 1 until safePage) {
                    search(trimmed, paged.totalPages, null)
                    return@launch
                }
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
                val activeKind = _uiState.value.loadedSourceKind
                    ?: runCatching { repository.preferences.getActiveSourceKind() }.getOrNull()
                if (activeKind != null && (paged.books.isNotEmpty() || paged.currentPage > 1)) {
                    runCatching {
                        repository.preferences.saveSearchPage(activeKind, trimmed, paged.currentPage)
                    }
                }
            }.onFailure { err ->
                if (err is CancellationException) throw err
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

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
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
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val showScrollToTop by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex >= 4 ||
                (listState.firstVisibleItemIndex >= 3 && listState.firstVisibleItemScrollOffset > 160)
        }
    }
    var lastHandledResetVersion by rememberSaveable { mutableIntStateOf(uiState.scrollResetVersion) }
    var lastHandledVerifyVersion by rememberSaveable { mutableIntStateOf(verificationVersion) }

    var swipeDragPx by remember { mutableFloatStateOf(0f) }
    var isHorizontalSwiping by remember { mutableStateOf(false) }
    var boundaryTip by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(boundaryTip) {
        if (boundaryTip != null) {
            delay(1500L)
            boundaryTip = null
        }
    }

    fun submitSearch(keyword: String, page: Int = 1, explicitUrl: String? = null) {
        val clean = keyword.replace("\r", "").replace("\n", "").trim()
        if (clean.isEmpty()) return
        keyboard?.hide()
        focusManager.clearFocus()
        searchViewModel.search(clean, page, explicitUrl)
    }

    fun submitSearchWithMemory(keyword: String) {
        val clean = keyword.replace("\r", "").replace("\n", "").trim()
        if (clean.isEmpty()) return
        val targetPage = if (clean != uiState.submittedQuery) {
            searchViewModel.resolveSavedPage(clean, prefs)
        } else {
            1
        }
        submitSearch(clean, targetPage)
    }

    val hasPrevPage = uiState.currentPage > 1 || uiState.prevPageUrl != null
    val hasNextPage = uiState.currentPage < uiState.totalPages || uiState.nextPageUrl != null
    val canSwipePage = uiState.submittedQuery.isNotEmpty() &&
        uiState.results.isNotEmpty() &&
        !uiState.isLoading &&
        (hasPrevPage || hasNextPage)

    val currentCanSwipeState = rememberUpdatedState(canSwipePage)
    val currentHasPrevState = rememberUpdatedState(hasPrevPage)
    val currentHasNextState = rememberUpdatedState(hasNextPage)
    val currentPageState = rememberUpdatedState(uiState.currentPage)
    val currentSubmittedQueryState = rememberUpdatedState(uiState.submittedQuery)

    val edgeExclusionPx = remember(density) { with(density) { 24.dp.toPx() } }
    val swipeThresholdPx = remember(density) { with(density) { 76.dp.toPx() } }
    val swipeHintStartPx = remember(density) { with(density) { 14.dp.toPx() } }
    val maxVisualShiftPx = remember(density) { with(density) { 26.dp.toPx() } }

    val animatedTranslationXState = animateFloatAsState(
        targetValue = if (isHorizontalSwiping) {
            (swipeDragPx * 0.24f).coerceIn(-maxVisualShiftPx, maxVisualShiftPx)
        } else {
            0f
        },
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "searchSwipeTranslationX"
    )
    val showRightSwipeHint by remember(swipeHintStartPx) {
        derivedStateOf { isHorizontalSwiping && swipeDragPx > swipeHintStartPx }
    }
    val showLeftSwipeHint by remember(swipeHintStartPx) {
        derivedStateOf { isHorizontalSwiping && swipeDragPx < -swipeHintStartPx }
    }
    val swipeReady by remember(swipeThresholdPx) {
        derivedStateOf { abs(swipeDragPx) >= swipeThresholdPx }
    }

    LaunchedEffect(prefs?.activeSourceKind) {
        prefs?.activeSourceKind?.let { searchViewModel.syncSourceKind(it) }
    }

    var showClearRecentDialog by remember { mutableStateOf(false) }

    LaunchedEffect(verificationVersion) {
        if (verificationVersion != lastHandledVerifyVersion) {
            lastHandledVerifyVersion = verificationVersion
            if (uiState.errorMessage != null && uiState.submittedQuery.isNotBlank()) {
                val retryPage = uiState.lastRequestedPage.coerceAtLeast(1)
                submitSearch(
                    uiState.submittedQuery,
                    retryPage,
                    searchViewModel.resolveTargetPageUrl(retryPage)
                )
            }
        }
    }

    if (showClearRecentDialog) {
        AlertDialog(
            onDismissRequest = { showClearRecentDialog = false },
            title = { Text("清空最近搜索？") },
            text = { Text("将删除全部历史搜索关键词记录。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearRecentDialog = false
                        searchViewModel.clearRecentSearches()
                    }
                ) {
                    Text("清空", color = colors.accent)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearRecentDialog = false }) {
                    Text("取消")
                }
            }
        )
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
                        if (uiState.query.isEmpty()) {
                            Text(
                                text = "输入书名、作者或关键词",
                                color = colors.tertiaryText,
                                fontSize = 14.sp,
                                maxLines = 1
                            )
                        }
                        BasicTextField(
                            value = uiState.query,
                            onValueChange = { incoming ->
                                val hasNewline = incoming.contains('\n') || incoming.contains('\r')
                                val sanitized = incoming.replace("\r", "").replace("\n", "")
                                searchViewModel.onQueryChange(sanitized)
                                if (hasNewline && sanitized.isNotBlank()) {
                                    submitSearchWithMemory(sanitized)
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
                                onSearch = { submitSearchWithMemory(uiState.query) },
                                onDone = { submitSearchWithMemory(uiState.query) },
                                onGo = { submitSearchWithMemory(uiState.query) },
                                onSend = { submitSearchWithMemory(uiState.query) }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(focusRequester)
                                .onPreviewKeyEvent { event ->
                                    if (event.key == Key.Enter || event.key == Key.NumPadEnter) {
                                        if (event.type == KeyEventType.KeyUp) {
                                            submitSearchWithMemory(uiState.query)
                                        }
                                        true
                                    } else {
                                        false
                                    }
                                }
                        )
                    }
                    if (uiState.query.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .clickable {
                                    searchViewModel.clearSearch()
                                    runCatching { focusRequester.requestFocus() }
                                    keyboard?.show()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "清空",
                                tint = colors.secondaryText,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            val canSearch = uiState.query.isNotBlank()
            TextButton(
                enabled = canSearch,
                onClick = { submitSearchWithMemory(uiState.query) }
            ) {
                Text(
                    text = "搜索",
                    color = if (canSearch) colors.accentBlue else colors.tertiaryText,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp
                )
            }
        }

        when {
            uiState.submittedQuery.isEmpty() -> {
                val activeKindForHistory = uiState.loadedSourceKind ?: prefs?.activeSourceKind
                val lastSearchEntry = activeKindForHistory?.let { prefs?.lastSearchBySource?.get(it.id) }
                    ?.takeIf { it.first.isNotBlank() && it.second > 1 }
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(20.dp)
                ) {
                    if (lastSearchEntry != null) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = colors.card,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 18.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { submitSearch(lastSearchEntry.first, lastSearchEntry.second) }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.History,
                                    contentDescription = null,
                                    tint = colors.accent,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "继续上次搜索：",
                                        color = colors.secondaryText,
                                        fontSize = 13.sp,
                                        maxLines = 1
                                    )
                                    Text(
                                        text = lastSearchEntry.first,
                                        color = colors.primaryText,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    Text(
                                        text = " · 第 ${lastSearchEntry.second} 页",
                                        color = colors.accent,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1
                                    )
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = colors.tertiaryText,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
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
                            IconButton(onClick = { showClearRecentDialog = true }) {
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
                                val savedPage = searchViewModel.resolveSavedPage(term, prefs)
                                Surface(
                                    shape = CircleShape,
                                    color = colors.card,
                                    modifier = Modifier.clip(CircleShape)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .clickable { submitSearch(term, savedPage) }
                                            .padding(start = 13.dp, end = 6.dp, top = 5.dp, bottom = 5.dp)
                                    ) {
                                        Text(
                                            text = term,
                                            color = colors.primaryText,
                                            fontSize = 13.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.widthIn(max = 220.dp)
                                        )
                                        if (savedPage > 1) {
                                            Spacer(modifier = Modifier.width(5.dp))
                                            Text(
                                                text = "第${savedPage}页",
                                                color = colors.accent,
                                                fontSize = 11.sp,
                                                maxLines = 1
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(4.dp))
                                        // 禁用 Material 3 默认 48dp 最小触控区扩增，防止小胶囊右侧删除按钮侵占左侧历史词文字
                                        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
                                            Box(
                                                modifier = Modifier
                                                    .size(24.dp)
                                                    .clip(CircleShape)
                                                    .clickable { searchViewModel.removeRecentSearch(term) },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Close,
                                                    contentDescription = "删除历史词",
                                                    tint = colors.tertiaryText,
                                                    modifier = Modifier.size(13.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else if (lastSearchEntry == null) {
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
                onRetry = {
                    val retryPage = uiState.lastRequestedPage.coerceAtLeast(1)
                    submitSearch(
                        uiState.submittedQuery,
                        retryPage,
                        searchViewModel.resolveTargetPageUrl(retryPage)
                    )
                },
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
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(edgeExclusionPx, swipeThresholdPx) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val canHandle = currentCanSwipeState.value &&
                                    down.position.x > edgeExclusionPx &&
                                    down.position.x < (size.width - edgeExclusionPx)
                                if (!canHandle) return@awaitEachGesture

                                val pointerId = down.id
                                var totalDx = 0f
                                var totalDy = 0f
                                var lockedHorizontal = false
                                var reachedThresholdHaptic = false
                                val touchSlop = viewConfiguration.touchSlop

                                try {
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                                        if (change.changedToUpIgnoreConsumed()) {
                                            break
                                        }

                                        val delta = change.positionChange()
                                        totalDx += delta.x
                                        totalDy += delta.y

                                        if (!lockedHorizontal) {
                                            if (change.isConsumed || isVerticalScrollGesture(totalDx, totalDy, touchSlop)) {
                                                break
                                            }
                                            if (isHorizontalChapterGesture(totalDx, totalDy, touchSlop)) {
                                                lockedHorizontal = true
                                                isHorizontalSwiping = true
                                                focusManager.clearFocus()
                                                keyboard?.hide()
                                                change.consume()
                                            }
                                        } else {
                                            change.consume()
                                            swipeDragPx = totalDx
                                            val crossed = abs(totalDx) >= swipeThresholdPx
                                            if (crossed && !reachedThresholdHaptic) {
                                                reachedThresholdHaptic = true
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            } else if (!crossed) {
                                                reachedThresholdHaptic = false
                                            }
                                        }
                                    }

                                    if (lockedHorizontal) {
                                        when (
                                            val outcome = evaluateChapterSwipe(
                                                dragOffsetPx = totalDx,
                                                thresholdPx = swipeThresholdPx,
                                                hasPrev = currentHasPrevState.value,
                                                hasNext = currentHasNextState.value
                                            )
                                        ) {
                                            is ChapterSwipeOutcome.Switch -> {
                                                val target = when (outcome.direction) {
                                                    ChapterSwipeDirection.PREV -> (currentPageState.value - 1).coerceAtLeast(1)
                                                    ChapterSwipeDirection.NEXT -> currentPageState.value + 1
                                                }
                                                submitSearch(
                                                    currentSubmittedQueryState.value,
                                                    target,
                                                    searchViewModel.resolveTargetPageUrl(target)
                                                )
                                            }
                                            is ChapterSwipeOutcome.Boundary -> {
                                                boundaryTip = when (outcome.direction) {
                                                    ChapterSwipeDirection.PREV -> "已是第一页"
                                                    ChapterSwipeDirection.NEXT -> "已是最后一页"
                                                }
                                            }
                                            ChapterSwipeOutcome.None -> Unit
                                        }
                                    }
                                } finally {
                                    swipeDragPx = 0f
                                    isHorizontalSwiping = false
                                }
                            }
                        }
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                this.translationX = animatedTranslationXState.value
                            }
                    ) {
                        if (uiState.isLoading && uiState.results.isNotEmpty()) {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(2.dp),
                                color = colors.accent,
                                trackColor = colors.separator.copy(alpha = 0.4f)
                            )
                        }
                        if (uiState.errorMessage != null && uiState.results.isNotEmpty()) {
                            Surface(
                                color = colors.card,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 6.dp),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = uiState.errorMessage!!,
                                        color = colors.secondaryText,
                                        fontSize = 12.sp,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (uiState.isChallengeError || uiState.errorMessage?.contains("人机验证") == true) {
                                        TextButton(
                                            onClick = {
                                                repository.requestManualVerification(prefs?.baseUrl.orEmpty())
                                            }
                                        ) {
                                            Text("去验证", color = colors.accent, fontSize = 12.sp)
                                        }
                                    }
                                    TextButton(
                                        onClick = {
                                            val retryPage = uiState.lastRequestedPage.coerceAtLeast(1)
                                            submitSearch(
                                                uiState.submittedQuery,
                                                retryPage,
                                                searchViewModel.resolveTargetPageUrl(retryPage)
                                            )
                                        }
                                    ) {
                                        Text("重试", color = colors.accentBlue, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                        val navBottomPadding = androidx.compose.foundation.layout.WindowInsets.navigationBars
                            .asPaddingValues()
                            .calculateBottomPadding()
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(
                                start = 20.dp,
                                end = 20.dp,
                                top = 14.dp,
                                bottom = navBottomPadding + 74.dp
                            )
                        ) {
                            item {
                                val pageHint = if (uiState.totalPages > 1 || uiState.nextPageUrl != null || uiState.prevPageUrl != null) {
                                    "找到相关作品 · 第 ${uiState.currentPage}/${uiState.totalPages} 页 · 左右滑翻页"
                                } else {
                                    "找到相关作品 · 第 ${uiState.currentPage}/${uiState.totalPages} 页"
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(bottom = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = pageHint,
                                        color = colors.secondaryText,
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (uiState.currentPage > 1) {
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = "回第 1 页",
                                            color = colors.accentBlue,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .clickable { submitSearch(uiState.submittedQuery, 1, null) }
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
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
                                        hasPrev = hasPrevPage,
                                        hasNext = hasNextPage,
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

                    androidx.compose.animation.AnimatedVisibility(
                        visible = showRightSwipeHint,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .padding(start = 14.dp)
                    ) {
                        BrowseSwipeEdgePill(
                            isPrev = true,
                            ready = swipeReady,
                            hasTarget = hasPrevPage,
                            targetPage = (uiState.currentPage - 1).coerceAtLeast(1),
                            totalPages = uiState.totalPages
                        )
                    }

                    androidx.compose.animation.AnimatedVisibility(
                        visible = showLeftSwipeHint,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = 14.dp)
                    ) {
                        BrowseSwipeEdgePill(
                            isPrev = false,
                            ready = swipeReady,
                            hasTarget = hasNextPage,
                            targetPage = uiState.currentPage + 1,
                            totalPages = uiState.totalPages
                        )
                    }

                    androidx.compose.animation.AnimatedVisibility(
                        visible = boundaryTip != null,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(bottom = 24.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = colors.card,
                            shadowElevation = 6.dp
                        ) {
                            Text(
                                text = boundaryTip.orEmpty(),
                                color = colors.primaryText,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                            )
                        }
                    }

                    AppleScrollToTopButton(
                        visible = showScrollToTop && !isHorizontalSwiping,
                        onClick = { scope.launch { listState.animateScrollToItem(0) } },
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .navigationBarsPadding()
                            .padding(end = 18.dp, bottom = 18.dp)
                    )
                }
            }
        }
    }
}
