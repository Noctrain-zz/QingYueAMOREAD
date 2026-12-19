package com.qingyue.reader.ui.screens.reader

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.qingyue.reader.data.model.ChapterParagraph
import com.qingyue.reader.data.model.ParagraphToken
import com.qingyue.reader.ui.reader.InkTintTransformation
import com.qingyue.reader.ui.theme.ReaderPalette

@Composable
fun ReaderParagraphView(
    paragraph: ChapterParagraph,
    palette: ReaderPalette,
    fontSizeSp: Float,
    lineHeightMultiplier: Float,
    imageAspectRatios: MutableMap<String, Float>
) {
    val textStyle = remember(palette.text, fontSizeSp, lineHeightMultiplier) {
        TextStyle(
            color = palette.text,
            fontSize = fontSizeSp.sp,
            lineHeight = (fontSizeSp * lineHeightMultiplier).sp,
            letterSpacing = 0.3.sp,
            textAlign = TextAlign.Justify
        )
    }
    val bottomPadding = remember(fontSizeSp) { (fontSizeSp * 0.72f).dp }

    if (paragraph.isPlainText) {
        val formattedText = remember(paragraph) { "\u3000\u3000${paragraph.plainText()}" }
        Text(
            text = formattedText,
            style = textStyle,
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = bottomPadding)
        )
        return
    }

    val context = LocalContext.current
    val targetArgb = palette.text.toArgb()

    // 仅订阅本段落包含的图片 URL 宽高比，避免其他段落图片加载完成时引发全屏连锁重组
    val localRatios by remember(paragraph, imageAspectRatios) {
        derivedStateOf {
            paragraph.tokens.mapNotNull { token ->
                if (token is ParagraphToken.InlineImage) {
                    val hintRatio = if (token.widthHint != null && token.heightHint != null && token.heightHint > 0) {
                        (token.widthHint.toFloat() / token.heightHint.toFloat()).coerceIn(0.6f, 8f)
                    } else {
                        null
                    }
                    imageAspectRatios[token.url] ?: hintRatio ?: 1.05f
                } else {
                    null
                }
            }
        }
    }

    val (annotated, inlineContentMap) = remember(paragraph, targetArgb, localRatios, fontSizeSp, palette.secondaryText) {
        val contentMap = mutableMapOf<String, InlineTextContent>()
        var ratioIdx = 0
        val builtText = buildAnnotatedString {
            append("\u3000\u3000")
            paragraph.tokens.forEachIndexed { idx, token ->
                when (token) {
                    is ParagraphToken.Text -> append(token.text)
                    is ParagraphToken.InlineImage -> {
                        val key = "img_${idx}_${token.url.hashCode()}"
                        val ratio = localRatios.getOrElse(ratioIdx) { 1.05f }
                        ratioIdx++
                        val widthEm = (1.15f * ratio).coerceIn(1.05f, 9f)
                        val heightEm = 1.18f

                        appendInlineContent(id = key, alternateText = token.alt.ifBlank { "□" })
                        contentMap[key] = InlineTextContent(
                            placeholder = Placeholder(
                                width = widthEm.em,
                                height = heightEm.em,
                                placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter
                            )
                        ) {
                            var loadFailed by remember(token.url) { mutableStateOf(false) }
                            val request = remember(token.url, targetArgb) {
                                ImageRequest.Builder(context)
                                    .data(token.url)
                                    .transformations(InkTintTransformation(targetArgb))
                                    .build()
                            }
                            if (loadFailed) {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = token.alt.trim().take(2).ifEmpty { "□" },
                                        color = palette.secondaryText,
                                        fontSize = (fontSizeSp * 0.85f).sp,
                                        maxLines = 1
                                    )
                                }
                            } else {
                                AsyncImage(
                                    model = request,
                                    contentDescription = token.alt.ifBlank { "文字" },
                                    contentScale = ContentScale.Fit,
                                    onSuccess = { state ->
                                        val d = state.result.drawable
                                        if (d.intrinsicWidth > 0 && d.intrinsicHeight > 0) {
                                            val measuredRatio = (d.intrinsicWidth.toFloat() / d.intrinsicHeight.toFloat())
                                                .coerceIn(0.6f, 8f)
                                            val existing = imageAspectRatios[token.url]
                                            if (existing == null || kotlin.math.abs(existing - measuredRatio) > 0.08f) {
                                                imageAspectRatios[token.url] = measuredRatio
                                            }
                                        }
                                    },
                                    onError = { loadFailed = true },
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                    }
                }
            }
        }
        builtText to contentMap
    }

    Text(
        text = annotated,
        inlineContent = inlineContentMap,
        style = textStyle,
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = bottomPadding)
    )
}
