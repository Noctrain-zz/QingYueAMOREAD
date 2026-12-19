package com.qingyue.reader.ui.screens.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingyue.reader.data.remote.SiteParser
import com.qingyue.reader.ui.theme.ReaderPalette

@Composable
internal fun ReaderLoadingPlaceholder(
    isRefreshingChapter: Boolean,
    palette: ReaderPalette
) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(
                color = palette.secondaryText,
                strokeWidth = 2.dp,
                modifier = Modifier.size(26.dp)
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = if (isRefreshingChapter) "正在重新抓取本章..." else "正在排版章节...",
                color = palette.secondaryText,
                fontSize = 14.sp
            )
        }
    }
}

@Composable
internal fun ReaderErrorPlaceholder(
    errorMessage: String,
    isChallengeError: Boolean,
    palette: ReaderPalette,
    onVerify: () -> Unit,
    onRetry: () -> Unit,
    onBack: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = errorMessage,
                color = palette.text,
                fontSize = 15.sp
            )
            Spacer(modifier = Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (isChallengeError || errorMessage.contains("人机验证")) {
                    Button(
                        onClick = onVerify,
                        colors = ButtonDefaults.buttonColors(containerColor = palette.text)
                    ) {
                        Text("打开网页验证", color = palette.background)
                    }
                    OutlinedButton(onClick = onRetry) {
                        Text("重试", color = palette.text)
                    }
                } else {
                    Button(
                        onClick = onRetry,
                        colors = ButtonDefaults.buttonColors(containerColor = palette.text)
                    ) {
                        Text("重试", color = palette.background)
                    }
                    OutlinedButton(onClick = onBack) {
                        Text("返回", color = palette.text)
                    }
                }
            }
        }
    }
}

@Composable
internal fun ReaderContentList(
    rows: List<ReaderRow>,
    listState: LazyListState,
    translationXProvider: () -> Float,
    bookDisplayTitle: String,
    fontSizeSp: Float,
    lineHeightMultiplier: Float,
    imageAspectRatios: SnapshotStateMap<String, Float>,
    palette: ReaderPalette,
    isAppendingNext: Boolean,
    isCheckingUpdates: Boolean,
    hasTailNextChapter: Boolean,
    appendNextError: String?,
    appendNextIsChallengeError: Boolean,
    showFooter: Boolean,
    cleanFooterTitle: String,
    isLoadingSubPages: Boolean,
    progressLabel: String,
    onBack: () -> Unit,
    onCheckForUpdates: () -> Unit,
    onVerifyAppendNext: () -> Unit,
    onRetryAppendNext: () -> Unit,
    onManualAppendNext: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .displayCutoutPadding()
            .graphicsLayer {
                this.translationX = translationXProvider()
            }
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentPadding = PaddingValues(
                start = 22.dp,
                end = 22.dp,
                top = 34.dp,
                bottom = 36.dp
            )
        ) {
            items(
                items = rows,
                key = { row -> row.stableKey }
            ) { row ->
                when (row) {
                    is ReaderRow.ChapterHeader -> {
                        val cleanedHeader = SiteParser.cleanChapterTitle(row.title, bookDisplayTitle)
                        Column(modifier = Modifier.padding(top = 12.dp, bottom = 24.dp)) {
                            Text(
                                text = cleanedHeader,
                                color = palette.text,
                                fontSize = (fontSizeSp + 4f).sp,
                                lineHeight = ((fontSizeSp + 4f) * 1.35f).sp,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Box(
                                modifier = Modifier
                                    .width(36.dp)
                                    .height(2.dp)
                                    .clip(CircleShape)
                                    .background(palette.divider)
                            )
                        }
                    }
                    is ReaderRow.ParagraphRow -> {
                        ReaderParagraphView(
                            paragraph = row.paragraph,
                            palette = palette,
                            fontSizeSp = fontSizeSp,
                            lineHeightMultiplier = lineHeightMultiplier,
                            imageAspectRatios = imageAspectRatios
                        )
                    }
                    is ReaderRow.ChapterEndDivider -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            HorizontalDivider(thickness = 0.6.dp, color = palette.divider)
                            if (!row.hasNext) {
                                Spacer(modifier = Modifier.height(14.dp))
                                Text(
                                    text = "本章已是最新章节",
                                    color = palette.secondaryText,
                                    fontSize = 13.sp
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    TextButton(onClick = onBack) {
                                        Text("返回书籍详情", color = palette.secondaryText, fontSize = 13.sp)
                                    }
                                    TextButton(
                                        onClick = onCheckForUpdates,
                                        enabled = !isCheckingUpdates
                                    ) {
                                        Text(
                                            text = if (isCheckingUpdates) "正在检查..." else "检查更新",
                                            color = if (isCheckingUpdates) palette.secondaryText else palette.text,
                                            fontSize = 13.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (isLoadingSubPages) {
                item(key = "subpages_loading") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 18.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            color = palette.secondaryText,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "正在加载本章后续内容...",
                            color = palette.secondaryText,
                            fontSize = 13.sp
                        )
                    }
                }
            }

            if (isAppendingNext) {
                item(key = "append_loading") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 18.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            color = palette.secondaryText,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "正在加载下一章...",
                            color = palette.secondaryText,
                            fontSize = 13.sp
                        )
                    }
                }
            }

            if (appendNextError != null) {
                item(key = "append_error") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = appendNextError,
                            color = palette.secondaryText,
                            fontSize = 13.sp
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (appendNextIsChallengeError || appendNextError.contains("人机验证")) {
                                TextButton(onClick = onVerifyAppendNext) {
                                    Text("打开网页验证", color = palette.text, fontSize = 13.sp)
                                }
                            }
                            TextButton(onClick = onRetryAppendNext) {
                                Text("点击重试下一章", color = palette.text, fontSize = 13.sp)
                            }
                        }
                    }
                }
            } else if (rows.isNotEmpty() && hasTailNextChapter && !isLoadingSubPages && !isAppendingNext) {
                item(key = "append_manual_trigger") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        TextButton(onClick = onManualAppendNext) {
                            Text("继续加载下一章", color = palette.secondaryText, fontSize = 13.sp)
                        }
                    }
                }
            }
        }

        ReaderFooterStrip(
            visible = showFooter,
            cleanChapterTitle = cleanFooterTitle,
            isLoadingSubPages = isLoadingSubPages,
            progressLabel = progressLabel,
            palette = palette
        )
    }
}

@Composable
internal fun ReaderToastBanner(
    toastMessage: String?,
    palette: ReaderPalette,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = toastMessage != null,
        enter = fadeIn() + slideInVertically { it / 2 },
        exit = fadeOut() + slideOutVertically { it / 2 },
        modifier = modifier
            .navigationBarsPadding()
            .padding(bottom = 44.dp)
    ) {
        Surface(
            shape = CircleShape,
            color = palette.text.copy(alpha = 0.9f),
            shadowElevation = 6.dp
        ) {
            Text(
                text = toastMessage.orEmpty(),
                color = palette.background,
                fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }
    }
}
