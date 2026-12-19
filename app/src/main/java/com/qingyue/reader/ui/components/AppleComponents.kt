package com.qingyue.reader.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VerticalAlignTop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.qingyue.reader.data.local.ReadingHistoryEntity
import com.qingyue.reader.data.remote.SiteParser
import com.qingyue.reader.ui.theme.LocalAppleColors
import kotlin.math.absoluteValue

private val CoverPalettes = listOf(
    Pair(Color(0xFF2C3E50), Color(0xFF4CA1AF)),
    Pair(Color(0xFF42275A), Color(0xFF734B6D)),
    Pair(Color(0xFF283048), Color(0xFF859398)),
    Pair(Color(0xFF3A1C71), Color(0xFFD76D77)),
    Pair(Color(0xFF134E5E), Color(0xFF71B280)),
    Pair(Color(0xFF5D4157), Color(0xFFA8CABA)),
    Pair(Color(0xFF3E5151), Color(0xFFDECBA4)),
    Pair(Color(0xFF642B73), Color(0xFFC6426E))
)

@Composable
fun AppleBookCover(
    bookId: String,
    title: String,
    author: String = "",
    coverUrl: String? = null,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 10.dp
) {
    val isPlaceholder = coverUrl.isNullOrBlank() || coverUrl.contains("jipin-default", ignoreCase = true)
    val paletteIndex = (bookId.hashCode() and Int.MAX_VALUE) % CoverPalettes.size
    val (startColor, endColor) = CoverPalettes[paletteIndex]
    var imageLoaded by remember(coverUrl) { mutableStateOf(false) }
    var imageFailed by remember(coverUrl) { mutableStateOf(false) }
    val showTextCover = isPlaceholder || !imageLoaded || imageFailed

    Box(
        modifier = modifier
            .shadow(
                elevation = 8.dp,
                shape = RoundedCornerShape(cornerRadius),
                ambientColor = Color.Black.copy(alpha = 0.14f),
                spotColor = Color.Black.copy(alpha = 0.14f)
            )
            .clip(RoundedCornerShape(cornerRadius))
            .background(
                Brush.linearGradient(
                    colors = listOf(startColor, endColor)
                )
            )
    ) {
        if (!isPlaceholder && !imageFailed) {
            AsyncImage(
                model = coverUrl,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                onSuccess = {
                    imageLoaded = true
                    imageFailed = false
                },
                onError = {
                    imageLoaded = false
                    imageFailed = true
                },
                modifier = Modifier.fillMaxSize()
            )
        }
        if (showTextCover) {
            // Subtle book spine highlight on the left edge
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(5.dp)
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                Color.White.copy(alpha = 0.28f),
                                Color.Transparent
                            )
                        )
                    )
            )
            BoxWithConstraints(
                modifier = Modifier.fillMaxSize()
            ) {
                val isTiny = maxWidth < 46.dp
                val isCompact = maxWidth < 64.dp
                val isMedium = maxWidth < 92.dp
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(
                            horizontal = when {
                                isTiny -> 4.dp
                                isCompact -> 5.dp
                                isMedium -> 8.dp
                                else -> 10.dp
                            },
                            vertical = when {
                                isTiny -> 4.dp
                                isCompact -> 7.dp
                                isMedium -> 9.dp
                                else -> 12.dp
                            }
                        ),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    if (!isTiny) {
                        Text(
                            text = if (isCompact || isMedium) "情阅" else "情阅典藏",
                            color = Color.White.copy(alpha = 0.65f),
                            fontSize = if (isCompact) 7.sp else if (isMedium) 8.sp else 9.sp,
                            letterSpacing = if (isCompact) 0.5.sp else 1.1.sp,
                            maxLines = 1
                        )
                    } else {
                        Spacer(modifier = Modifier.height(1.dp))
                    }
                    Column {
                        Text(
                            text = title,
                            color = Color.White,
                            fontSize = when {
                                isTiny -> 8.sp
                                isCompact -> 9.sp
                                isMedium -> 11.5.sp
                                else -> 14.sp
                            },
                            lineHeight = when {
                                isTiny -> 10.sp
                                isCompact -> 11.5.sp
                                isMedium -> 14.5.sp
                                else -> 18.sp
                            },
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = FontFamily.Serif,
                            maxLines = if (isTiny) 2 else if (isCompact || isMedium) 2 else 3,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!isTiny && !isCompact && author.isNotBlank()) {
                            Spacer(modifier = Modifier.height(if (isMedium) 2.dp else 4.dp))
                            Text(
                                text = author,
                                color = Color.White.copy(alpha = 0.78f),
                                fontSize = if (isMedium) 9.sp else 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AppleSegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelected: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalAppleColors.current
    BoxWithConstraints(
        modifier = modifier
            .height(36.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(colors.pillFill)
            .padding(3.dp)
    ) {
        val segmentWidth = maxWidth / options.size.coerceAtLeast(1)
        val indicatorOffset by animateDpAsState(
            targetValue = segmentWidth * selectedIndex,
            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
            label = "segmentOffset"
        )

        Box(
            modifier = Modifier
                .offset(x = indicatorOffset)
                .width(segmentWidth)
                .fillMaxHeight()
                .shadow(2.dp, RoundedCornerShape(8.dp), ambientColor = Color.Black.copy(alpha = 0.08f))
                .clip(RoundedCornerShape(8.dp))
                .background(colors.card)
        )

        Row(modifier = Modifier.fillMaxSize()) {
            options.forEachIndexed { index, label ->
                val textColor by animateColorAsState(
                    targetValue = if (index == selectedIndex) colors.primaryText else colors.secondaryText,
                    label = "segmentText"
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onSelected(index) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        color = textColor,
                        fontSize = 13.sp,
                        fontWeight = if (index == selectedIndex) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
fun AppleInsetGroupedCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = LocalAppleColors.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = colors.card,
        border = androidx.compose.foundation.BorderStroke(0.5.dp, colors.separator.copy(alpha = 0.7f)),
        tonalElevation = 0.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
fun AppleDivider(indent: Dp = 16.dp) {
    val colors = LocalAppleColors.current
    HorizontalDivider(
        modifier = Modifier.padding(start = indent),
        thickness = 0.5.dp,
        color = colors.separator
    )
}

@Composable
fun FilterChipPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalAppleColors.current
    val bg by animateColorAsState(
        targetValue = if (selected) colors.primaryText else colors.card,
        label = "chipBg"
    )
    val fg by animateColorAsState(
        targetValue = if (selected) colors.card else colors.secondaryText,
        label = "chipFg"
    )
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(bg)
            .then(
                if (!selected) {
                    Modifier.border(0.5.dp, colors.separator, CircleShape)
                } else {
                    Modifier
                }
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = fg,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1
        )
    }
}

@Composable
fun ContinueReadingBar(
    history: ReadingHistoryEntity,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalAppleColors.current
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .shadow(
                elevation = 10.dp,
                shape = RoundedCornerShape(16.dp),
                ambientColor = Color.Black.copy(alpha = 0.12f),
                spotColor = Color.Black.copy(alpha = 0.12f)
            )
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = colors.card,
        border = androidx.compose.foundation.BorderStroke(0.5.dp, colors.separator),
        tonalElevation = 0.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AppleBookCover(
                    bookId = history.bookId,
                    title = history.title,
                    author = history.author,
                    coverUrl = history.coverUrl,
                    modifier = Modifier
                        .width(30.dp)
                        .height(40.dp),
                    cornerRadius = 5.dp
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = history.title,
                        color = colors.primaryText,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "继续阅读 · ${SiteParser.cleanChapterTitle(history.lastChapterTitle, history.title)}",
                        color = colors.secondaryText,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "${(history.progressPercent * 100f).toInt().coerceIn(0, 100)}%",
                    color = colors.tertiaryText,
                    fontSize = 11.sp
                )
                Spacer(modifier = Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = "继续阅读",
                    tint = colors.tertiaryText
                )
            }
            LinearProgressIndicator(
                progress = { history.progressPercent.coerceIn(0.02f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
                color = colors.accent,
                trackColor = colors.separator,
                drawStopIndicator = {}
            )
        }
    }
}

@Composable
fun AppleLoadingView(
    message: String = "正在载入...",
    modifier: Modifier = Modifier
) {
    val colors = LocalAppleColors.current
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(
                color = colors.accent,
                strokeWidth = 2.5.dp,
                modifier = Modifier.size(28.dp)
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = message,
                color = colors.secondaryText,
                fontSize = 14.sp
            )
        }
    }
}

@Composable
fun AppleErrorView(
    errorMessage: String,
    onRetry: () -> Unit,
    onOpenSettings: (() -> Unit)? = null,
    verifyActionLabel: String? = null,
    onVerifyAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val colors = LocalAppleColors.current
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(28.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "未能加载内容",
                style = MaterialTheme.typography.titleMedium,
                color = colors.primaryText
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = errorMessage,
                color = colors.secondaryText,
                fontSize = 14.sp
            )
            Spacer(modifier = Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (onVerifyAction != null && !verifyActionLabel.isNullOrBlank()) {
                    Button(
                        onClick = onVerifyAction,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accent)
                    ) {
                        Text(verifyActionLabel)
                    }
                    OutlinedButton(
                        onClick = onRetry,
                        shape = CircleShape
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("重试")
                    }
                } else {
                    Button(
                        onClick = onRetry,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accent)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("重试")
                    }
                    if (onOpenSettings != null) {
                        OutlinedButton(
                            onClick = onOpenSettings,
                            shape = CircleShape
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Settings,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("更换域名")
                        }
                    }
                }
            }
            if (onVerifyAction != null && !verifyActionLabel.isNullOrBlank() && onOpenSettings != null) {
                Spacer(modifier = Modifier.height(6.dp))
                TextButton(onClick = onOpenSettings) {
                    Text("前往设置更换域名", color = colors.accentBlue, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
fun ApplePaginationBar(
    currentPage: Int,
    totalPages: Int,
    hasPrev: Boolean,
    hasNext: Boolean,
    isLoading: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onJumpToPage: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalAppleColors.current
    var showJumpDialog by remember { mutableStateOf(false) }
    var pageInput by remember(currentPage) { mutableStateOf(currentPage.toString()) }

    if (showJumpDialog) {
        AlertDialog(
            onDismissRequest = { showJumpDialog = false },
            title = { Text("跳转页码") },
            text = {
                Column {
                    Text(
                        text = "请输入 1 到 $totalPages 之间的页码",
                        color = colors.secondaryText,
                        fontSize = 13.sp
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = pageInput,
                        onValueChange = { value ->
                            pageInput = value.filter { it.isDigit() }.take(5)
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                val target = pageInput.toIntOrNull()?.coerceIn(1, maxOf(1, totalPages))
                                showJumpDialog = false
                                if (target != null && target != currentPage) {
                                    onJumpToPage(target)
                                }
                            }
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                val parsedTarget = pageInput.toIntOrNull()
                TextButton(
                    enabled = parsedTarget != null && parsedTarget > 0,
                    onClick = {
                        val target = parsedTarget?.coerceIn(1, maxOf(1, totalPages))
                        showJumpDialog = false
                        if (target != null && target != currentPage) {
                            onJumpToPage(target)
                        }
                    }
                ) {
                    Text(
                        "跳转",
                        color = if (parsedTarget != null && parsedTarget > 0) colors.accent else colors.tertiaryText
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showJumpDialog = false }) {
                    Text("取消")
                }
            }
        )
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        shape = RoundedCornerShape(14.dp),
        color = colors.card
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(
                onClick = onPrev,
                enabled = hasPrev && !isLoading
            ) {
                Icon(
                    imageVector = Icons.Rounded.ChevronLeft,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Text("上一页", fontSize = 14.sp)
            }

            Surface(
                shape = CircleShape,
                color = colors.pillFill,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(enabled = totalPages > 1 && !isLoading) {
                        pageInput = currentPage.toString()
                        showJumpDialog = true
                    }
            ) {
                Text(
                    text = "第 $currentPage / $totalPages 页",
                    color = colors.primaryText,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }

            TextButton(
                onClick = onNext,
                enabled = hasNext && !isLoading
            ) {
                Text("下一页", fontSize = 14.sp)
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
fun AppleScrollToTopButton(
    visible: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalAppleColors.current
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + scaleIn(initialScale = 0.85f),
        exit = fadeOut() + scaleOut(targetScale = 0.85f),
        modifier = modifier
    ) {
        Surface(
            onClick = onClick,
            shape = CircleShape,
            color = colors.card.copy(alpha = 0.96f),
            shadowElevation = 6.dp,
            border = androidx.compose.foundation.BorderStroke(0.6.dp, colors.separator),
            modifier = Modifier.size(44.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.VerticalAlignTop,
                    contentDescription = "回到顶部",
                    tint = colors.accent,
                    modifier = Modifier.size(21.dp)
                )
            }
        }
    }
}
