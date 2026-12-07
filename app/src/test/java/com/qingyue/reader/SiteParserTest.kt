package com.qingyue.reader

import com.qingyue.reader.data.local.ParagraphSerializer
import com.qingyue.reader.data.model.ChapterParagraph
import com.qingyue.reader.data.model.ParagraphToken
import com.qingyue.reader.data.remote.SiteParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SiteParserTest {

    private val baseUrl = "https://mirror-a.example.com"

    @Test
    fun parseHome_extractsHotRecentUpdatesAndRanks() {
        val html = """
            <html><body>
              <div class="container">
                <div class="mod block column-list">
                  <div class="bd"><ul class="list">
                    <li><a href="/wap.php?action=list&id=101"><img src="/images/jipin-default.jpg"/></a><div class="name"><a href="/wap.php?action=list&id=101">风月卷</a></div></li>
                  </ul></div>
                </div>
                <div class="mod block recommend">
                  <div class="hd"><h4>热门推荐</h4></div>
                  <div class="bd"><ul class="list">
                    <li class="column-2">
                      <div class="left"><a href="/wap.php?action=list&id=202"><img src="/images/jipin-default.jpg"/></a></div>
                      <div class="right"><h4><a href="/wap.php?action=list&id=202">长安夜话</a><span>[墨客]</span></h4><div class="summary">盛唐长安的短篇故事。</div></div>
                    </li>
                    <li><a href="/wap.php?action=list&id=203"><span>[都市]</span>旧梦重温</a><span>[南山]</span></li>
                    <li><a href="/wap.php?action=shuku&order=2">更多...</a></li>
                  </ul></div>
                </div>
                <div class="mod block">
                  <div class="hd"><h4>新书推荐</h4></div>
                  <div class="bd">
                    <div class="column-list"><ul class="list">
                      <li><a href="/wap.php?action=list&id=401"><img src="/images/jipin-default.jpg"/></a><div class="name"><a href="/wap.php?action=list&id=401">冬日短篇</a></div></li>
                      <li><a href="/wap.php?action=list&id=502"><img src="/cover/502.jpg"/></a><div class="name"><a href="/wap.php?action=list&id=502">春水微澜</a></div></li>
                    </ul></div>
                    <div class="recommend"><ul class="list">
                      <li class="column-2">
                        <div class="left"><a href="/wap.php?action=list&id=503"><img src="/cover/503.jpg"/></a></div>
                        <div class="right"><h4><a href="/wap.php?action=list&id=503">江畔长歌</a><span>[谢安]</span></h4><div class="summary">江南书院的旧日故事。</div></div>
                      </li>
                      <li><a href="/wap.php?action=list&id=504"><span>[玄幻]</span>星河问道</a><span>[陆离]</span></li>
                      <li><a href="/book/rate_2.html">更多热门</a></li>
                    </ul></div>
                  </div>
                </div>
                <div class="mod block rank-switch p1">
                  <div class="hd tab-switch"><span class="item">点击榜</span><span class="item">推荐榜</span></div>
                  <div class="bd">
                    <ul class="list"><li class="t"><span class="count">1</span><a href="/wap.php?action=list&id=301">榜首传</a><dt>[风行]</dt></li></ul>
                    <ul class="list"><li class="t"><span class="count">1</span><a href="/wap.php?action=list&id=302">推荐榜首</a><dt>[云起]</dt></li></ul>
                  </div>
                </div>
                <div class="mod block book-all-list">
                  <div class="bd"><ul>
                    <li class="column-2"><div class="right">
                      <a class="name" href="/wap.php?action=list&id=401">冬日短篇</a><span>2026-12-06</span>
                      <p class="update"><a href="/wap.php?action=article&id=9001">第5章 尾声</a></p>
                      <p class="info"><a class="author" href="/wap.php?action=list&type=zuozhe&id=88">林深</a><span class="words">字数：35000</span></p>
                    </div></li>
                  </ul></div>
                </div>
              </div>
            </body></html>
        """.trimIndent()

        val data = SiteParser.parseHome(html, baseUrl)
        assertEquals(1, data.featuredBanners.size)
        assertEquals("风月卷", data.featuredBanners[0].title)
        assertEquals("长安夜话", data.hotFeatured?.title)
        assertEquals("墨客", data.hotFeatured?.author)
        assertEquals(2, data.hotList.size)
        assertEquals("202", data.hotList[0].bookId)
        assertEquals("长安夜话", data.hotList[0].title)
        assertEquals("墨客", data.hotList[0].author)
        assertEquals("203", data.hotList[1].bookId)
        assertEquals("旧梦重温", data.hotList[1].title)
        assertEquals("都市", data.hotList[1].category)
        assertEquals(4, data.newBooks.size)
        assertEquals("401", data.newBooks[0].bookId)
        assertEquals("冬日短篇", data.newBooks[0].title)
        assertEquals("林深", data.newBooks[0].author)
        assertEquals("502", data.newBooks[1].bookId)
        assertEquals("春水微澜", data.newBooks[1].title)
        assertEquals("503", data.newBooks[2].bookId)
        assertEquals("江畔长歌", data.newBooks[2].title)
        assertEquals("谢安", data.newBooks[2].author)
        assertEquals("504", data.newBooks[3].bookId)
        assertEquals("星河问道", data.newBooks[3].title)
        assertEquals("陆离", data.newBooks[3].author)
        assertEquals("玄幻", data.newBooks[3].category)
        assertEquals(1, data.rankBoards.size)
        assertEquals(2, data.rankBoards[0].tabs.size)
        assertEquals("冬日短篇", data.recentUpdates[0].title)
        assertEquals("35000", data.recentUpdates[0].wordCount)
        assertEquals("9001", data.recentUpdates[0].latestChapterId)
    }

    @Test
    fun parseSearch_handlesPlainTextAuthorAndPagelistbox() {
        val html = """
            <html><body>
              <h1 class="page-title">都市搜索结果</h1>
              <div class="mod block book-all-list"><div class="bd"><ul>
                <li class="column-2"><div class="right">
                  <a class="name" href="/wap.php?action=list&id=26601">都市往事</a>
                  <span style="float:right">连载中</span>
                  <p class="update"><a href="/wap.php?action=article&id=805750">第12章</a></p>
                  <p class="info">作者：江海客 <span class="words">字数：144379</span></p>
                </div></li>
              </ul></div></div>
              <ul class="txt-list txt-list-row5"><div class="pagelistbox">
                <span>共 3 页/60条记录</span>
                <strong>1</strong>
                <a href="/wap.php?action=search&type=top&wd=%B6%BC%CA%D0&pageno=2">2</a>
                <a class="endPage" href="/wap.php?action=search&type=top&wd=%B6%BC%CA%D0&pageno=3">末页</a>
              </div></ul>
            </body></html>
        """.trimIndent()

        val paged = SiteParser.parseSearch(html, baseUrl, 1)
        assertEquals(1, paged.books.size)
        assertEquals("都市往事", paged.books[0].title)
        assertEquals("江海客", paged.books[0].author)
        assertEquals("144379", paged.books[0].wordCount)
        assertEquals("连载中", paged.books[0].status)
        assertEquals(3, paged.totalPages)
        assertEquals("https://mirror-a.example.com/wap.php?action=search&type=top&wd=%B6%BC%CA%D0&pageno=2", paged.nextPageUrl)
    }

    @Test
    fun parseBookDetail_extractsMetadataAndPaginatedChapters() {
        val html = """
            <html><body>
              <div class="mod detail">
                <div class="bd column-2">
                  <div class="left"><img src="/images/jipin-default.jpg"/></div>
                  <div class="right">
                    <h1>夜雨微凉</h1>
                    <span class="status is-serialize">连载中</span>
                    <p class="info">作者：清风 类型：都市 字数：88000 人气：1200</p>
                  </div>
                </div>
                <div class="ft"><a class="read start" href="/wap.php?action=article&id=501&tid=999">开始阅读</a></div>
              </div>
              <div class="mod book-intro"><div class="bd">一部短篇小说合集。</div></div>
              <div class="mod block update chapter-list"><div class="bd"><ul class="list">
                <li><a href="/wap.php?action=article&id=503">第3章 终</a> 12-06</li>
              </ul></div></div>
              <div class="mod block update chapter-list"><div class="bd"><ul class="list">
                <li><a href="/wap.php?action=article&id=501">第1章 初遇</a> 12-04</li>
                <li><a href="/wap.php?action=article&id=502">第2章 重逢</a> 12-05</li>
              </ul></div></div>
              <div class="mod page"><span>共 2 页/35条记录</span><div class="pagelistbox">
                <strong>1</strong>
                <a class="nextPage" href="/wap.php?action=list&id=999&pageno=2">下页</a>
              </div></div>
            </body></html>
        """.trimIndent()

        val detail = SiteParser.parseBookDetail(html, baseUrl, "999", 1)
        assertEquals("夜雨微凉", detail.title)
        assertEquals("清风", detail.author)
        assertEquals("都市", detail.category)
        assertEquals("88000", detail.wordCount)
        assertTrue(detail.isSerialized)
        assertEquals("501", detail.firstChapterId)
        assertEquals(2, detail.chapters.size)
        assertEquals("12-06", detail.updatedAt)
        assertEquals(2, detail.totalPages)
        assertEquals("https://mirror-a.example.com/wap.php?action=list&id=999&pageno=2", detail.nextPageUrl)
    }

    @Test
    fun parseChapterPage_filtersAdsExtractsFenyeAndPreservesInlineSensitiveImages() {
        val html = """
            <html><body>
              <div class="mod mod-back"><div class="bd">
                <a href="/">首页</a><a href="/wap.php?action=list&id=999">夜雨微凉章节目录</a>
              </div></div>
              <h1 class="page-title">第1章 初遇</h1>
              <div id="ChapterView" class="mod mod-page"><div class="bd"><div class="page-content">
                <p id="announceinfo">最新地址请记住发布页</p>
                <p style="color:blue">蓝色下载提示</p>
                <div id="nr1">
                  <p>窗外细雨绵绵，他轻轻推开那扇木门。</p>
                  <p>空气中弥漫着淡淡的<img src="/toimg/data/word_12.png" width="18" height="18"/>气息，让人心神微颤。</p>
                  <p><a href="https://external-ad.example/go"><img src="https://external-ad.example/banner.jpg"/></a></p>
                  <font color="blue">本章未完，点击[ 数字分页 ]继续阅读--&gt;&gt;</font>
                  <center class="chapterPages">
                    <span class="curr">【1】</span>
                    <a href="/wap.php?action=article&id=501&fenye=2">【2】</a>
                    <a href="/wap.php?action=article&id=501&fenye=3">【3】</a>
                  </center>
                </div>
                最新章节请访问https://mirror-a.example.com
                <div class="slide-ad"><div id="ad">广告文字</div></div>
                <div class="tuijian">推荐阅读</div>
              </div></div></div>
              <div class="mod page-control"><div class="bd">
                <a class="prev" href="#">没有了</a>
                <a class="next" href="/wap.php?action=article&id=502">下一章</a>
              </div></div>
            </body></html>
        """.trimIndent()

        val page = SiteParser.parseChapterPage(html, baseUrl, "501")
        assertEquals("999", page.bookId)
        assertEquals("夜雨微凉", page.bookTitle)
        assertNull(page.prevChapterId)
        assertEquals("502", page.nextChapterId)
        assertEquals(
            listOf(
                "https://mirror-a.example.com/wap.php?action=article&id=501&fenye=2",
                "https://mirror-a.example.com/wap.php?action=article&id=501&fenye=3"
            ),
            page.remainingPageUrls
        )

        // Ads, announcement, external ad banner image, and pagination hints must be stripped
        assertEquals(2, page.paragraphs.size)
        assertEquals("窗外细雨绵绵，他轻轻推开那扇木门。", page.paragraphs[0].plainText())

        // Second paragraph must preserve [Text, InlineImage, Text] order
        val mixed = page.paragraphs[1]
        assertFalse(mixed.isPlainText)
        assertEquals(3, mixed.tokens.size)
        assertEquals(ParagraphToken.Text("空气中弥漫着淡淡的"), mixed.tokens[0])
        val img = mixed.tokens[1] as ParagraphToken.InlineImage
        assertEquals("https://mirror-a.example.com/toimg/data/word_12.png", img.url)
        assertEquals(18, img.widthHint)
        assertEquals(18, img.heightHint)
        assertEquals(ParagraphToken.Text("气息，让人心神微颤。"), mixed.tokens[2])
    }

    @Test
    fun paragraphSerializer_roundTripPreservesInlineImages() {
        val original = listOf(
            ChapterParagraph(listOf(ParagraphToken.Text("第一段纯文本。"))),
            ChapterParagraph(
                listOf(
                    ParagraphToken.Text("包含"),
                    ParagraphToken.InlineImage("https://mirror-a.example.com/toimg/1.png", "字", 20, 20),
                    ParagraphToken.Text("的段落。")
                )
            )
        )
        val encoded = ParagraphSerializer.serialize(original)
        val decoded = ParagraphSerializer.deserialize(encoded)
        assertNotNull(decoded)
        assertEquals(original, decoded)
    }

    @Test
    fun parseReleasePageMirrors_parsesAvailableAndUnavailableEntries() {
        val html = """
            <html><body>
              <ul class="link-list">
                <li class="link-item"><a href="https://mirror-a.example.com">mirror-a.example.com</a><span class="status unavailable">不可用</span></li>
                <li class="link-item"><a href="https://mirror-b.example.com">mirror-b.example.com</a><span class="status available">可用</span></li>
                <li class="link-item"><a href="https://mirror-c.example.com">mirror-c.example.com</a><span class="status available">可用</span></li>
              </ul>
            </body></html>
        """.trimIndent()

        val mirrors = SiteParser.parseReleasePageMirrors(html)
        assertEquals(3, mirrors.size)
        assertTrue(mirrors[0].isAvailable)
        assertEquals("https://mirror-b.example.com", mirrors[0].url)
        assertFalse(mirrors.last().isAvailable)
        assertEquals("https://mirror-a.example.com", mirrors.last().url)
    }

    @Test
    fun parsePseudoStaticMirror_handlesListViewAndPaginationRoutes() {
        val mirrorBase = "https://mirror-b.example.com"
        val detailHtml = """
            <html><body>
              <div class="mod detail">
                <div class="bd column-2">
                  <div class="left"><img src="/images/jipin-default.jpg"/></div>
                  <div class="right">
                    <h1>都市浮生</h1>
                    <span class="status is-serialize">连载中</span>
                    <p class="info">作者：<a href="/writer/12.html">青衫</a> 类型：都市 字数：62000 人气：999</p>
                  </div>
                </div>
                <div class="ft"><a class="read start" href="/view/20569_start.html">开始阅读</a></div>
              </div>
              <div class="mod book-intro"><div class="bd">简介内容。</div></div>
              <div class="mod block update chapter-list"><div class="bd"><ul class="list">
                <li><a href="/view/769755.html">第4章</a> 12-06</li>
              </ul></div></div>
              <div class="mod block update chapter-list"><div class="bd"><ul class="list">
                <li><a href="/view/769752.html">第1章</a> 12-01</li>
                <li><a href="/view/769753.html">第2章</a> 12-02</li>
              </ul></div></div>
              <div class="mod page"><div class="pagelistbox">
                <span>共 2 页/35条记录</span>
                <strong>1</strong>
                <a class="nextPage" href="/list/20569_195_2.html">下页</a>
              </div></div>
            </body></html>
        """.trimIndent()

        val detail = SiteParser.parseBookDetail(detailHtml, mirrorBase, "20569", 1)
        assertEquals("青衫", detail.author)
        assertEquals("12", detail.authorId)
        assertEquals("769752", detail.firstChapterId) // must ignore 20569_start.html and pick 1st chapter
        assertEquals(2, detail.totalPages)
        assertEquals("https://mirror-b.example.com/list/20569_195_2.html", detail.nextPageUrl)

        val chapterHtml = """
            <html><body>
              <div class="mod mod-back"><div class="bd">
                <a href="/">首页</a><a href="/list/20569.html">都市浮生章节目录</a>
              </div></div>
              <h1 class="page-title">第1章</h1>
              <div id="ChapterView"><div class="page-content"><div id="nr1">
                <p>第一段<img src="/toimg/a.png"/>内容。</p>
                <center class="chapterPages">
                  <span class="curr">【1】</span>
                  <a href="/view/769752_2.html">【2】</a>
                </center>
              </div></div></div>
              <div class="mod page-control"><div class="bd">
                <a class="prev" href="#">没有了</a>
                <a class="next" href="/view/769753.html">下一章</a>
              </div></div>
            </body></html>
        """.trimIndent()

        val ch = SiteParser.parseChapterPage(chapterHtml, mirrorBase, "769752")
        assertEquals("20569", ch.bookId)
        assertEquals("769753", ch.nextChapterId)
        assertEquals(listOf("https://mirror-b.example.com/view/769752_2.html"), ch.remainingPageUrls)
        assertEquals(1, ch.paragraphs.size)
        assertEquals(3, ch.paragraphs[0].tokens.size)
    }

    @Test
    fun parseAuthorBooks_andShukuPagination_extractsAllFields() {
        val mirrorBase = "https://mirror-b.example.com"
        val authorHtml = """
            <html><body>
              <h1 class="page-">林远山作品集</h1>
              <div class="mod block book-all-list"><div class="bd"><ul>
                <li class="column-2"><div class="right">
                  <a class="name" href="/list/26610.html">雪夜行歌</a><span>连载中</span>
                  <p class="update"><a href="/view/805900.html">第9章</a></p>
                  <p class="info"><a href="/writer/521.html">林远山</a><span class="words">字数：32243</span></p>
                </div></li>
                <li class="column-2"><div class="right">
                  <a class="name" href="/list/26100.html">旧作合集</a><span>完结</span>
                  <p class="update"><a href="/view/790100.html">第20章</a></p>
                  <p class="info"><a href="/writer/521.html">林远山</a><span class="words">字数：85000</span></p>
                </div></li>
              </ul></div></div>
            </body></html>
        """.trimIndent()

        val authorBooks = SiteParser.parseAuthorBooks(authorHtml, mirrorBase, "林远山")
        assertEquals("林远山作品集", authorBooks.title)
        assertEquals(2, authorBooks.books.size)
        assertEquals("521", authorBooks.books[0].authorId)

        val shukuHtml = """
            <html><body>
              <div class="mod block book-all-list"><div class="bd"><ul>
                <li class="column-2"><div class="right">
                  <a class="name" href="/list/101.html">书一</a><span>2026-12-06</span>
                  <p class="update"><a href="/view/1001.html">第1章</a></p>
                  <p class="info"><a href="/writer/10.html">作者甲</a><span class="words">字数：10000</span></p>
                </div></li>
              </ul></div></div>
              <div class="mod page"><div class="pagelistbox">
                <a class="indexPage" href="/book/17501_1.html">首页</a>
                <a href="/book/17501_1.html">上页</a>
                <strong>2</strong>
                <a class="nextPage" href="/book/17501_3.html">下页</a>
                <a class="endPage" href="/book/17501_584.html">末页</a>
                <select name="pagelist">
                  <option value="/book/17501_1.html">1</option>
                  <option value="/book/17501_2.html" selected>2</option>
                  <option value="/book/17501_3.html">3</option>
                </select>
              </div></div>
            </body></html>
        """.trimIndent()

        val shukuPage2 = SiteParser.parseShuku(shukuHtml, mirrorBase, 2)
        assertEquals(584, shukuPage2.totalPages)
        assertEquals("https://mirror-b.example.com/book/17501_1.html", shukuPage2.prevPageUrl)
        assertEquals("https://mirror-b.example.com/book/17501_3.html", shukuPage2.nextPageUrl)
        assertEquals("https://mirror-b.example.com/book/17501_584.html", shukuPage2.pageUrls[584])
    }

    @Test
    fun parseChapterPage_reflowsSingleBrSoftWrapsAndDeduplicatesLeadingTitle() {
        val html = """
            <html><body>
              <h1 class="page-title">【幻灵幽火】 第10章 满座皆暗</h1>
              <div id="nr1">
                　　第十章 满座皆暗
                <br/>
                <br/>　　【幻灵幽火】 第10章 满座皆暗
                <br/>
                <br/>　　传音符到时人已在城门口。父亲很是欢喜，亲自驾车去接，回来时一家人在
                <br/>正堂聚齐，仿佛什么都没发生过。
                <br/>
                <br/>　　她进门先向母亲行礼，而后转向我，眼中带着关切：「小逸
                <br/>，这些时日可安好？我想与父亲说话方便些。
                <br/>」
              </div>
            </body></html>
        """.trimIndent()

        // First paragraph matches title after cleaning prefix? Wait: first line is 第十章 满座皆暗 vs title 第10章 满座皆暗,
        // so test exact deduplication with identical title line below as well
        val htmlExactDup = """
            <html><body>
              <h1 class="page-title">【雪夜行歌】 第1章 入城</h1>
              <div id="nr1">
                　　作者寄语：感谢读者一路支持
                <br/>
                <br/>　　第1章 入城
                <br/>
                <br/>　　传音符到时人已在城门口。父亲很是欢喜，亲自驾车去接，回来时一家人在
                <br/>正堂聚齐，仿佛什么都没发生过。
                <br/>
                <br/>　　她转向我，眼中带着关切：「小逸
                <br/>，这些时日可安好？我想与父亲说话方便些。
                <br/>」
              </div>
            </body></html>
        """.trimIndent()

        val parsed = SiteParser.parseChapterPage(htmlExactDup, baseUrl, "901")
        assertEquals(3, parsed.paragraphs.size)
        assertEquals("作者寄语：感谢读者一路支持", parsed.paragraphs[0].plainText())
        assertEquals(
            "传音符到时人已在城门口。父亲很是欢喜，亲自驾车去接，回来时一家人在正堂聚齐，仿佛什么都没发生过。",
            parsed.paragraphs[1].plainText()
        )
        assertEquals(
            "她转向我，眼中带着关切：「小逸，这些时日可安好？我想与父亲说话方便些。」",
            parsed.paragraphs[2].plainText()
        )
        assertEquals(3, SiteParser.parseChapterPage(html, baseUrl, "902").paragraphs.size)
    }

    @Test
    fun parseChapterPage_reflowsFixedWidthHardBreaksPreservesDialogueAndCleansDirtyTag() {
        val html = """
            <html><body>
              <h1 class="page-title">第11章</h1>
              <div id="nr1">
                P>&nbsp;&nbsp;&nbsp;&nbsp;书名：【海风书院旧事】第11章<br />
                <br />
                &nbsp;&nbsp;&nbsp;&nbsp;作者：沉舟客<br />
                <br />
                &nbsp;&nbsp;&nbsp;&nbsp;◆ 第11章<br />
                <br />
                &nbsp;&nbsp;&nbsp;&nbsp;林老师是我在北城上学时的语文老师。她<br />
                <br />
                &nbsp;&nbsp;&nbsp;&nbsp;那时三十岁左右，声音清朗。十分有气质<br />
                <br />
                &nbsp;&nbsp;&nbsp;&nbsp;，讲课条理分明，总能在黑板上写出工整<br />
                <br />
                &nbsp;&nbsp;&nbsp;&nbsp;的板书。每逢她的课，同学们都喜欢听她<br />
                <br />
                &nbsp;&nbsp;&nbsp;&nbsp;讲<br />
                <br />
                &nbsp;&nbsp;&nbsp;&nbsp;古诗词背后的风物典故，教室总是很安静。<br />
                <br />
                &nbsp;&nbsp;&nbsp;&nbsp;班长沈知微开口问道：<br />
                <br />
                &nbsp;&nbsp;&nbsp;&nbsp;「我有几道阅读理解想要请教一下老师可以么？<br />
                <br />
                &nbsp;&nbsp;&nbsp;&nbsp;就在下课后占用几分钟就好。」
              </div>
            </body></html>
        """.trimIndent()

        val parsed = SiteParser.parseChapterPage(html, baseUrl, "4705")
        assertEquals(6, parsed.paragraphs.size)
        assertEquals("书名：【海风书院旧事】第11章", parsed.paragraphs[0].plainText())
        assertEquals("作者：沉舟客", parsed.paragraphs[1].plainText())
        assertEquals("◆ 第11章", parsed.paragraphs[2].plainText())
        assertEquals(
            "林老师是我在北城上学时的语文老师。她那时三十岁左右，声音清朗。十分有气质，讲课条理分明，总能在黑板上写出工整的板书。每逢她的课，同学们都喜欢听她讲古诗词背后的风物典故，教室总是很安静。",
            parsed.paragraphs[3].plainText()
        )
        assertEquals("班长沈知微开口问道：", parsed.paragraphs[4].plainText())
        assertEquals(
            "「我有几道阅读理解想要请教一下老师可以么？就在下课后占用几分钟就好。」",
            parsed.paragraphs[5].plainText()
        )
    }

    @Test
    fun mergeParagraphBoundaries_andTitleWordCountHelpersWorkCorrectly() {
        val page1 = listOf(
            ChapterParagraph(listOf(ParagraphToken.Text("第一段完整结束。"))),
            ChapterParagraph(listOf(ParagraphToken.Text("山风缓缓吹散林间的薄雾，远处的灯塔在夜色中亮起微光")))
        )
        val page2 = listOf(
            ChapterParagraph(listOf(ParagraphToken.Text("。"))),
            ChapterParagraph(
                listOf(
                    ParagraphToken.Text("她的"),
                    ParagraphToken.InlineImage("https://mirror-b.example.com/toimg/1.png", "", 18, 18)
                )
            )
        )
        val page3 = listOf(
            ChapterParagraph(listOf(ParagraphToken.Text("微光在湖面轻轻闪烁。")))
        )

        val merged = SiteParser.mergeParagraphBoundaries(listOf(page1, page2, page3))
        assertEquals(3, merged.size)
        assertEquals("第一段完整结束。", merged[0].plainText())
        assertEquals("山风缓缓吹散林间的薄雾，远处的灯塔在夜色中亮起微光。", merged[1].plainText())
        assertEquals(3, merged[2].tokens.size)
        assertEquals(ParagraphToken.Text("微光在湖面轻轻闪烁。"), merged[2].tokens[2])

        assertEquals("第9章 暮色归舟", SiteParser.cleanChapterTitle("【雪夜行歌】 第9章 暮色归舟", "雪夜行歌"))
        assertEquals("第9章 恶斗", SiteParser.cleanChapterTitle("霜剑九州】 第9章 恶斗", "霜剑九州"))
        assertEquals("3.2万字", SiteParser.formatWordCount("32243"))
        assertEquals("6800字", SiteParser.formatWordCount("6800"))
        assertEquals("3万字", SiteParser.formatWordCount("30000"))
    }

    @Test
    fun parseShuku_parsesRateRankPaginationAndSearchSummary() {
        val rankHtml = """
            <html><body>
              <div class="mod block book-all-list">
                <div class="bd"><ul>
                  <li class="column-2">
                    <div class="right">
                      <a class="name" href="/list/5101.html">星海漫游指南</a>
                      <span>连载中</span>
                      <p class="update">最新章节：<a href="/view/8801.html">第28章 航路</a></p>
                      <p class="info">作者：<a href="/writer/12.html">青崖</a><span class="words">字数：128000</span></p>
                    </div>
                  </li>
                </ul></div>
              </div>
              <div class="pagelistbox">
                <span class="indexPage">首页</span><strong>1</strong>
                <a href="/book/1_17505_2.html">2</a>
                <a class="nextPage" href="/book/1_17505_2.html">下页</a>
                <a class="endPage" href="/book/1_17505_584.html">末页</a>
                <select name="pagelist">
                  <option value="/book/1_17505_1.html" selected>1</option>
                  <option value="/book/1_17505_584.html">584</option>
                </select>
              </div>
            </body></html>
        """.trimIndent()

        val ranked = SiteParser.parseShuku(rankHtml, baseUrl, 1)
        assertEquals(1, ranked.books.size)
        assertEquals("5101", ranked.books.first().bookId)
        assertEquals(584, ranked.totalPages)
        assertEquals("$baseUrl/book/1_17505_2.html", ranked.nextPageUrl)
        assertEquals("$baseUrl/book/1_17505_584.html", ranked.pageUrls[584])

        val searchWithSummaryHtml = """
            <html><body>
              <h1 class="page-title">搜索结果</h1>
              <div class="mod block book-all-list"><div class="bd"><ul>
                <li>
                  <div class="right">
                    <a class="name" href="/list/5102.html">南风知意</a>
                    <div class="summary">主人公林微在江南古镇经营旧书店的温情故事。</div>
                    <p class="info">作者：苏晚<span class="words">字数：45000</span></p>
                  </div>
                </li>
              </ul></div></div>
            </body></html>
        """.trimIndent()

        val searchPaged = SiteParser.parseSearch(searchWithSummaryHtml, baseUrl, 1)
        assertEquals(1, searchPaged.books.size)
        assertEquals("主人公林微在江南古镇经营旧书店的温情故事。", searchPaged.books.first().summary)
    }
}
