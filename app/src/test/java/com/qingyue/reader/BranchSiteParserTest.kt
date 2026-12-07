package com.qingyue.reader

import com.qingyue.reader.data.model.ParagraphToken
import com.qingyue.reader.data.model.SiteSourceKind
import com.qingyue.reader.data.model.SourceIds
import com.qingyue.reader.data.remote.BranchSiteParser
import com.qingyue.reader.data.remote.SiteClient
import com.qingyue.reader.data.repository.BookRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BranchSiteParserTest {

    private val baseUrl = "https://primary.example.com"

    @Test
    fun sourceIds_encodeDecodeAndBucketRoutesWork() {
        val encodedBook = SourceIds.encodePrimaryBookId("59208")
        assertEquals("b1_59208", encodedBook)
        assertEquals(SiteSourceKind.PRIMARY_BRANCH, SourceIds.kindOf(encodedBook))
        assertEquals("59208", SourceIds.decodeRawBookId(encodedBook))
        assertEquals("59", SourceIds.bucketOf("59208"))
        assertEquals("/59/59208/", SourceIds.primaryBookPath("59208", 1))
        assertEquals("/59/59208_2/", SourceIds.primaryBookPath("59208", 2))

        val encodedChapter = SourceIds.encodePrimaryChapterId("59208", "13408")
        assertEquals("b1_59208_13408", encodedChapter)
        assertEquals(SiteSourceKind.PRIMARY_BRANCH, SourceIds.kindOf(encodedChapter))
        assertEquals("59208" to "13408", SourceIds.decodePrimaryChapterId(encodedChapter))
        assertEquals("/59/59208/13408.html", SourceIds.primaryChapterPath("59208", "13408"))

        assertEquals(SiteSourceKind.BACKUP_LEGACY, SourceIds.kindOf("12345"))
        assertNull(SourceIds.decodePrimaryChapterId("12345"))
    }

    @Test
    fun parseHome_extractsBannersHotRanksAndUpdates() {
        val html = """
            <html>
            <head><meta http-equiv="Content-Type" content="application/xhtml+xml; charset=gbk"></head>
            <body>
            <div class="container">
              <div class="mod block column-list">
                <div class="bd">
                  <ul class="list">
                    <li>
                      <a href="/5/5593/"><img src="/images/jipin-default.jpg"></a>
                      <p class="name"><a href="/5/5593/">星辰远航</a></p>
                    </li>
                    <li>
                      <a href="/12/12001/"><img src="/cover/12001.jpg"></a>
                      <p class="name"><a href="/12/12001/">长安诗集</a></p>
                    </li>
                  </ul>
                </div>
              </div>
              <div class="mod block recommend">
                <div class="hd"><h4>热门推荐</h4></div>
                <div class="bd">
                  <ul class="list">
                    <li class="column-2">
                      <div class="left"><a href="/0/338/"><img src="/images/jipin-default.jpg"></a></div>
                      <div class="right">
                        <h4><a href="/0/338/">山海游记</a><span>[林青]</span></h4>
                        <p class="summary">记录山川风物的散文集。</p>
                      </div>
                    </li>
                    <li><a href="/2/2001/"><span>[都市言情]</span>春风吹又生</a><span>[陈墨]</span></li>
                    <li><a href="/shuku/0-monthvisit-0-1.html">更多热门</a></li>
                  </ul>
                </div>
              </div>
              <div class="mod block">
                <div class="hd"><h4>新书推荐</h4><a href="/shuku/0-postdate-0-1.html">更多</a></div>
                <div class="bd">
                  <div class="column-list">
                    <ul class="list">
                      <li>
                        <a href="/59/59208/"><img src="/images/jipin-default.jpg"></a>
                        <p class="name"><a href="/59/59208/">云海漫笔</a></p>
                      </li>
                      <li>
                        <a href="/14/14002/"><img src="/cover/14002.jpg"></a>
                        <p class="name"><a href="/14/14002/">秋水长天</a></p>
                      </li>
                    </ul>
                  </div>
                  <div class="recommend">
                    <ul class="list">
                      <li class="column-2">
                        <div class="left"><a href="/15/15003/"><img src="/cover/15003.jpg"></a></div>
                        <div class="right">
                          <h4><a href="/15/15003/">江南夜雨</a><span>[苏白]</span></h4>
                          <p class="summary">烟雨江南的温和故事。</p>
                        </div>
                      </li>
                      <li><a href="/16/16004/"><span>[仙侠武侠]</span>青峰剑录</a><span>[陆羽]</span></li>
                      <li><a href="/shuku/0-postdate-0-1.html">更多新书</a></li>
                    </ul>
                  </div>
                </div>
              </div>
              <div class="mod block rank-switch">
                <div class="hd tab-switch">
                  <span class="item" index="0">点击榜</span>
                  <span class="item" index="1">推荐榜</span>
                </div>
                <div class="bd">
                  <ul>
                    <li><span class="count">1</span><a href="/59/59208/">云海漫笔</a><dt>[周明]</dt></li>
                  </ul>
                  <ul>
                    <li><span class="count">1</span><a href="/0/338/">山海游记</a><dt>[林青]</dt></li>
                  </ul>
                </div>
              </div>
              <div class="mod block book-all-list">
                <div class="bd">
                  <ul>
                    <li>
                      <a class="name" href="/59/59208/">云海漫笔</a><span>连载中</span>
                      <p class="update"><a href="/59/59208/13408.html">第一章 清晨薄雾</a></p>
                      <p class="info"><a class="author" href="/author.php?author=abc">周明</a><span class="words">字数：120000</span></p>
                      <p class="info">更新：2026-12-07</p>
                    </li>
                  </ul>
                </div>
              </div>
            </div>
            </body>
            </html>
        """.trimIndent()

        val home = BranchSiteParser.parseHome(html, baseUrl)
        assertEquals(2, home.featuredBanners.size)
        assertNull(home.featuredBanners[0].coverUrl) // placeholder filtered
        assertEquals("https://primary.example.com/cover/12001.jpg", home.featuredBanners[1].coverUrl)
        assertEquals("b1_5593", home.featuredBanners[0].bookId)

        assertEquals("山海游记", home.hotFeatured?.title)
        assertEquals("b1_338", home.hotFeatured?.bookId)
        assertEquals(2, home.hotList.size)
        assertEquals("b1_338", home.hotList[0].bookId)
        assertEquals("山海游记", home.hotList[0].title)
        assertEquals("林青", home.hotList[0].author)
        assertEquals("b1_2001", home.hotList[1].bookId)
        assertEquals("春风吹又生", home.hotList[1].title)

        assertEquals(4, home.newBooks.size)
        assertEquals("b1_59208", home.newBooks[0].bookId)
        assertEquals("云海漫笔", home.newBooks[0].title)
        assertEquals("周明", home.newBooks[0].author) // cross-section enriched from rank/recentUpdates
        assertEquals("b1_14002", home.newBooks[1].bookId)
        assertEquals("", home.newBooks[1].author)
        assertEquals("b1_15003", home.newBooks[2].bookId)
        assertEquals("江南夜雨", home.newBooks[2].title)
        assertEquals("苏白", home.newBooks[2].author)
        assertEquals("b1_16004", home.newBooks[3].bookId)
        assertEquals("青峰剑录", home.newBooks[3].title)
        assertEquals("陆羽", home.newBooks[3].author)
        assertEquals("仙侠武侠", home.newBooks[3].category)

        assertEquals(2, home.rankBoards.first().tabs.size)
        assertEquals("b1_59208", home.rankBoards.first().tabs[0].items[0].bookId)

        assertEquals(1, home.recentUpdates.size)
        val updated = home.recentUpdates[0]
        assertEquals("b1_59208", updated.bookId)
        assertEquals("b1_59208_13408", updated.latestChapterId)
        assertEquals("周明", updated.author)
        assertEquals("120000", updated.wordCount)
        assertEquals("2026-12-07", updated.updatedAt)
    }

    @Test
    fun parseShukuAndSearch_extractItemsAndPagination() {
        val shukuHtml = """
            <div class="mod book-all-list">
              <div class="hd"><h2>小说书库</h2></div>
              <div class="bd"><ul>
                <li><div class="right">
                  <a class="name" href="/59/59208/">云海漫笔</a><span>连载</span>
                  <p class="update"><a href="/59/59208/13408.html">第一章 清晨</a></p>
                  <p class="info"><a class="author" href="/author/zhouming">周明</a><span class="words">字数：85000</span></p>
                </div></li>
              </ul></div>
            </div>
            <div class="mod page"><div class="pagelistbox">
              <a class="indexPage" href="/shuku/0-lastupdate-0-1.html">首页</a>
              <a class="nextPage" href="/shuku/0-lastupdate-0-2.html">下页</a>
              <a class="endPage" href="/shuku/0-lastupdate-0-25.html">尾页</a>
              <a href="#">(第1/25页)当前20条/页</a>
            </div></div>
        """.trimIndent()

        val shuku = BranchSiteParser.parseShuku(shukuHtml, baseUrl, 1)
        assertEquals(1, shuku.books.size)
        assertEquals(1, shuku.currentPage)
        assertEquals(25, shuku.totalPages)
        assertEquals("https://primary.example.com/shuku/0-lastupdate-0-2.html", shuku.nextPageUrl)

        val searchHtml = """
            <div class="mod book-all-list"><div class="bd"><ul>
              <li class="column-2"><div class="right">
                <a class="name" href="/12/12001/">长安诗集</a><span></span>
                <p class="update"><a href="/12/12001/901.html">第二章 暮色</a></p>
                <p class="info">作者：陈墨<span class="words">字数：43000</span></p>
              </div></li>
            </ul></div></div>
            <div class="pagelistbox">
              <a class="nextPage" href="javascript:searchpage('长安','xiaye','1','56');">下页</a>
              <a href="#">(第1/56页)当前30条/页</a>
            </div>
        """.trimIndent()

        val search = BranchSiteParser.parseSearch(searchHtml, baseUrl, 1)
        assertEquals(1, search.books.size)
        assertEquals("b1_12001", search.books[0].bookId)
        assertEquals("陈墨", search.books[0].author)
        assertEquals("43000", search.books[0].wordCount)
        assertEquals(56, search.totalPages)
        assertNull(search.nextPageUrl)
    }

    @Test
    fun parseBookDetail_extractsChaptersTocPaginationAndRelated() {
        val detailHtml = """
            <div class="mod detail">
              <div class="bd column-2">
                <div class="left"></div>
                <div class="right">
                  <h1>云海漫笔</h1>
                  <p class="info">作者：周明 类型：都市言情 字数：120000 人气：9980</p>
                  <span class="status is-serialize">连载中..</span>
                </div>
              </div>
              <div class="ft"><a class="read start" href="13408.html">开始阅读</a></div>
            </div>
            <div class="mod book-intro"><div class="bd">这是一部平静的旅途随笔。</div></div>
            <div class="mod block update chapter-list">
              <div class="hd"><h4>云海漫笔最新章节</h4></div>
              <div class="bd"><ul class="list"><li><a href="/59/59208/13499.html">第二十章 归途</a></li></ul></div>
            </div>
            <div class="mod block update chapter-list">
              <div class="hd"><h4>云海漫笔章节列表</h4></div>
              <div class="bd"><ul class="list">
                <li><a href="/59/59208/13408.html">第一章 清晨</a></li>
                <li><a href="/59/59208/13409.html">第二章 正午</a></li>
              </ul></div>
            </div>
            <div class="mod page"><div class="pagelistbox"><div class="page">
              <a class="nextPage" href="/59/59208_2/">下页</a>
              <a href="#">(第1/3页)当前20条/页</a>
            </div></div></div>
            <div class="mod block column-list">
              <div class="hd"><h4>类似云海漫笔的小说推荐</h4></div>
              <div class="bd"><ul class="list">
                <li><a href="/5/5593/"><img src="/images/jipin-default.jpg"></a><p class="name"><a href="/5/5593/">星辰远航</a></p></li>
              </ul></div>
            </div>
        """.trimIndent()

        val detail = BranchSiteParser.parseBookDetail(detailHtml, baseUrl, "b1_59208", 1)
        assertEquals("云海漫笔", detail.title)
        assertEquals("周明", detail.author)
        assertEquals("都市言情", detail.category)
        assertTrue(detail.isSerialized)
        assertEquals("b1_59208_13408", detail.firstChapterId)
        assertEquals(2, detail.chapters.size)
        assertEquals("b1_59208_13409", detail.chapters[1].chapterId)
        assertEquals(3, detail.totalPages)
        assertEquals("https://primary.example.com/59/59208_2/", detail.nextPageUrl)
        assertEquals(1, detail.relatedBooks.size)
        assertEquals("b1_5593", detail.relatedBooks[0].bookId)
    }

    @Test
    fun parseChapterPage_splitsNbspParagraphsPreservesInlineImagesAndSubPages() {
        val chapterHtml = """
            <div class="mod mod-back breadcrumb"><div class="bd"><a href="/">首页</a><a href="/59/59208/">云海漫笔</a></div></div>
            <div class="page-title">第一章 清晨薄雾</div>
            <div id="ChapterView" class="mod mod-page">
              <div class="bd">
                <div class="page-content font-large">
                  <p>&nbsp;&nbsp;&nbsp;&nbsp;清晨的微风拂过山坡，远处的灯塔<img src="/toimg/data/1234567890.png" alt="">亮了起来。&nbsp;&nbsp;&nbsp;&nbsp;第二段从这里稳稳开始，文字顺滑连贯。</p>
                  <center class="chapterPages">
                    <a class="curr" href="13408.html">1</a>
                    <a href="13408_2.html">2</a>
                    <a href="13408_3.html">3</a>
                  </center>
                </div>
              </div>
            </div>
            <div class="mod page-control"><div class="bd">
              <a class="prev" href="/59/59208/">目录</a>
              <a class="next" href="/59/59208/13409.html">下一章</a>
            </div></div>
        """.trimIndent()

        val page = BranchSiteParser.parseChapterPage(chapterHtml, baseUrl, "b1_59208", "b1_59208_13408")
        assertEquals("第一章 清晨薄雾", page.title)
        assertEquals("云海漫笔", page.bookTitle)
        assertNull(page.prevChapterId)
        assertEquals("b1_59208_13409", page.nextChapterId)
        assertEquals(
            listOf(
                "https://primary.example.com/59/59208/13408_2.html",
                "https://primary.example.com/59/59208/13408_3.html"
            ),
            page.remainingPageUrls
        )
        assertEquals(2, page.paragraphs.size)
        assertEquals(3, page.paragraphs[0].tokens.size)
        val img = page.paragraphs[0].tokens[1] as ParagraphToken.InlineImage
        assertEquals("https://primary.example.com/toimg/data/1234567890.png", img.url)
        assertEquals("第二段从这里稳稳开始，文字顺滑连贯。", page.paragraphs[1].plainText())
    }

    @Test
    fun siteClient_detectsCloudflareChallengePages() {
        assertTrue(
            SiteClient.isCloudflareChallengeHtml(
                statusCode = 403,
                cfMitigated = "challenge",
                server = "cloudflare",
                html = "<html><title>Just a moment...</title></html>"
            )
        )
        assertTrue(
            SiteClient.isCloudflareChallengeHtml(
                statusCode = 200,
                cfMitigated = null,
                server = "cloudflare",
                html = "<html><title>Just a moment...</title><div class=\"cf-turnstile\"></div></html>"
            )
        )
        assertFalse(
            SiteClient.isCloudflareChallengeHtml(
                statusCode = 200,
                cfMitigated = null,
                server = "cloudflare",
                html = "<html><title>Normal Book Page</title><body><p>Hello world</p></body></html>"
            )
        )
    }

    @Test
    fun siteClient_sanitizesWebViewUserAgent() {
        val raw = "  Mozilla/5.0 (Linux; Android 14; Pixel 8 Build/UQ1A.240205.004; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/146.0.7680.119 Mobile Safari/537.36  "
        val cleaned = SiteClient.sanitizeWebViewUserAgent(raw)
        assertEquals(raw.trim(), cleaned)
        assertEquals(SiteClient.DEFAULT_MOBILE_UA, SiteClient.sanitizeWebViewUserAgent("   "))
    }

    @Test
    fun parseSearch_extractSearchNoticeDetectsTooShortAndRateLimit() {
        val shortHtml = "<html><body><div class=\"mod book-all-list\"><div class=\"bd\">搜索无结果或未搜索词长度小于3</div></div></body></html>"
        assertEquals(
            "搜索关键词过短，请至少输入 2 个汉字或 3 个字符",
            BranchSiteParser.extractSearchNotice(shortHtml)
        )

        val rateHtml = "<html><body><div class=\"tips\">搜索间隔不能小于10秒，请稍后再试。</div></body></html>"
        assertEquals(
            "搜索间隔不能小于10秒，请稍后再试",
            BranchSiteParser.extractSearchNotice(rateHtml)
        )

        val normalHtml = "<div class=\"mod book-all-list\"><div class=\"bd\"><ul><li><a class=\"name\" href=\"/5/5593/\">星辰远航</a></li></ul></div></div>"
        assertNull(BranchSiteParser.extractSearchNotice(normalHtml))
    }

    @Test
    fun buildAuthorKey_normalizesNameAndIsolatesSources() {
        val primaryA = BookRepository.buildAuthorKey(SiteSourceKind.PRIMARY_BRANCH, null, "  Alice  ")
        val primaryB = BookRepository.buildAuthorKey(SiteSourceKind.PRIMARY_BRANCH, " ", "alice")
        assertEquals("primary|name:alice", primaryA)
        assertEquals(primaryA, primaryB)

        val backupById = BookRepository.buildAuthorKey(SiteSourceKind.BACKUP_LEGACY, " 42 ", "Alice")
        val backupByName = BookRepository.buildAuthorKey(SiteSourceKind.BACKUP_LEGACY, null, "Alice")
        assertEquals("backup|id:42", backupById)
        assertNotEquals(primaryA, backupByName)
        assertNotEquals(backupById, backupByName)
    }
}
