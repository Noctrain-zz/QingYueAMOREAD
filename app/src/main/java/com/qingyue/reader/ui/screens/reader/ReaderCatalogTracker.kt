package com.qingyue.reader.ui.screens.reader

import com.qingyue.reader.data.model.BookDetail
import com.qingyue.reader.data.model.ChapterItem

data class ChapterPosition(
    val chapterId: String,
    val globalIndex: Int,
    val estimatedTotalChapters: Int,
    val isTotalExact: Boolean,
    val page: Int
)

/**
 * Tracks paginated table-of-contents pages for both short stories and multi-page long novels,
 * supporting non-contiguous page jumps, segmented page pills, reversed tail jumps, and chapter-number estimation.
 */
data class ReaderCatalogTracker(
    val loadedPages: Map<Int, List<ChapterItem>> = emptyMap(),
    val pageNextUrls: Map<Int, String?> = emptyMap(),
    val pageUrls: Map<Int, String> = emptyMap(),
    val totalPages: Int = 1,
    val pageSizeEstimate: Int = 0,
    val autoChaseCount: Int = 0
) {
    val chapters: List<ChapterItem> by lazy(LazyThreadSafetyMode.NONE) {
        if (loadedPages.isEmpty()) return@lazy emptyList()
        val seen = HashSet<String>()
        buildList {
            loadedPages.keys.sorted().forEach { page ->
                loadedPages[page].orEmpty().forEach { item ->
                    if (seen.add(item.chapterId)) {
                        add(item)
                    }
                }
            }
        }
    }

    val loadedPageCount: Int
        get() = loadedPages.size

    val highestSequentialPage: Int
        get() {
            var p = 0
            while (loadedPages.containsKey(p + 1)) {
                p++
            }
            return p
        }

    val isFullyLoaded: Boolean
        get() = loadedPages.isNotEmpty() && (totalPages <= 1 || loadedPages.size >= totalPages)

    val nextSequentialPage: Int?
        get() {
            if (loadedPages.isEmpty()) return null
            val next = highestSequentialPage + 1
            return if (next <= totalPages) next else null
        }

    fun nextPageUrlFor(page: Int): String? = pageNextUrls[page]

    fun pageUrlFor(page: Int): String? {
        val safePage = page.coerceAtLeast(1)
        pageUrls[safePage]?.takeIf { it.isNotBlank() }?.let { return it }
        if (safePage > 1) {
            pageNextUrls[safePage - 1]?.takeIf { it.isNotBlank() }?.let { return it }
        }
        val sample = pageUrls.values.firstOrNull { it.isNotBlank() }
            ?: pageNextUrls.values.firstOrNull { !it.isNullOrBlank() }
            ?: return null
        if (sample.contains("pageno=")) {
            return sample.replace(Regex("pageno=\\d+"), "pageno=$safePage")
        }
        val replaced = sample.replace(Regex("_(\\d+)\\.html(?:([?#].*))?$"), "_$safePage.html$2")
        return if (replaced != sample) replaced else null
    }

    fun hasChapter(chapterId: String): Boolean =
        chapterId.isNotBlank() && loadedPages.values.any { list -> list.any { it.chapterId == chapterId } }

    fun adjacentChapterId(chapterId: String, delta: Int): String? {
        if (chapterId.isBlank() || (delta != 1 && delta != -1) || loadedPages.isEmpty()) return null
        val page = pageOfChapter(chapterId) ?: return null
        val currentPageList = loadedPages[page].orEmpty()
        val idx = currentPageList.indexOfFirst { it.chapterId == chapterId }
        if (idx < 0) return null
        val samePageTarget = idx + delta
        if (samePageTarget in currentPageList.indices) {
            return currentPageList[samePageTarget].chapterId
        }
        val neighborPage = page + delta
        if (neighborPage < 1 || neighborPage > totalPages) return null
        val neighborList = loadedPages[neighborPage] ?: return null
        if (neighborList.isEmpty()) return null
        return if (delta > 0) neighborList.first().chapterId else neighborList.last().chapterId
    }

    fun upcomingContiguousChapterIds(startChapterId: String, limit: Int = 20): List<String> {
        if (startChapterId.isBlank() || limit <= 0 || loadedPages.isEmpty()) return emptyList()
        val startPage = pageOfChapter(startChapterId) ?: return emptyList()
        val startList = loadedPages[startPage].orEmpty()
        val startIdx = startList.indexOfFirst { it.chapterId == startChapterId }
        if (startIdx < 0) return emptyList()
        val seen = LinkedHashSet<String>(limit)
        for (i in startIdx until startList.size) {
            seen.add(startList[i].chapterId)
            if (seen.size >= limit) return seen.toList()
        }
        var nextPage = startPage + 1
        while (seen.size < limit && nextPage <= totalPages) {
            val pageList = loadedPages[nextPage] ?: break
            if (pageList.isEmpty()) break
            for (item in pageList) {
                seen.add(item.chapterId)
                if (seen.size >= limit) return seen.toList()
            }
            nextPage++
        }
        return seen.toList()
    }

    fun pageOfChapter(chapterId: String): Int? {
        if (chapterId.isBlank() || loadedPages.isEmpty()) return null
        return loadedPages.keys.sorted().firstOrNull { page ->
            loadedPages[page].orEmpty().any { it.chapterId == chapterId }
        }
    }

    fun orderedPages(reversed: Boolean): List<Int> {
        val safeTotal = totalPages.coerceAtLeast(1)
        if (safeTotal <= 1) return listOf(1)
        return if (reversed) (safeTotal downTo 1).toList() else (1..safeTotal).toList()
    }

    fun segmentLabel(page: Int): String {
        val safePage = page.coerceAtLeast(1)
        val perPage = maxOf(pageSizeEstimate, loadedPages[1]?.size ?: 0, 20)
        val start = (safePage - 1) * perPage + 1
        val loaded = loadedPages[safePage]
        if (loaded != null) {
            if (loaded.isEmpty()) return "第${safePage}页"
            val end = start + loaded.size - 1
            return "$start-$end"
        }
        if (safePage == totalPages && totalPages > 1) {
            return "$start~末"
        }
        val end = safePage * perPage
        return "$start-$end"
    }

    fun chaptersForPage(page: Int, reversed: Boolean = false): List<ChapterItem> {
        val list = loadedPages[page].orEmpty()
        return if (reversed) list.asReversed() else list
    }

    fun estimatePageForChapterNumber(oneBasedChapterNumber: Int): Pair<Int, Int> {
        val safeNum = oneBasedChapterNumber.coerceAtLeast(1)
        val perPage = maxOf(pageSizeEstimate, loadedPages[1]?.size ?: 0, 1)
        val safeTotalPages = totalPages.coerceAtLeast(1)
        val rawPage = ((safeNum - 1) / perPage) + 1
        val targetPage = rawPage.coerceIn(1, safeTotalPages)
        val localIndex = if (rawPage > safeTotalPages) {
            val lastPageSize = loadedPages[targetPage]?.size ?: perPage
            (lastPageSize - 1).coerceAtLeast(0)
        } else {
            ((safeNum - 1) % perPage).coerceAtLeast(0)
        }
        return targetPage to localIndex
    }

    fun seedFromCachedDetails(cachedPages: Map<Int, BookDetail>): ReaderCatalogTracker {
        if (cachedPages.isEmpty()) return this
        var current = this
        cachedPages.keys.sorted().forEach { page ->
            val detail = cachedPages[page] ?: return@forEach
            current = current.withPage(
                page = page,
                pageChapters = detail.chapters,
                reportedTotalPages = detail.totalPages,
                nextPageUrl = detail.nextPageUrl,
                reportedPageUrls = detail.pageUrls,
                isAutoChase = false
            )
        }
        return current
    }

    fun withPage(
        page: Int,
        pageChapters: List<ChapterItem>,
        reportedTotalPages: Int,
        nextPageUrl: String?,
        reportedPageUrls: Map<Int, String> = emptyMap(),
        isAutoChase: Boolean = false
    ): ReaderCatalogTracker {
        val safePage = page.coerceAtLeast(1)
        val dedupedChapters = pageChapters.distinctBy { it.chapterId }
        val newPages = loadedPages.toMutableMap().apply {
            this[safePage] = dedupedChapters
        }
        val newNextUrls = pageNextUrls.toMutableMap().apply {
            this[safePage] = nextPageUrl
        }
        val newPageUrls = pageUrls.toMutableMap().apply {
            putAll(reportedPageUrls)
            if (!nextPageUrl.isNullOrBlank()) {
                putIfAbsent(safePage + 1, nextPageUrl)
            }
        }
        val inferredTotal = maxOf(totalPages, reportedTotalPages, safePage)
        val newEstimate = when {
            safePage == 1 && dedupedChapters.isNotEmpty() -> dedupedChapters.size
            pageSizeEstimate > 0 -> pageSizeEstimate
            dedupedChapters.isNotEmpty() -> dedupedChapters.size
            else -> 0
        }
        return ReaderCatalogTracker(
            loadedPages = newPages,
            pageNextUrls = newNextUrls,
            pageUrls = newPageUrls,
            totalPages = inferredTotal,
            pageSizeEstimate = newEstimate,
            autoChaseCount = if (isAutoChase) autoChaseCount + 1 else autoChaseCount
        )
    }

    fun locateChapter(chapterId: String): ChapterPosition? {
        if (chapterId.isBlank() || loadedPages.isEmpty()) return null
        val sortedPages = loadedPages.keys.sorted()
        var foundPage: Int? = null
        var localIdx = -1
        for (p in sortedPages) {
            val idx = loadedPages[p].orEmpty().indexOfFirst { it.chapterId == chapterId }
            if (idx >= 0) {
                foundPage = p
                localIdx = idx
                break
            }
        }
        if (foundPage == null || localIdx < 0) return null

        val contiguousUpToFound = (1..foundPage).all { loadedPages.containsKey(it) }
        val globalIndex = if (contiguousUpToFound) {
            val seen = HashSet<String>()
            var count = 0
            for (p in 1 until foundPage) {
                loadedPages[p].orEmpty().forEach { item ->
                    if (seen.add(item.chapterId)) {
                        count++
                    }
                }
            }
            var offsetInPage = 0
            val pageList = loadedPages[foundPage].orEmpty()
            for (i in 0 until localIdx) {
                if (seen.add(pageList[i].chapterId)) {
                    offsetInPage++
                }
            }
            count + offsetInPage
        } else {
            val perPage = maxOf(pageSizeEstimate, loadedPages[foundPage]?.size ?: 1, 1)
            (foundPage - 1) * perPage + localIdx
        }

        val exactTotal = isFullyLoaded
        val estimatedTotal = if (exactTotal) {
            maxOf(chapters.size, 1)
        } else {
            val perPage = maxOf(pageSizeEstimate, loadedPages.values.firstOrNull { it.isNotEmpty() }?.size ?: 1, 1)
            maxOf(chapters.size, totalPages * perPage, globalIndex + 1)
        }

        return ChapterPosition(
            chapterId = chapterId,
            globalIndex = globalIndex,
            estimatedTotalChapters = estimatedTotal,
            isTotalExact = exactTotal,
            page = foundPage
        )
    }

    fun nextPageToFetchForTarget(
        targetChapterId: String,
        hintedChapterIndex: Int? = null,
        maxAutoChases: Int = MAX_AUTO_CHASES
    ): Int? {
        if (targetChapterId.isBlank() || loadedPages.isEmpty()) return null
        if (totalPages <= 1 || isFullyLoaded || autoChaseCount >= maxAutoChases) return null
        if (hasChapter(targetChapterId)) return null

        if (hintedChapterIndex != null && hintedChapterIndex >= 0 && pageSizeEstimate > 0) {
            val hintedPage = (hintedChapterIndex / pageSizeEstimate) + 1
            if (hintedPage in 2..totalPages && !loadedPages.containsKey(hintedPage)) {
                return hintedPage
            }
        }

        return (1..totalPages).firstOrNull { !loadedPages.containsKey(it) }
    }

    companion object {
        const val MAX_AUTO_CHASES = 12
    }
}
