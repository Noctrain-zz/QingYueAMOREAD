package com.qingyue.reader

import com.qingyue.reader.data.local.ParagraphSerializer
import com.qingyue.reader.data.model.ChapterParagraph
import com.qingyue.reader.data.model.ParagraphToken
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ParagraphSerializerTest {

    @Test
    fun roundTrip_preservesPlainTextAndInlineImages() {
        val original = listOf(
            ChapterParagraph(listOf(ParagraphToken.Text("第一段普通文字。"))),
            ChapterParagraph(
                listOf(
                    ParagraphToken.Text("前面"),
                    ParagraphToken.InlineImage(
                        url = "https://cdn.example.com/glyphs/a1.png",
                        alt = "字",
                        widthHint = 24,
                        heightHint = 26
                    ),
                    ParagraphToken.Text("后面")
                )
            ),
            ChapterParagraph(
                listOf(
                    ParagraphToken.InlineImage(
                        url = "https://cdn.example.com/glyphs/b2.png",
                        alt = "",
                        widthHint = null,
                        heightHint = null
                    )
                )
            )
        )

        val serialized = ParagraphSerializer.serialize(original)
        val restored = ParagraphSerializer.deserialize(serialized)

        assertEquals(original, restored)
    }

    @Test
    fun roundTrip_escapesDelimitersAndBackslashes() {
        val trickyText = "含反斜杠\\与分隔符\u001E\u001F\u001D及文字\\u001E"
        val original = listOf(
            ChapterParagraph(
                listOf(
                    ParagraphToken.Text(trickyText),
                    ParagraphToken.InlineImage(
                        url = "https://img.example.com/x?a=1\\2",
                        alt = "alt\u001Dtest"
                    )
                )
            )
        )

        val restored = ParagraphSerializer.deserialize(ParagraphSerializer.serialize(original))
        assertEquals(original, restored)
    }

    @Test
    fun deserialize_handlesEmptyAndMalformedInputSafely() {
        assertTrue(ParagraphSerializer.deserialize("").isEmpty())
        assertTrue(ParagraphSerializer.deserialize("UNKNOWN\u001Dfoo").isEmpty())
    }
}
