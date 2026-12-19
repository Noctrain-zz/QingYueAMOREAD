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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.qingyue.reader.data.local.UserPreferences
import com.qingyue.reader.data.model.PagedBooks
import com.qingyue.reader.data.model.SiteSourceKind
import com.qingyue.reader.data.remote.SiteClient
import com.qingyue.reader.data.repository.BookRepository
import com.qingyue.reader.ui.components.AppleDivider
import com.qingyue.reader.ui.components.AppleErrorView
import com.qingyue.reader.ui.components.AppleLoadingView
import com.qingyue.reader.ui.components.ApplePaginationBar
import com.qingyue.reader.ui.screens.history.FavoritePickerBottomSheet
import com.qingyue.reader.ui.theme.LocalAppleColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
fun AuthorBooksScreen(
    authorId: String?,
    authorName: String,
    sourceKind: SiteSourceKind? = null,
    repository: BookRepository,
    onBack: () -> Unit,
    onOpenBook: (String) -> Unit,
    onOpenSettings: () -> Unit
) {
    val colors = LocalAppleColors.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val prefs by repository.preferences.preferencesFlow.collectAsStateWithLifecycle(initialValue = UserPreferences())
    val verificationVersion by repository.verificationVersion.collectAsStateWithLifecycle()

    var pagedBooks by remember { mutableStateOf<PagedBooks?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var isPaging by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isChallengeError by remember { mutableStateOf(false) }
    var lastRequestedPage by remember { mutableIntStateOf(1) }
    var lastRequestedUrl by remember { mutableStateOf<String?>(null) }
    var loadJob by remember { mutableStateOf<Job?>(null) }

    val resolvedKind = sourceKind ?: if (!authorId.isNullOrBlank()) {
        SiteSourceKind.BACKUP_LEGACY
    } else {
        prefs.activeSourceKind
    }
    val targetVerifyBaseUrl = if (resolvedKind == SiteSourceKind.PRIMARY_BRANCH) {
        prefs.primaryBaseUrl
    } else {
        prefs.backupBaseUrl
    }
    val effectiveAuthorName = authorName.trim().ifBlank {
        pagedBooks?.title?.removeSuffix("作品集")?.trim().orEmpty()
    }
    val canFavorite = effectiveAuthorName.isNotBlank() || !authorId.isNullOrBlank()
    val authorKey = remember(resolvedKind, authorId, effectiveAuthorName) {
        BookRepository.buildAuthorKey(resolvedKind, authorId, effectiveAuthorName)
    }
    val favoriteAuthorEntity by repository.observeFavoriteAuthor(authorKey).collectAsStateWithLifecycle(initialValue = null)
    val isFavorited = favoriteAuthorEntity != null
    var showFavoriteSheet by rememberSaveable { mutableStateOf(false) }

    fun toggleAuthorFavorite() {
        if (!canFavorite) return
        showFavoriteSheet = true
    }

    LaunchedEffect(pagedBooks, authorKey, isFavorited) {
        val data = pagedBooks ?: return@LaunchedEffect
        val count = data.books.size
        if (isFavorited && count > 0 && data.currentPage <= 1) {
            repository.syncFavoriteAuthorBookCount(authorKey, count)
        }
    }

    fun loadAuthorPage(targetPage: Int = 1, explicitUrl: String? = null) {
        val safePage = targetPage.coerceAtLeast(1)
        lastRequestedPage = safePage
        lastRequestedUrl = explicitUrl
        loadJob?.cancel()
        loadJob = scope.launch {
            val isFirstLoad = pagedBooks == null
            if (isFirstLoad) {
                isLoading = true
            } else {
                isPaging = true
            }
            errorMessage = null
            isChallengeError = false
            runCatching {
                repository.getAuthorBooks(
                    authorId = authorId,
                    authorName = authorName,
                    sourceKind = resolvedKind,
                    page = safePage,
                    explicitUrl = explicitUrl
                )
            }.onSuccess { result ->
                pagedBooks = result
                isLoading = false
                isPaging = false
                if (!isFirstLoad) {
                    listState.scrollToItem(0)
                }
            }.onFailure { err ->
                if (err is CancellationException) throw err
                isChallengeError = err is SiteClient.ChallengeRequiredException ||
                    err.message?.contains("人机验证") == true
                errorMessage = err.message ?: "加载作者作品失败"
                isLoading = false
                isPaging = false
            }
        }
    }

    LaunchedEffect(authorId, authorName, resolvedKind) {
        pagedBooks = null
        loadAuthorPage(1, null)
    }

    var lastVerifyVersion by remember { mutableIntStateOf(verificationVersion) }
    LaunchedEffect(verificationVersion) {
        if (verificationVersion != lastVerifyVersion) {
            lastVerifyVersion = verificationVersion
            if (errorMessage != null) {
                loadAuthorPage(lastRequestedPage, lastRequestedUrl)
            }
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
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "返回",
                    tint = colors.accentBlue
                )
            }
            Text(
                text = pagedBooks?.title ?: if (authorName.isNotBlank()) "${authorName}作品集" else "作者作品集",
                color = colors.primaryText,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 6.dp)
            )
            if (canFavorite) {
                IconButton(onClick = { toggleAuthorFavorite() }) {
                    Icon(
                        imageVector = if (isFavorited) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                        contentDescription = if (isFavorited) "取消收藏作者" else "收藏作者",
                        tint = if (isFavorited) colors.accent else colors.secondaryText
                    )
                }
            } else {
                Spacer(modifier = Modifier.width(12.dp))
            }
        }

        when {
            isLoading -> AppleLoadingView("正在检索作者全部历史作品...")
            errorMessage != null && pagedBooks == null -> AppleErrorView(
                errorMessage = errorMessage!!,
                onRetry = { loadAuthorPage(lastRequestedPage, lastRequestedUrl) },
                onOpenSettings = onOpenSettings,
                verifyActionLabel = if (isChallengeError || errorMessage?.contains("人机验证") == true) {
                    "打开网页验证"
                } else {
                    null
                },
                onVerifyAction = {
                    repository.requestManualVerification(targetVerifyBaseUrl)
                }
            )
            pagedBooks?.books.isNullOrEmpty() -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "暂未收录该作者的其他历史作品",
                        color = colors.secondaryText,
                        fontSize = 14.sp
                    )
                }
            }
            else -> {
                val data = pagedBooks!!
                val totalPages = maxOf(1, data.totalPages, data.currentPage)
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .navigationBarsPadding(),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp)
                ) {
                    if (errorMessage != null) {
                        item(key = "author_inline_error") {
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 10.dp),
                                color = colors.card,
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = errorMessage.orEmpty(),
                                        color = colors.accent,
                                        fontSize = 12.5.sp,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (isChallengeError || errorMessage?.contains("人机验证") == true) {
                                        TextButton(onClick = { repository.requestManualVerification(targetVerifyBaseUrl) }) {
                                            Text("去验证", color = colors.accent, fontSize = 12.5.sp)
                                        }
                                    }
                                    TextButton(onClick = { loadAuthorPage(lastRequestedPage, lastRequestedUrl) }) {
                                        Text("重试", color = colors.accentBlue, fontSize = 12.5.sp)
                                    }
                                }
                            }
                        }
                    }

                    item(key = "author_header") {
                        Text(
                            text = data.title,
                            style = MaterialTheme.typography.headlineSmall,
                            color = colors.primaryText
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (totalPages > 1) {
                                    "本页 ${data.books.size} 部作品 · 第 ${data.currentPage}/$totalPages 页"
                                } else {
                                    "共收录 ${data.books.size} 部作品"
                                },
                                color = colors.secondaryText,
                                fontSize = 13.sp
                            )
                            if (canFavorite) {
                                Surface(
                                    shape = CircleShape,
                                    color = if (isFavorited) colors.accent.copy(alpha = 0.14f) else colors.pillFill,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable { toggleAuthorFavorite() }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (isFavorited) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                                            contentDescription = null,
                                            tint = if (isFavorited) colors.accent else colors.secondaryText,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Text(
                                            text = if (isFavorited) "已收藏作者" else "收藏作者",
                                            color = if (isFavorited) colors.accent else colors.primaryText,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                    }

                    itemsIndexed(
                        data.books,
                        key = { idx, b -> "${data.currentPage}_${idx}_${b.bookId}" }
                    ) { idx, book ->
                        val shape = when {
                            data.books.size == 1 -> RoundedCornerShape(14.dp)
                            idx == 0 -> RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp)
                            idx == data.books.lastIndex -> RoundedCornerShape(bottomStart = 14.dp, bottomEnd = 14.dp)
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
                                    onClick = { onOpenBook(book.bookId) }
                                )
                                if (idx < data.books.lastIndex) {
                                    AppleDivider(indent = 16.dp)
                                }
                            }
                        }
                    }

                    if (totalPages > 1 || data.nextPageUrl != null || data.prevPageUrl != null) {
                        item(key = "author_pagination") {
                            Spacer(modifier = Modifier.height(14.dp))
                            ApplePaginationBar(
                                currentPage = data.currentPage,
                                totalPages = totalPages,
                                hasPrev = data.currentPage > 1 || data.prevPageUrl != null,
                                hasNext = data.currentPage < totalPages || data.nextPageUrl != null,
                                isLoading = isPaging,
                                onPrev = {
                                    val prev = (data.currentPage - 1).coerceAtLeast(1)
                                    loadAuthorPage(prev, data.prevPageUrl ?: data.pageUrls[prev])
                                },
                                onNext = {
                                    val next = data.currentPage + 1
                                    loadAuthorPage(next, data.nextPageUrl ?: data.pageUrls[next])
                                },
                                onJumpToPage = { page ->
                                    loadAuthorPage(page, data.pageUrls[page])
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    FavoritePickerBottomSheet(
        visible = showFavoriteSheet && canFavorite,
        repository = repository,
        itemTitle = effectiveAuthorName.ifEmpty { "作者 $authorId" },
        itemKindLabel = "作者",
        isAlreadyFavorited = isFavorited,
        currentFolderId = favoriteAuthorEntity?.folderId,
        onDismiss = { showFavoriteSheet = false },
        onConfirmSave = { targetFolderId ->
            scope.launch {
                repository.saveFavoriteAuthor(
                    sourceKind = resolvedKind,
                    authorId = authorId,
                    authorName = effectiveAuthorName,
                    bookCount = pagedBooks?.books?.size ?: 0,
                    folderId = targetFolderId
                )
            }
        },
        onRemoveFavorite = {
            scope.launch {
                repository.removeFavoriteAuthor(authorKey)
            }
        }
    )
}
