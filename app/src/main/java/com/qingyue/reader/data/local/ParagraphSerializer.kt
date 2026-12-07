package com.qingyue.reader.data.local

import com.qingyue.reader.data.model.ChapterParagraph
import com.qingyue.reader.data.model.ParagraphToken

/**
 * Lossless serialization for ChapterParagraph lists including both Text and InlineImage tokens
 * so offline cached chapters preserve sensitive-word inline images accurately.
 */
object ParagraphSerializer {
    private const val PARA_SEP = "\u001E"
    private const val TOKEN_SEP = "\u001F"
    private const val FIELD_SEP = "\u001D"

    fun serialize(paragraphs: List<ChapterParagraph>): String {
        return paragraphs.joinToString(PARA_SEP) { paragraph ->
            paragraph.tokens.joinToString(TOKEN_SEP) { token ->
                when (token) {
                    is ParagraphToken.Text -> "T$FIELD_SEP${escape(token.text)}"
                    is ParagraphToken.InlineImage -> listOf(
                        "I",
                        escape(token.url),
                        escape(token.alt),
                        token.widthHint?.toString() ?: "",
                        token.heightHint?.toString() ?: ""
                    ).joinToString(FIELD_SEP)
                }
            }
        }
    }

    fun deserialize(raw: String): List<ChapterParagraph> {
        if (raw.isEmpty()) return emptyList()
        return raw.split(PARA_SEP).mapNotNull { paraRaw ->
            if (paraRaw.isEmpty()) return@mapNotNull null
            val tokens = paraRaw.split(TOKEN_SEP).mapNotNull { tokenRaw ->
                val parts = tokenRaw.split(FIELD_SEP)
                when (parts.firstOrNull()) {
                    "T" -> ParagraphToken.Text(unescape(parts.getOrElse(1) { "" }))
                    "I" -> ParagraphToken.InlineImage(
                        url = unescape(parts.getOrElse(1) { "" }),
                        alt = unescape(parts.getOrElse(2) { "" }),
                        widthHint = parts.getOrNull(3)?.toIntOrNull(),
                        heightHint = parts.getOrNull(4)?.toIntOrNull()
                    )
                    else -> null
                }
            }
            if (tokens.isEmpty()) null else ChapterParagraph(tokens)
        }
    }

    private fun escape(s: String): String = s
        .replace("\\", "\\\\")
        .replace(PARA_SEP, "\\u001E")
        .replace(TOKEN_SEP, "\\u001F")
        .replace(FIELD_SEP, "\\u001D")

    private fun unescape(s: String): String {
        if (!s.contains('\\')) return s
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val ch = s[i]
            if (ch == '\\' && i + 1 < s.length) {
                when {
                    s[i + 1] == '\\' -> {
                        out.append('\\')
                        i += 2
                        continue
                    }
                    s.startsWith("\\u001E", i) -> {
                        out.append(PARA_SEP)
                        i += 6
                        continue
                    }
                    s.startsWith("\\u001F", i) -> {
                        out.append(TOKEN_SEP)
                        i += 6
                        continue
                    }
                    s.startsWith("\\u001D", i) -> {
                        out.append(FIELD_SEP)
                        i += 6
                        continue
                    }
                }
            }
            out.append(ch)
            i++
        }
        return out.toString()
    }
}
