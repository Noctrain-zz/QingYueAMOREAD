package com.qingyue.reader.data.remote

import com.qingyue.reader.data.model.BookDetail
import com.qingyue.reader.data.model.BookSummary
import com.qingyue.reader.data.model.ChapterItem
import com.qingyue.reader.data.model.ChapterParagraph
import com.qingyue.reader.data.model.HomeData
import com.qingyue.reader.data.model.MirrorEntry
import com.qingyue.reader.data.model.PagedBooks
import com.qingyue.reader.data.model.ParagraphToken
import com.qingyue.reader.data.model.ParsedChapterPage
import com.qingyue.reader.data.model.RankBoard
import com.qingyue.reader.data.model.RankItem
import com.qingyue.reader.data.model.RankTab
import com.qingyue.reader.data.model.SiteCatalog
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode

object SiteParser {

    private val BLOCK_TAGS = setOf("p", "div", "li", "h1", "h2", "h3", "h4", "h5", "h6", "blockquote", "section")

    private val NOISE_LINE_PATTERNS = listOf(
        Regex("^本章未完.*继续阅读.*$"),
        Regex("^最新章节请访问.*$"),
        Regex("^.*最新地址.*发布页.*$"),
        Regex("^.*请收藏.*网址.*$"),
        Regex("^\\d{2,4}[-/]\\d{2}[-/]\\d{2}$"),
        Regex("^第[一二三四五六七八九十百千万\\d]+页$"),
        Regex("^\\s*[【\\[]?\\d+[】\\]]?\\s*$")
    )

    private data class RawSegment(
        val tokens: List<ParagraphToken>,
        val hardBreakBefore: Boolean,
        val hadLeadingIndent: Boolean,
        val rawCharLength: Int
    )

    private val STRUCTURAL_META_PREFIX = Regex(
        "^(?:书名|作者|字数|日期|时间|来源|类别|标签|首发|声明|说明|简介|内容简介|PS|P\\.S\\.)[：:\\s].*"
    )
    private val STRUCTURAL_CHAPTER_HEADING = Regex(
        "^第[零一二三四五六七八九十百千万两\\d]+[章节回卷部篇集节幕](?:\\s|$|：|:|、|（|\\().*"
    )
    private val STRUCTURAL_DECORATION_LINE = Regex(
        "^(?:[◆★☆■□●○※#=\\-*—–~～·•]{2,}|[◆★☆#]\\s+.*)$"
    )
    private val STRUCTURAL_BRACKET_TITLE = Regex(
        "^[【\\[(（].{1,36}[】\\])）]$"
    )
    private val STRUCTURAL_SLASH_TAGS = Regex(
        "^.{1,20}\\s*/\\s*.+\\s*/\\s*.+$"
    )
    private val CONTINUATION_START_CHARS = setOf(
        '，', '。', '、', '；', '：', '！', '？',
        '”', '’', '」', '』', '）', '》', '】',
        ',', '.', ';', '!', '?', ')', ']'
    )
    private val NON_TERMINAL_END_CHARS = setOf(
        '，', '、', '；', ',', ';', '（', '(', '《', '“', '「', '『'
    )
    private val TERMINAL_END_CHARS = setOf(
        '。', '！', '？', '…', '!', '?', '~', '～', '—'
    )
    private val CLOSING_WRAPPER_CHARS = setOf(
        '”', '’', '」', '』', '）', ')', '】', '》', '"'
    )
    private val OPENING_QUOTE_CHARS = setOf(
        '“', '「', '『', '"'
    )

    fun parseReleasePageMirrors(html: String): List<MirrorEntry> {
        val doc = Jsoup.parse(html)
        val entries = doc.select("ul.link-list > li.link-item").mapNotNull { li ->
            val anchor = li.selectFirst("a[href]") ?: return@mapNotNull null
            val rawHref = anchor.attr("href").trim().trimEnd('/')
            if (!rawHref.startsWith("http://", true) && !rawHref.startsWith("https://", true)) {
                return@mapNotNull null
            }
            val statusEl = li.selectFirst("span.status")
            val statusText = statusEl?.text()?.trim().orEmpty()
            val isAvailable = when {
                rawHref.lowercase() in SiteCatalog.DEPRECATED_URLS -> false
                statusEl?.hasClass("unavailable") == true -> false
                statusText.contains("不可用") || statusText.contains("检查中") -> false
                statusEl?.hasClass("available") == true -> true
                statusText.contains("可用") -> true
                else -> false
            }
            val label = anchor.text().trim().ifEmpty { rawHref.removePrefix("https://").removePrefix("http://") }
            MirrorEntry(
                url = rawHref,
                label = label,
                isAvailable = isAvailable
            )
        }
        return entries
            .distinctBy { it.url.lowercase() }
            .sortedByDescending { it.isAvailable }
    }

    fun parseHome(html: String, baseUrl: String): HomeData {
        val doc = Jsoup.parse(html, baseUrl)

        val featuredBanners = mutableListOf<BookSummary>()
        val topWall = doc.select(".mod.block.column-list").firstOrNull { block ->
            block.select(".hd h4").isEmpty()
        }
        topWall?.select(".bd ul.list > li")?.forEach { li ->
            val link = li.selectFirst(".name a")
                ?: li.selectFirst("a[href]")
                ?: return@forEach
            val bookId = extractBookId(link.attr("href")) ?: return@forEach
            val title = link.text().trim()
            if (title.isEmpty()) return@forEach
            val cover = li.selectFirst("a img")?.attr("src")?.takeIf { it.isNotBlank() }?.let {
                resolveAssetUrl(baseUrl, it)
            }
            featuredBanners.add(
                BookSummary(
                    bookId = bookId,
                    title = title,
                    coverUrl = cover
                )
            )
        }

        var hotFeatured: BookSummary? = null
        val hotList = mutableListOf<BookSummary>()
        val recommendBlocks = doc.select(".mod.block.recommend")
        val hotBlock = recommendBlocks.firstOrNull { block ->
            block.selectFirst(".hd")?.text().orEmpty().contains("热门")
        } ?: recommendBlocks.firstOrNull { block ->
            val hd = block.selectFirst(".hd")?.text().orEmpty()
            !hd.contains("新书") && !hd.contains("完本")
        } ?: recommendBlocks.firstOrNull()

        hotBlock?.let { recBlock ->
            val hotItems = recBlock.select(".bd ul.list > li").ifEmpty { recBlock.select(".bd ul > li") }
            hotItems.forEach { li ->
                if (li.hasClass("column-2")) {
                    val link = li.selectFirst(".right h4 a") ?: li.selectFirst("a[href]") ?: return@forEach
                    val bookId = extractBookId(link.attr("href")) ?: return@forEach
                    val title = link.text().trim()
                    if (title.isBlank()) return@forEach
                    val cover = (li.selectFirst(".left a img") ?: li.selectFirst(".left img"))
                        ?.attr("src")?.takeIf { it.isNotBlank() }?.let { resolveAssetUrl(baseUrl, it) }
                    val authorRaw = li.selectFirst(".right h4 span")?.text()?.trim().orEmpty()
                    val summary = li.selectFirst(".right .summary")?.text()?.trim().orEmpty()
                    val featuredItem = BookSummary(
                        bookId = bookId,
                        title = title,
                        author = cleanAuthor(authorRaw),
                        coverUrl = cover,
                        summary = summary
                    )
                    if (hotFeatured == null) {
                        hotFeatured = featuredItem
                    }
                    hotList.add(featuredItem)
                } else {
                    val link = li.selectFirst("a[href]") ?: return@forEach
                    val href = link.attr("href")
                    val bookId = extractBookId(href) ?: return@forEach
                    val category = link.selectFirst("span")?.text()?.trim()?.trim('[', ']') ?: ""
                    val title = link.ownText().trim().ifEmpty {
                        link.text().removePrefix("[$category]").trim()
                    }
                    val author = cleanAuthor(li.select("> span").lastOrNull()?.text()?.trim().orEmpty())
                    if (title.isNotBlank()) {
                        hotList.add(
                            BookSummary(
                                bookId = bookId,
                                title = title,
                                author = author,
                                category = category
                            )
                        )
                    }
                }
            }
        }

        val newBooks = mutableListOf<BookSummary>()
        val finishedBooks = mutableListOf<BookSummary>()
        doc.select(".mod.block").forEach { block ->
            val heading = block.selectFirst(".hd h4, .hd")?.text()?.trim().orEmpty()
            when {
                heading.contains("新书") -> newBooks.addAll(parseColumnAndRecommendItems(block, baseUrl))
                heading.contains("完本") -> finishedBooks.addAll(parseColumnAndRecommendItems(block, baseUrl))
            }
        }

        val rankBoards = doc.select(".mod.block.rank-switch").mapNotNull { parseRankBoard(it) }
        val recentUpdates = doc.select(".mod.block.book-all-list > .bd > ul > li.column-2")
            .mapNotNull { parseBookListItem(it, baseUrl, isSearchPage = false) }

        return HomeData(
            featuredBanners = featuredBanners.distinctBy { it.bookId },
            hotFeatured = hotFeatured,
            hotList = hotList.distinctBy { it.bookId },
            newBooks = newBooks.distinctBy { it.bookId },
            finishedBooks = finishedBooks.distinctBy { it.bookId },
            rankBoards = rankBoards,
            recentUpdates = recentUpdates
        ).enrichHomeMetadata()
    }

    fun parseShuku(html: String, baseUrl: String, currentPage: Int): PagedBooks {
        val doc = Jsoup.parse(html, baseUrl)
        val title = doc.selectFirst("h1.page-title")?.text()?.trim()
            ?: doc.selectFirst(".mod.block.book-all-list > .hd h4")?.text()?.trim()
            ?: "分类书库"
        var books = doc.select(".mod.block.book-all-list > .bd > ul > li.column-2, .mod.block.book-all-list > .bd ul > li")
            .mapNotNull { parseBookListItem(it, baseUrl, isSearchPage = false) }

        // Fallback for category portal pages (e.g., /class/8.html) that render .recommend / .column-list blocks
        if (books.isEmpty()) {
            val fallback = mutableListOf<BookSummary>()
            doc.select(".mod.block.recommend").forEach { block ->
                block.select(".bd ul.list > li").forEach { li ->
                    if (li.hasClass("column-2")) {
                        val link = li.selectFirst(".right h4 a") ?: return@forEach
                        val bookId = extractBookId(link.attr("href")) ?: return@forEach
                        fallback.add(
                            BookSummary(
                                bookId = bookId,
                                title = link.text().trim(),
                                author = cleanAuthor(li.selectFirst(".right h4 span")?.text().orEmpty()),
                                coverUrl = li.selectFirst(".left img")?.attr("src")?.let { resolveAssetUrl(baseUrl, it) },
                                summary = li.selectFirst(".right .summary")?.text()?.trim().orEmpty()
                            )
                        )
                    } else {
                        val link = li.selectFirst("a") ?: return@forEach
                        val bookId = extractBookId(link.attr("href")) ?: return@forEach
                        val category = link.selectFirst("span")?.text()?.trim()?.trim('[', ']') ?: ""
                        val itemTitle = link.ownText().trim().ifEmpty { link.text().removePrefix("[$category]").trim() }
                        val author = cleanAuthor(li.select("> span").lastOrNull()?.text().orEmpty())
                        if (itemTitle.isNotBlank()) {
                            fallback.add(
                                BookSummary(
                                    bookId = bookId,
                                    title = itemTitle,
                                    author = author,
                                    category = category
                                )
                            )
                        }
                    }
                }
            }
            doc.select(".mod.block.column-list .bd ul.list > li").forEach { li ->
                val link = li.selectFirst(".name a") ?: li.selectFirst("a[href]") ?: return@forEach
                val bookId = extractBookId(link.attr("href")) ?: return@forEach
                fallback.add(
                    BookSummary(
                        bookId = bookId,
                        title = link.text().trim(),
                        coverUrl = li.selectFirst("img")?.attr("src")?.let { resolveAssetUrl(baseUrl, it) }
                    )
                )
            }
            books = fallback.distinctBy { it.bookId }
        }

        val pageInfo = parsePagination(doc, baseUrl, currentPage)
        return PagedBooks(
            title = title,
            books = books,
            currentPage = currentPage,
            totalPages = maxOf(pageInfo.totalPages, currentPage),
            nextPageUrl = pageInfo.nextPageUrl,
            prevPageUrl = pageInfo.prevPageUrl,
            pageUrls = pageInfo.pageUrls
        )
    }

    fun parseSearch(html: String, baseUrl: String, currentPage: Int): PagedBooks {
        val doc = Jsoup.parse(html, baseUrl)
        val title = doc.selectFirst("h1.page-title")?.text()?.trim() ?: "搜索结果"
        val items = doc.select(".mod.block.book-all-list > .bd > ul > li.column-2")
            .ifEmpty { doc.select(".mod.block.book-all-list .bd ul > li") }
        val books = items.mapNotNull { parseBookListItem(it, baseUrl, isSearchPage = true) }
        val pageInfo = parsePagination(doc, baseUrl, currentPage)
        return PagedBooks(
            title = title,
            books = books,
            currentPage = currentPage,
            totalPages = maxOf(pageInfo.totalPages, currentPage),
            nextPageUrl = pageInfo.nextPageUrl,
            prevPageUrl = pageInfo.prevPageUrl,
            pageUrls = pageInfo.pageUrls
        )
    }

    fun parseAuthorBooks(html: String, baseUrl: String, fallbackName: String): PagedBooks {
        val doc = Jsoup.parse(html, baseUrl)
        val heading = doc.selectFirst("h1.page-, h1.page-title, h1")?.text()?.trim().orEmpty()
        val title = heading.ifBlank {
            if (fallbackName.isNotBlank()) "${fallbackName}作品集" else "作者作品集"
        }
        val books = doc.select(".mod.block.book-all-list > .bd > ul > li.column-2, .mod.block.book-all-list > .bd ul > li")
            .mapNotNull { parseBookListItem(it, baseUrl, isSearchPage = false) }
            .distinctBy { it.bookId }
        val pageInfo = parsePagination(doc, baseUrl, 1)
        return PagedBooks(
            title = title,
            books = books,
            currentPage = 1,
            totalPages = maxOf(pageInfo.totalPages, 1),
            nextPageUrl = pageInfo.nextPageUrl,
            prevPageUrl = pageInfo.prevPageUrl,
            pageUrls = pageInfo.pageUrls
        )
    }

    fun parseTop(html: String, baseUrl: String): List<RankBoard> {
        val doc = Jsoup.parse(html, baseUrl)
        return doc.select(".mod.block.rank-switch").mapNotNull { parseRankBoard(it) }
    }

    fun parseBookDetail(html: String, baseUrl: String, bookId: String, currentPage: Int): BookDetail {
        val doc = Jsoup.parse(html, baseUrl)
        val detailEl = doc.selectFirst(".mod.detail")
        val rightEl = detailEl?.selectFirst(".bd.column-2 .right")

        val coverUrl = detailEl?.selectFirst(".bd.column-2 .left img")
            ?.attr("src")
            ?.takeIf { it.isNotBlank() }
            ?.let { resolveAssetUrl(baseUrl, it) }

        val title = rightEl?.selectFirst("h1")?.text()?.trim()
            ?: doc.title().substringBefore("_").trim().ifEmpty { "书籍 $bookId" }

        val statusEl = rightEl?.selectFirst("span.status")
        val status = statusEl?.text()?.trim(' ', '•', '·', '\u00A0').orEmpty()
        val isSerialized = statusEl?.hasClass("is-serialize") == true || status.contains("连载")

        val infoEl = rightEl?.selectFirst("p.info")
        val authorLink = infoEl?.selectFirst("a[href*='type=zuozhe'], a[href*='/writer/']")
        val authorId = authorLink?.attr("href")?.let { extractAuthorId(it) }
        val infoText = infoEl?.text()?.replace("\u00A0", " ").orEmpty()

        val author = authorLink?.text()?.trim()?.takeIf { it.isNotBlank() }
            ?: extractLabelValue(infoText, "作者")
            ?: ""
        val category = extractLabelValue(infoText, "类型") ?: ""
        val wordCount = extractLabelValue(infoText, "字数") ?: ""
        val popularity = extractLabelValue(infoText, "人气") ?: ""

        val intro = doc.selectFirst(".mod.book-intro .bd")?.let { bd ->
            bd.text().trim()
        }.orEmpty()

        val firstChapterHref = detailEl?.selectFirst(".ft a.read.start")?.attr("href")
        val firstChapterIdFromBtn = firstChapterHref?.let { extractChapterId(it) }

        val chapterBlocks = doc.select(".mod.block.update.chapter-list")
        val latestChapters = if (chapterBlocks.size >= 2) {
            parseChapterListBlock(chapterBlocks[0])
        } else {
            emptyList()
        }
        val mainChapterBlock = when {
            chapterBlocks.size >= 2 -> chapterBlocks[1]
            chapterBlocks.size == 1 -> chapterBlocks[0]
            else -> null
        }
        val chapters = mainChapterBlock?.let { parseChapterListBlock(it) } ?: emptyList()

        val pageInfo = parsePagination(doc, baseUrl, currentPage)
        val updatedAt = latestChapters.firstOrNull()?.updatedAt?.takeIf { it.isNotBlank() }
            ?: chapters.lastOrNull()?.updatedAt
            ?: ""

        val relatedBooks = doc.select(".mod.block.column-list .bd ul.list > li").mapNotNull { li ->
            val link = li.selectFirst(".name a") ?: li.selectFirst("a[href]") ?: return@mapNotNull null
            val relatedId = extractBookId(link.attr("href")) ?: return@mapNotNull null
            val relatedTitle = link.text().trim()
            if (relatedTitle.isEmpty()) return@mapNotNull null
            val relatedCover = li.selectFirst("img")?.attr("src")?.takeIf { it.isNotBlank() }?.let {
                resolveAssetUrl(baseUrl, it)
            }
            BookSummary(bookId = relatedId, title = relatedTitle, coverUrl = relatedCover)
        }.distinctBy { it.bookId }

        return BookDetail(
            bookId = bookId,
            title = title,
            author = cleanAuthor(author),
            authorId = authorId,
            category = category,
            wordCount = wordCount,
            popularity = popularity,
            status = status,
            isSerialized = isSerialized,
            coverUrl = coverUrl,
            updatedAt = updatedAt,
            intro = intro,
            firstChapterId = firstChapterIdFromBtn ?: chapters.firstOrNull()?.chapterId,
            latestChapters = latestChapters,
            chapters = chapters,
            currentPage = currentPage,
            totalPages = maxOf(pageInfo.totalPages, currentPage),
            nextPageUrl = pageInfo.nextPageUrl,
            pageUrls = pageInfo.pageUrls,
            relatedBooks = relatedBooks
        )
    }

    fun parseChapterPage(html: String, baseUrl: String, chapterId: String): ParsedChapterPage {
        val doc = Jsoup.parse(html, baseUrl)
        val title = doc.selectFirst("h1.page-title")?.text()?.trim()
            ?: doc.title().substringBefore("_").trim().ifEmpty { "章节 $chapterId" }

        val backBookLink = doc.select(".mod.mod-back .bd a[href]")
            .firstOrNull { extractBookId(it.attr("href")) != null }
        val bookId = backBookLink?.attr("href")?.let { extractBookId(it) }
        val bookTitle = backBookLink?.text()?.removeSuffix("章节目录")?.trim()?.takeIf { it.isNotBlank() }

        val prevHref = doc.selectFirst(".mod.page-control .bd a.prev")?.attr("href").orEmpty()
        val nextHref = doc.selectFirst(".mod.page-control .bd a.next")?.attr("href").orEmpty()
        val prevChapterId = extractChapterId(prevHref)
        val nextChapterId = extractChapterId(nextHref)

        val contentRoot = doc.selectFirst("#ChapterView .page-content #nr1")
            ?: doc.selectFirst("#nr1")
            ?: doc.selectFirst("#ChapterView .page-content")
            ?: doc.selectFirst(".page-content")

        val remainingPageUrls = mutableListOf<Pair<Int, String>>()
        contentRoot?.select("center.chapterPages a[href]")?.forEach { link ->
            val href = link.attr("href")
            val pageNo = extractChapterSubPageNo(href)
            if (pageNo != null && pageNo > 1) {
                remainingPageUrls.add(pageNo to SiteClient.resolveUrl(baseUrl, href))
            }
        }
        val sortedRemainingUrls = remainingPageUrls
            .distinctBy { it.first }
            .sortedBy { it.first }
            .map { it.second }

        val rawParagraphs = if (contentRoot != null) {
            extractParagraphsFromContent(contentRoot, baseUrl)
        } else {
            emptyList()
        }
        val paragraphs = deduplicateLeadingTitle(rawParagraphs, title)

        return ParsedChapterPage(
            chapterId = chapterId,
            title = title,
            bookId = bookId,
            bookTitle = bookTitle,
            prevChapterId = prevChapterId,
            nextChapterId = nextChapterId,
            paragraphs = paragraphs,
            remainingPageUrls = sortedRemainingUrls
        )
    }

    private fun deduplicateLeadingTitle(
        paragraphs: List<ChapterParagraph>,
        chapterTitle: String
    ): List<ChapterParagraph> {
        if (paragraphs.size <= 1) return paragraphs
        val normalizedTitle = cleanChapterTitle(chapterTitle, "").replace(Regex("\\s+"), "")
        if (normalizedTitle.isEmpty()) return paragraphs
        val matchIdx = paragraphs.take(3).indexOfFirst { p ->
            p.isPlainText &&
                cleanChapterTitle(p.plainText(), "").replace(Regex("\\s+"), "") == normalizedTitle
        }
        return if (matchIdx >= 0) {
            paragraphs.filterIndexed { idx, _ -> idx != matchIdx }
        } else {
            paragraphs
        }
    }

    private fun extractParagraphsFromContent(sourceElement: Element, baseUrl: String): List<ChapterParagraph> {
        val clone = sourceElement.clone()
        clone.select(
            "center.chapterPages, font[color=blue], font[color=red], p#announceinfo, script, style, .slide-ad, .tuijian, iframe, ins"
        ).remove()

        val segments = mutableListOf<RawSegment>()
        val currentTokens = mutableListOf<ParagraphToken>()
        var brCount = 0
        var pendingHardBreak = false
        var currentHadLeadingIndent = false
        var sawLeadingIndentInGap = false
        var isFirstTextEver = true

        fun flushCurrent() {
            if (currentTokens.isEmpty()) return
            val normalized = normalizeTokens(currentTokens)
            val hadIndent = currentHadLeadingIndent || sawLeadingIndentInGap
            currentTokens.clear()
            currentHadLeadingIndent = false
            sawLeadingIndentInGap = false

            if (normalized.isEmpty()) return
            if (normalized.size == 1 && normalized[0] is ParagraphToken.Text) {
                val text = (normalized[0] as ParagraphToken.Text).text
                if (isNoiseLine(text)) {
                    brCount = 0
                    pendingHardBreak = false
                    return
                }
            }

            val rawLen = normalized.sumOf { token ->
                when (token) {
                    is ParagraphToken.Text -> token.text.length
                    is ParagraphToken.InlineImage -> 1
                }
            }
            val hardBreak = pendingHardBreak || brCount >= 2
            segments.add(
                RawSegment(
                    tokens = normalized,
                    hardBreakBefore = hardBreak,
                    hadLeadingIndent = hadIndent,
                    rawCharLength = rawLen
                )
            )
            brCount = 0
            pendingHardBreak = false
        }

        fun appendText(raw: String, leadingIndent: Boolean) {
            if (raw.isEmpty()) return
            if (currentTokens.isEmpty() && leadingIndent) {
                currentHadLeadingIndent = true
            }
            val last = currentTokens.lastOrNull()
            if (last is ParagraphToken.Text) {
                currentTokens[currentTokens.lastIndex] = ParagraphToken.Text(last.text + raw)
            } else {
                currentTokens.add(ParagraphToken.Text(raw))
            }
        }

        fun hasLeadingIndent(line: String): Boolean {
            return line.startsWith('\u3000') || line.startsWith("  ") || line.startsWith('\t')
        }

        fun walk(node: Node) {
            when (node) {
                is TextNode -> {
                    val text = node.wholeText.replace('\u00A0', ' ')
                    val lines = text.split(Regex("\r?\n"))
                    lines.forEachIndexed { idx, rawLine ->
                        var line = rawLine
                        if (isFirstTextEver && line.isNotBlank()) {
                            line = line.replaceFirst(Regex("^\\s*(?:</?[pP]>|[pP]>)"), "")
                            isFirstTextEver = false
                        }
                        val indent = hasLeadingIndent(line)
                        val cleaned = line.trim()
                        if (cleaned.isNotEmpty()) {
                            appendText(cleaned, indent)
                        } else if (currentTokens.isEmpty() && line.contains('\u3000')) {
                            sawLeadingIndentInGap = true
                        }
                        if (idx < lines.lastIndex && currentTokens.isNotEmpty()) {
                            flushCurrent()
                        }
                    }
                }
                is Element -> {
                    val tag = node.tagName().lowercase()
                    when {
                        tag == "br" -> {
                            flushCurrent()
                            brCount++
                            if (brCount >= 2) {
                                pendingHardBreak = true
                            }
                        }
                        tag == "img" -> {
                            val token = extractInlineImage(node, baseUrl)
                            if (token != null) {
                                isFirstTextEver = false
                                currentTokens.add(token)
                            }
                        }
                        tag in BLOCK_TAGS -> {
                            flushCurrent()
                            pendingHardBreak = true
                            node.childNodes().forEach { walk(it) }
                            flushCurrent()
                            pendingHardBreak = true
                        }
                        else -> {
                            node.childNodes().forEach { walk(it) }
                        }
                    }
                }
            }
        }

        clone.childNodes().forEach { walk(it) }
        flushCurrent()
        return reflowSegments(segments)
    }

    private fun reflowSegments(segments: List<RawSegment>): List<ChapterParagraph> {
        if (segments.isEmpty()) return emptyList()
        val merged = mutableListOf<ChapterParagraph>()
        var prevLastRawLen = 0
        var prevMergedCount = 0

        segments.forEach { seg ->
            if (merged.isEmpty()) {
                merged.add(ChapterParagraph(seg.tokens))
                prevLastRawLen = seg.rawCharLength
                prevMergedCount = 0
            } else {
                val prev = merged.last()
                if (shouldMergeSegments(
                        prev = prev,
                        prevLastRawLen = prevLastRawLen,
                        prevMergedInParagraph = prevMergedCount > 0,
                        nextTokens = seg.tokens,
                        hardBreakBefore = seg.hardBreakBefore,
                        isPageBoundary = false
                    )
                ) {
                    merged[merged.lastIndex] = ChapterParagraph(concatTokens(prev.tokens, seg.tokens))
                    prevLastRawLen = seg.rawCharLength
                    prevMergedCount++
                } else {
                    merged.add(ChapterParagraph(seg.tokens))
                    prevLastRawLen = seg.rawCharLength
                    prevMergedCount = 0
                }
            }
        }
        return merged
    }

    fun mergeParagraphBoundaries(pages: List<List<ChapterParagraph>>): List<ChapterParagraph> {
        val merged = mutableListOf<ChapterParagraph>()
        pages.forEach { page ->
            if (page.isEmpty()) return@forEach
            page.forEachIndexed { idx, para ->
                if (merged.isEmpty()) {
                    merged.add(para)
                } else if (idx == 0) {
                    val prev = merged.last()
                    val prevPlain = prev.plainText()
                    if (shouldMergeSegments(
                            prev = prev,
                            prevLastRawLen = prevPlain.length,
                            prevMergedInParagraph = false,
                            nextTokens = para.tokens,
                            hardBreakBefore = true,
                            isPageBoundary = true
                        )
                    ) {
                        merged[merged.lastIndex] = ChapterParagraph(concatTokens(prev.tokens, para.tokens))
                    } else {
                        merged.add(para)
                    }
                } else {
                    merged.add(para)
                }
            }
        }
        return merged
    }

    private fun shouldMergeSegments(
        prev: ChapterParagraph,
        prevLastRawLen: Int,
        prevMergedInParagraph: Boolean,
        nextTokens: List<ParagraphToken>,
        hardBreakBefore: Boolean,
        isPageBoundary: Boolean
    ): Boolean {
        val prevText = prev.plainText().trim()
        val nextText = ChapterParagraph(nextTokens).plainText().trim()
        if (prevText.isEmpty() || nextText.isEmpty()) return false

        if (isStructuralLine(prevText) || isStructuralLine(nextText)) {
            return false
        }

        val firstNextChar = nextText.first()
        if (firstNextChar in CONTINUATION_START_CHARS) {
            return true
        }

        val lastPrevChar = prevText.last()
        if ((lastPrevChar == '：' || lastPrevChar == ':') && firstNextChar in OPENING_QUOTE_CHARS) {
            return false
        }

        if (lastPrevChar in NON_TERMINAL_END_CHARS) {
            return true
        }

        if (hasUnclosedChineseQuote(prevText) && firstNextChar !in OPENING_QUOTE_CHARS) {
            if (!hardBreakBefore || isPageBoundary || prevLastRawLen >= 16 || containsClosingQuote(nextText)) {
                return true
            }
        }

        if (!endsWithTerminalPunctuation(prev) && lastPrevChar != '：' && lastPrevChar != ':') {
            if (!hardBreakBefore) {
                return true
            }
            val prevEndsWithImage = prev.tokens.lastOrNull() is ParagraphToken.InlineImage
            if (prevEndsWithImage ||
                (isPageBoundary && prevLastRawLen >= 4) ||
                prevLastRawLen >= 15 ||
                (prevMergedInParagraph && prevLastRawLen in 1..14) ||
                (prevText.length >= 16 && (prevText.contains('，') || prevText.contains('。') || prevText.contains('、')))
            ) {
                return true
            }
        }

        return false
    }

    private fun isStructuralLine(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty()) return true
        if (STRUCTURAL_META_PREFIX.matches(t)) return true
        if (t.length <= 34 && STRUCTURAL_CHAPTER_HEADING.matches(t)) return true
        if (STRUCTURAL_DECORATION_LINE.matches(t)) return true
        if (STRUCTURAL_BRACKET_TITLE.matches(t)) return true
        if (t.length <= 60 && STRUCTURAL_SLASH_TAGS.matches(t)) return true
        return false
    }

    private fun endsWithTerminalPunctuation(paragraph: ChapterParagraph): Boolean {
        val lastToken = paragraph.tokens.lastOrNull() ?: return true
        if (lastToken is ParagraphToken.InlineImage) return false
        val text = (lastToken as ParagraphToken.Text).text.trimEnd()
        if (text.isEmpty()) return true
        val lastChar = text.last()
        if (lastChar in TERMINAL_END_CHARS) return true
        if (lastChar in CLOSING_WRAPPER_CHARS) {
            val fullText = paragraph.plainText().trim()
            val innerPrev = text.dropLast(1).trimEnd().lastOrNull()
            if (innerPrev != null && innerPrev in TERMINAL_END_CHARS) {
                return true
            }
            if (fullText.length <= 20 && !hasUnclosedChineseQuote(fullText)) {
                return true
            }
            return false
        }
        return false
    }

    private fun hasUnclosedChineseQuote(text: String): Boolean {
        val open1 = text.count { it == '「' } - text.count { it == '」' }
        val open2 = text.count { it == '“' } - text.count { it == '”' }
        val open3 = text.count { it == '『' } - text.count { it == '』' }
        return open1 > 0 || open2 > 0 || open3 > 0
    }

    private fun containsClosingQuote(text: String): Boolean {
        return text.any { it == '」' || it == '”' || it == '』' }
    }

    private fun concatTokens(
        left: List<ParagraphToken>,
        right: List<ParagraphToken>
    ): List<ParagraphToken> {
        if (left.isEmpty()) return right
        if (right.isEmpty()) return left
        val out = left.toMutableList()
        val lastLeft = out.last()
        val firstRight = right.first()
        if (lastLeft is ParagraphToken.Text && firstRight is ParagraphToken.Text) {
            val lChar = lastLeft.text.lastOrNull()
            val rChar = firstRight.text.firstOrNull()
            val needSpace = lChar != null && rChar != null && isAsciiWordChar(lChar) && isAsciiWordChar(rChar)
            val joined = if (needSpace) {
                "${lastLeft.text} ${firstRight.text}"
            } else {
                "${lastLeft.text}${firstRight.text}"
            }
            out[out.lastIndex] = ParagraphToken.Text(joined)
            out.addAll(right.drop(1))
        } else {
            out.addAll(right)
        }
        return out
    }

    private fun isAsciiWordChar(ch: Char): Boolean {
        return ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9'
    }

    fun cleanChapterTitle(chapterTitle: String, bookTitle: String = ""): String {
        var cleaned = chapterTitle.trim()
        if (cleaned.isEmpty()) return ""
        val trimmedBook = bookTitle.trim()
        if (trimmedBook.isNotEmpty()) {
            cleaned = cleaned
                .removePrefix("【$trimmedBook】")
                .removePrefix("$trimmedBook】")
                .removePrefix("[$trimmedBook]")
                .trim()
        }
        // Strip generic leading 【bookName】 or broken bookName】 prefix when followed by real chapter name
        cleaned = cleaned.replaceFirst(Regex("^【[^】]{1,28}】\\s*(?=.+)"), "")
        cleaned = cleaned.replaceFirst(Regex("^[^【\\s]{1,24}】\\s*(?=.+)"), "")
        return cleaned.trim().ifEmpty { chapterTitle.trim() }
    }

    fun formatWordCount(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val digitsOnly = trimmed.removeSuffix("字").trim()
        val num = digitsOnly.toLongOrNull()
        if (num != null) {
            return if (num >= 10_000L) {
                val wan = num / 10_000.0
                val formatted = String.format(java.util.Locale.US, "%.1f", wan).removeSuffix(".0")
                "${formatted}万字"
            } else {
                "${num}字"
            }
        }
        return if (trimmed.endsWith("字")) trimmed else "${trimmed}字"
    }

    private fun extractInlineImage(img: Element, baseUrl: String): ParagraphToken.InlineImage? {
        val rawSrc = img.attr("src")
            .ifBlank { img.attr("data-src") }
            .ifBlank { img.attr("data-original") }
            .trim()
        if (rawSrc.isEmpty()) return null

        val parentAnchor = img.parents().firstOrNull { it.tagName().equals("a", ignoreCase = true) }
        val anchorHref = parentAnchor?.attr("href").orEmpty()
        if (anchorHref.startsWith("http", ignoreCase = true) &&
            !anchorHref.contains(extractHost(baseUrl), ignoreCase = true)
        ) {
            return null
        }

        val resolvedUrl = if (rawSrc.startsWith("data:image", ignoreCase = true)) {
            rawSrc
        } else {
            SiteClient.resolveUrl(baseUrl, rawSrc)
        }
        val alt = img.attr("alt").trim()
        val widthHint = img.attr("width").toIntOrNull()
        val heightHint = img.attr("height").toIntOrNull()

        return ParagraphToken.InlineImage(
            url = resolvedUrl,
            alt = alt,
            widthHint = widthHint,
            heightHint = heightHint
        )
    }

    private fun normalizeTokens(tokens: List<ParagraphToken>): List<ParagraphToken> {
        val out = mutableListOf<ParagraphToken>()
        tokens.forEach { token ->
            when (token) {
                is ParagraphToken.Text -> {
                    val collapsed = token.text.replace(Regex("[ \\t\\u3000]+"), " ")
                    val trimmed = if (out.isEmpty()) collapsed.trimStart() else collapsed
                    if (trimmed.isNotEmpty()) {
                        val last = out.lastOrNull()
                        if (last is ParagraphToken.Text) {
                            out[out.lastIndex] = ParagraphToken.Text(last.text + trimmed)
                        } else {
                            out.add(ParagraphToken.Text(trimmed))
                        }
                    }
                }
                is ParagraphToken.InlineImage -> out.add(token)
            }
        }
        if (out.lastOrNull() is ParagraphToken.Text) {
            val lastText = (out.last() as ParagraphToken.Text).text.trimEnd()
            if (lastText.isEmpty()) {
                out.removeAt(out.lastIndex)
            } else {
                out[out.lastIndex] = ParagraphToken.Text(lastText)
            }
        }
        return out
    }

    private fun isNoiseLine(line: String): Boolean {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return true
        return NOISE_LINE_PATTERNS.any { it.matches(trimmed) }
    }

    private fun parseColumnAndRecommendItems(block: Element, baseUrl: String): List<BookSummary> {
        val list = mutableListOf<BookSummary>()
        block.select(".bd ul > li").forEach { li ->
            if (li.hasClass("column-2")) {
                val link = li.selectFirst(".right h4 a") ?: li.selectFirst("a[href]") ?: return@forEach
                val bookId = extractBookId(link.attr("href")) ?: return@forEach
                val title = link.text().trim()
                if (title.isBlank()) return@forEach
                val cover = (li.selectFirst(".left a img") ?: li.selectFirst(".left img"))
                    ?.attr("src")?.takeIf { it.isNotBlank() }?.let { resolveAssetUrl(baseUrl, it) }
                val authorRaw = li.selectFirst(".right h4 span")?.text()?.trim().orEmpty()
                val summary = li.selectFirst(".right .summary")?.text()?.trim().orEmpty()
                list.add(
                    BookSummary(
                        bookId = bookId,
                        title = title,
                        author = cleanAuthor(authorRaw),
                        coverUrl = cover,
                        summary = summary
                    )
                )
                return@forEach
            }

            val nameLink = li.selectFirst(".name a")
            if (nameLink != null) {
                val bookId = extractBookId(nameLink.attr("href")) ?: return@forEach
                val title = nameLink.text().trim()
                if (title.isBlank()) return@forEach
                val cover = (li.selectFirst("a img") ?: li.selectFirst("img"))
                    ?.attr("src")?.takeIf { it.isNotBlank() }?.let { resolveAssetUrl(baseUrl, it) }
                val authorRaw = li.selectFirst(".author")?.text()?.trim()
                    ?: li.select("> span").lastOrNull()?.text()?.trim()
                    ?: ""
                list.add(
                    BookSummary(
                        bookId = bookId,
                        title = title,
                        author = cleanAuthor(authorRaw),
                        coverUrl = cover
                    )
                )
                return@forEach
            }

            val link = li.selectFirst("a[href]") ?: return@forEach
            val bookId = extractBookId(link.attr("href")) ?: return@forEach
            val category = link.selectFirst("span")?.text()?.trim()?.trim('[', ']') ?: ""
            val title = link.ownText().trim().ifEmpty { link.text().removePrefix("[$category]").trim() }
            if (title.isBlank()) return@forEach
            val cover = li.selectFirst("a img")?.attr("src")?.takeIf { it.isNotBlank() }?.let {
                resolveAssetUrl(baseUrl, it)
            }
            val authorRaw = li.selectFirst(".author")?.text()?.trim()
                ?: li.select("> span").lastOrNull()?.text()?.trim()
                ?: ""
            list.add(
                BookSummary(
                    bookId = bookId,
                    title = title,
                    author = cleanAuthor(authorRaw),
                    category = category,
                    coverUrl = cover
                )
            )
        }
        return list.distinctBy { it.bookId }
    }

    private fun parseRankBoard(block: Element): RankBoard? {
        val tabTitles = block.select(".hd.tab-switch span.item, .hd.tab-switch span[index]").map { it.text().trim() }
        val ulLists = block.select(".bd ul.list")
        if (ulLists.isEmpty()) return null

        val boardTitle = block.selectFirst(".hd h2, .hd h3, .hd h4")?.text()?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: if (block.hasClass("p1")) "总排行榜" else "精选榜单"

        val tabs = ulLists.mapIndexed { idx, ul ->
            val tabTitle = tabTitles.getOrNull(idx)?.takeIf { it.isNotBlank() } ?: "榜单 ${idx + 1}"
            val items = ul.select("li.t, li").mapIndexedNotNull { itemIdx, li ->
                val link = li.selectFirst("a[href]") ?: return@mapIndexedNotNull null
                val bookId = extractBookId(link.attr("href")) ?: return@mapIndexedNotNull null
                val rank = li.selectFirst("span.count")?.text()?.trim()?.toIntOrNull() ?: (itemIdx + 1)
                val author = cleanAuthor(li.selectFirst("dt, span:not(.count)")?.text()?.trim().orEmpty())
                RankItem(
                    rank = rank,
                    bookId = bookId,
                    title = link.text().trim(),
                    author = author
                )
            }
            RankTab(title = tabTitle, items = items)
        }.filter { it.items.isNotEmpty() }

        return if (tabs.isEmpty()) null else RankBoard(boardTitle = boardTitle, tabs = tabs)
    }

    private fun parseBookListItem(li: Element, baseUrl: String, isSearchPage: Boolean): BookSummary? {
        val container = li.selectFirst(".right") ?: li
        val nameLink = container.selectFirst("a.name")
            ?: container.selectFirst("h4 a")
            ?: return null
        val bookId = extractBookId(nameLink.attr("href")) ?: return null
        val title = nameLink.text().trim()
        if (title.isEmpty()) return null

        val rightBadge = container.select("> span").firstOrNull()?.text()?.trim().orEmpty()
        val updatedAt = if (!isSearchPage && !rightBadge.contains("连载") && !rightBadge.contains("完")) {
            rightBadge
        } else {
            ""
        }
        val status = if (isSearchPage || rightBadge.contains("连载") || rightBadge.contains("完")) {
            rightBadge
        } else {
            ""
        }

        val latestLink = container.selectFirst("p.update > a")
        val latestChapterTitle = latestLink?.text()?.trim().orEmpty()
        val latestChapterId = latestLink?.attr("href")?.let { extractChapterId(it) }

        val infoEl = container.selectFirst("p.info")
        val authorEl = infoEl?.selectFirst("a.author, a[href*='/writer/'], a[href*='type=zuozhe']")
        val authorId = authorEl?.attr("href")?.let { extractAuthorId(it) }
        val wordsEl = infoEl?.selectFirst("span.words")
        val wordCount = wordsEl?.text()?.replace("字数：", "")?.trim().orEmpty()

        val author = if (authorEl != null) {
            cleanAuthor(authorEl.text().trim())
        } else if (infoEl != null) {
            val cloned = infoEl.clone()
            cloned.select("span.words").remove()
            cleanAuthor(cloned.text().trim())
        } else {
            ""
        }

        val coverUrl = li.selectFirst(".left img")?.attr("src")?.takeIf { it.isNotBlank() }?.let {
            resolveAssetUrl(baseUrl, it)
        }
        val summary = container.selectFirst(".summary, p.intro, .desc")?.text()?.trim().orEmpty()

        return BookSummary(
            bookId = bookId,
            title = title,
            author = author,
            authorId = authorId,
            coverUrl = coverUrl,
            summary = summary,
            latestChapterTitle = latestChapterTitle,
            latestChapterId = latestChapterId,
            wordCount = wordCount,
            updatedAt = updatedAt,
            status = status
        )
    }

    private fun parseChapterListBlock(block: Element): List<ChapterItem> {
        return block.select(".bd ul.list > li").mapNotNull { li ->
            val link = li.selectFirst("a[href]") ?: return@mapNotNull null
            val chapterId = extractChapterId(link.attr("href")) ?: return@mapNotNull null
            val title = link.text().trim()
            val updatedAt = li.ownText().trim()
            ChapterItem(
                chapterId = chapterId,
                title = title,
                updatedAt = updatedAt
            )
        }
    }

    private data class PaginationInfo(
        val totalPages: Int,
        val prevPageUrl: String?,
        val nextPageUrl: String?,
        val pageUrls: Map<Int, String>
    )

    private fun parsePagination(doc: Document, baseUrl: String, currentPage: Int): PaginationInfo {
        var totalPages = currentPage
        val pageUrls = linkedMapOf<Int, String>()

        val pageSummaryText = doc.select(".pagelistbox > span, .mod.page > span").text()
        Regex("共\\s*(\\d+)\\s*页").find(pageSummaryText)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let {
            totalPages = maxOf(totalPages, it)
        }

        val pageLinks = doc.select(".pagelistbox a[href], .mod.page a[href], a[href*='pageno=']")
        pageLinks.forEach { a ->
            val href = a.attr("href")
            val pageNo = extractPageNumberFromUrl(href)
            if (pageNo != null && href.isNotBlank() && href != "#") {
                totalPages = maxOf(totalPages, pageNo)
                pageUrls.putIfAbsent(pageNo, SiteClient.resolveUrl(baseUrl, href))
            }
        }
        doc.select("select[name='pagelist'] option[value], select option[value*='pageno=']").forEach { opt ->
            val value = opt.attr("value")
            val pageNo = extractPageNumberFromUrl(value)
            if (pageNo != null && value.isNotBlank()) {
                totalPages = maxOf(totalPages, pageNo)
                pageUrls.putIfAbsent(pageNo, SiteClient.resolveUrl(baseUrl, value))
            }
        }

        val prevAnchor = pageLinks.firstOrNull { a ->
            val text = a.text().trim()
            val p = extractPageNumberFromUrl(a.attr("href"))
            text.contains("上页") || text.contains("上一页") || (currentPage > 1 && p == currentPage - 1)
        }
        val prevUrl = prevAnchor?.attr("href")?.takeIf { it.isNotBlank() && it != "#" }?.let {
            SiteClient.resolveUrl(baseUrl, it)
        } ?: if (currentPage > 1) pageUrls[currentPage - 1] else null

        val nextAnchor = pageLinks.firstOrNull { a ->
            val text = a.text().trim()
            val p = extractPageNumberFromUrl(a.attr("href"))
            text.contains("下页") || text.contains("下一页") || p == currentPage + 1
        }
        val nextUrl = nextAnchor?.attr("href")?.takeIf { it.isNotBlank() && it != "#" }?.let {
            SiteClient.resolveUrl(baseUrl, it)
        } ?: pageUrls[currentPage + 1]

        return PaginationInfo(
            totalPages = totalPages,
            prevPageUrl = prevUrl,
            nextPageUrl = nextUrl,
            pageUrls = pageUrls
        )
    }

    private fun resolveAssetUrl(baseUrl: String, src: String): String = SiteClient.resolveUrl(baseUrl, src)

    private fun extractLabelValue(infoText: String, label: String): String? {
        val pattern = Regex("$label[：:]\\s*(.+?)(?=\\s*(?:作者|类型|字数|人气|状态)[：:]|$)")
        return pattern.find(infoText)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun cleanAuthor(raw: String): String {
        return raw.trim()
            .removePrefix("作者：")
            .removePrefix("作者:")
            .trim('[', ']', ' ')
    }

    fun extractBookId(href: String): String? {
        if (href.isBlank() || href == "#") return null
        if (href.contains("action=list", ignoreCase = true)) {
            return extractParam(href, "id")?.takeIf { it.isNotBlank() && it.all(Char::isDigit) }
        }
        Regex("/list/(\\d+)(?:_[^./?]+)?\\.html", RegexOption.IGNORE_CASE).find(href)?.let {
            return it.groupValues[1]
        }
        return null
    }

    fun extractChapterId(href: String): String? {
        if (href.isBlank() || href == "#") return null
        if (href.contains("action=article", ignoreCase = true)) {
            return extractParam(href, "id")?.takeIf { it.isNotBlank() && it != "0" && it.all(Char::isDigit) }
        }
        if (href.contains("_start.html", ignoreCase = true)) return null
        Regex("/view/(\\d+)(?:_\\d+)?\\.html", RegexOption.IGNORE_CASE).find(href)?.let {
            return it.groupValues[1]
        }
        return null
    }

    private fun extractAuthorId(href: String): String? {
        if (href.contains("type=zuozhe", ignoreCase = true)) {
            return extractParam(href, "id")?.takeIf { it.isNotBlank() }
        }
        Regex("/writer/(\\d+)\\.html", RegexOption.IGNORE_CASE).find(href)?.let {
            return it.groupValues[1]
        }
        return null
    }

    fun extractChapterSubPageNo(href: String): Int? {
        extractParam(href, "fenye")?.toIntOrNull()?.let { return it }
        Regex("/view/\\d+_(\\d+)\\.html", RegexOption.IGNORE_CASE).find(href)?.let {
            return it.groupValues[1].toIntOrNull()
        }
        return null
    }

    private fun extractPageNumberFromUrl(href: String): Int? {
        extractParam(href, "pageno")?.toIntOrNull()?.let { return it }
        Regex("_(\\d+)\\.html(?:[?#].*)?$", RegexOption.IGNORE_CASE).find(href.trim())?.let {
            return it.groupValues[1].toIntOrNull()
        }
        return null
    }

    private fun extractHost(url: String): String {
        return url.removePrefix("https://")
            .removePrefix("http://")
            .substringBefore("/")
            .substringBefore(":")
    }

    fun extractParam(url: String, key: String): String? {
        val regex = Regex("(?:\\?|&)${Regex.escape(key)}=([^&#]+)")
        return regex.find(url)?.groupValues?.getOrNull(1)
    }
}

internal fun HomeData.enrichHomeMetadata(): HomeData {
    val authorById = mutableMapOf<String, String>()
    val categoryById = mutableMapOf<String, String>()

    fun record(book: BookSummary?) {
        if (book == null) return
        if (book.author.isNotBlank()) {
            authorById.putIfAbsent(book.bookId, book.author)
        }
        if (book.category.isNotBlank()) {
            categoryById.putIfAbsent(book.bookId, book.category)
        }
    }

    record(hotFeatured)
    featuredBanners.forEach(::record)
    hotList.forEach(::record)
    newBooks.forEach(::record)
    finishedBooks.forEach(::record)
    recentUpdates.forEach(::record)
    rankBoards.forEach { board ->
        board.tabs.forEach { tab ->
            tab.items.forEach { item ->
                if (item.author.isNotBlank()) {
                    authorById.putIfAbsent(item.bookId, item.author)
                }
            }
        }
    }

    fun fill(book: BookSummary): BookSummary {
        val resolvedAuthor = book.author.ifBlank { authorById[book.bookId].orEmpty() }
        val resolvedCategory = book.category.ifBlank { categoryById[book.bookId].orEmpty() }
        return if (resolvedAuthor == book.author && resolvedCategory == book.category) {
            book
        } else {
            book.copy(author = resolvedAuthor, category = resolvedCategory)
        }
    }

    return copy(
        featuredBanners = featuredBanners.map(::fill),
        hotFeatured = hotFeatured?.let(::fill),
        hotList = hotList.map(::fill),
        newBooks = newBooks.map(::fill),
        finishedBooks = finishedBooks.map(::fill)
    )
}
