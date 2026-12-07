package com.qingyue.reader.data.remote

import com.qingyue.reader.data.model.BookDetail
import com.qingyue.reader.data.model.BookSummary
import com.qingyue.reader.data.model.ChapterItem
import com.qingyue.reader.data.model.ChapterParagraph
import com.qingyue.reader.data.model.HomeData
import com.qingyue.reader.data.model.PagedBooks
import com.qingyue.reader.data.model.ParagraphToken
import com.qingyue.reader.data.model.ParsedChapterPage
import com.qingyue.reader.data.model.RankBoard
import com.qingyue.reader.data.model.RankItem
import com.qingyue.reader.data.model.RankTab
import com.qingyue.reader.data.model.SourceIds
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import java.net.URI

object BranchSiteParser {

    private val BLOCK_TAGS = setOf("p", "div", "li", "h1", "h2", "h3", "h4", "h5", "h6", "blockquote", "section")
    private val PARAGRAPH_BREAK_REGEX = Regex("(?:\\u00a0{3,}|\\u3000{2,}|\\r?\\n+)")

    private val NOISE_LINE_PATTERNS = listOf(
        Regex("^本章未完.*继续阅读.*$"),
        Regex("^最新章节请访问.*$"),
        Regex("^.*最新地址.*发布页.*$"),
        Regex("^.*请收藏.*网址.*$"),
        Regex("^\\d{2,4}[-/]\\d{2}[-/]\\d{2}$"),
        Regex("^第[一二三四五六七八九十百千万\\d]+页$"),
        Regex("^\\s*[【\\[]?\\d+[】\\]]?\\s*$")
    )

    fun parseHome(html: String, baseUrl: String): HomeData {
        val doc = Jsoup.parse(html, baseUrl)

        val featuredBanners = mutableListOf<BookSummary>()
        val topWall = doc.select(".mod.block.column-list").firstOrNull { block ->
            block.select(".hd h4").isEmpty()
        }
        topWall?.select(".bd ul.list > li")?.forEach { li ->
            val link = li.selectFirst(".name a") ?: li.selectFirst("a[href]") ?: return@forEach
            val rawBookId = extractRawBookId(link.attr("href")) ?: return@forEach
            val title = link.text().trim()
            if (title.isEmpty()) return@forEach
            val cover = extractCoverUrl(li.selectFirst("a img"), baseUrl)
            featuredBanners.add(
                BookSummary(
                    bookId = SourceIds.encodePrimaryBookId(rawBookId),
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
                    val rawBookId = extractRawBookId(link.attr("href")) ?: return@forEach
                    val title = link.text().trim()
                    if (title.isBlank()) return@forEach
                    val cover = extractCoverUrl(li.selectFirst(".left a img") ?: li.selectFirst(".left img"), baseUrl)
                    val authorRaw = li.selectFirst(".right h4 span")?.text()?.trim().orEmpty()
                    val summary = li.selectFirst(".right .summary")?.text()?.trim().orEmpty()
                    val featuredItem = BookSummary(
                        bookId = SourceIds.encodePrimaryBookId(rawBookId),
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
                    if (href.contains("/shuku/", ignoreCase = true)) return@forEach
                    val rawBookId = extractRawBookId(href) ?: return@forEach
                    val category = link.selectFirst("span")?.text()?.trim()?.trim('[', ']') ?: ""
                    val title = link.ownText().trim().ifEmpty {
                        link.text().removePrefix("[$category]").trim()
                    }
                    val author = cleanAuthor(li.select("> span").lastOrNull()?.text()?.trim().orEmpty())
                    if (title.isNotBlank()) {
                        hotList.add(
                            BookSummary(
                                bookId = SourceIds.encodePrimaryBookId(rawBookId),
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
        val newBlock = doc.select(".mod.block").firstOrNull { block ->
            val hd = block.selectFirst(".hd")?.text().orEmpty()
            hd.contains("新书")
        }
        newBlock?.select(".bd ul > li")?.forEach { li ->
            parseMixedBlockItem(li, baseUrl)?.let { newBooks.add(it) }
        }

        val rankBoards = doc.select(".mod.block.rank-switch").mapNotNull { parseRankBoard(it) }

        val recentUpdates = mutableListOf<BookSummary>()
        doc.select(".mod.block.book-all-list .bd ul > li").forEach { li ->
            parseBookListItem(li, baseUrl)?.let { recentUpdates.add(it) }
        }

        return HomeData(
            featuredBanners = featuredBanners.distinctBy { it.bookId },
            hotFeatured = hotFeatured,
            hotList = hotList.distinctBy { it.bookId },
            newBooks = newBooks.distinctBy { it.bookId },
            finishedBooks = emptyList(),
            rankBoards = rankBoards,
            recentUpdates = recentUpdates
        ).enrichHomeMetadata()
    }

    private fun parseMixedBlockItem(li: Element, baseUrl: String): BookSummary? {
        if (li.hasClass("column-2")) {
            val link = li.selectFirst(".right h4 a") ?: li.selectFirst("a[href]") ?: return null
            val rawBookId = extractRawBookId(link.attr("href")) ?: return null
            val title = link.text().trim()
            if (title.isBlank()) return null
            val cover = extractCoverUrl(li.selectFirst(".left a img") ?: li.selectFirst(".left img"), baseUrl)
            val authorRaw = li.selectFirst(".right h4 span")?.text()?.trim().orEmpty()
            val summary = li.selectFirst(".right .summary")?.text()?.trim().orEmpty()
            return BookSummary(
                bookId = SourceIds.encodePrimaryBookId(rawBookId),
                title = title,
                author = cleanAuthor(authorRaw),
                coverUrl = cover,
                summary = summary
            )
        }

        val nameLink = li.selectFirst(".name a")
        if (nameLink != null) {
            val rawBookId = extractRawBookId(nameLink.attr("href")) ?: return null
            val title = nameLink.text().trim()
            if (title.isBlank()) return null
            val cover = extractCoverUrl(li.selectFirst("a img") ?: li.selectFirst("img"), baseUrl)
            val authorRaw = li.selectFirst(".author")?.text()?.trim()
                ?: li.select("> span").lastOrNull()?.text()?.trim()
                ?: ""
            return BookSummary(
                bookId = SourceIds.encodePrimaryBookId(rawBookId),
                title = title,
                author = cleanAuthor(authorRaw),
                coverUrl = cover
            )
        }

        val link = li.selectFirst("a[href]") ?: return null
        val href = link.attr("href")
        if (href.contains("/shuku/", ignoreCase = true)) return null
        val rawBookId = extractRawBookId(href) ?: return null
        val category = link.selectFirst("span")?.text()?.trim()?.trim('[', ']') ?: ""
        val title = link.ownText().trim().ifEmpty {
            link.text().removePrefix("[$category]").trim()
        }
        if (title.isBlank()) return null
        val cover = extractCoverUrl(li.selectFirst("a img"), baseUrl)
        val authorRaw = li.selectFirst(".author")?.text()?.trim()
            ?: li.select("> span").lastOrNull()?.text()?.trim()
            ?: ""
        return BookSummary(
            bookId = SourceIds.encodePrimaryBookId(rawBookId),
            title = title,
            author = cleanAuthor(authorRaw),
            category = category,
            coverUrl = cover
        )
    }

    fun parseShuku(html: String, baseUrl: String, currentPage: Int): PagedBooks {
        val doc = Jsoup.parse(html, baseUrl)
        val books = doc.select(".mod.book-all-list .bd ul > li, .book-all-list .bd ul > li")
            .mapNotNull { parseBookListItem(it, baseUrl) }
        val pagination = parseShukuPagination(doc, baseUrl, currentPage)
        return PagedBooks(
            title = doc.selectFirst(".mod.book-all-list .hd h2, .mod.book-all-list .hd h3, h1")?.text()?.trim() ?: "书库",
            books = books,
            currentPage = pagination.currentPage,
            totalPages = pagination.totalPages,
            nextPageUrl = pagination.nextPageUrl,
            prevPageUrl = pagination.prevPageUrl,
            pageUrls = pagination.pageUrls
        )
    }

    fun extractSearchNotice(html: String): String? {
        if (html.isBlank()) return null
        val doc = Jsoup.parse(html)
        if (doc.select(".mod.book-all-list .bd ul > li, .book-all-list .bd ul > li").isNotEmpty()) {
            return null
        }
        val noticeContainerText = doc.select(".mod.book-all-list .bd, .tips, .error, .msg").text().trim()
        val bodyText = noticeContainerText.ifBlank { doc.body()?.text().orEmpty() }
        if (bodyText.isBlank()) return null

        if (bodyText.contains("长度小于") || bodyText.contains("搜索词过短")) {
            return "搜索关键词过短，请至少输入 2 个汉字或 3 个字符"
        }
        Regex("(?:搜索|操作)(?:间隔|过于频繁|太快)[^。\\r\\n]*").find(bodyText)?.let { m ->
            return m.value.trim().ifEmpty { "搜索过于频繁，请稍后再试" }
        }
        Regex("请(?:等待|在)\\s*\\d+\\s*秒后(?:再|重)?试[^。\\r\\n]*").find(bodyText)?.let { m ->
            return m.value.trim()
        }
        if (Regex("间隔\\s*\\d+\\s*秒").containsMatchIn(bodyText)) {
            return "搜索过于频繁，请稍后再试"
        }
        return null
    }

    fun parseSearch(html: String, baseUrl: String, currentPage: Int): PagedBooks {
        val doc = Jsoup.parse(html, baseUrl)
        val books = doc.select(".mod.book-all-list .bd ul > li, .book-all-list .bd ul > li")
            .mapNotNull { parseBookListItem(it, baseUrl) }

        var parsedCurrent = currentPage.coerceAtLeast(1)
        var totalPages = parsedCurrent

        val pageBoxText = doc.select(".mod.page .pagelistbox, .pagelistbox").text()
        Regex("第\\s*(\\d+)\\s*/\\s*(\\d+)\\s*页").find(pageBoxText)?.let { m ->
            m.groupValues[1].toIntOrNull()?.let { parsedCurrent = it }
            m.groupValues[2].toIntOrNull()?.let { totalPages = maxOf(totalPages, it) }
        }
        doc.select(".pagelistbox a[href]").forEach { a ->
            val href = a.attr("href")
            Regex("searchpage\\([^)]*,\\s*['\"](\\d+)['\"]\\s*,\\s*['\"](\\d+)['\"]\\s*\\)").find(href)?.let { m ->
                m.groupValues[1].toIntOrNull()?.let { parsedCurrent = it }
                m.groupValues[2].toIntOrNull()?.let { totalPages = maxOf(totalPages, it) }
            }
        }
        if (books.isNotEmpty() && totalPages < parsedCurrent) {
            totalPages = parsedCurrent
        }

        return PagedBooks(
            title = "搜索结果",
            books = books,
            currentPage = parsedCurrent,
            totalPages = totalPages,
            nextPageUrl = null,
            prevPageUrl = null,
            pageUrls = emptyMap()
        )
    }

    fun parseAuthorBooks(html: String, baseUrl: String, authorName: String): PagedBooks {
        val parsed = parseShuku(html, baseUrl, 1)
        val cleanTitle = if (authorName.isNotBlank()) "${authorName}作品集" else "作者作品集"
        return parsed.copy(title = cleanTitle)
    }

    fun parseBookDetail(
        html: String,
        baseUrl: String,
        encodedBookId: String,
        currentPage: Int
    ): BookDetail {
        val rawBookId = SourceIds.decodeRawBookId(encodedBookId)
        val bookBaseUrl = "${baseUrl.trimEnd('/')}${SourceIds.primaryBookPath(rawBookId)}"
        val doc = Jsoup.parse(html, bookBaseUrl)

        val detailMod = doc.selectFirst(".mod.detail")
        val title = detailMod?.selectFirst("h1")?.text()?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: doc.selectFirst("h1")?.text()?.trim().orEmpty()

        val infoText = detailMod?.selectFirst("p.info")?.text().orEmpty()
        val author = extractLabelValue(infoText, "作者")?.let(::cleanAuthor).orEmpty()
        val category = extractLabelValue(infoText, "类型").orEmpty().ifBlank {
            doc.select(".breadcrumb a[href*='/fenlei/']").lastOrNull()?.text()?.trim().orEmpty()
        }
        val wordCount = extractLabelValue(infoText, "字数").orEmpty()
        val popularity = extractLabelValue(infoText, "人气").orEmpty()

        val statusEl = detailMod?.selectFirst("span.status")
        val status = statusEl?.text()?.trim().orEmpty()
        val isSerialized = statusEl?.hasClass("is-serialize") == true || status.contains("连载")
        val coverUrl = extractCoverUrl(detailMod?.selectFirst(".left img"), baseUrl)

        val startHref = detailMod?.selectFirst(".ft a.read.start, a.read.start")?.attr("href").orEmpty()
        val rawFirstChapterId = extractRawChapterId(startHref)

        val intro = doc.selectFirst(".mod.book-intro .bd")?.text()?.trim().orEmpty()

        var latestChapters = emptyList<ChapterItem>()
        var fullChapters = emptyList<ChapterItem>()
        doc.select(".mod.block.update.chapter-list").forEach { block ->
            val heading = block.selectFirst(".hd h4, .hd h3, .hd")?.text().orEmpty()
            val items = parseChapterListBlock(block, rawBookId)
            if (heading.contains("最新")) {
                if (latestChapters.isEmpty()) latestChapters = items
            } else if (fullChapters.isEmpty()) {
                fullChapters = items
            }
        }
        if (fullChapters.isEmpty()) {
            fullChapters = latestChapters
        }

        val firstChapterId = rawFirstChapterId?.let { SourceIds.encodePrimaryChapterId(rawBookId, it) }
            ?: fullChapters.firstOrNull()?.chapterId

        val pagination = parseBookTocPagination(doc, baseUrl, rawBookId, currentPage)

        val relatedBooks = mutableListOf<BookSummary>()
        doc.select(".mod.block.column-list").forEach { block ->
            val hdText = block.selectFirst(".hd")?.text().orEmpty()
            if (hdText.contains("类似") || hdText.contains("推荐")) {
                block.select(".bd ul.list > li").forEach { li ->
                    val link = li.selectFirst(".name a") ?: li.selectFirst("a[href]") ?: return@forEach
                    val relRawId = extractRawBookId(link.attr("href")) ?: return@forEach
                    val relTitle = link.text().trim()
                    if (relTitle.isBlank()) return@forEach
                    val relCover = extractCoverUrl(li.selectFirst("a img"), baseUrl)
                    relatedBooks.add(
                        BookSummary(
                            bookId = SourceIds.encodePrimaryBookId(relRawId),
                            title = relTitle,
                            coverUrl = relCover
                        )
                    )
                }
            }
        }

        return BookDetail(
            bookId = SourceIds.encodePrimaryBookId(rawBookId),
            title = title,
            author = author,
            authorId = null,
            category = category,
            wordCount = wordCount,
            popularity = popularity,
            status = status,
            isSerialized = isSerialized,
            coverUrl = coverUrl,
            updatedAt = "",
            intro = intro,
            firstChapterId = firstChapterId,
            latestChapters = latestChapters,
            chapters = fullChapters,
            currentPage = pagination.currentPage,
            totalPages = pagination.totalPages,
            nextPageUrl = pagination.nextPageUrl,
            pageUrls = pagination.pageUrls,
            relatedBooks = relatedBooks.distinctBy { it.bookId }
        )
    }

    fun parseChapterPage(
        html: String,
        baseUrl: String,
        encodedBookId: String,
        encodedChapterId: String
    ): ParsedChapterPage {
        val rawBookId = SourceIds.decodeRawBookId(encodedBookId)
        val rawChapterId = SourceIds.decodePrimaryChapterId(encodedChapterId)?.second ?: encodedChapterId
        val chapterDirUrl = "${baseUrl.trimEnd('/')}/${SourceIds.bucketOf(rawBookId)}/$rawBookId/"
        val doc = Jsoup.parse(html, chapterDirUrl)

        val bookTitle = doc.select(".mod.mod-back.breadcrumb .bd a")
            .firstOrNull { extractRawBookId(it.attr("href")) == rawBookId }
            ?.text()?.trim()?.takeIf { it.isNotEmpty() }

        val rawTitle = doc.selectFirst(".page-title")?.text()?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: doc.selectFirst("h1")?.text()?.trim().orEmpty()
        val title = SiteParser.cleanChapterTitle(rawTitle, bookTitle.orEmpty())

        val prevRawChapterId = doc.selectFirst(".mod.page-control .bd a.prev[href]")
            ?.attr("href")
            ?.let(::extractRawChapterId)
        val nextRawChapterId = doc.selectFirst(".mod.page-control .bd a.next[href]")
            ?.attr("href")
            ?.let(::extractRawChapterId)

        val prevChapterId = prevRawChapterId?.let { SourceIds.encodePrimaryChapterId(rawBookId, it) }
        val nextChapterId = nextRawChapterId?.let { SourceIds.encodePrimaryChapterId(rawBookId, it) }

        val contentRoot = doc.selectFirst("#ChapterView .page-content")
            ?: doc.selectFirst(".page-content")

        // Collect sub-pages BEFORE removing center.chapterPages
        val remainingSubPages = linkedMapOf<Int, String>()
        contentRoot?.select("center.chapterPages a[href]")?.forEach { a ->
            if (a.hasClass("curr")) return@forEach
            val rawHref = a.attr("href").trim()
            if (rawHref.isEmpty() || rawHref == "#") return@forEach
            val subNo = extractChapterSubPageNo(rawHref) ?: return@forEach
            if (subNo <= 1) return@forEach
            val absUrl = a.absUrl("href").takeIf { it.isNotBlank() }
                ?: SiteClient.resolveUrl(chapterDirUrl, rawHref)
            remainingSubPages.putIfAbsent(subNo, absUrl)
        }
        val remainingPageUrls = remainingSubPages.toSortedMap().values.toList()

        val paragraphs = extractParagraphs(contentRoot, baseUrl, title, bookTitle.orEmpty())

        return ParsedChapterPage(
            chapterId = SourceIds.encodePrimaryChapterId(rawBookId, rawChapterId),
            title = title,
            bookId = SourceIds.encodePrimaryBookId(rawBookId),
            bookTitle = bookTitle,
            prevChapterId = prevChapterId,
            nextChapterId = nextChapterId,
            paragraphs = paragraphs,
            remainingPageUrls = remainingPageUrls
        )
    }

    private fun extractParagraphs(
        contentRoot: Element?,
        baseUrl: String,
        chapterTitle: String,
        bookTitle: String
    ): List<ChapterParagraph> {
        if (contentRoot == null) return emptyList()
        val working = contentRoot.clone()
        working.select("center.chapterPages, script, style, ins, .ad, .ads, .page-control").remove()

        val rawParagraphs = mutableListOf<List<ParagraphToken>>()
        var currentTokens = mutableListOf<ParagraphToken>()

        fun flushParagraph() {
            val normalized = normalizeTokens(currentTokens)
            if (normalized.isNotEmpty()) {
                val plain = normalized.joinToString("") {
                    when (it) {
                        is ParagraphToken.Text -> it.text
                        is ParagraphToken.InlineImage -> it.alt.ifBlank { "[图]" }
                    }
                }.trim()
                if (!isNoiseLine(plain)) {
                    rawParagraphs.add(normalized)
                }
            }
            currentTokens = mutableListOf()
        }

        fun walk(node: Node) {
            when (node) {
                is TextNode -> {
                    val whole = node.wholeText
                    if (whole.isEmpty()) return
                    val parts = PARAGRAPH_BREAK_REGEX.split(whole)
                    parts.forEachIndexed { idx, piece ->
                        if (idx > 0) {
                            flushParagraph()
                        }
                        if (piece.isNotEmpty()) {
                            currentTokens.add(ParagraphToken.Text(piece))
                        }
                    }
                }
                is Element -> {
                    val tag = node.tagName().lowercase()
                    when (tag) {
                        "br" -> flushParagraph()
                        "img" -> {
                            extractInlineImage(node, baseUrl)?.let { currentTokens.add(it) }
                        }
                        "a" -> {
                            val href = node.attr("href").trim()
                            val isExternalAd = href.startsWith("http", ignoreCase = true) &&
                                !href.contains(extractHost(baseUrl), ignoreCase = true)
                            if (!isExternalAd) {
                                node.childNodes().forEach { walk(it) }
                            }
                        }
                        else -> {
                            val isBlock = tag in BLOCK_TAGS
                            if (isBlock && currentTokens.isNotEmpty()) {
                                flushParagraph()
                            }
                            node.childNodes().forEach { walk(it) }
                            if (isBlock && currentTokens.isNotEmpty()) {
                                flushParagraph()
                            }
                        }
                    }
                }
            }
        }

        working.childNodes().forEach { walk(it) }
        flushParagraph()

        val cleanedTitle = SiteParser.cleanChapterTitle(chapterTitle, bookTitle)
        if (rawParagraphs.isNotEmpty() && cleanedTitle.isNotEmpty()) {
            val firstPlain = ChapterParagraph(rawParagraphs.first()).plainText().trim()
            val cleanedFirst = SiteParser.cleanChapterTitle(firstPlain, bookTitle)
            if (firstPlain == chapterTitle || cleanedFirst == cleanedTitle) {
                rawParagraphs.removeAt(0)
            }
        }

        return rawParagraphs.map { ChapterParagraph(it) }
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
        return ParagraphToken.InlineImage(
            url = resolvedUrl,
            alt = img.attr("alt").trim(),
            widthHint = img.attr("width").toIntOrNull(),
            heightHint = img.attr("height").toIntOrNull()
        )
    }

    private fun normalizeTokens(tokens: List<ParagraphToken>): List<ParagraphToken> {
        val out = mutableListOf<ParagraphToken>()
        tokens.forEach { token ->
            when (token) {
                is ParagraphToken.Text -> {
                    val replaced = token.text.replace('\u00a0', ' ').replace(Regex("[ \\t\\u3000]+"), " ")
                    val trimmed = if (out.isEmpty()) replaced.trimStart() else replaced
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

    private fun parseRankBoard(block: Element): RankBoard? {
        val tabTitles = block.select(".hd.tab-switch span.item, .hd.tab-switch span[index]").map { it.text().trim() }
        val ulLists = block.select(".bd ul")
        if (ulLists.isEmpty()) return null

        val boardTitle = block.selectFirst(".hd h2, .hd h3, .hd h4")?.text()?.trim()
            ?.takeIf { it.isNotBlank() } ?: "排行榜"

        val tabs = ulLists.mapIndexed { idx, ul ->
            val tabTitle = tabTitles.getOrNull(idx)?.takeIf { it.isNotBlank() } ?: "榜单 ${idx + 1}"
            val items = ul.select("li").mapIndexedNotNull { itemIdx, li ->
                val link = li.selectFirst("a[href]") ?: return@mapIndexedNotNull null
                val rawBookId = extractRawBookId(link.attr("href")) ?: return@mapIndexedNotNull null
                val rank = li.selectFirst("span.count")?.text()?.trim()?.toIntOrNull() ?: (itemIdx + 1)
                val author = cleanAuthor(li.selectFirst("dt, span:not(.count)")?.text()?.trim().orEmpty())
                RankItem(
                    rank = rank,
                    bookId = SourceIds.encodePrimaryBookId(rawBookId),
                    title = link.text().trim(),
                    author = author
                )
            }
            RankTab(title = tabTitle, items = items)
        }.filter { it.items.isNotEmpty() }

        return if (tabs.isEmpty()) null else RankBoard(boardTitle = boardTitle, tabs = tabs)
    }

    private fun parseBookListItem(li: Element, baseUrl: String): BookSummary? {
        val container = li.selectFirst(".right") ?: li
        val nameLink = container.selectFirst("a.name")
            ?: container.selectFirst("h4 a")
            ?: return null
        val rawBookId = extractRawBookId(nameLink.attr("href")) ?: return null
        val title = nameLink.text().trim()
        if (title.isEmpty()) return null

        val status = container.select("> span").firstOrNull()?.text()?.trim().orEmpty()
        val latestLink = container.selectFirst("p.update a")
        val latestChapterTitle = latestLink?.text()?.trim().orEmpty()
        val rawLatestChapterId = latestLink?.attr("href")?.let(::extractRawChapterId)
        val latestChapterId = rawLatestChapterId?.let { SourceIds.encodePrimaryChapterId(rawBookId, it) }

        val infoEls = container.select("p.info")
        val primaryInfo = infoEls.firstOrNull()
        val authorEl = primaryInfo?.selectFirst("a.author")
        val wordsEl = primaryInfo?.selectFirst("span.words")
        val wordCount = wordsEl?.text()?.replace("字数：", "")?.replace("字数:", "")?.trim().orEmpty()

        val author = if (authorEl != null) {
            cleanAuthor(authorEl.text().trim())
        } else if (primaryInfo != null) {
            val cloned = primaryInfo.clone()
            cloned.select("span.words").remove()
            cleanAuthor(cloned.text().trim())
        } else {
            ""
        }

        val updatedAt = infoEls.drop(1)
            .firstOrNull { it.text().contains("更新") }
            ?.text()
            ?.replace(Regex("^更新[：:]\\s*"), "")
            ?.trim()
            .orEmpty()

        val coverUrl = extractCoverUrl(li.selectFirst(".left img"), baseUrl)
        val summary = container.selectFirst(".summary, p.intro, .desc")?.text()?.trim().orEmpty()

        return BookSummary(
            bookId = SourceIds.encodePrimaryBookId(rawBookId),
            title = title,
            author = author,
            authorId = null,
            coverUrl = coverUrl,
            summary = summary,
            latestChapterTitle = latestChapterTitle,
            latestChapterId = latestChapterId,
            wordCount = wordCount,
            updatedAt = updatedAt,
            status = status
        )
    }

    private fun parseChapterListBlock(block: Element, rawBookId: String): List<ChapterItem> {
        return block.select(".bd ul.list > li").mapNotNull { li ->
            val link = li.selectFirst("a[href]") ?: return@mapNotNull null
            val rawChapterId = extractRawChapterId(link.attr("href")) ?: return@mapNotNull null
            ChapterItem(
                chapterId = SourceIds.encodePrimaryChapterId(rawBookId, rawChapterId),
                title = link.text().trim(),
                updatedAt = li.ownText().trim()
            )
        }
    }

    private data class PaginationResult(
        val currentPage: Int,
        val totalPages: Int,
        val prevPageUrl: String?,
        val nextPageUrl: String?,
        val pageUrls: Map<Int, String>
    )

    private fun parseShukuPagination(doc: Document, baseUrl: String, fallbackPage: Int): PaginationResult {
        var currentPage = fallbackPage.coerceAtLeast(1)
        var totalPages = currentPage
        val pageUrls = linkedMapOf<Int, String>()

        val box = doc.selectFirst(".mod.page .pagelistbox, .pagelistbox")
        val boxText = box?.text().orEmpty()
        Regex("第\\s*(\\d+)\\s*/\\s*(\\d+)\\s*页").find(boxText)?.let { m ->
            m.groupValues[1].toIntOrNull()?.let { currentPage = it }
            m.groupValues[2].toIntOrNull()?.let { totalPages = maxOf(totalPages, it) }
        }

        fun validHref(el: Element?): String? {
            val href = el?.attr("href")?.trim().orEmpty()
            if (href.isEmpty() || href == "#" || href.startsWith("javascript:", ignoreCase = true)) return null
            return SiteClient.resolveUrl(baseUrl, href)
        }

        box?.select("a[href]")?.forEach { a ->
            val resolved = validHref(a) ?: return@forEach
            val pageNo = extractShukuPageNo(resolved)
            if (pageNo != null) {
                totalPages = maxOf(totalPages, pageNo)
                pageUrls.putIfAbsent(pageNo, resolved)
            }
        }

        val prevUrl = validHref(box?.selectFirst("a.prePage")) ?: if (currentPage > 1) pageUrls[currentPage - 1] else null
        val nextUrl = validHref(box?.selectFirst("a.nextPage")) ?: pageUrls[currentPage + 1]

        return PaginationResult(
            currentPage = currentPage,
            totalPages = totalPages,
            prevPageUrl = prevUrl,
            nextPageUrl = nextUrl,
            pageUrls = pageUrls
        )
    }

    private fun parseBookTocPagination(
        doc: Document,
        baseUrl: String,
        rawBookId: String,
        fallbackPage: Int
    ): PaginationResult {
        var currentPage = fallbackPage.coerceAtLeast(1)
        var totalPages = currentPage
        val pageUrls = linkedMapOf<Int, String>()

        val box = doc.selectFirst(".mod.page .pagelistbox, .pagelistbox")
        val boxText = box?.text().orEmpty()
        Regex("第\\s*(\\d+)\\s*/\\s*(\\d+)\\s*页").find(boxText)?.let { m ->
            m.groupValues[1].toIntOrNull()?.let { currentPage = it }
            m.groupValues[2].toIntOrNull()?.let { totalPages = maxOf(totalPages, it) }
        }

        fun validHref(el: Element?): String? {
            val href = el?.attr("href")?.trim().orEmpty()
            if (href.isEmpty() || href == "#" || href.startsWith("javascript:", ignoreCase = true)) return null
            return SiteClient.resolveUrl(baseUrl, href)
        }

        val bucket = SourceIds.bucketOf(rawBookId)
        box?.select("a[href]")?.forEach { a ->
            val resolved = validHref(a) ?: return@forEach
            val p = Regex("/$bucket/${Regex.escape(rawBookId)}_(\\d+)/?(?:[?#].*)?$")
                .find(resolved)?.groupValues?.getOrNull(1)?.toIntOrNull()
            if (p != null) {
                totalPages = maxOf(totalPages, p)
                pageUrls.putIfAbsent(p, resolved)
            }
        }

        val prevUrl = validHref(box?.selectFirst("a.prePage"))
        val nextUrl = validHref(box?.selectFirst("a.nextPage"))
            ?: if (currentPage < totalPages) {
                SiteClient.resolveUrl(baseUrl, SourceIds.primaryBookPath(rawBookId, currentPage + 1))
            } else {
                null
            }

        return PaginationResult(
            currentPage = currentPage,
            totalPages = totalPages,
            prevPageUrl = prevUrl,
            nextPageUrl = nextUrl,
            pageUrls = pageUrls
        )
    }

    private fun extractShukuPageNo(url: String): Int? {
        Regex("/shuku/\\d+-[a-z]+-\\d+-(\\d+)\\.html", RegexOption.IGNORE_CASE).find(url)?.let {
            return it.groupValues[1].toIntOrNull()
        }
        Regex("[?&]page=(\\d+)").find(url)?.let {
            return it.groupValues[1].toIntOrNull()
        }
        return null
    }

    private fun extractCoverUrl(img: Element?, baseUrl: String): String? {
        val raw = img?.attr("src")
            ?.ifBlank { img.attr("data-src") }
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: return null
        if (isPlaceholderCover(raw)) return null
        return SiteClient.resolveUrl(baseUrl, raw)
    }

    private fun isPlaceholderCover(src: String): Boolean {
        val lower = src.lowercase()
        return lower.contains("jipin-default") ||
            lower.contains("nocover") ||
            lower.contains("nopic")
    }

    fun extractRawBookId(href: String): String? {
        val path = extractPath(href) ?: return null
        if (path.contains(".html", ignoreCase = true) ||
            path.startsWith("/shuku/", ignoreCase = true) ||
            path.startsWith("/fenlei/", ignoreCase = true) ||
            path.startsWith("/author", ignoreCase = true)
        ) {
            return null
        }
        val match = Regex("^/?(\\d+)/(\\d+)(?:_\\d+)?/?$").find(path) ?: return null
        return match.groupValues[2]
    }

    fun extractRawChapterId(href: String): String? {
        val path = extractPath(href) ?: return null
        if (path.startsWith("/shuku/", ignoreCase = true) ||
            path.startsWith("/fenlei/", ignoreCase = true)
        ) {
            return null
        }
        Regex("^/?\\d+/\\d+/(\\d+)(?:_\\d+)?\\.html$", RegexOption.IGNORE_CASE).find(path)?.let {
            return it.groupValues[1]
        }
        Regex("^(\\d+)(?:_\\d+)?\\.html$", RegexOption.IGNORE_CASE).find(path.trimStart('/'))?.let {
            return it.groupValues[1]
        }
        return null
    }

    fun extractChapterSubPageNo(href: String): Int? {
        val path = extractPath(href) ?: return null
        return Regex("_(\\d+)\\.html$", RegexOption.IGNORE_CASE).find(path)?.groupValues?.getOrNull(1)?.toIntOrNull()
    }

    private fun extractPath(href: String): String? {
        val trimmed = href.trim()
        if (trimmed.isEmpty() || trimmed == "#" || trimmed.startsWith("javascript:", ignoreCase = true)) {
            return null
        }
        val pathOnly = if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
            runCatching { URI(trimmed).path }.getOrNull() ?: return null
        } else {
            trimmed.substringBefore('?').substringBefore('#')
        }
        return pathOnly
    }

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

    private fun isNoiseLine(line: String): Boolean {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return true
        return NOISE_LINE_PATTERNS.any { it.matches(trimmed) }
    }

    private fun extractHost(url: String): String {
        return url.removePrefix("https://")
            .removePrefix("http://")
            .substringBefore("/")
            .substringBefore(":")
    }
}
