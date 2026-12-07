package com.qingyue.reader.ui.screens.reader

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
    val textStyle = TextStyle(
        color = palette.text,
        fontSize = fontSizeSp.sp,
        lineHeight = (fontSizeSp * lineHeightMultiplier).sp,
        letterSpacing = 0.3.sp,
        textAlign = TextAlign.Justify
    )

    if (paragraph.isPlainText) {
        Text(
            text = "\u3000\u3000${paragraph.plainText()}",
            style = textStyle,
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = (fontSizeSp * 0.72f).dp)
        )
        return
    }

    val context = LocalContext.current
    val targetArgb = palette.text.toArgb()
    val inlineContentMap = mutableMapOf<String, InlineTextContent>()

    val annotated = buildAnnotatedString {
        append("\u3000\u3000")
        paragraph.tokens.forEachIndexed { idx, token ->
            when (token) {
                is ParagraphToken.Text -> append(token.text)
                is ParagraphToken.InlineImage -> {
                    val key = "img_${idx}_${token.url.hashCode()}"
                    val hintRatio = if (token.widthHint != null && token.heightHint != null && token.heightHint > 0) {
                        (token.widthHint.toFloat() / token.heightHint.toFloat()).coerceIn(0.6f, 8f)
                    } else {
                        null
                    }
                    val ratio = imageAspectRatios[token.url] ?: hintRatio ?: 1.05f
                    val widthEm = (1.15f * ratio).coerceIn(1.05f, 9f)
                    val heightEm = 1.18f

                    appendInlineContent(id = key, alternateText = token.alt.ifBlank { "□" })
                    inlineContentMap[key] = InlineTextContent(
                        placeholder = Placeholder(
                            width = widthEm.em,
                            height = heightEm.em,
                            placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter
                        )
                    ) {
                        val request = remember(token.url, targetArgb) {
                            ImageRequest.Builder(context)
                                .data(token.url)
                                .transformations(InkTintTransformation(targetArgb))
                                .build()
                        }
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
                                    if (existing == null || kotlin.math.abs(existing - measuredRatio) > 0.05f) {
                                        imageAspectRatios[token.url] = measuredRatio
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }
    }

    Text(
        text = annotated,
        inlineContent = inlineContentMap,
        style = textStyle,
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = (fontSizeSp * 0.72f).dp)
    )
}
