package com.qingyue.reader.ui.screens.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingyue.reader.data.local.ChapterBookmarkEntity
import com.qingyue.reader.data.remote.SiteParser
import com.qingyue.reader.ui.theme.ReaderPalette

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderTocSheet(
    catalogTracker: ReaderCatalogTracker,
    selectedPage: Int,
    isReversed: Boolean,
    isLoadingPage: Boolean,
    pageError: String?,
    tocScrollTarget: Pair<Long, Int>?,
    activeChapterId: String?,
    bookDisplayTitle: String,
    readChapterIds: Set<String>,
    cachedChapterIds: Set<String>,
    chapterBookmarks: List<ChapterBookmarkEntity>,
    tocListState: LazyListState,
    palette: ReaderPalette,
    onDismiss: () -> Unit,
    onSelectPage: (Int) -> Unit,
    onToggleReverse: () -> Unit,
    onLocateCurrent: () -> Unit,
    onJumpToChapterNumber: (Int) -> Unit,
    onConsumeScrollTarget: (Long) -> Unit,
    onSelectChapter: (String) -> Unit,
    onToggleChapterBookmark: (chapterId: String, title: String, chapterIndex: Int) -> Unit,
    onRemoveChapterBookmark: (chapterId: String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val segmentRowState = rememberLazyListState()
    var selectedTab by remember { mutableIntStateOf(0) } // 0: 全部目录, 1: 关键章
    var showJumpDialog by remember { mutableStateOf(false) }
    var jumpInput by remember { mutableStateOf("") }

    val orderedPages = remember(catalogTracker.totalPages, isReversed) {
        catalogTracker.orderedPages(isReversed)
    }
    val pageChapters = remember(catalogTracker, selectedPage, isReversed) {
        catalogTracker.chaptersForPage(selectedPage, isReversed)
    }
    val bookmarkedIdSet = remember(chapterBookmarks) {
        chapterBookmarks.mapTo(HashSet()) { it.chapterId }
    }
    val accentColor = if (palette.isDark) Color.White else Color(0xFFB84A44)
    val starColor = Color(0xFFD49B38)

    LaunchedEffect(tocScrollTarget?.first, pageChapters.size, selectedTab) {
        val target = tocScrollTarget ?: return@LaunchedEffect
        if (selectedTab == 0 && pageChapters.isNotEmpty()) {
            val safeIdx = target.second.coerceIn(0, pageChapters.lastIndex)
            tocListState.scrollToItem(safeIdx)
            onConsumeScrollTarget(target.first)
        }
    }

    LaunchedEffect(selectedPage, orderedPages) {
        val pillIdx = orderedPages.indexOf(selectedPage)
        if (pillIdx >= 0) {
            segmentRowState.animateScrollToItem((pillIdx - 1).coerceAtLeast(0))
        }
    }

    if (showJumpDialog) {
        val estPerPage = maxOf(catalogTracker.pageSizeEstimate, catalogTracker.loadedPages[1]?.size ?: 0, 20)
        val estMax = maxOf(catalogTracker.chapters.size, catalogTracker.totalPages * estPerPage)
        val parsedJumpNum = jumpInput.toIntOrNull()
        AlertDialog(
            onDismissRequest = { showJumpDialog = false },
            containerColor = palette.barBackground,
            titleContentColor = palette.text,
            textContentColor = palette.secondaryText,
            title = { Text("跳转至指定章节", color = palette.text) },
            text = {
                Column {
                    Text(
                        text = "请输入目标章号（参考范围 1 ~ $estMax）",
                        color = palette.secondaryText,
                        fontSize = 12.sp
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = jumpInput,
                        onValueChange = { raw ->
                            jumpInput = raw.filter { it.isDigit() }.take(5)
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
                                    showJumpDialog = false
                                    selectedTab = 0
                                    onJumpToChapterNumber(num)
                                }
                            }
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                val canJump = parsedJumpNum != null && parsedJumpNum > 0
                TextButton(
                    enabled = canJump,
                    onClick = {
                        if (parsedJumpNum != null && parsedJumpNum > 0) {
                            showJumpDialog = false
                            selectedTab = 0
                            onJumpToChapterNumber(parsedJumpNum)
                        }
                    }
                ) {
                    Text("跳转", color = if (canJump) accentColor else palette.secondaryText.copy(alpha = 0.45f))
                }
            },
            dismissButton = {
                TextButton(onClick = { showJumpDialog = false }) {
                    Text("取消", color = palette.secondaryText)
                }
            }
        )
    }

    val headerText = if (catalogTracker.totalPages > 1) {
        "目录 · 共${catalogTracker.totalPages}页"
    } else {
        "目录 (${catalogTracker.chapters.size}章)"
    }

    ModalBottomSheet(
        sheetState = sheetState,
        onDismissRequest = onDismiss,
        containerColor = palette.barBackground,
        dragHandle = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(32.dp)
                        .height(3.5.dp)
                        .clip(CircleShape)
                        .background(palette.secondaryText.copy(alpha = 0.35f))
                )
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.80f)
                .padding(horizontal = 16.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = headerText,
                    color = palette.text,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (selectedTab == 0 && !activeChapterId.isNullOrBlank()) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(onClick = onLocateCurrent)
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MyLocation,
                                contentDescription = "定位当前章",
                                tint = palette.text,
                                modifier = Modifier.size(13.5.dp)
                            )
                            Spacer(modifier = Modifier.width(2.dp))
                            Text("定位", color = palette.text, fontSize = 12.sp)
                        }
                    }
                    if (catalogTracker.totalPages >= 3) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable {
                                    jumpInput = ""
                                    showJumpDialog = true
                                }
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("跳章", color = palette.text, fontSize = 12.sp)
                        }
                    }
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable {
                                selectedTab = 0
                                onToggleReverse()
                            }
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SwapVert,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(2.dp))
                        Text(
                            text = if (isReversed) "倒序" else "正序",
                            color = accentColor,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            // Minimal 2-tab pill switcher: 全部目录 | 关键章
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(palette.controlPill)
                    .padding(2.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                listOf("全部目录", "关键章 (${chapterBookmarks.size})").forEachIndexed { idx, label ->
                    val selected = selectedTab == idx
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (selected) palette.background else Color.Transparent)
                            .clickable { selectedTab = idx }
                            .padding(vertical = 4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            color = if (selected) palette.text else palette.secondaryText,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                }
            }

            if (selectedTab == 0) {
                if (catalogTracker.totalPages > 1) {
                    LazyRow(
                        state = segmentRowState,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 6.dp)
                    ) {
                        items(orderedPages, key = { it }) { page ->
                            val isSelected = page == selectedPage
                            val isLoaded = catalogTracker.loadedPages.containsKey(page)
                            val pillBg = when {
                                isSelected -> palette.text
                                isLoaded -> palette.controlPill
                                else -> palette.controlPill.copy(alpha = 0.55f)
                            }
                            val pillFg = when {
                                isSelected -> palette.background
                                isLoaded -> palette.text
                                else -> palette.secondaryText
                            }
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(pillBg)
                                    .clickable { onSelectPage(page) }
                                    .padding(horizontal = 10.dp, vertical = 3.5.dp)
                            ) {
                                Text(
                                    text = catalogTracker.segmentLabel(page),
                                    color = pillFg,
                                    fontSize = 11.5.sp,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(thickness = 0.5.dp, color = palette.divider)

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    if (isLoadingPage && pageChapters.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(
                                color = palette.secondaryText,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    } else if (pageError != null && pageChapters.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = pageError,
                                    color = palette.secondaryText,
                                    fontSize = 13.sp,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                TextButton(onClick = { onSelectPage(selectedPage) }) {
                                    Text("点击重试", color = accentColor, fontSize = 13.sp)
                                }
                            }
                        }
                    } else {
                        LazyColumn(
                            state = tocListState,
                            modifier = Modifier.fillMaxSize()
                        ) {
                            itemsIndexed(
                                pageChapters,
                                key = { idx, ch -> "${selectedPage}_${idx}_${ch.chapterId}" }
                            ) { idx, ch ->
                                val isCurrent = ch.chapterId == activeChapterId
                                val isRead = !isCurrent && ch.chapterId in readChapterIds
                                val isCached = ch.chapterId in cachedChapterIds
                                val isStarred = ch.chapterId in bookmarkedIdSet
                                val cleanTitle = SiteParser.cleanChapterTitle(ch.title, bookDisplayTitle)
                                val titleColor = when {
                                    isCurrent -> accentColor
                                    isRead -> palette.secondaryText.copy(alpha = 0.72f)
                                    else -> palette.text
                                }
                                Column {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onSelectChapter(ch.chapterId) }
                                            .padding(vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (isCurrent) {
                                            Box(
                                                modifier = Modifier
                                                    .width(3.dp)
                                                    .height(14.dp)
                                                    .clip(CircleShape)
                                                    .background(accentColor)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                        }
                                        Text(
                                            text = cleanTitle,
                                            color = titleColor,
                                            fontSize = 14.5.sp,
                                            fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (isCached) {
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = "已缓存",
                                                color = palette.secondaryText.copy(alpha = 0.65f),
                                                fontSize = 10.sp
                                            )
                                        }
                                        if (isRead) {
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = "已读",
                                                color = palette.secondaryText.copy(alpha = 0.55f),
                                                fontSize = 11.sp
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .size(32.dp)
                                                .clip(CircleShape)
                                                .clickable {
                                                    val perPage = maxOf(catalogTracker.pageSizeEstimate, pageChapters.size, 1)
                                                    val localPos = if (isReversed) pageChapters.lastIndex - idx else idx
                                                    val approxIndex = catalogTracker.locateChapter(ch.chapterId)?.globalIndex
                                                        ?: ((selectedPage - 1) * perPage + localPos)
                                                    onToggleChapterBookmark(ch.chapterId, cleanTitle, approxIndex)
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = if (isStarred) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                                contentDescription = "标记关键章",
                                                tint = if (isStarred) starColor else palette.secondaryText.copy(alpha = 0.45f),
                                                modifier = Modifier.size(17.dp)
                                            )
                                        }
                                    }
                                    HorizontalDivider(thickness = 0.5.dp, color = palette.divider)
                                }
                            }
                        }
                    }
                }

                if (catalogTracker.totalPages > 1) {
                    val curOrderIdx = orderedPages.indexOf(selectedPage)
                    val prevSegPage = if (curOrderIdx > 0) orderedPages[curOrderIdx - 1] else null
                    val nextSegPage = if (curOrderIdx >= 0 && curOrderIdx < orderedPages.lastIndex) {
                        orderedPages[curOrderIdx + 1]
                    } else {
                        null
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = palette.divider)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(enabled = prevSegPage != null) {
                                    prevSegPage?.let(onSelectPage)
                                }
                                .padding(horizontal = 8.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = prevSegPage?.let { "‹ ${catalogTracker.segmentLabel(it)}" } ?: "已是首段",
                                color = if (prevSegPage != null) palette.text else palette.secondaryText.copy(alpha = 0.4f),
                                fontSize = 12.5.sp
                            )
                        }
                        Text(
                            text = "第 $selectedPage/${catalogTracker.totalPages} 页",
                            color = palette.secondaryText,
                            fontSize = 12.sp
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(enabled = nextSegPage != null) {
                                    nextSegPage?.let(onSelectPage)
                                }
                                .padding(horizontal = 8.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = nextSegPage?.let { "${catalogTracker.segmentLabel(it)} ›" } ?: "已是末段",
                                color = if (nextSegPage != null) palette.text else palette.secondaryText.copy(alpha = 0.4f),
                                fontSize = 12.5.sp
                            )
                        }
                    }
                }
            } else {
                HorizontalDivider(thickness = 0.5.dp, color = palette.divider)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    if (chapterBookmarks.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                text = "暂无关键章书签\n阅读时点击顶部星标，或在目录右侧点星标即可收藏关键章",
                                color = palette.secondaryText,
                                fontSize = 13.5.sp,
                                textAlign = TextAlign.Center,
                                lineHeight = 20.sp
                            )
                        }
                    } else {
                        LazyColumn(modifier = Modifier.fillMaxSize()) {
                            items(chapterBookmarks, key = { it.chapterId }) { bm ->
                                val isCurrent = bm.chapterId == activeChapterId
                                Column {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onSelectChapter(bm.chapterId) }
                                            .padding(vertical = 6.dp),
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
                                                text = SiteParser.cleanChapterTitle(bm.chapterTitle, bookDisplayTitle),
                                                color = if (isCurrent) accentColor else palette.text,
                                                fontSize = 14.5.sp,
                                                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (bm.chapterIndex >= 0) {
                                                Text(
                                                    text = "第 ${bm.chapterIndex + 1} 章",
                                                    color = palette.secondaryText,
                                                    fontSize = 11.sp
                                                )
                                            }
                                        }
                                        Box(
                                            modifier = Modifier
                                                .size(32.dp)
                                                .clip(CircleShape)
                                                .clickable { onRemoveChapterBookmark(bm.chapterId) },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Close,
                                                contentDescription = "取消关键章标记",
                                                tint = palette.secondaryText.copy(alpha = 0.6f),
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                    HorizontalDivider(thickness = 0.5.dp, color = palette.divider)
                                }
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
        }
    }
}
