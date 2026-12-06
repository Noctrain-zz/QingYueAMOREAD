package com.qingyue.reader

import com.qingyue.reader.ui.components.ChapterSwipeDirection
import com.qingyue.reader.ui.components.ChapterSwipeOutcome
import com.qingyue.reader.ui.components.evaluateChapterSwipe
import com.qingyue.reader.ui.components.isHorizontalChapterGesture
import com.qingyue.reader.ui.components.isVerticalScrollGesture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderSwipeGestureTest {

    private val thresholdPx = 150f

    @Test
    fun evaluateChapterSwipe_leftNavigatesNext_rightNavigatesPrev() {
        assertEquals(
            ChapterSwipeOutcome.Switch(ChapterSwipeDirection.NEXT),
            evaluateChapterSwipe(
                dragOffsetPx = -160f,
                thresholdPx = thresholdPx,
                hasPrev = true,
                hasNext = true
            )
        )
        assertEquals(
            ChapterSwipeOutcome.Switch(ChapterSwipeDirection.PREV),
            evaluateChapterSwipe(
                dragOffsetPx = 160f,
                thresholdPx = thresholdPx,
                hasPrev = true,
                hasNext = true
            )
        )
    }

    @Test
    fun evaluateChapterSwipe_returnsBoundaryWhenAdjacentChapterMissing() {
        assertEquals(
            ChapterSwipeOutcome.Boundary(ChapterSwipeDirection.NEXT),
            evaluateChapterSwipe(
                dragOffsetPx = -180f,
                thresholdPx = thresholdPx,
                hasPrev = true,
                hasNext = false
            )
        )
        assertEquals(
            ChapterSwipeOutcome.Boundary(ChapterSwipeDirection.PREV),
            evaluateChapterSwipe(
                dragOffsetPx = 180f,
                thresholdPx = thresholdPx,
                hasPrev = false,
                hasNext = true
            )
        )
    }

    @Test
    fun evaluateChapterSwipe_returnsNoneBelowThreshold() {
        assertEquals(
            ChapterSwipeOutcome.None,
            evaluateChapterSwipe(
                dragOffsetPx = -149.9f,
                thresholdPx = thresholdPx,
                hasPrev = true,
                hasNext = true
            )
        )
        assertEquals(
            ChapterSwipeOutcome.None,
            evaluateChapterSwipe(
                dragOffsetPx = 149.9f,
                thresholdPx = thresholdPx,
                hasPrev = true,
                hasNext = true
            )
        )
    }

    @Test
    fun gestureAngleClassification_separatesHorizontalSwipeFromVerticalScroll() {
        val touchSlop = 16f
        assertTrue(isHorizontalChapterGesture(dx = -36f, dy = 12f, touchSlop = touchSlop))
        assertTrue(isHorizontalChapterGesture(dx = 40f, dy = -15f, touchSlop = touchSlop))
        assertFalse(isHorizontalChapterGesture(dx = 30f, dy = 28f, touchSlop = touchSlop))

        assertTrue(isVerticalScrollGesture(dx = 12f, dy = 36f, touchSlop = touchSlop))
        assertTrue(isVerticalScrollGesture(dx = -24f, dy = -24f, touchSlop = touchSlop))
        assertFalse(isVerticalScrollGesture(dx = 42f, dy = 18f, touchSlop = touchSlop))
    }
}
