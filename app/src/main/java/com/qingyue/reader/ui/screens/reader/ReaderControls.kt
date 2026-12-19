package com.qingyue.reader.ui.screens.reader

import android.content.Context
import android.os.BatteryManager
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingyue.reader.data.model.ReaderTheme
import com.qingyue.reader.ui.theme.ReaderPalette
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun ReaderTopBar(
    chapterTitle: String,
    bookTitle: String,
    isBookmarked: Boolean,
    isChapterBookmarked: Boolean,
    isRefreshing: Boolean,
    palette: ReaderPalette,
    onBack: () -> Unit,
    onRefreshChapter: () -> Unit,
    onToggleChapterBookmark: () -> Unit,
    onToggleBookmark: () -> Unit
) {
    Surface(
        color = palette.barBackground,
        shadowElevation = 4.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            )
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "退出阅读",
                        tint = palette.text
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = chapterTitle,
                        color = palette.text,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (bookTitle.isNotBlank()) {
                        Text(
                            text = bookTitle,
                            color = palette.secondaryText,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(
                    onClick = onRefreshChapter,
                    enabled = !isRefreshing
                ) {
                    if (isRefreshing) {
                        CircularProgressIndicator(
                            color = palette.text,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "强制刷新本章",
                            tint = palette.text
                        )
                    }
                }
                IconButton(onClick = onToggleChapterBookmark) {
                    Icon(
                        imageVector = if (isChapterBookmarked) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                        contentDescription = "标记关键章",
                        tint = if (isChapterBookmarked) Color(0xFFD49B38) else palette.text
                    )
                }
                IconButton(onClick = onToggleBookmark) {
                    Icon(
                        imageVector = if (isBookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                        contentDescription = "收藏本书",
                        tint = if (isBookmarked) Color(0xFFB84A44) else palette.text
                    )
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = palette.divider)
        }
    }
}

@Composable
fun ReaderBottomControls(
    chStartIdx: Int,
    chRowCount: Int,
    currentFraction: Float,
    maxRowIndex: Int,
    readerTheme: ReaderTheme,
    fontSizeSp: Float,
    lineHeightMultiplier: Float,
    readerBrightness: Float,
    keepScreenOn: Boolean,
    tapToScrollEnabled: Boolean,
    volumeKeyPagingEnabled: Boolean,
    isAutoScrolling: Boolean,
    isCachingOffline: Boolean,
    prevChapterId: String?,
    nextChapterId: String?,
    palette: ReaderPalette,
    onJumpToRow: (Int) -> Unit,
    onSelectTheme: (ReaderTheme) -> Unit,
    onChangeFontSize: (Float) -> Unit,
    onChangeLineHeight: (Float) -> Unit,
    onPreviewBrightness: (Float?) -> Unit = {},
    onChangeBrightness: (Float) -> Unit,
    onToggleKeepScreenOn: () -> Unit,
    onToggleTapToScroll: () -> Unit,
    onToggleVolumeKeyPaging: () -> Unit,
    onToggleAutoScroll: () -> Unit,
    onCacheUpcomingChapters: () -> Unit,
    onPrevChapter: (String) -> Unit,
    onOpenToc: () -> Unit,
    onNextChapter: (String) -> Unit
) {
    Surface(
        color = palette.barBackground,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        shadowElevation = 12.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(11.dp)
        ) {
            if (chRowCount > 3) {
                var isDragging by remember { mutableStateOf(false) }
                var dragFraction by remember { mutableFloatStateOf(currentFraction) }
                val shownFraction = if (isDragging) dragFraction else currentFraction
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "本章进度",
                        color = palette.secondaryText,
                        fontSize = 12.sp
                    )
                    Slider(
                        value = shownFraction,
                        onValueChange = { value ->
                            isDragging = true
                            dragFraction = value
                        },
                        onValueChangeFinished = {
                            val targetRow = (chStartIdx + ((chRowCount - 1) * dragFraction).roundToInt())
                                .coerceIn(0, maxRowIndex.coerceAtLeast(0))
                            isDragging = false
                            onJumpToRow(targetRow)
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = palette.text,
                            activeTrackColor = palette.text,
                            inactiveTrackColor = palette.controlPill
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(28.dp)
                    )
                    Text(
                        text = "${(shownFraction * 100f).roundToInt()}%",
                        color = palette.secondaryText,
                        fontSize = 12.sp,
                        textAlign = TextAlign.End,
                        modifier = Modifier.width(36.dp)
                    )
                }
            }

            // 亮度调节 + 跟随系统（拖动时仅实时预览，松手后等待 DataStore 回流再释放预览值，消除闪回）
            var draftBrightness by remember(readerBrightness) { mutableStateOf<Float?>(null) }
            var isDraggingBrightness by remember { mutableStateOf(false) }
            DisposableEffect(Unit) {
                onDispose {
                    if (isDraggingBrightness) {
                        onPreviewBrightness(null)
                    }
                }
            }
            val effectiveBrightness = draftBrightness ?: readerBrightness
            val isSystemBrightness = effectiveBrightness < 0f
            val sliderBrightness = if (isSystemBrightness) 0.55f else effectiveBrightness.coerceIn(0.02f, 1f)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Brightness6,
                    contentDescription = "亮度",
                    tint = palette.secondaryText,
                    modifier = Modifier.size(16.dp)
                )
                Slider(
                    value = sliderBrightness,
                    onValueChange = { value ->
                        val clamped = value.coerceIn(0.02f, 1f)
                        isDraggingBrightness = true
                        draftBrightness = clamped
                        onPreviewBrightness(clamped)
                    },
                    onValueChangeFinished = {
                        val committed = draftBrightness
                        isDraggingBrightness = false
                        if (committed != null) {
                            onChangeBrightness(committed)
                        }
                    },
                    valueRange = 0.02f..1f,
                    colors = SliderDefaults.colors(
                        thumbColor = palette.text,
                        activeTrackColor = if (isSystemBrightness) palette.secondaryText.copy(alpha = 0.55f) else palette.text,
                        inactiveTrackColor = palette.controlPill
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(26.dp)
                )
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (isSystemBrightness) palette.text else palette.controlPill)
                        .clickable {
                            val target = if (isSystemBrightness) 0.55f else -1f
                            isDraggingBrightness = false
                            draftBrightness = target
                            onChangeBrightness(target)
                        }
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = "跟随系统",
                        color = if (isSystemBrightness) palette.background else palette.text,
                        fontSize = 11.sp
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "阅读背景",
                    color = palette.secondaryText,
                    fontSize = 13.sp
                )
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    ThemeCircleOption(
                        theme = ReaderTheme.WHITE,
                        swatchColor = Color(0xFFFFFFFF),
                        checkTint = Color(0xFF1D1D1F),
                        labelColor = palette.secondaryText,
                        selected = readerTheme == ReaderTheme.WHITE,
                        borderColor = palette.divider,
                        onClick = { onSelectTheme(ReaderTheme.WHITE) }
                    )
                    ThemeCircleOption(
                        theme = ReaderTheme.GREEN,
                        swatchColor = Color(0xFFE5EFE3),
                        checkTint = Color(0xFF1E2E22),
                        labelColor = palette.secondaryText,
                        selected = readerTheme == ReaderTheme.GREEN,
                        borderColor = palette.divider,
                        onClick = { onSelectTheme(ReaderTheme.GREEN) }
                    )
                    ThemeCircleOption(
                        theme = ReaderTheme.BLACK,
                        swatchColor = Color(0xFF000000),
                        checkTint = Color(0xFFFFFFFF),
                        labelColor = palette.secondaryText,
                        selected = readerTheme == ReaderTheme.BLACK,
                        borderColor = Color(0xFF3A3A3C),
                        onClick = { onSelectTheme(ReaderTheme.BLACK) }
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PillActionButton(
                        text = "A-",
                        bg = palette.controlPill,
                        fg = palette.text,
                        enabled = fontSizeSp > 14f,
                        onClick = { onChangeFontSize(fontSizeSp - 1f) }
                    )
                    Text(
                        text = "${fontSizeSp.toInt()}",
                        color = palette.secondaryText,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.width(26.dp)
                    )
                    PillActionButton(
                        text = "A+",
                        bg = palette.controlPill,
                        fg = palette.text,
                        enabled = fontSizeSp < 30f,
                        onClick = { onChangeFontSize(fontSizeSp + 1f) }
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val spacings = listOf(1.55f to "紧凑", 1.75f to "适中", 2.0f to "舒展")
                    spacings.forEach { (mult, label) ->
                        val active = kotlin.math.abs(lineHeightMultiplier - mult) < 0.1f
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (active) palette.text else palette.controlPill)
                                .clickable { onChangeLineHeight(mult) }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = label,
                                color = if (active) palette.background else palette.text,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }

            // 阅读增强快捷开关行
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ReaderToggleChip(
                    label = "常亮",
                    active = keepScreenOn,
                    palette = palette,
                    modifier = Modifier.weight(1f),
                    onClick = onToggleKeepScreenOn
                )
                ReaderToggleChip(
                    label = "点屏翻页",
                    active = tapToScrollEnabled,
                    palette = palette,
                    modifier = Modifier.weight(1f),
                    onClick = onToggleTapToScroll
                )
                ReaderToggleChip(
                    label = "音量翻页",
                    active = volumeKeyPagingEnabled,
                    palette = palette,
                    modifier = Modifier.weight(1f),
                    onClick = onToggleVolumeKeyPaging
                )
                ReaderToggleChip(
                    label = if (isAutoScrolling) "滚动中" else "自动阅读",
                    active = isAutoScrolling,
                    palette = palette,
                    modifier = Modifier.weight(1f),
                    onClick = onToggleAutoScroll
                )
            }

            HorizontalDivider(thickness = 0.5.dp, color = palette.divider)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = { prevChapterId?.let(onPrevChapter) },
                    enabled = prevChapterId != null
                ) {
                    Text(
                        text = "上一章",
                        color = if (prevChapterId != null) palette.text else palette.secondaryText.copy(alpha = 0.4f),
                        fontSize = 13.5.sp
                    )
                }

                TextButton(onClick = onOpenToc) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.List,
                        contentDescription = null,
                        tint = palette.text,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = "目录",
                        color = palette.text,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                TextButton(
                    onClick = onCacheUpcomingChapters,
                    enabled = !isCachingOffline
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = null,
                        tint = if (isCachingOffline) palette.secondaryText else palette.text,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = if (isCachingOffline) "缓存中" else "缓存后续",
                        color = if (isCachingOffline) palette.secondaryText else palette.text,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                TextButton(
                    onClick = { nextChapterId?.let(onNextChapter) },
                    enabled = nextChapterId != null
                ) {
                    Text(
                        text = "下一章",
                        color = if (nextChapterId != null) palette.text else palette.secondaryText.copy(alpha = 0.4f),
                        fontSize = 13.5.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun ReaderToggleChip(
    label: String,
    active: Boolean,
    palette: ReaderPalette,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (active) palette.text else palette.controlPill)
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (active) palette.background else palette.text,
            fontSize = 11.5.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1
        )
    }
}

@Composable
fun AutoScrollControlBar(
    speedLevel: Int,
    isPaused: Boolean,
    palette: ReaderPalette,
    onTogglePause: () -> Unit,
    onSlower: () -> Unit,
    onFaster: () -> Unit,
    onExit: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = CircleShape,
        color = palette.barBackground.copy(alpha = 0.96f),
        shadowElevation = 8.dp,
        modifier = modifier
            .navigationBarsPadding()
            .padding(bottom = 36.dp)
            .border(0.7.dp, palette.divider, CircleShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IconButton(
                onClick = onTogglePause,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = if (isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                    contentDescription = if (isPaused) "继续自动阅读" else "暂停自动阅读",
                    tint = palette.text,
                    modifier = Modifier.size(18.dp)
                )
            }
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(palette.controlPill)
                    .clickable(enabled = speedLevel > 1, onClick = onSlower)
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "慢",
                    color = if (speedLevel > 1) palette.text else palette.secondaryText.copy(alpha = 0.4f),
                    fontSize = 11.5.sp
                )
            }
            Text(
                text = "速度 $speedLevel",
                color = palette.text,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(palette.controlPill)
                    .clickable(enabled = speedLevel < 5, onClick = onFaster)
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "快",
                    color = if (speedLevel < 5) palette.text else palette.secondaryText.copy(alpha = 0.4f),
                    fontSize = 11.5.sp
                )
            }
            IconButton(
                onClick = onExit,
                modifier = Modifier.size(30.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "退出自动阅读",
                    tint = palette.secondaryText,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
fun ReaderFooterStrip(
    visible: Boolean,
    cleanChapterTitle: String,
    isLoadingSubPages: Boolean,
    progressLabel: String,
    palette: ReaderPalette
) {
    val context = LocalContext.current
    val timeFormatter = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    var clockAndBattery by remember { mutableStateOf("") }

    LaunchedEffect(visible) {
        if (!visible) return@LaunchedEffect
        while (true) {
            val timeText = timeFormatter.format(Date())
            val batteryPct = runCatching {
                val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
                bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 1..100 }
            }.getOrNull()
            clockAndBattery = if (batteryPct != null) "$timeText · $batteryPct%" else timeText
            delay(30_000L)
        }
    }

    val footerAlpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        label = "readerFooterAlpha"
    )
    val rightText = remember(clockAndBattery, progressLabel, isLoadingSubPages) {
        listOf(
            if (isLoadingSubPages) "补全分页" else "",
            progressLabel,
            clockAndBattery
        ).filter { it.isNotBlank() }.joinToString(" · ")
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.background)
            .navigationBarsPadding()
            .padding(start = 22.dp, end = 22.dp, top = 6.dp, bottom = 8.dp)
            .alpha(footerAlpha)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = cleanChapterTitle,
                color = palette.secondaryText.copy(alpha = 0.72f),
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = rightText,
                color = palette.secondaryText.copy(alpha = 0.72f),
                fontSize = 11.sp,
                maxLines = 1
            )
        }
    }
}

@Composable
fun ChapterSwipeEdgePill(
    isPrev: Boolean,
    ready: Boolean,
    hasTarget: Boolean,
    targetTitle: String?,
    palette: ReaderPalette
) {
    val accent = Color(0xFFB84A44)
    val bgColor = if (ready && hasTarget) accent else palette.barBackground.copy(alpha = 0.94f)
    val fgColor = if (ready && hasTarget) Color.White else palette.text
    val subColor = if (ready && hasTarget) Color.White.copy(alpha = 0.85f) else palette.secondaryText

    val headline = when {
        !hasTarget && isPrev -> "已是第一章"
        !hasTarget && !isPrev -> "已是最新章节"
        ready && isPrev -> "松手 · 上一章"
        ready && !isPrev -> "松手 · 下一章"
        isPrev -> "右滑 · 上一章"
        else -> "左滑 · 下一章"
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = bgColor,
        shadowElevation = 8.dp,
        modifier = Modifier
            .widthIn(max = 188.dp)
            .border(
                width = if (ready && hasTarget) 0.dp else 0.7.dp,
                color = palette.divider,
                shape = RoundedCornerShape(16.dp)
            )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (isPrev) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = null,
                    tint = fgColor,
                    modifier = Modifier.size(16.dp)
                )
            }
            Column(modifier = Modifier.weight(1f, fill = false)) {
                Text(
                    text = headline,
                    color = fgColor,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
                if (hasTarget && !targetTitle.isNullOrBlank()) {
                    Text(
                        text = targetTitle,
                        color = subColor,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (!isPrev) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                    contentDescription = null,
                    tint = fgColor,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun ThemeCircleOption(
    theme: ReaderTheme,
    swatchColor: Color,
    checkTint: Color,
    labelColor: Color,
    selected: Boolean,
    borderColor: Color,
    onClick: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(swatchColor)
                .border(
                    width = if (selected) 2.dp else 1.dp,
                    color = if (selected) Color(0xFFB84A44) else borderColor,
                    shape = CircleShape
                )
                .semantics { contentDescription = theme.label }
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            if (selected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = checkTint,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = theme.label,
            color = labelColor,
            fontSize = 10.sp
        )
    }
}

@Composable
private fun PillActionButton(
    text: String,
    bg: Color,
    fg: Color,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(if (enabled) bg else bg.copy(alpha = 0.55f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = if (enabled) fg else fg.copy(alpha = 0.35f),
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}
