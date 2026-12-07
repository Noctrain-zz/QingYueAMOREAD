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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingyue.reader.data.local.ReadingHistoryEntity
import com.qingyue.reader.data.local.UserPreferences
import com.qingyue.reader.data.model.BookDetail
import com.qingyue.reader.data.model.ChapterItem
import com.qingyue.reader.data.model.SiteSourceKind
import com.qingyue.reader.data.model.SourceIds
import com.qingyue.reader.data.remote.SiteClient
import com.qingyue.reader.data.remote.SiteParser
import com.qingyue.reader.data.repository.BookRepository
import com.qingyue.reader.ui.components.AppleBookCover
import com.qingyue.reader.ui.components.AppleDivider
import com.qingyue.reader.ui.components.AppleErrorView
import com.qingyue.reader.ui.components.AppleInsetGroupedCard
import com.qingyue.reader.ui.components.AppleLoadingView
import com.qingyue.reader.ui.theme.LocalAppleColors
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BookDetailScreen(
    bookId: String,
    repository: BookRepository,
    onBack: () -> Unit,
    onStartReading: (bookId: String, chapterId: String, restoreOffset: Boolean) -> Unit,
    onOpenAuthor: (authorId: String?, authorName: String) -> Unit,
    onOpenBook: (String) -> Unit,
    onOpenSettings: () -> Unit
) {
    val colors = LocalAppleColors.current
    val scope = rememberCoroutineScope()

    val isBookmarked by repository.observeIsBookmarked(bookId).collectAsState(initial = false)
    val history by repository.observeHistoryForBook(bookId).collectAsState(initial = null)
    val prefs by repository.preferences.preferencesFlow.collectAsState(initial = UserPreferences())
    val verificationVersion by repository.verificationVersion.collectAsState()
    var detail by remember { mutableStateOf<BookDetail?>(null) }
    var allChapters by remember { mutableStateOf<List<ChapterItem>>(emptyList()) }
    var currentPage by remember { mutableIntStateOf(1) }
    var totalPages by remember { mutableIntStateOf(1) }
    var nextPageUrl by remember { mutableStateOf<String?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var isLoadingMoreChapters by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isChallengeError by remember { mutableStateOf(false) }
    var reverseOrder by remember { mutableStateOf(false) }
    var introExpanded by remember { mutableStateOf(false) }

    val targetBaseUrl = if (SourceIds.kindOf(bookId) == SiteSourceKind.PRIMARY_BRANCH) {
        prefs.primaryBaseUrl
    } else {
        prefs.backupBaseUrl
    }

    fun loadInitial() {
        scope.launch {
            isLoading = true
            errorMessage = null
            isChallengeError = false
            runCatching { repository.getBookDetail(bookId, 1) }
                .onSuccess { d ->
                    detail = d
                    allChapters = d.chapters
                    currentPage = d.currentPage
                    totalPages = d.totalPages
                    nextPageUrl = d.nextPageUrl
                }
                .onFailure { err ->
                    isChallengeError = err is SiteClient.ChallengeRequiredException ||
                        err.message?.contains("人机验证") == true
                    errorMessage = err.message ?: "加载书籍详情失败"
                }
            isLoading = false
        }
    }

    fun loadNextChapterPage() {
        val targetUrl = nextPageUrl ?: return
        if (isLoadingMoreChapters || currentPage >= totalPages) return
        scope.launch {
            isLoadingMoreChapters = true
            runCatching {
                repository.getBookDetail(bookId, currentPage + 1, targetUrl)
            }.onSuccess { nextDetail ->
                allChapters = (allChapters + nextDetail.chapters).distinctBy { it.chapterId }
                currentPage = nextDetail.currentPage
                totalPages = nextDetail.totalPages
                nextPageUrl = nextDetail.nextPageUrl
            }
            isLoadingMoreChapters = false
        }
    }

    LaunchedEffect(bookId) {
        loadInitial()
    }

    var lastVerifyVersion by remember { mutableIntStateOf(verificationVersion) }
    LaunchedEffect(verificationVersion) {
        if (verificationVersion != lastVerifyVersion) {
            lastVerifyVersion = verificationVersion
            if (detail == null && errorMessage != null) {
                loadInitial()
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        // Minimal translucent top bar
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
                text = detail?.title ?: "书籍详情",
                color = colors.primaryText,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp)
            )
            detail?.let { d ->
                IconButton(
                    onClick = {
                        scope.launch {
                            repository.toggleBookmark(
                                bookId = d.bookId,
                                title = d.title,
                                author = d.author,
                                category = d.category,
                                coverUrl = d.coverUrl,
                                intro = d.intro
                            )
                        }
                    }
                ) {
                    Icon(
                        imageVector = if (isBookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                        contentDescription = "收藏",
                        tint = if (isBookmarked) colors.accent else colors.secondaryText
                    )
                }
            }
        }

        when {
            isLoading -> AppleLoadingView("正在获取目录与简介...")
            errorMessage != null && detail == null -> AppleErrorView(
                errorMessage = errorMessage!!,
                onRetry = { loadInitial() },
                onOpenSettings = onOpenSettings,
                verifyActionLabel = if (isChallengeError || errorMessage?.contains("人机验证") == true) {
                    "打开网页验证"
                } else {
                    null
                },
                onVerifyAction = {
                    repository.requestManualVerification(targetBaseUrl)
                }
            )
            else -> {
                val book = detail ?: return@Column
                val displayedChapters = if (reverseOrder) allChapters.asReversed() else allChapters
                val primaryChapterId = history?.lastChapterId
                    ?: book.firstChapterId
                    ?: allChapters.firstOrNull()?.chapterId

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 28.dp)
                ) {
                    // Ambient Header
                    item {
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
                                                onStartReading(
                                                    book.bookId,
                                                    primaryChapterId,
                                                    history != null
                                                )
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
                                        onClick = {
                                            scope.launch {
                                                repository.toggleBookmark(
                                                    bookId = book.bookId,
                                                    title = book.title,
                                                    author = book.author,
                                                    category = book.category,
                                                    coverUrl = book.coverUrl,
                                                    intro = book.intro
                                                )
                                            }
                                        },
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

                    // Intro card
                    if (book.intro.isNotBlank()) {
                        item {
                            AppleInsetGroupedCard(
                                modifier = Modifier.padding(horizontal = 20.dp)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { introExpanded = !introExpanded }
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
                                        if (book.intro.length > 72) {
                                            Text(
                                                text = if (introExpanded) "收起 ⌃" else "展开全文 ⌄",
                                                color = colors.accentBlue,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Medium
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = book.intro,
                                        color = colors.secondaryText,
                                        fontSize = 14.sp,
                                        lineHeight = 21.sp,
                                        maxLines = if (introExpanded) Int.MAX_VALUE else 4,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(16.dp))
                        }
                    }

                    // Chapter list header
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "目录 (${allChapters.size}${if (totalPages > 1) " · 第$currentPage/$totalPages 页" else ""})",
                                color = colors.primaryText,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            TextButton(onClick = { reverseOrder = !reverseOrder }) {
                                Icon(
                                    imageVector = Icons.Rounded.SwapVert,
                                    contentDescription = null,
                                    tint = colors.accentBlue,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = if (reverseOrder) "倒序" else "正序",
                                    color = colors.accentBlue,
                                    fontSize = 14.sp
                                )
                            }
                        }
                    }

                    // Chapters in grouped card look
                    itemsIndexed(displayedChapters, key = { _, ch -> ch.chapterId }) { idx, chapter ->
                        val isLastRead = history?.lastChapterId == chapter.chapterId
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp),
                            color = colors.card,
                            shape = when {
                                displayedChapters.size == 1 -> RoundedCornerShape(14.dp)
                                idx == 0 -> RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp)
                                idx == displayedChapters.lastIndex && nextPageUrl == null ->
                                    RoundedCornerShape(bottomStart = 14.dp, bottomEnd = 14.dp)
                                else -> RoundedCornerShape(0.dp)
                            }
                        ) {
                            Column {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            onStartReading(book.bookId, chapter.chapterId, false)
                                        }
                                        .padding(horizontal = 16.dp, vertical = 13.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = SiteParser.cleanChapterTitle(chapter.title, book.title),
                                        color = if (isLastRead) colors.accent else colors.primaryText,
                                        fontSize = 15.sp,
                                        fontWeight = if (isLastRead) FontWeight.SemiBold else FontWeight.Normal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (isLastRead) {
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = "上次读到",
                                            color = colors.accent,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    } else if (chapter.updatedAt.isNotBlank()) {
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = chapter.updatedAt,
                                            color = colors.tertiaryText,
                                            fontSize = 12.sp
                                        )
                                    }
                                }
                                if (idx < displayedChapters.lastIndex) {
                                    AppleDivider(indent = 16.dp)
                                }
                            }
                        }
                    }

                    if (nextPageUrl != null && currentPage < totalPages) {
                        item {
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp),
                                color = colors.card,
                                shape = RoundedCornerShape(bottomStart = 14.dp, bottomEnd = 14.dp)
                            ) {
                                Column {
                                    AppleDivider(indent = 0.dp)
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable(enabled = !isLoadingMoreChapters) {
                                                loadNextChapterPage()
                                            }
                                            .padding(vertical = 14.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (isLoadingMoreChapters) {
                                            CircularProgressIndicator(
                                                color = colors.accent,
                                                strokeWidth = 2.dp,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        } else {
                                            Text(
                                                text = "加载下一页目录 (${currentPage + 1}/$totalPages)",
                                                color = colors.accentBlue,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Medium
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (book.relatedBooks.isNotEmpty()) {
                        item {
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
                                items(book.relatedBooks, key = { it.bookId }) { rel ->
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
                    }
                }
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
