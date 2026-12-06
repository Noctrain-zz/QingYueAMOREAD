package com.qingyue.reader.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingyue.reader.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

private const val ANIM_MS = 2050f
private const val PLAY_DURATION_MS = 920
private const val EXIT_MS = 220
private const val SKIP_EXIT_MS = 160

private data class DustSeed(val xFrac: Float, val yFrac: Float, val radiusDp: Float, val driftY: Float)

private val DustSeeds = listOf(
    DustSeed(0.28f, 0.33f, 1.5f, 0.04f),
    DustSeed(0.72f, 0.31f, 1.8f, -0.05f),
    DustSeed(0.24f, 0.47f, 1.3f, 0.03f),
    DustSeed(0.76f, 0.45f, 1.6f, -0.03f),
    DustSeed(0.37f, 0.26f, 1.2f, 0.05f),
    DustSeed(0.64f, 0.53f, 1.4f, -0.04f)
)

private val HeartbeatLandmarks = listOf(
    Offset(0.167f, 0.423f),
    Offset(0.244f, 0.470f),
    Offset(0.310f, 0.485f),
    Offset(0.381f, 0.524f),
    Offset(0.452f, 0.417f),
    Offset(0.506f, 0.610f),
    Offset(0.625f, 0.500f),
    Offset(0.715f, 0.445f)
)

private fun progress(t: Float, start: Float, end: Float): Float =
    ((t - start) / max(1f, end - start)).coerceIn(0f, 1f)

private fun easeOutCubic(x: Float): Float {
    val t = x.coerceIn(0f, 1f)
    return 1f - (1f - t).pow(3)
}

private fun easeInOutCubic(x: Float): Float {
    val t = x.coerceIn(0f, 1f)
    return if (t < 0.5f) 4f * t * t * t else 1f - (-2f * t + 2f).pow(3) / 2f
}

private fun easeOutBack(x: Float): Float {
    val t = x.coerceIn(0f, 1f)
    val c1 = 1.35f
    val c3 = c1 + 1f
    return 1f + c3 * (t - 1f).pow(3) + c1 * (t - 1f).pow(2)
}

private fun lerpFloat(a: Float, b: Float, t: Float): Float = a + (b - a) * t

private fun DrawScope.drawGlowDot(center: Offset, radiusPx: Float, alpha: Float) {
    if (alpha <= 0.01f) return
    val outer = radiusPx * 3.6f
    drawCircle(
        brush = Brush.radialGradient(
            colorStops = arrayOf(
                0f to Color(0xFFFFF9F0).copy(alpha = (0.95f * alpha).coerceIn(0f, 1f)),
                0.32f to Color(0xFFE8B99B).copy(alpha = (0.55f * alpha).coerceIn(0f, 1f)),
                1f to Color.Transparent
            ),
            center = center,
            radius = outer
        ),
        radius = outer,
        center = center
    )
}

private fun DrawScope.drawFourPointSparkle(center: Offset, sizePx: Float, alpha: Float) {
    if (alpha <= 0.01f || sizePx <= 0.4f) return
    val glowRadius = sizePx * 1.45f
    drawCircle(
        brush = Brush.radialGradient(
            colorStops = arrayOf(
                0f to Color(0xFFFFF8EC).copy(alpha = (0.78f * alpha).coerceIn(0f, 1f)),
                0.5f to Color(0xFFE8B99B).copy(alpha = (0.25f * alpha).coerceIn(0f, 1f)),
                1f to Color.Transparent
            ),
            center = center,
            radius = glowRadius
        ),
        radius = glowRadius,
        center = center
    )
    val inner = sizePx * 0.16f
    val starPath = Path().apply {
        moveTo(center.x, center.y - sizePx)
        quadraticTo(center.x + inner, center.y - inner, center.x + sizePx, center.y)
        quadraticTo(center.x + inner, center.y + inner, center.x, center.y + sizePx)
        quadraticTo(center.x - inner, center.y + inner, center.x - sizePx, center.y)
        quadraticTo(center.x - inner, center.y - inner, center.x, center.y - sizePx)
        close()
    }
    drawPath(
        path = starPath,
        color = Color(0xFFFFF9F0).copy(alpha = (0.95f * alpha).coerceIn(0f, 1f))
    )
}

private fun extractPathSegment(
    measure: PathMeasure,
    uStart: Float,
    uEnd: Float,
    destination: Path
): Boolean {
    destination.reset()
    val len = measure.length
    if (len <= 0f) return false
    val s = uStart.coerceIn(0f, 1f)
    val e = uEnd.coerceIn(0f, 1f)
    if (e <= s) return false
    return measure.getSegment(len * s, len * e, destination, true)
}

/**
 * Full-screen luxury cold-launch splash animation implementing Scheme 4 ("月华双生 · 心跳共振").
 * Keeps the underlying home screen mounted and preloading while playing, and supports tap-to-skip.
 */
@Composable
fun BrandSplashOverlay(onFinished: () -> Unit) {
    val timelineMs = remember { Animatable(0f) }
    val exitProgress = remember { Animatable(0f) }
    var isExiting by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun triggerExit(durationMs: Int) {
        if (isExiting) return
        isExiting = true
        scope.launch {
            timelineMs.stop()
            exitProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = durationMs, easing = FastOutSlowInEasing)
            )
            onFinished()
        }
    }

    LaunchedEffect(Unit) {
        try {
            timelineMs.animateTo(
                targetValue = ANIM_MS,
                animationSpec = tween(durationMillis = PLAY_DURATION_MS, easing = LinearEasing)
            )
            triggerExit(EXIT_MS)
        } catch (_: CancellationException) {
            // Cancelled cleanly when the user taps to skip.
        }
    }

    val t = timelineMs.value
    val exitP = exitProgress.value

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = (1f - exitP).coerceIn(0f, 1f)
                val s = 1f + 0.045f * exitP
                scaleX = s
                scaleY = s
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                triggerExit(SKIP_EXIT_MS)
            }
    ) {
        val screenW = maxWidth
        val screenH = maxHeight
        val emblemDp = (screenW * 0.43f).coerceIn(136.dp, 168.dp)
        val lockupWidth = (screenW * 0.84f).coerceIn(260.dp, 340.dp)
        val topSpacer = (screenH * 0.275f).coerceAtLeast(132.dp)

        // 1. Burgundy satin backdrop + drifting sheen + rose-gold halo + floating bokeh dust
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            drawRect(
                brush = Brush.linearGradient(
                    colorStops = arrayOf(
                        0f to Color(0xFF46131D),
                        0.52f to Color(0xFF290A12),
                        1f to Color(0xFF0F0407)
                    ),
                    start = Offset.Zero,
                    end = Offset(w, h)
                )
            )

            val drift = easeInOutCubic(progress(t, 0f, ANIM_MS))
            val bandX = lerpFloat(-0.18f * w, 0.25f * w, drift)
            drawRect(
                brush = Brush.linearGradient(
                    colorStops = arrayOf(
                        0f to Color.Transparent,
                        0.45f to Color(0xFF742338).copy(alpha = 0.22f),
                        0.55f to Color(0xFF9B344A).copy(alpha = 0.16f),
                        1f to Color.Transparent
                    ),
                    start = Offset(bandX, 0f),
                    end = Offset(bandX + w * 0.9f, h * 0.85f)
                )
            )

            val emblemPx = emblemDp.toPx()
            val haloCenter = Offset(w * 0.5f, topSpacer.toPx() + emblemPx * 0.5f)
            val haloIn = easeOutCubic(progress(t, 60f, 720f))
            val haloSettle = 1f - 0.35f * easeInOutCubic(progress(t, 900f, 1750f))
            val haloAlpha = 0.18f * haloIn * haloSettle
            if (haloAlpha > 0.005f) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colorStops = arrayOf(
                            0f to Color(0xFFE8B094).copy(alpha = haloAlpha),
                            0.55f to Color(0xFFB84A44).copy(alpha = haloAlpha * 0.45f),
                            1f to Color.Transparent
                        ),
                        center = haloCenter,
                        radius = emblemPx * 0.92f
                    ),
                    radius = emblemPx * 0.92f,
                    center = haloCenter
                )
            }

            val dustFade = sin(PI.toFloat() * progress(t, 120f, 1950f))
            if (dustFade > 0.01f) {
                DustSeeds.forEachIndexed { idx, seed ->
                    val dt = progress(t, 150f + idx * 80f, 1850f)
                    val px = seed.xFrac * w
                    val py = (seed.yFrac + seed.driftY * dt) * h
                    drawGlowDot(Offset(px, py), seed.radiusDp.dp.toPx(), dustFade * 0.45f)
                }
            }
        }

        // 2. Centered Brand Lockup (Emblem + Continuous Twin-Silk Calligraphy + Bilingual Title)
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(topSpacer))

            val embScale = lerpFloat(0.92f, 1.0f, easeOutCubic(progress(t, 0f, 780f)))
            val embAlpha = easeOutCubic(progress(t, 80f, 520f))
            val sheenP = easeInOutCubic(progress(t, 620f, 1200f))

            Box(
                modifier = Modifier.size(emblemDp),
                contentAlignment = Alignment.Center
            ) {
                // 2a. Real brushed rose-gold emblem with Offscreen SrcAtop 45-deg metallic sheen
                Image(
                    painter = painterResource(id = R.drawable.splash_emblem),
                    contentDescription = "情阅",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            compositingStrategy = CompositingStrategy.Offscreen
                            scaleX = embScale
                            scaleY = embScale
                            alpha = embAlpha
                        }
                        .drawWithContent {
                            drawContent()
                            if (sheenP > 0f && sheenP < 1f) {
                                val sw = size.width
                                val offset = lerpFloat(-sw * 0.75f, sw * 1.75f, sheenP)
                                val bandW = sw * 0.42f
                                drawRect(
                                    brush = Brush.linearGradient(
                                        colorStops = arrayOf(
                                            0f to Color.Transparent,
                                            0.35f to Color(0xFFFFF4E6).copy(alpha = 0.36f),
                                            0.5f to Color(0xFFFFFDF9).copy(alpha = 0.72f),
                                            0.65f to Color(0xFFFFF4E6).copy(alpha = 0.36f),
                                            1f to Color.Transparent
                                        ),
                                        start = Offset(offset - bandW, offset - bandW),
                                        end = Offset(offset + bandW, offset + bandW)
                                    ),
                                    blendMode = BlendMode.SrcAtop
                                )
                            }
                        }
                )

                // 2b. Twin Heartbeat Pulse + Crimson Petal Bloom + Crescent Trail
                val hbMeasure = remember { PathMeasure() }
                val hbPath = remember { Path() }
                val hbSegPath = remember { Path() }
                val crescentMeasure = remember { PathMeasure() }
                val crescentPath = remember { Path() }
                val crescentSegPath = remember { Path() }
                var cachedSize by remember { mutableStateOf(Size.Zero) }

                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = embScale
                            scaleY = embScale
                        }
                ) {
                    val s = size.width
                    if (cachedSize != size) {
                        cachedSize = size
                        hbPath.reset()
                        HeartbeatLandmarks.forEachIndexed { idx, pt ->
                            if (idx == 0) hbPath.moveTo(pt.x * s, pt.y * s)
                            else hbPath.lineTo(pt.x * s, pt.y * s)
                        }
                        hbMeasure.setPath(hbPath, false)

                        crescentPath.reset()
                        crescentPath.moveTo(0.571f * s, 0.054f * s)
                        crescentPath.cubicTo(
                            0.840f * s, 0.115f * s,
                            0.968f * s, 0.305f * s,
                            0.964f * s, 0.482f * s
                        )
                        crescentPath.cubicTo(
                            0.960f * s, 0.680f * s,
                            0.835f * s, 0.878f * s,
                            0.560f * s, 0.960f * s
                        )
                        crescentMeasure.setPath(crescentPath, false)
                    }

                    // Primary heartbeat beam
                    val hbP = easeInOutCubic(progress(t, 40f, 540f))
                    if (hbP > 0f && hbP < 1f) {
                        if (extractPathSegment(hbMeasure, max(0f, hbP - 0.42f), hbP, hbSegPath)) {
                            drawPath(
                                path = hbSegPath,
                                color = Color(0xFFFFE0C2).copy(alpha = 0.27f),
                                style = androidx.compose.ui.graphics.drawscope.Stroke(
                                    width = 4.4.dp.toPx(),
                                    cap = StrokeCap.Round,
                                    join = StrokeJoin.Round
                                )
                            )
                            drawPath(
                                path = hbSegPath,
                                color = Color(0xFFFFF8EE).copy(alpha = 0.86f),
                                style = androidx.compose.ui.graphics.drawscope.Stroke(
                                    width = 1.7.dp.toPx(),
                                    cap = StrokeCap.Round,
                                    join = StrokeJoin.Round
                                )
                            )
                        }
                        val head = hbMeasure.getPosition(hbMeasure.length * hbP)
                        drawGlowDot(head, 2.2.dp.toPx(), 0.95f)
                    }

                    // Resonance echo heartbeat
                    val hb2P = easeInOutCubic(progress(t, 260f, 740f))
                    if (hb2P > 0f && hb2P < 1f) {
                        if (extractPathSegment(hbMeasure, max(0f, hb2P - 0.30f), hb2P, hbSegPath)) {
                            drawPath(
                                path = hbSegPath,
                                color = Color(0xFFE8918A).copy(alpha = 0.55f),
                                style = androidx.compose.ui.graphics.drawscope.Stroke(
                                    width = 2.4.dp.toPx(),
                                    cap = StrokeCap.Round,
                                    join = StrokeJoin.Round
                                )
                            )
                        }
                    }

                    // Crimson petal internal glow
                    val petalP = progress(t, 280f, 780f)
                    if (petalP > 0f && petalP < 1f) {
                        val pAlpha = sin(PI.toFloat() * petalP) * 0.42f
                        val pCenter = Offset(0.685f * s, 0.518f * s)
                        drawCircle(
                            brush = Brush.radialGradient(
                                colorStops = arrayOf(
                                    0f to Color(0xFFDE3A5C).copy(alpha = pAlpha),
                                    0.55f to Color(0xFFB82244).copy(alpha = pAlpha * 0.45f),
                                    1f to Color.Transparent
                                ),
                                center = pCenter,
                                radius = s * 0.22f
                            ),
                            radius = s * 0.22f,
                            center = pCenter
                        )
                    }

                    // Crescent clockwise trail
                    val moonP = easeInOutCubic(progress(t, 320f, 860f))
                    val moonFadeOut = 1f - easeInOutCubic(progress(t, 740f, 1080f))
                    if (moonP > 0f && moonFadeOut > 0.01f) {
                        val mAlpha = moonFadeOut * 0.92f
                        if (extractPathSegment(crescentMeasure, max(0f, moonP - 0.55f), moonP, crescentSegPath)) {
                            drawPath(
                                path = crescentSegPath,
                                color = Color(0xFFE8B99B).copy(alpha = 0.25f * mAlpha),
                                style = androidx.compose.ui.graphics.drawscope.Stroke(
                                    width = 4.8.dp.toPx(),
                                    cap = StrokeCap.Round,
                                    join = StrokeJoin.Round
                                )
                            )
                            drawPath(
                                path = crescentSegPath,
                                color = Color(0xFFFFF5E8).copy(alpha = 0.88f * mAlpha),
                                style = androidx.compose.ui.graphics.drawscope.Stroke(
                                    width = 1.8.dp.toPx(),
                                    cap = StrokeCap.Round,
                                    join = StrokeJoin.Round
                                )
                            )
                        }
                        if (moonP < 0.98f) {
                            val tip = crescentMeasure.getPosition(crescentMeasure.length * moonP)
                            drawGlowDot(tip, 2.3.dp.toPx(), mAlpha)
                        }
                    }
                }
            }

            // 3. Continuous Twin-Silk Calligraphy + Bilingual Typography
            val ribbonStart = 720f
            val ribbonEnd = 1620f
            val ribbonP = easeInOutCubic(progress(t, ribbonStart, ribbonEnd))
            val cnStartMs = ribbonStart + 50f
            val cnEndMs = lerpFloat(ribbonStart, ribbonEnd, 0.50f)
            val cnRevealP = easeOutCubic(progress(t, cnStartMs, cnEndMs))
            val cnFloatPx = lerpFloat(3.5f, 0f, easeOutCubic(progress(t, cnStartMs, cnEndMs + 140f)))

            val enStart = lerpFloat(ribbonStart, ribbonEnd, 0.52f)
            val amoA = easeOutCubic(progress(t, enStart, enStart + 210f))
            val rA = easeOutCubic(progress(t, enStart + 70f, enStart + 250f))
            val eadA = easeOutCubic(progress(t, enStart + 140f, enStart + 350f))
            val mergeStart = enStart + 200f
            val mergeEnd = ribbonEnd
            val mergeP = easeInOutCubic(progress(t, mergeStart, mergeEnd))
            val offsetShiftDp = lerpFloat(12f, 0f, mergeP)

            val mainMeasure = remember { PathMeasure() }
            val mainPath = remember { Path() }
            val mainSeg = remember { Path() }
            val mirrorMeasure = remember { PathMeasure() }
            val mirrorPath = remember { Path() }
            val mirrorSeg = remember { Path() }
            var lockupCachedSize by remember { mutableStateOf(Size.Zero) }

            Box(
                modifier = Modifier
                    .width(lockupWidth)
                    .height(106.dp),
                contentAlignment = Alignment.TopCenter
            ) {
                // 3a. Chinese 「情  阅」 with vertical rose-gold brushed gradient & feathered sweep reveal
                if (cnRevealP > 0.01f) {
                    val cnBrush = remember {
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0f to Color(0xFFFFF6EB),
                                0.38f to Color(0xFFEBC0A3),
                                0.72f to Color(0xFFC28669),
                                1f to Color(0xFFF5D6C0)
                            )
                        )
                    }
                    Box(
                        modifier = Modifier
                            .padding(top = 6.dp)
                            .width(172.dp)
                            .height(46.dp)
                            .graphicsLayer {
                                compositingStrategy = CompositingStrategy.Offscreen
                                translationY = cnFloatPx.dp.toPx()
                            }
                            .drawWithContent {
                                drawContent()
                                val w = size.width
                                val revealX = lerpFloat(-0.14f * w, 1.14f * w, cnRevealP)
                                val feather = w * 0.16f
                                drawRect(
                                    brush = Brush.horizontalGradient(
                                        colorStops = arrayOf(
                                            0f to Color.White,
                                            0.65f to Color.White.copy(alpha = 0.92f),
                                            1f to Color.Transparent
                                        ),
                                        startX = revealX - feather,
                                        endX = revealX + feather * 0.45f
                                    ),
                                    blendMode = BlendMode.DstIn
                                )
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        // Subtle dark relief shadow layer
                        Text(
                            text = "情  阅",
                            style = TextStyle(
                                color = Color(0x8C0A0305),
                                fontFamily = FontFamily.Serif,
                                fontWeight = FontWeight.Medium,
                                fontSize = 29.sp,
                                letterSpacing = 4.sp
                            ),
                            modifier = Modifier.offset { IntOffset(0, 1.4.dp.roundToPx()) }
                        )
                        // Brushed rose-gold face
                        Text(
                            text = "情  阅",
                            style = TextStyle(
                                brush = cnBrush,
                                fontFamily = FontFamily.Serif,
                                fontWeight = FontWeight.Medium,
                                fontSize = 29.sp,
                                letterSpacing = 4.sp
                            )
                        )
                    }
                }

                // 3b. English Pun Typography: AMOR x READ sharing center 'R' -> AMOREAD
                if (amoA > 0.01f || rA > 0.01f || eadA > 0.01f) {
                    val enBrush = remember {
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0f to Color(0xFFFFF5E8),
                                0.55f to Color(0xFFE4B395),
                                1f to Color(0xFFC58A6E)
                            )
                        )
                    }
                    val stepDp = 13.5f
                    val rGlow = sin(PI.toFloat() * progress(t, mergeStart, mergeEnd + 160f))
                    val letters = listOf(
                        Triple('A', -3, amoA to -offsetShiftDp),
                        Triple('M', -2, amoA to -offsetShiftDp),
                        Triple('O', -1, amoA to -offsetShiftDp),
                        Triple('R', 0, rA to 0f),
                        Triple('E', 1, eadA to offsetShiftDp),
                        Triple('A', 2, eadA to offsetShiftDp),
                        Triple('D', 3, eadA to offsetShiftDp)
                    )

                    Box(
                        modifier = Modifier
                            .padding(top = 56.dp)
                            .fillMaxWidth()
                            .height(26.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        letters.forEach { (ch, idx, state) ->
                            val (charAlpha, dxDp) = state
                            if (charAlpha > 0.01f) {
                                val xDp = idx * stepDp + dxDp
                                // Subtle halo behind shared 'R' during AMOR/READ merge
                                if (ch == 'R' && rGlow > 0.03f) {
                                    Text(
                                        text = "R",
                                        style = TextStyle(
                                            color = Color(0xFFFFF0DA).copy(alpha = 0.42f * rGlow),
                                            fontFamily = FontFamily.Serif,
                                            fontWeight = FontWeight.Medium,
                                            fontSize = 14.5.sp
                                        ),
                                        modifier = Modifier.offset { IntOffset(xDp.dp.roundToPx(), 0) }
                                    )
                                }
                                Text(
                                    text = ch.toString(),
                                    textAlign = TextAlign.Center,
                                    style = TextStyle(
                                        brush = enBrush,
                                        fontFamily = FontFamily.Serif,
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 13.sp
                                    ),
                                    modifier = Modifier
                                        .offset { IntOffset(xDp.dp.roundToPx(), 0) }
                                        .graphicsLayer { alpha = charAlpha }
                                )
                            }
                        }

                        // Micro AMOR / READ pun whisper above merging groups
                        if (mergeP > 0.05f && mergeP < 0.85f) {
                            val hintAlpha = sin(PI.toFloat() * mergeP) * 0.34f
                            Text(
                                text = "AMOR",
                                style = TextStyle(
                                    color = Color(0xFFE8B99B).copy(alpha = hintAlpha),
                                    fontFamily = FontFamily.Serif,
                                    fontSize = 8.sp,
                                    letterSpacing = 1.sp
                                ),
                                modifier = Modifier.offset {
                                    IntOffset((-1.5f * stepDp - offsetShiftDp).dp.roundToPx(), (-13).dp.roundToPx())
                                }
                            )
                            Text(
                                text = "READ",
                                style = TextStyle(
                                    color = Color(0xFFE8B99B).copy(alpha = hintAlpha),
                                    fontFamily = FontFamily.Serif,
                                    fontSize = 8.sp,
                                    letterSpacing = 1.sp
                                ),
                                modifier = Modifier.offset {
                                    IntOffset((1.5f * stepDp + offsetShiftDp).dp.roundToPx(), (-13).dp.roundToPx())
                                }
                            )
                        }
                    }
                }

                // 3c. Continuous Twin-Silk Calligraphy Ribbons & Center Starburst
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val bw = size.width
                    val cx = bw * 0.5f
                    val cnY = 29.dp.toPx()
                    val enBaseY = 82.dp.toPx()

                    if (lockupCachedSize != size) {
                        lockupCachedSize = size
                        val startX = cx + bw * 0.052f
                        val qingL = cx - bw * 0.21f
                        val qingR = cx - bw * 0.03f
                        val yueL = cx + bw * 0.03f
                        val yueR = cx + bw * 0.22f
                        val enL = cx - bw * 0.34f
                        val enR = cx + bw * 0.34f

                        mainPath.reset()
                        mainPath.moveTo(startX, -3.dp.toPx())
                        mainPath.cubicTo(
                            startX + 8.dp.toPx(), 10.dp.toPx(),
                            qingL - 14.dp.toPx(), cnY - 12.dp.toPx(),
                            qingL, cnY + 2.dp.toPx()
                        )
                        mainPath.quadraticTo((qingL + qingR) * 0.5f, cnY + 11.dp.toPx(), qingR + 4.dp.toPx(), cnY - 2.dp.toPx())
                        mainPath.quadraticTo(cx, cnY - 11.dp.toPx(), yueL - 2.dp.toPx(), cnY + 3.dp.toPx())
                        mainPath.quadraticTo((yueL + yueR) * 0.55f, cnY + 11.dp.toPx(), yueR + 4.dp.toPx(), cnY + 1.dp.toPx())
                        mainPath.cubicTo(
                            yueR + 20.dp.toPx(), cnY + 16.dp.toPx(),
                            enL - 18.dp.toPx(), enBaseY + 1.dp.toPx(),
                            enL, enBaseY
                        )
                        mainPath.lineTo(enR, enBaseY)
                        mainMeasure.setPath(mainPath, false)

                        mirrorPath.reset()
                        mirrorPath.moveTo(cx - bw * 0.17f, -4.dp.toPx())
                        mirrorPath.cubicTo(
                            cx - bw * 0.28f, cnY + 14.dp.toPx(),
                            cx - bw * 0.42f, enBaseY - 4.dp.toPx(),
                            enL, enBaseY
                        )
                        mirrorPath.lineTo(cx, enBaseY)
                        mirrorMeasure.setPath(mirrorPath, false)
                    }

                    if (ribbonP > 0.005f) {
                        // Faded upper calligraphy bridge through 「情 阅」
                        val upperAlpha = 1f - 0.85f * easeInOutCubic(progress(t, cnEndMs - 40f, ribbonEnd))
                        if (upperAlpha > 0.02f) {
                            if (extractPathSegment(mainMeasure, 0f, min(ribbonP, 0.58f), mainSeg)) {
                                drawPath(
                                    path = mainSeg,
                                    color = Color(0xFFE8B99B).copy(alpha = 0.42f * upperAlpha),
                                    style = androidx.compose.ui.graphics.drawscope.Stroke(
                                        width = 1.15.dp.toPx(),
                                        cap = StrokeCap.Round,
                                        join = StrokeJoin.Round
                                    )
                                )
                            }
                        }

                        // Active luminous calligraphy tail
                        if (ribbonP < 0.995f) {
                            if (extractPathSegment(mainMeasure, max(0f, ribbonP - 0.22f), ribbonP, mainSeg)) {
                                drawPath(
                                    path = mainSeg,
                                    color = Color(0xFFE8B99B).copy(alpha = 0.24f),
                                    style = androidx.compose.ui.graphics.drawscope.Stroke(
                                        width = 4.2.dp.toPx(),
                                        cap = StrokeCap.Round,
                                        join = StrokeJoin.Round
                                    )
                                )
                                drawPath(
                                    path = mainSeg,
                                    color = Color(0xFFFFF8EE).copy(alpha = 0.88f),
                                    style = androidx.compose.ui.graphics.drawscope.Stroke(
                                        width = 1.5.dp.toPx(),
                                        cap = StrokeCap.Round,
                                        join = StrokeJoin.Round
                                    )
                                )
                            }
                        }

                        // Final glowing hairline baseline under AMOREAD
                        if (ribbonP > 0.58f) {
                            if (extractPathSegment(mainMeasure, 0.58f, ribbonP, mainSeg)) {
                                val enL = cx - bw * 0.34f
                                val enR = cx + bw * 0.34f
                                drawPath(
                                    path = mainSeg,
                                    brush = Brush.horizontalGradient(
                                        colorStops = arrayOf(
                                            0f to Color.Transparent,
                                            0.25f to Color(0xFFE8B99B).copy(alpha = 0.55f),
                                            0.5f to Color(0xFFFFF4E6).copy(alpha = 0.82f),
                                            0.75f to Color(0xFFE8B99B).copy(alpha = 0.55f),
                                            1f to Color.Transparent
                                        ),
                                        startX = enL,
                                        endX = enR
                                    ),
                                    style = androidx.compose.ui.graphics.drawscope.Stroke(
                                        width = 0.9.dp.toPx(),
                                        cap = StrokeCap.Round
                                    )
                                )
                            }
                        }

                        // Twin symmetric crimson-gold counter-filament from left book spine bottom
                        if (ribbonP < 0.95f) {
                            val mp = easeInOutCubic(progress(t, ribbonStart + 180f, ribbonEnd - 120f))
                            if (mp > 0f && mp < 1f) {
                                if (extractPathSegment(mirrorMeasure, max(0f, mp - 0.35f), mp, mirrorSeg)) {
                                    drawPath(
                                        path = mirrorSeg,
                                        color = Color(0xFFDC8086).copy(alpha = 0.50f),
                                        style = androidx.compose.ui.graphics.drawscope.Stroke(
                                            width = 1.6.dp.toPx(),
                                            cap = StrokeCap.Round,
                                            join = StrokeJoin.Round
                                        )
                                    )
                                }
                                val ptM = mirrorMeasure.getPosition(mirrorMeasure.length * mp)
                                drawGlowDot(ptM, 1.8.dp.toPx(), 0.75f)
                            }
                        }

                        // Moving golden nib spark
                        if (ribbonP < 0.99f) {
                            val nib = mainMeasure.getPosition(mainMeasure.length * ribbonP)
                            drawGlowDot(nib, 2.1.dp.toPx(), 0.95f)
                        }
                    }

                    // Four-point Rose-Gold Sparkle at center 'R' on merge completion
                    val spStart = mergeEnd - 90f
                    val spEnd = min(ANIM_MS - 40f, mergeEnd + 200f)
                    val spP = progress(t, spStart, spEnd)
                    if (spP > 0f && spP < 1f) {
                        val spAlpha = sin(PI.toFloat() * spP)
                        val spSizeDp = lerpFloat(2f, 9.5f, easeOutBack(spP))
                        drawFourPointSparkle(
                            center = Offset(cx, enBaseY),
                            sizePx = spSizeDp.dp.toPx(),
                            alpha = spAlpha
                        )
                    }
                }
            }
        }
    }
}
