package com.qingyue.reader.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Swipe
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingyue.reader.ui.theme.ReaderPalette
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

enum class ChapterSwipeDirection {
    PREV,
    NEXT
}

sealed interface ChapterSwipeOutcome {
    data object None : ChapterSwipeOutcome
    data class Switch(val direction: ChapterSwipeDirection) : ChapterSwipeOutcome
    data class Boundary(val direction: ChapterSwipeDirection) : ChapterSwipeOutcome
}

/**
 * Evaluates a horizontal chapter swipe release (book-page physical gesture):
 * - Swiping left (dragOffsetPx <= -thresholdPx) pulls in the next chapter.
 * - Swiping right (dragOffsetPx >= thresholdPx) pulls back the previous chapter.
 */
fun evaluateChapterSwipe(
    dragOffsetPx: Float,
    thresholdPx: Float,
    hasPrev: Boolean,
    hasNext: Boolean
): ChapterSwipeOutcome {
    if (thresholdPx <= 0f) return ChapterSwipeOutcome.None
    return when {
        dragOffsetPx <= -thresholdPx -> {
            if (hasNext) {
                ChapterSwipeOutcome.Switch(ChapterSwipeDirection.NEXT)
            } else {
                ChapterSwipeOutcome.Boundary(ChapterSwipeDirection.NEXT)
            }
        }
        dragOffsetPx >= thresholdPx -> {
            if (hasPrev) {
                ChapterSwipeOutcome.Switch(ChapterSwipeDirection.PREV)
            } else {
                ChapterSwipeOutcome.Boundary(ChapterSwipeDirection.PREV)
            }
        }
        else -> ChapterSwipeOutcome.None
    }
}

fun isHorizontalChapterGesture(dx: Float, dy: Float, touchSlop: Float): Boolean {
    return abs(dx) > touchSlop && abs(dx) > abs(dy) * 1.45f
}

fun isVerticalScrollGesture(dx: Float, dy: Float, touchSlop: Float): Boolean {
    return abs(dy) > touchSlop && abs(dy) >= abs(dx)
}

@Composable
fun ReaderSwipeGuideOverlay(
    visible: Boolean,
    palette: ReaderPalette,
    onDismiss: () -> Unit
) {
    val accentColor = Color(0xFFB84A44)

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(260)),
        exit = fadeOut(tween(220))
    ) {
        val pointerProgress = remember { Animatable(0f) }
        var activeStage by remember { mutableIntStateOf(0) } // 1 = right (prev), 2 = left (next)

        LaunchedEffect(visible) {
            if (!visible) return@LaunchedEffect
            activeStage = 1
            pointerProgress.snapTo(-0.55f)
            delay(180L)
            pointerProgress.animateTo(
                targetValue = 0.85f,
                animationSpec = tween(durationMillis = 1050, easing = FastOutSlowInEasing)
            )
            delay(320L)

            activeStage = 2
            pointerProgress.snapTo(0.55f)
            delay(150L)
            pointerProgress.animateTo(
                targetValue = -0.85f,
                animationSpec = tween(durationMillis = 1050, easing = FastOutSlowInEasing)
            )
            delay(480L)
            onDismiss()
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = if (palette.isDark) 0.64f else 0.46f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
                .padding(horizontal = 28.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = palette.barBackground,
                shadowElevation = 16.dp,
                modifier = Modifier
                    .widthIn(max = 336.dp)
                    .fillMaxWidth()
                    .border(
                        width = 0.8.dp,
                        color = palette.divider,
                        shape = RoundedCornerShape(24.dp)
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss
                    )
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Swipe,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "手势切换章节",
                            color = palette.text,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Spacer(modifier = Modifier.height(18.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        GuideDirectionPill(
                            label = "上一章",
                            subLabel = "向右拉回",
                            isLeft = true,
                            highlighted = activeStage == 1,
                            palette = palette,
                            accentColor = accentColor,
                            modifier = Modifier.weight(1f)
                        )
                        GuideDirectionPill(
                            label = "下一章",
                            subLabel = "向左拉出",
                            isLeft = false,
                            highlighted = activeStage == 2,
                            palette = palette,
                            accentColor = accentColor,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // Animated swipe track demonstrating left-for-prev and right-for-next
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .clip(CircleShape)
                            .background(palette.controlPill)
                            .padding(horizontal = 18.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        val density = LocalDensity.current
                        val maxTravelPx = with(density) { (maxWidth - 32.dp).toPx().coerceAtLeast(0f) / 2f }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = null,
                                tint = if (activeStage == 2) accentColor else palette.secondaryText.copy(alpha = 0.45f),
                                modifier = Modifier.size(16.dp)
                            )
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 12.dp)
                                    .height(2.dp)
                                    .clip(CircleShape)
                                    .background(palette.divider)
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                contentDescription = null,
                                tint = if (activeStage == 1) accentColor else palette.secondaryText.copy(alpha = 0.45f),
                                modifier = Modifier.size(16.dp)
                            )
                        }

                        // Glowing finger orb
                        Box(
                            modifier = Modifier
                                .offset {
                                    IntOffset(
                                        x = (pointerProgress.value * maxTravelPx).roundToInt(),
                                        y = 0
                                    )
                                }
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(accentColor.copy(alpha = 0.22f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(14.dp)
                                    .clip(CircleShape)
                                    .background(accentColor)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Text(
                        text = "上下滚动翻页 · 翻书手势快速切章",
                        color = palette.secondaryText,
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(palette.text)
                            .clickable(onClick = onDismiss)
                            .padding(horizontal = 24.dp, vertical = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "我知道了",
                            color = palette.background,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GuideDirectionPill(
    label: String,
    subLabel: String,
    isLeft: Boolean,
    highlighted: Boolean,
    palette: ReaderPalette,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val scale by animateFloatAsState(
        targetValue = if (highlighted) 1.03f else 0.98f,
        animationSpec = tween(220),
        label = "guidePillScale"
    )
    val bgColor by animateColorAsState(
        targetValue = if (highlighted) accentColor.copy(alpha = 0.14f) else palette.controlPill,
        animationSpec = tween(220),
        label = "guidePillBg"
    )
    val contentColor by animateColorAsState(
        targetValue = if (highlighted) accentColor else palette.secondaryText,
        animationSpec = tween(220),
        label = "guidePillFg"
    )

    Row(
        modifier = modifier
            .scale(scale)
            .clip(RoundedCornerShape(12.dp))
            .background(bgColor)
            .border(
                width = if (highlighted) 1.dp else 0.5.dp,
                color = if (highlighted) accentColor.copy(alpha = 0.5f) else palette.divider,
                shape = RoundedCornerShape(12.dp)
            )
            .padding(horizontal = 10.dp, vertical = 9.dp)
            .alpha(if (highlighted) 1f else 0.78f),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isLeft) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = label,
                color = contentColor,
                fontSize = 13.sp,
                fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1
            )
            Text(
                text = subLabel,
                color = contentColor.copy(alpha = 0.8f),
                fontSize = 10.sp,
                maxLines = 1
            )
        }
        if (!isLeft) {
            Spacer(modifier = Modifier.width(6.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(14.dp)
            )
        }
    }
}
