package com.qingyue.reader.ui.reader

import android.graphics.Bitmap
import android.graphics.Color
import androidx.annotation.ColorInt
import coil.size.Size
import coil.transform.Transformation
import kotlin.math.max
import kotlin.math.min

/**
 * Adaptive transformation for sensitive-word inline images:
 * - If the image is low-saturation monochrome text (e.g., black strokes on white/transparent background),
 *   it strips the light background to transparent and tints strokes to [targetTextColor], making
 *   sensitive-word images blend seamlessly into White, Eye-Care Green, and Pure Black themes.
 * - High-saturation color illustrations are preserved untouched.
 */
class InkTintTransformation(
    @ColorInt private val targetTextColor: Int
) : Transformation {

    override val cacheKey: String = "ink_tint_${targetTextColor}"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val width = input.width
        val height = input.height
        if (width <= 0 || height <= 0) return input

        val total = width * height
        val pixels = IntArray(total)
        if (input.config == Bitmap.Config.ARGB_8888) {
            input.getPixels(pixels, 0, width, 0, 0, width, height)
        } else {
            val converted = input.copy(Bitmap.Config.ARGB_8888, false)
            try {
                converted.getPixels(pixels, 0, width, 0, 0, width, height)
            } finally {
                converted.recycle()
            }
        }

        // Sample pixels to check whether this is a monochrome glyph image or a colorful illustration
        val step = max(1, total / 300)
        var sampled = 0
        var colorful = 0
        var idx = 0
        while (idx < total) {
            val c = pixels[idx]
            val a = Color.alpha(c)
            if (a > 24) {
                val r = Color.red(c)
                val g = Color.green(c)
                val b = Color.blue(c)
                val maxCh = max(r, max(g, b))
                val minCh = min(r, min(g, b))
                if (maxCh - minCh > 45) {
                    colorful++
                }
                sampled++
            }
            idx += step
        }

        if (sampled > 0 && colorful.toFloat() / sampled > 0.25f) {
            return input
        }

        val targetR = Color.red(targetTextColor)
        val targetG = Color.green(targetTextColor)
        val targetB = Color.blue(targetTextColor)

        for (i in 0 until total) {
            val c = pixels[i]
            val a = Color.alpha(c)
            if (a == 0) continue

            val r = Color.red(c)
            val g = Color.green(c)
            val b = Color.blue(c)
            val lum = (0.299f * r + 0.587f * g + 0.114f * b) / 255f

            val strokeAlpha = when {
                lum >= 0.90f -> 0
                lum <= 0.30f -> a
                else -> {
                    val normalized = (0.90f - lum) / 0.60f
                    (a * normalized.coerceIn(0f, 1f)).toInt()
                }
            }

            pixels[i] = if (strokeAlpha <= 4) {
                Color.TRANSPARENT
            } else {
                Color.argb(strokeAlpha, targetR, targetG, targetB)
            }
        }

        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, width, 0, 0, width, height)
        return out
    }
}
