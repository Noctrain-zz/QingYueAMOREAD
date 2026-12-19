package com.qingyue.reader

import com.qingyue.reader.data.model.ChapterItem
import com.qingyue.reader.ui.screens.reader.ReaderCatalogTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderCatalogTrackerTest {

    private fun pageItems(start: Int, count: Int): List<ChapterItem> =
        (start until start + count).map { idx ->
            ChapterItem(chapterId = "ch_$idx", title = "第${idx}章")
        }

    @Test
    fun singlePageShortStory_returnsExactPositionWithoutExtraFetch() {
        val tracker = ReaderCatalogTracker().withPage(
            page = 1,
            pageChapters = pageItems(1, 5),
            reportedTotalPages = 1,
            nextPageUrl = null
        )

        assertTrue(tracker.isFullyLoaded)
        assertNull(tracker.nextPageToFetchForTarget("ch_3", hintedChapterIndex = null))

        val pos = tracker.locateChapter("ch_3")
        assertNotNull(pos)
        assertEquals(2, pos!!.globalIndex)
        assertEquals(5, pos.estimatedTotalChapters)
        assertTrue(pos.isTotalExact)
    }

    @Test
    fun multiPageNovel_usesHintedIndexAndEstimatesTotalBeforeAllPagesLoaded() {
        var tracker = ReaderCatalogTracker().withPage(
            page = 1,
            pageChapters = pageItems(1, 50),
            reportedTotalPages = 6,
            nextPageUrl = "/book/2.html"
        )

        assertFalse(tracker.isFullyLoaded)
        // Hinted chapter index 165 -> page (165 / 50) + 1 = 4
        assertEquals(4, tracker.nextPageToFetchForTarget("ch_166", hintedChapterIndex = 165))

        tracker = tracker.withPage(
            page = 4,
            pageChapters = pageItems(151, 50),
            reportedTotalPages = 6,
            nextPageUrl = "/book/5.html",
            isAutoChase = true
        )

        assertNull(tracker.nextPageToFetchForTarget("ch_166", hintedChapterIndex = 165))
        val pos = tracker.locateChapter("ch_166")
        assertNotNull(pos)
        // (4 - 1) * 50 + 15 = 165
        assertEquals(165, pos!!.globalIndex)
        assertEquals(300, pos.estimatedTotalChapters)
        assertFalse(pos.isTotalExact)
        assertEquals(4, pos.page)
        // Sequential load more still starts from page 2 (highestSequentialPage = 1)
        assertEquals(2, tracker.nextSequentialPage)
        assertEquals("/book/2.html", tracker.nextPageUrlFor(1))
    }

    @Test
    fun sequentialChase_respectsMaxAutoChasesLimit() {
        var tracker = ReaderCatalogTracker().withPage(
            page = 1,
            pageChapters = pageItems(1, 20),
            reportedTotalPages = 20,
            nextPageUrl = "/p2"
        )

        for (p in 2..13) {
            tracker = tracker.withPage(
                page = p,
                pageChapters = pageItems((p - 1) * 20 + 1, 20),
                reportedTotalPages = 20,
                nextPageUrl = "/p${p + 1}",
                isAutoChase = true
            )
        }

        // autoChaseCount == 12 reaches default MAX_AUTO_CHASES
        assertNull(tracker.nextPageToFetchForTarget("ch_399", hintedChapterIndex = null))
    }

    @Test
    fun orderedPagesAndSegmentLabels_reflectLoadedAndTailPagesAccurately() {
        var tracker = ReaderCatalogTracker().withPage(
            page = 1,
            pageChapters = pageItems(1, 50),
            reportedTotalPages = 4,
            nextPageUrl = "/p2"
        )
        assertEquals(listOf(1, 2, 3, 4), tracker.orderedPages(reversed = false))
        assertEquals(listOf(4, 3, 2, 1), tracker.orderedPages(reversed = true))
        assertEquals("1-50", tracker.segmentLabel(1))
        assertEquals("51-100", tracker.segmentLabel(2))
        assertEquals("151~末", tracker.segmentLabel(4))

        // Load partial last page (17 chapters) -> exact end 151 + 17 - 1 = 167
        tracker = tracker.withPage(
            page = 4,
            pageChapters = pageItems(151, 17),
            reportedTotalPages = 4,
            nextPageUrl = null
        )
        assertEquals("151-167", tracker.segmentLabel(4))
        val revTail = tracker.chaptersForPage(4, reversed = true)
        assertEquals("ch_167", revTail.first().chapterId)
        assertEquals("ch_151", revTail.last().chapterId)
        assertEquals(4, tracker.pageOfChapter("ch_160"))
    }

    @Test
    fun estimatePageForChapterNumber_mapsBoundariesAndClampsOutOfRange() {
        val tracker = ReaderCatalogTracker().withPage(
            page = 1,
            pageChapters = pageItems(1, 50),
            reportedTotalPages = 5,
            nextPageUrl = "/p2"
        )

        assertEquals(1 to 0, tracker.estimatePageForChapterNumber(1))
        assertEquals(1 to 49, tracker.estimatePageForChapterNumber(50))
        assertEquals(2 to 0, tracker.estimatePageForChapterNumber(51))
        assertEquals(5 to 19, tracker.estimatePageForChapterNumber(220))
        assertEquals(5 to 49, tracker.estimatePageForChapterNumber(999))
    }

    @Test
    fun pageUrlFor_prefersExactUrlAndDerivesMissingPseudoStaticPages() {
        val tracker = ReaderCatalogTracker().withPage(
            page = 1,
            pageChapters = pageItems(1, 30),
            reportedTotalPages = 10,
            nextPageUrl = "https://m.example.com/list/9407_276_2.html",
            reportedPageUrls = mapOf(
                1 to "https://m.example.com/list/9407_276_1.html",
                2 to "https://m.example.com/list/9407_276_2.html",
                10 to "https://m.example.com/list/9407_276_10.html"
            )
        )

        assertEquals("https://m.example.com/list/9407_276_2.html", tracker.pageUrlFor(2))
        assertEquals("https://m.example.com/list/9407_276_10.html", tracker.pageUrlFor(10))
        assertEquals("https://m.example.com/list/9407_276_4.html", tracker.pageUrlFor(4))
    }

    @Test
    fun adjacentChapterId_andUpcomingContiguous_neverJumpAcrossUnloadedGapPages() {
        val tracker = ReaderCatalogTracker()
            .withPage(page = 1, pageChapters = pageItems(1, 20), reportedTotalPages = 10, nextPageUrl = "/p2")
            .withPage(page = 2, pageChapters = pageItems(21, 20), reportedTotalPages = 10, nextPageUrl = "/p3")
            .withPage(page = 5, pageChapters = pageItems(81, 20), reportedTotalPages = 10, nextPageUrl = "/p6")

        // Same page and contiguous neighbor page work
        assertEquals("ch_21", tracker.adjacentChapterId("ch_20", +1))
        assertEquals("ch_20", tracker.adjacentChapterId("ch_21", -1))

        // Gap between page 2 (ch_40) and page 5 (ch_81): MUST return null instead of jumping 40 chapters
        assertEquals(null, tracker.adjacentChapterId("ch_40", +1))
        assertEquals(null, tracker.adjacentChapterId("ch_81", -1))

        // Upcoming contiguous chapters from ch_38 stops at ch_40 (does not pull ch_81)
        assertEquals(
            listOf("ch_38", "ch_39", "ch_40"),
            tracker.upcomingContiguousChapterIds("ch_38", limit = 20)
        )
    }

    @Test
    fun withPage_deduplicatesDuplicateChapterIds() {
        val dupItems = listOf(
            ChapterItem("ch_1", "第一章"),
            ChapterItem("ch_1", "第一章（重复）"),
            ChapterItem("ch_2", "第二章")
        )
        val tracker = ReaderCatalogTracker().withPage(
            page = 1,
            pageChapters = dupItems,
            reportedTotalPages = 1,
            nextPageUrl = null
        )
        assertEquals(listOf("ch_1", "ch_2"), tracker.chaptersForPage(1).map { it.chapterId })
    }
}
