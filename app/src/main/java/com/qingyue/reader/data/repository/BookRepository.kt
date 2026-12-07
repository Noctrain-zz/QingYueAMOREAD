package com.qingyue.reader.data.repository

import androidx.room.withTransaction
import com.qingyue.reader.data.local.AppDatabase
import com.qingyue.reader.data.local.BookmarkEntity
import com.qingyue.reader.data.local.ChapterBookmarkEntity
import com.qingyue.reader.data.local.FavoriteAuthorEntity
import com.qingyue.reader.data.local.FavoriteFolderEntity
import com.qingyue.reader.data.local.ReadChapterEntity
import com.qingyue.reader.data.local.ReadingHistoryEntity
import com.qingyue.reader.data.local.UserPreferencesRepository
import com.qingyue.reader.data.model.BookDetail
import com.qingyue.reader.data.model.BookSummary
import com.qingyue.reader.data.model.ChapterContent
import com.qingyue.reader.data.model.ChapterLoadResult
import com.qingyue.reader.data.model.HomeData
import com.qingyue.reader.data.model.MirrorEntry
import com.qingyue.reader.data.model.PagedBooks
import com.qingyue.reader.data.model.RankBoard
import com.qingyue.reader.data.model.SiteCatalog
import com.qingyue.reader.data.model.SiteSourceKind
import com.qingyue.reader.data.model.SourceIds
import com.qingyue.reader.data.remote.BranchSiteParser
import com.qingyue.reader.data.remote.SiteClient
import com.qingyue.reader.data.remote.SiteParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.Charset
import java.util.concurrent.ConcurrentHashMap

data class ChallengePrompt(
    val url: String,
    val host: String,
    val timestamp: Long = System.currentTimeMillis()
)

class BookRepository(
    private val siteClient: SiteClient,
    private val db: AppDatabase,
    val preferences: UserPreferencesRepository,
    introIndexFile: File? = null
) {
    private val historyDao = db.readingHistoryDao()
    private val bookmarkDao = db.bookmarkDao()
    private val favoriteAuthorDao = db.favoriteAuthorDao()
    private val favoriteFolderDao = db.favoriteFolderDao()
    private val readChapterDao = db.readChapterDao()
    private val chapterBookmarkDao = db.chapterBookmarkDao()
    private val persistenceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val mirrorRouter = MirrorRouter()
    private val chapterCacheStore = ChapterCacheStore(db.chapterCacheDao(), persistenceScope)
    private val introIndexStore = IntroIndexStore(introIndexFile, persistenceScope)
    private val pseudoStaticChapterRoute = ConcurrentHashMap<String, Boolean>()
    private val catalogCacheLock = Any()
    private val bookCatalogCache = object : LinkedHashMap<String, MutableMap<Int, BookDetail>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MutableMap<Int, BookDetail>>?): Boolean {
            return size > 16
        }
    }

    private val _pendingChallenge = MutableStateFlow<ChallengePrompt?>(null)
    val pendingChallenge: StateFlow<ChallengePrompt?> = _pendingChallenge.asStateFlow()

    private val _verificationVersion = MutableStateFlow(0)
    val verificationVersion: StateFlow<Int> = _verificationVersion.asStateFlow()

    companion object {
        fun buildAuthorKey(
            sourceKind: SiteSourceKind,
            authorId: String?,
            authorName: String
        ): String {
            val cleanId = authorId?.trim().orEmpty()
            val cleanName = authorName.trim().lowercase()
            val identity = if (cleanId.isNotEmpty()) "id:$cleanId" else "name:$cleanName"
            return "${sourceKind.id}|$identity"
        }
    }

    init {
        chapterCacheStore.deleteLegacyCacheAsync()
        persistenceScope.launch {
            runCatching { introIndexStore.loadFromDisk() }
            runCatching {
                if (preferences.getActiveSourceKind() == SiteSourceKind.PRIMARY_BRANCH) {
                    val primaryBase = preferences.getBaseUrlFor(SiteSourceKind.PRIMARY_BRANCH)
                    if (primaryBase.isNotBlank() && siteClient.hasClearanceCookie(primaryBase)) {
                        siteClient.warmWebViewOrigin(primaryBase)
                    }
                }
            }
        }
    }

    fun getOkHttpClient() = siteClient.okHttpClient

    fun getEffectiveUserAgent(): String = siteClient.getEffectiveUserAgent()

    fun getKnownMirrors(): List<MirrorEntry> = mirrorRouter.getKnownMirrors()

    fun hasClearanceCookie(baseUrl: String): Boolean = siteClient.hasClearanceCookie(baseUrl)

    fun clearSiteCookies(baseUrl: String) {
        siteClient.clearCookiesForHost(baseUrl)
    }

    fun notifyChallengeRequired(url: String, host: String) {
        if (_pendingChallenge.value != null) return
        _pendingChallenge.value = ChallengePrompt(url = url, host = host)
    }

    fun requestManualVerification(baseUrl: String) {
        val normalized = UserPreferencesRepository.normalizeBaseUrlOrEmpty(baseUrl)
        if (normalized.isBlank()) return
        val target = if (normalized.endsWith("/")) normalized else "$normalized/"
        val host = normalized.removePrefix("https://").removePrefix("http://")
            .substringBefore("/").substringBefore(":")
        _pendingChallenge.value = ChallengePrompt(url = target, host = host)
    }

    fun dismissChallenge() {
        _pendingChallenge.value = null
    }

    fun onChallengeVerified(verifiedUrl: String, verifiedHtml: String? = null) {
        _pendingChallenge.value = null
        if (!verifiedHtml.isNullOrBlank()) {
            siteClient.primeVerifiedHtml(verifiedUrl, verifiedHtml)
        }
        siteClient.preferWebViewForHost(verifiedUrl)
        persistenceScope.launch {
            runCatching { siteClient.warmWebViewOrigin(verifiedUrl) }
        }
        _verificationVersion.value = _verificationVersion.value + 1
    }

    fun observeHistory(): Flow<List<ReadingHistoryEntity>> = historyDao.observeAll()

    fun observeLatestHistory(): Flow<ReadingHistoryEntity?> = historyDao.observeLatest()

    fun observeHistoryForBook(bookId: String): Flow<ReadingHistoryEntity?> = historyDao.observeByBookId(bookId)

    fun observeBookmarks(): Flow<List<BookmarkEntity>> = bookmarkDao.observeAll()

    fun observeIsBookmarked(bookId: String): Flow<Boolean> = bookmarkDao.observeIsBookmarked(bookId)

    fun observeCacheCount(): Flow<Int> = chapterCacheStore.observeCount()

    suspend fun getHistoryForBook(bookId: String): ReadingHistoryEntity? = historyDao.getByBookId(bookId)

    suspend fun syncMirrorsFromReleasePage(): Result<List<MirrorEntry>> = runCatching {
        if (SiteCatalog.RELEASE_PAGE_URL.isBlank()) {
            throw IOException("尚未配置发布页地址，请在设置中手动填写书源域名")
        }
        val html = siteClient.getRawHtml(SiteCatalog.RELEASE_PAGE_URL)
        val parsed = SiteParser.parseReleasePageMirrors(html)
        mirrorRouter.updateMirrors(parsed)
        mirrorRouter.getKnownMirrors()
    }

    suspend fun getHome(): HomeData {
        val kind = preferences.getActiveSourceKind()
        return executeForSourceWithBase(kind) { baseUrl ->
            val html = siteClient.getHtml(baseUrl, "/")
            val home = if (kind == SiteSourceKind.PRIMARY_BRANCH) {
                BranchSiteParser.parseHome(html, baseUrl)
            } else {
                SiteParser.parseHome(html, baseUrl)
            }
            introIndexStore.indexHome(home)
            home
        }.first
    }

    suspend fun getShuku(
        categoryId: String,
        order: String,
        finishedOnly: Boolean,
        page: Int,
        explicitUrl: String? = null
    ): PagedBooks {
        val kind = preferences.getActiveSourceKind()
        return executeForSourceWithBase(kind) { baseUrl ->
            if (kind == SiteSourceKind.PRIMARY_BRANCH) {
                val path = if (!explicitUrl.isNullOrBlank()) {
                    explicitUrl
                } else {
                    val safeCat = categoryId.ifBlank { "0" }
                    val safeOrder = order.ifBlank { "lastupdate" }
                    val safeStatus = if (finishedOnly) "2" else "0"
                    "/shuku/$safeCat-$safeOrder-$safeStatus-${page.coerceAtLeast(1)}.html"
                }
                val html = siteClient.getHtml(baseUrl, path)
                return@executeForSourceWithBase BranchSiteParser.parseShuku(html, baseUrl, page)
            }

            if (!explicitUrl.isNullOrBlank()) {
                val html = siteClient.getHtml(baseUrl, explicitUrl)
                return@executeForSourceWithBase SiteParser.parseShuku(html, baseUrl, page)
            }

            val candidates = buildShukuPaths(categoryId, order, finishedOnly, page)
            var lastError: Throwable? = null
            for (path in candidates) {
                val attempt = runCatching {
                    val html = siteClient.getHtml(baseUrl, path)
                    SiteParser.parseShuku(html, baseUrl, page)
                }
                val parsed = attempt.getOrNull()
                if (parsed != null && parsed.books.isNotEmpty()) {
                    return@executeForSourceWithBase parsed
                }
                if (attempt.isFailure) {
                    val err = attempt.exceptionOrNull()
                    lastError = err
                    if (err is SiteClient.ChallengeRequiredException) throw err
                    if (err !is SiteClient.HttpStatusException || err.code != 404) throw err!!
                } else if (path == candidates.last() && parsed != null) {
                    return@executeForSourceWithBase parsed
                }
            }
            throw (lastError ?: IOException("书库加载失败"))
        }.first
    }

    suspend fun getTopRanks(): List<RankBoard> {
        val kind = preferences.getActiveSourceKind()
        return executeForSourceWithBase(kind) { baseUrl ->
            if (kind == SiteSourceKind.PRIMARY_BRANCH) {
                val html = siteClient.getHtml(baseUrl, "/")
                return@executeForSourceWithBase BranchSiteParser.parseHome(html, baseUrl).rankBoards
            }

            try {
                val html = siteClient.getHtml(baseUrl, "/rank.html")
                val parsed = SiteParser.parseTop(html, baseUrl)
                if (parsed.isNotEmpty()) return@executeForSourceWithBase parsed
            } catch (e: SiteClient.HttpStatusException) {
                if (e.code != 404) throw e
            }

            val fallbackHtml = siteClient.getHtml(baseUrl, "/wap.php?action=top")
            SiteParser.parseTop(fallbackHtml, baseUrl)
        }.first
    }

    suspend fun search(
        keyword: String,
        page: Int,
        nextUrl: String? = null,
        saveRecent: Boolean = true
    ): PagedBooks {
        val trimmed = keyword.trim()
        val kind = preferences.getActiveSourceKind()

        if (kind == SiteSourceKind.PRIMARY_BRANCH && trimmed.isNotEmpty()) {
            val gbkByteSize = trimmed.toByteArray(Charset.forName("GBK")).size
            if (gbkByteSize < 3) {
                throw IOException("主书源搜索关键词需至少 2 个汉字或 3 个字符")
            }
        }

        val remote = executeForSourceWithBase(kind) { baseUrl ->
            if (page == 1 && saveRecent && trimmed.isNotEmpty()) {
                preferences.addRecentSearch(trimmed)
            }
            if (kind == SiteSourceKind.PRIMARY_BRANCH) {
                val html = siteClient.postBranchSearchHtml(baseUrl, trimmed, page)
                val parsed = BranchSiteParser.parseSearch(html, baseUrl, page)
                if (parsed.books.isEmpty()) {
                    BranchSiteParser.extractSearchNotice(html)?.let { notice ->
                        throw IOException(notice)
                    }
                }
                return@executeForSourceWithBase parsed
            }

            val html = siteClient.postSearchHtml(baseUrl, trimmed, page, nextUrl, useGbk = false)
            var parsed = SiteParser.parseSearch(html, baseUrl, page)
            val hasNonAscii = trimmed.any { it.code > 127 }
            val explicitUtf8 = html.contains("charset=utf-8", ignoreCase = true) ||
                html.contains("charset=\"utf-8\"", ignoreCase = true)
            if (page == 1 && parsed.books.isEmpty() &&
                (html.contains("GBK", ignoreCase = true) || (hasNonAscii && !explicitUtf8))
            ) {
                val gbkHtml = siteClient.postSearchHtml(baseUrl, trimmed, page, nextUrl, useGbk = true)
                parsed = SiteParser.parseSearch(gbkHtml, baseUrl, page)
            }
            parsed
        }.first

        if (page != 1 || trimmed.isEmpty()) {
            return remote
        }

        val localMatches = introIndexStore.query(trimmed, kind)
        if (localMatches.isEmpty()) {
            return remote
        }
        val localById = localMatches.associateBy { it.bookId }
        val enrichedRemote = remote.books.map { book ->
            val indexed = localById[book.bookId]
            if (book.summary.isBlank() && indexed != null && indexed.summary.isNotBlank()) {
                book.copy(summary = indexed.summary)
            } else {
                book
            }
        }
        val remoteIds = enrichedRemote.mapTo(HashSet()) { it.bookId }
        val extraIntroHits = localMatches.filter { it.bookId !in remoteIds }
        val mergedBooks = (enrichedRemote + extraIntroHits).distinctBy { it.bookId }
        return remote.copy(books = mergedBooks)
    }

    suspend fun getAuthorBooks(authorId: String?, authorName: String): PagedBooks {
        val kind = if (!authorId.isNullOrBlank()) {
            SiteSourceKind.BACKUP_LEGACY
        } else {
            preferences.getActiveSourceKind()
        }

        return executeForSourceWithBase(kind) { baseUrl ->
            val cleanName = authorName.trim()
            if (kind == SiteSourceKind.PRIMARY_BRANCH) {
                if (cleanName.isEmpty()) {
                    return@executeForSourceWithBase PagedBooks("作者作品集", emptyList(), 1, 1, null)
                }
                val encodedAuthor = URLEncoder.encode(cleanName, "GBK")
                val authorPage = runCatching {
                    val html = siteClient.getHtml(baseUrl, "/author.php?author=$encodedAuthor")
                    BranchSiteParser.parseAuthorBooks(html, baseUrl, cleanName)
                }
                authorPage.exceptionOrNull()?.let { err ->
                    if (err is SiteClient.ChallengeRequiredException) throw err
                }
                val parsedAuthor = authorPage.getOrNull()
                if (parsedAuthor != null && parsedAuthor.books.isNotEmpty()) {
                    return@executeForSourceWithBase parsedAuthor
                }

                if (cleanName.toByteArray(Charset.forName("GBK")).size >= 3) {
                    val searchHtml = siteClient.postBranchSearchHtml(baseUrl, cleanName, 1)
                    val searchResult = BranchSiteParser.parseSearch(searchHtml, baseUrl, 1)
                    val matched = searchResult.books.filter {
                        it.author.equals(cleanName, ignoreCase = true) ||
                            it.author.contains(cleanName, ignoreCase = true)
                    }
                    return@executeForSourceWithBase PagedBooks(
                        title = "${cleanName}作品集",
                        books = matched.ifEmpty { searchResult.books },
                        currentPage = searchResult.currentPage,
                        totalPages = searchResult.totalPages,
                        nextPageUrl = searchResult.nextPageUrl,
                        prevPageUrl = searchResult.prevPageUrl,
                        pageUrls = searchResult.pageUrls
                    )
                }
                return@executeForSourceWithBase PagedBooks("${cleanName}作品集", emptyList(), 1, 1, null)
            }

            if (!authorId.isNullOrBlank()) {
                try {
                    val html = siteClient.getHtml(baseUrl, "/writer/$authorId.html")
                    val parsed = SiteParser.parseAuthorBooks(html, baseUrl, authorName)
                    if (parsed.books.isNotEmpty()) return@executeForSourceWithBase parsed
                } catch (e: SiteClient.HttpStatusException) {
                    if (e.code != 404) throw e
                }
                val wapHtml = siteClient.getHtml(baseUrl, "/wap.php?action=list&type=zuozhe&id=$authorId")
                return@executeForSourceWithBase SiteParser.parseAuthorBooks(wapHtml, baseUrl, authorName)
            }

            if (cleanName.isEmpty()) {
                return@executeForSourceWithBase PagedBooks("作者作品集", emptyList(), 1, 1, null)
            }

            val searchHtml = siteClient.postSearchHtml(baseUrl, cleanName, 1, null, useGbk = false)
            var searchResult = SiteParser.parseSearch(searchHtml, baseUrl, 1)
            if (searchResult.books.isEmpty() && searchHtml.contains("GBK", ignoreCase = true)) {
                val gbkHtml = siteClient.postSearchHtml(baseUrl, cleanName, 1, null, useGbk = true)
                searchResult = SiteParser.parseSearch(gbkHtml, baseUrl, 1)
            }

            val matched = searchResult.books.filter {
                it.author.equals(cleanName, ignoreCase = true) ||
                    it.author.contains(cleanName, ignoreCase = true)
            }
            val discoveredAuthorId = matched.firstOrNull { !it.authorId.isNullOrBlank() }?.authorId
            if (!discoveredAuthorId.isNullOrBlank()) {
                val writerResult = runCatching {
                    val writerHtml = siteClient.getHtml(baseUrl, "/writer/$discoveredAuthorId.html")
                    SiteParser.parseAuthorBooks(writerHtml, baseUrl, cleanName)
                }.getOrNull()
                if (writerResult != null && writerResult.books.isNotEmpty()) {
                    return@executeForSourceWithBase writerResult
                }
            }

            PagedBooks(
                title = "${cleanName}作品集",
                books = matched.ifEmpty { searchResult.books },
                currentPage = searchResult.currentPage,
                totalPages = searchResult.totalPages,
                nextPageUrl = searchResult.nextPageUrl,
                prevPageUrl = searchResult.prevPageUrl,
                pageUrls = searchResult.pageUrls
            )
        }.first
    }

    fun getCachedBookCatalogPages(bookId: String): Map<Int, BookDetail> {
        synchronized(catalogCacheLock) {
            return bookCatalogCache[bookId]?.toMap().orEmpty()
        }
    }

    private fun resolveCachedCatalogPageUrl(bookId: String, page: Int): String? {
        synchronized(catalogCacheLock) {
            val pages = bookCatalogCache[bookId] ?: return null
            pages.values.firstNotNullOfOrNull { it.pageUrls[page] }?.takeIf { it.isNotBlank() }?.let { return it }
            pages[page - 1]?.nextPageUrl?.takeIf { it.isNotBlank() }?.let { return it }
            val sample = pages.values.firstNotNullOfOrNull { d ->
                d.pageUrls.values.firstOrNull { it.isNotBlank() } ?: d.nextPageUrl?.takeIf { it.isNotBlank() }
            } ?: return null
            if (sample.contains("pageno=")) {
                return sample.replace(Regex("pageno=\\d+"), "pageno=$page")
            }
            val replaced = sample.replace(Regex("_(\\d+)\\.html(?:([?#].*))?$"), "_$page.html$2")
            return if (replaced != sample) replaced else null
        }
    }

    suspend fun getBookDetail(
        bookId: String,
        page: Int = 1,
        explicitUrl: String? = null,
        forceRefresh: Boolean = false
    ): BookDetail {
        if (!forceRefresh) {
            synchronized(catalogCacheLock) {
                bookCatalogCache[bookId]?.get(page)?.let { return it }
            }
        } else if (page == 1) {
            synchronized(catalogCacheLock) {
                bookCatalogCache.remove(bookId)
            }
        }

        val kind = SourceIds.kindOf(bookId)
        val resolvedExplicitUrl = explicitUrl?.takeIf { it.isNotBlank() }
            ?: if (page > 1 && kind == SiteSourceKind.BACKUP_LEGACY) {
                resolveCachedCatalogPageUrl(bookId, page)
            } else {
                null
            }
        val detail = executeForSourceWithBase(kind) { baseUrl ->
            if (kind == SiteSourceKind.PRIMARY_BRANCH) {
                val rawBookId = SourceIds.decodeRawBookId(bookId)
                val targetPath = resolvedExplicitUrl ?: SourceIds.primaryBookPath(rawBookId, page)
                val html = siteClient.getHtml(baseUrl, targetPath)
                val parsedDetail = BranchSiteParser.parseBookDetail(html, baseUrl, bookId, page)
                introIndexStore.indexBookDetail(parsedDetail)
                return@executeForSourceWithBase parsedDetail
            }

            val parsedDetail = if (!resolvedExplicitUrl.isNullOrBlank()) {
                val html = siteClient.getHtml(baseUrl, resolvedExplicitUrl)
                SiteParser.parseBookDetail(html, baseUrl, bookId, page)
            } else if (page == 1) {
                val staticDetail = try {
                    val html = siteClient.getHtml(baseUrl, "/list/$bookId.html")
                    SiteParser.parseBookDetail(html, baseUrl, bookId, page)
                        .takeIf { it.chapters.isNotEmpty() || it.intro.isNotBlank() }
                } catch (e: SiteClient.HttpStatusException) {
                    if (e.code != 404) throw e
                    null
                }
                staticDetail ?: run {
                    val wapHtml = siteClient.getHtml(baseUrl, "/wap.php?action=list&id=$bookId")
                    SiteParser.parseBookDetail(wapHtml, baseUrl, bookId, page)
                }
            } else {
                val wapHtml = siteClient.getHtml(baseUrl, "/wap.php?action=list&id=$bookId&pageno=$page")
                SiteParser.parseBookDetail(wapHtml, baseUrl, bookId, page)
            }
            introIndexStore.indexBookDetail(parsedDetail)
            parsedDetail
        }.first

        synchronized(catalogCacheLock) {
            val pagesMap = bookCatalogCache.getOrPut(bookId) { mutableMapOf() }
            pagesMap[page] = detail
        }

        if (page == 1 && explicitUrl == null) {
            persistenceScope.launch {
                val targetChapterId = runCatching {
                    historyDao.getByBookId(bookId)?.lastChapterId
                }.getOrNull()
                    ?: detail.firstChapterId
                    ?: detail.chapters.firstOrNull()?.chapterId
                if (!targetChapterId.isNullOrBlank()) {
                    delay(260L)
                    runCatching { prefetchChapter(targetChapterId) }
                }
            }
        }
        return detail
    }

    /**
     * Synchronous in-memory chapter lookup for instant 0ms chapter switching.
     */
    fun getCachedChapterInMemory(chapterId: String, baseUrl: String? = null): ChapterContent? =
        chapterCacheStore.getInMemory(chapterId, baseUrl)

    /**
     * Quietly warms memory + Room cache for adjacent chapters so horizontal swiping feels instant.
     */
    suspend fun prefetchChapter(chapterId: String) {
        if (chapterId.isBlank()) return
        val kind = SourceIds.kindOf(chapterId)
        val currentBase = preferences.getBaseUrlFor(kind)
        if (currentBase.isBlank()) return
        chapterCacheStore.lastActiveBaseUrl = currentBase

        if (chapterCacheStore.getInMemory(chapterId, currentBase) != null) return
        if (chapterCacheStore.getFromDisk(currentBase, chapterId) != null) return

        chapterCacheStore.launchOrJoinPrefetch(currentBase, chapterId) {
            val stage1 = loadChapterFirstPageRemote(chapterId, notifyChallenge = false)
            if (stage1.remainingPageUrls.isEmpty()) {
                stage1.content
            } else {
                fetchChapterRemainingPages(
                    chapterId = chapterId,
                    activeBaseUrl = stage1.activeBaseUrl,
                    baseContent = stage1.content,
                    remainingPageUrls = stage1.remainingPageUrls
                )
            }
        }
    }

    /**
     * Two-stage fast chapter loader:
     * Stage 1 checks memory -> in-flight prefetch -> Room cache -> network first page.
     * Stage 2 ([fetchChapterRemainingPages]) loads remaining sub-pages concurrently and persists to cache.
     */
    suspend fun getChapterFirstPage(chapterId: String, forceRefresh: Boolean = false): ChapterLoadResult {
        val kind = SourceIds.kindOf(chapterId)
        val currentBase = preferences.getBaseUrlFor(kind)
        if (currentBase.isBlank()) {
            throw IOException("尚未配置${kind.label}域名，请前往「设置 → 书源与网络」填写可用站点地址")
        }
        chapterCacheStore.lastActiveBaseUrl = currentBase

        if (!forceRefresh) {
            chapterCacheStore.getInMemory(chapterId, currentBase)?.let { inMemory ->
                return ChapterLoadResult(inMemory, emptyList(), currentBase)
            }

            chapterCacheStore.awaitInFlightPrefetch(currentBase, chapterId)?.let { prefetched ->
                return ChapterLoadResult(
                    prefetched,
                    emptyList(),
                    chapterCacheStore.lastActiveBaseUrl ?: currentBase
                )
            }

            chapterCacheStore.getFromDisk(currentBase, chapterId)?.let { cached ->
                return ChapterLoadResult(cached, emptyList(), currentBase)
            }
        }

        return loadChapterFirstPageRemote(chapterId, notifyChallenge = true)
    }

    private suspend fun loadChapterFirstPageRemote(
        chapterId: String,
        notifyChallenge: Boolean
    ): ChapterLoadResult {
        val kind = SourceIds.kindOf(chapterId)
        val (firstPage, activeBase) = executeForSourceWithBase(kind, notifyChallenge = notifyChallenge) { baseUrl ->
            if (kind == SiteSourceKind.PRIMARY_BRANCH) {
                val (rawBookId, rawChapterId) = SourceIds.decodePrimaryChapterId(chapterId)
                    ?: throw IOException("无效的主书源章节标识")
                val html = siteClient.getHtml(baseUrl, SourceIds.primaryChapterPath(rawBookId, rawChapterId))
                return@executeForSourceWithBase BranchSiteParser.parseChapterPage(
                    html = html,
                    baseUrl = baseUrl,
                    encodedBookId = SourceIds.encodePrimaryBookId(rawBookId),
                    encodedChapterId = chapterId
                )
            }

            val preferStatic = pseudoStaticChapterRoute[baseUrl] != false
            val parsedStatic = if (preferStatic) {
                try {
                    val html = siteClient.getHtml(baseUrl, "/view/$chapterId.html")
                    val parsed = SiteParser.parseChapterPage(html, baseUrl, chapterId)
                    if (parsed.paragraphs.isNotEmpty()) {
                        pseudoStaticChapterRoute[baseUrl] = true
                        parsed
                    } else {
                        null
                    }
                } catch (e: SiteClient.HttpStatusException) {
                    if (e.code != 404) throw e
                    null
                }
            } else {
                null
            }

            if (parsedStatic != null) {
                parsedStatic
            } else {
                val wapHtml = siteClient.getHtml(baseUrl, "/wap.php?action=article&id=$chapterId")
                val parsedWap = SiteParser.parseChapterPage(wapHtml, baseUrl, chapterId)
                if (preferStatic && parsedWap.paragraphs.isNotEmpty()) {
                    pseudoStaticChapterRoute[baseUrl] = false
                }
                parsedWap
            }
        }

        chapterCacheStore.lastActiveBaseUrl = activeBase
        val content = ChapterContent(
            chapterId = chapterId,
            bookId = firstPage.bookId,
            bookTitle = firstPage.bookTitle,
            title = firstPage.title,
            prevChapterId = firstPage.prevChapterId,
            nextChapterId = firstPage.nextChapterId,
            paragraphs = firstPage.paragraphs
        )

        if (firstPage.remainingPageUrls.isEmpty() && content.paragraphs.isNotEmpty()) {
            chapterCacheStore.saveChapter(activeBase, content)
        }

        return ChapterLoadResult(
            content = content,
            remainingPageUrls = firstPage.remainingPageUrls,
            activeBaseUrl = activeBase
        )
    }

    suspend fun fetchChapterRemainingPages(
        chapterId: String,
        activeBaseUrl: String,
        baseContent: ChapterContent,
        remainingPageUrls: List<String>
    ): ChapterContent {
        if (remainingPageUrls.isEmpty()) return baseContent
        val kind = SourceIds.kindOf(chapterId)
        val rawBookId = SourceIds.decodePrimaryChapterId(chapterId)?.first
            ?: baseContent.bookId?.let { SourceIds.decodeRawBookId(it) }
            ?: ""

        val subPages = coroutineScope {
            remainingPageUrls.map { subUrl ->
                async {
                    chapterCacheStore.withSubPagePermit {
                        runCatching {
                            val subHtml = siteClient.getHtml(activeBaseUrl, subUrl)
                            if (kind == SiteSourceKind.PRIMARY_BRANCH && rawBookId.isNotBlank()) {
                                BranchSiteParser.parseChapterPage(
                                    html = subHtml,
                                    baseUrl = activeBaseUrl,
                                    encodedBookId = SourceIds.encodePrimaryBookId(rawBookId),
                                    encodedChapterId = chapterId
                                )
                            } else {
                                SiteParser.parseChapterPage(subHtml, activeBaseUrl, chapterId)
                            }
                        }.getOrNull()
                    }
                }
            }.awaitAll()
        }

        val loadedSubPages = subPages.filterNotNull()
        val pageParagraphLists = mutableListOf<List<com.qingyue.reader.data.model.ChapterParagraph>>()
        pageParagraphLists.add(baseContent.paragraphs)
        var resolvedPrev = baseContent.prevChapterId
        var resolvedNext = baseContent.nextChapterId

        loadedSubPages.forEach { subPage ->
            pageParagraphLists.add(subPage.paragraphs)
            if (resolvedNext == null && subPage.nextChapterId != null) {
                resolvedNext = subPage.nextChapterId
            }
            if (resolvedPrev == null && subPage.prevChapterId != null) {
                resolvedPrev = subPage.prevChapterId
            }
        }
        val mergedParagraphs = SiteParser.mergeParagraphBoundaries(pageParagraphLists)

        val fullContent = baseContent.copy(
            prevChapterId = resolvedPrev,
            nextChapterId = resolvedNext,
            paragraphs = mergedParagraphs
        )
        if (subPages.all { it != null } && fullContent.paragraphs.isNotEmpty()) {
            chapterCacheStore.saveChapter(activeBaseUrl, fullContent)
        }
        return fullContent
    }

    suspend fun getChapterContent(chapterId: String, forceRefresh: Boolean = false): ChapterContent {
        val stage1 = getChapterFirstPage(chapterId, forceRefresh)
        if (stage1.remainingPageUrls.isEmpty()) return stage1.content
        return fetchChapterRemainingPages(
            chapterId = chapterId,
            activeBaseUrl = stage1.activeBaseUrl,
            baseContent = stage1.content,
            remainingPageUrls = stage1.remainingPageUrls
        )
    }

    private fun buildShukuPaths(
        categoryId: String,
        order: String,
        finishedOnly: Boolean,
        page: Int
    ): List<String> {
        val paths = mutableListOf<String>()
        if (page == 1 && !finishedOnly && categoryId.isBlank()) {
            when (order) {
                "0" -> paths.add("/book/index.html")
                "1" -> paths.add("/book/rate_1.html")
                "2" -> paths.add("/book/rate_2.html")
                "3" -> paths.add("/book/rate_3.html")
                "4" -> paths.add("/book/rate_4.html")
            }
        }
        paths.add(
            buildString {
                append("/wap.php?action=shuku")
                if (categoryId.isNotBlank()) append("&tid=$categoryId")
                if (order != "0") append("&order=$order")
                if (finishedOnly) append("&over=1")
                if (page > 1) append("&pageno=$page")
            }
        )
        if (page == 1 && !finishedOnly && categoryId.isNotBlank() && order == "0") {
            paths.add("/class/$categoryId.html")
        }
        return paths.distinct()
    }

    private suspend fun <T> executeForSourceWithBase(
        kind: SiteSourceKind,
        notifyChallenge: Boolean = true,
        block: suspend (baseUrl: String) -> T
    ): Pair<T, String> {
        if (kind == SiteSourceKind.PRIMARY_BRANCH) {
            val primaryBase = preferences.getBaseUrlFor(SiteSourceKind.PRIMARY_BRANCH)
            if (primaryBase.isBlank()) {
                throw IOException("尚未配置主书源域名，请前往「设置 → 书源与网络」填写可用站点地址")
            }
            return try {
                block(primaryBase) to primaryBase
            } catch (e: SiteClient.ChallengeRequiredException) {
                if (notifyChallenge) {
                    notifyChallengeRequired(e.challengeUrl, e.host)
                }
                throw e
            }
        }

        return withMirrorFailoverWithBase(notifyChallenge = notifyChallenge, block = block)
    }

    private suspend fun <T> withMirrorFailoverWithBase(
        notifyChallenge: Boolean = true,
        block: suspend (baseUrl: String) -> T
    ): Pair<T, String> {
        val currentBase = preferences.getBaseUrlFor(SiteSourceKind.BACKUP_LEGACY)
        if (currentBase.isBlank()) {
            val fallbackMirror = mirrorRouter.orderCandidates(currentBase = "").firstOrNull()
                ?: throw IOException("尚未配置备用书源域名，请前往「设置 → 书源与网络」填写可用站点地址")
            return try {
                val result = block(fallbackMirror)
                mirrorRouter.markHealthy(fallbackMirror)
                preferences.setBackupBaseUrl(fallbackMirror)
                result to fallbackMirror
            } catch (e: SiteClient.ChallengeRequiredException) {
                if (notifyChallenge) {
                    notifyChallengeRequired(e.challengeUrl, e.host)
                }
                throw e
            } catch (e: Throwable) {
                mirrorRouter.markFailed(fallbackMirror)
                throw e
            }
        }

        var primaryErr: Throwable? = null
        val currentCoolingDown = mirrorRouter.isCoolingDown(currentBase)
        if (!currentCoolingDown) {
            val firstAttempt = runCatching { block(currentBase) }
            if (firstAttempt.isSuccess) {
                mirrorRouter.markHealthy(currentBase)
                return firstAttempt.getOrThrow() to currentBase
            }
            primaryErr = firstAttempt.exceptionOrNull()
            if (primaryErr is SiteClient.ChallengeRequiredException) {
                if (notifyChallenge) {
                    notifyChallengeRequired(primaryErr.challengeUrl, primaryErr.host)
                }
                throw primaryErr
            }
            mirrorRouter.markFailed(currentBase)
        }

        val releaseMirrors = if (SiteCatalog.RELEASE_PAGE_URL.isNotBlank()) {
            runCatching { syncMirrorsFromReleasePage().getOrNull() }.getOrNull().orEmpty()
        } else {
            mirrorRouter.getKnownMirrors()
        }
        val candidates = mirrorRouter.orderCandidates(
            currentBase = currentBase,
            releaseMirrors = releaseMirrors
        ).take(2)

        for (candidate in candidates) {
            val attempt = runCatching { block(candidate) }
            if (attempt.isSuccess) {
                mirrorRouter.markHealthy(candidate)
                preferences.setBackupBaseUrl(candidate)
                return attempt.getOrThrow() to candidate
            }
            val candidateErr = attempt.exceptionOrNull()
            if (candidateErr is SiteClient.ChallengeRequiredException) {
                if (notifyChallenge) {
                    notifyChallengeRequired(candidateErr.challengeUrl, candidateErr.host)
                }
                throw candidateErr
            }
            mirrorRouter.markFailed(candidate)
            if (primaryErr == null) {
                primaryErr = candidateErr
            }
        }

        if (currentCoolingDown) {
            val lastResort = runCatching { block(currentBase) }
            if (lastResort.isSuccess) {
                mirrorRouter.markHealthy(currentBase)
                return lastResort.getOrThrow() to currentBase
            }
            val err = lastResort.exceptionOrNull()
            if (err is SiteClient.ChallengeRequiredException) {
                if (notifyChallenge) {
                    notifyChallengeRequired(err.challengeUrl, err.host)
                }
                throw err
            }
            primaryErr = primaryErr ?: err
        }

        throw (primaryErr ?: IOException("线路连接超时，请检查网络或更换域名"))
    }

    fun saveReadingProgressAsync(
        bookId: String,
        title: String,
        author: String,
        category: String,
        coverUrl: String?,
        chapterId: String,
        chapterTitle: String,
        chapterIndex: Int,
        totalChapters: Int,
        scrollItemIndex: Int,
        scrollItemOffset: Int,
        progressPercent: Float
    ) {
        persistenceScope.launch {
            runCatching {
                saveReadingProgress(
                    bookId = bookId,
                    title = title,
                    author = author,
                    category = category,
                    coverUrl = coverUrl,
                    chapterId = chapterId,
                    chapterTitle = chapterTitle,
                    chapterIndex = chapterIndex,
                    totalChapters = totalChapters,
                    scrollItemIndex = scrollItemIndex,
                    scrollItemOffset = scrollItemOffset,
                    progressPercent = progressPercent
                )
            }
        }
    }

    suspend fun saveReadingProgress(
        bookId: String,
        title: String,
        author: String,
        category: String,
        coverUrl: String?,
        chapterId: String,
        chapterTitle: String,
        chapterIndex: Int,
        totalChapters: Int,
        scrollItemIndex: Int,
        scrollItemOffset: Int,
        progressPercent: Float
    ) {
        val existing = historyDao.getByBookId(bookId)
        historyDao.upsert(
            ReadingHistoryEntity(
                bookId = bookId,
                title = title.ifBlank { existing?.title ?: "小说 $bookId" },
                author = author.ifBlank { existing?.author ?: "" },
                category = category.ifBlank { existing?.category ?: "" },
                coverUrl = coverUrl ?: existing?.coverUrl,
                lastChapterId = chapterId,
                lastChapterTitle = chapterTitle,
                chapterIndex = chapterIndex.coerceAtLeast(0),
                totalChapters = totalChapters.coerceAtLeast(1),
                scrollItemIndex = scrollItemIndex.coerceAtLeast(0),
                scrollItemOffset = scrollItemOffset.coerceAtLeast(0),
                progressPercent = progressPercent.coerceIn(0f, 1f),
                lastReadAt = System.currentTimeMillis()
            )
        )
    }

    fun observeBookmark(bookId: String): Flow<BookmarkEntity?> = bookmarkDao.observeByBookId(bookId)

    suspend fun saveBookmark(
        bookId: String,
        title: String,
        author: String,
        category: String,
        coverUrl: String?,
        intro: String,
        folderId: Long?
    ) {
        val existing = bookmarkDao.getByBookId(bookId)
        bookmarkDao.upsert(
            BookmarkEntity(
                bookId = bookId,
                title = title,
                author = author,
                category = category,
                coverUrl = coverUrl,
                intro = intro,
                addedAt = existing?.addedAt ?: System.currentTimeMillis(),
                folderId = folderId
            )
        )
    }

    suspend fun removeBookmark(bookId: String) {
        bookmarkDao.deleteByBookId(bookId)
    }

    suspend fun toggleBookmark(
        bookId: String,
        title: String,
        author: String,
        category: String,
        coverUrl: String?,
        intro: String
    ): Boolean {
        val exists = bookmarkDao.isBookmarked(bookId)
        if (exists) {
            bookmarkDao.deleteByBookId(bookId)
            return false
        } else {
            bookmarkDao.upsert(
                BookmarkEntity(
                    bookId = bookId,
                    title = title,
                    author = author,
                    category = category,
                    coverUrl = coverUrl,
                    intro = intro,
                    addedAt = System.currentTimeMillis()
                )
            )
            return true
        }
    }

    fun observeFavoriteAuthors(): Flow<List<FavoriteAuthorEntity>> = favoriteAuthorDao.observeAll()

    fun observeFavoriteAuthor(authorKey: String): Flow<FavoriteAuthorEntity?> =
        favoriteAuthorDao.observeByKey(authorKey)

    fun observeIsAuthorFavorited(authorKey: String): Flow<Boolean> =
        favoriteAuthorDao.observeIsFavorited(authorKey)

    suspend fun saveFavoriteAuthor(
        sourceKind: SiteSourceKind,
        authorId: String?,
        authorName: String,
        bookCount: Int,
        folderId: Long?
    ): Boolean {
        val cleanId = authorId?.trim()?.takeIf { it.isNotEmpty() }
        val cleanName = authorName.trim()
        if (cleanId == null && cleanName.isEmpty()) return false
        val key = buildAuthorKey(sourceKind, cleanId, cleanName)
        val existing = favoriteAuthorDao.getByKey(key)
        favoriteAuthorDao.upsert(
            FavoriteAuthorEntity(
                authorKey = key,
                sourceKind = sourceKind.id,
                authorId = cleanId,
                authorName = cleanName.ifEmpty { "作者 $cleanId" },
                bookCount = if (bookCount > 0) bookCount else (existing?.bookCount ?: 0),
                addedAt = existing?.addedAt ?: System.currentTimeMillis(),
                folderId = folderId
            )
        )
        return true
    }

    suspend fun toggleFavoriteAuthor(
        sourceKind: SiteSourceKind,
        authorId: String?,
        authorName: String,
        bookCount: Int
    ): Boolean {
        val cleanId = authorId?.trim()?.takeIf { it.isNotEmpty() }
        val cleanName = authorName.trim()
        if (cleanId == null && cleanName.isEmpty()) return false
        val key = buildAuthorKey(sourceKind, cleanId, cleanName)
        return if (favoriteAuthorDao.isFavorited(key)) {
            favoriteAuthorDao.deleteByKey(key)
            false
        } else {
            favoriteAuthorDao.upsert(
                FavoriteAuthorEntity(
                    authorKey = key,
                    sourceKind = sourceKind.id,
                    authorId = cleanId,
                    authorName = cleanName.ifEmpty { "作者 $cleanId" },
                    bookCount = bookCount.coerceAtLeast(0),
                    addedAt = System.currentTimeMillis()
                )
            )
            true
        }
    }

    suspend fun syncFavoriteAuthorBookCount(authorKey: String, bookCount: Int) {
        if (bookCount > 0 && favoriteAuthorDao.isFavorited(authorKey)) {
            favoriteAuthorDao.updateBookCount(authorKey, bookCount)
        }
    }

    suspend fun removeFavoriteAuthor(authorKey: String) = favoriteAuthorDao.deleteByKey(authorKey)

    fun observeFavoriteFolders(): Flow<List<FavoriteFolderEntity>> = favoriteFolderDao.observeAll()

    suspend fun createFavoriteFolder(rawName: String): Result<Long> {
        val cleanName = rawName.trim()
        if (cleanName.isEmpty()) {
            return Result.failure(IllegalArgumentException("请输入文件夹名称"))
        }
        if (cleanName.length > 24) {
            return Result.failure(IllegalArgumentException("文件夹名称最多 24 个字"))
        }
        if (favoriteFolderDao.findByNameIgnoreCase(cleanName) != null) {
            return Result.failure(IllegalArgumentException("已存在同名文件夹"))
        }
        val id = favoriteFolderDao.insert(
            FavoriteFolderEntity(
                name = cleanName,
                sortOrder = 0,
                createdAt = System.currentTimeMillis()
            )
        )
        return Result.success(id)
    }

    suspend fun renameFavoriteFolder(folderId: Long, rawName: String): Result<Unit> {
        val cleanName = rawName.trim()
        if (cleanName.isEmpty()) {
            return Result.failure(IllegalArgumentException("请输入文件夹名称"))
        }
        if (cleanName.length > 24) {
            return Result.failure(IllegalArgumentException("文件夹名称最多 24 个字"))
        }
        val duplicate = favoriteFolderDao.findByNameIgnoreCase(cleanName)
        if (duplicate != null && duplicate.id != folderId) {
            return Result.failure(IllegalArgumentException("已存在同名文件夹"))
        }
        favoriteFolderDao.rename(folderId, cleanName)
        return Result.success(Unit)
    }

    suspend fun deleteFavoriteFolder(folderId: Long) {
        db.withTransaction {
            bookmarkDao.clearFolderId(folderId)
            favoriteAuthorDao.clearFolderId(folderId)
            favoriteFolderDao.deleteById(folderId)
        }
    }

    suspend fun moveBookmarkToFolder(bookId: String, folderId: Long?) {
        bookmarkDao.updateFolderId(bookId, folderId)
    }

    suspend fun moveAuthorToFolder(authorKey: String, folderId: Long?) {
        favoriteAuthorDao.updateFolderId(authorKey, folderId)
    }

    suspend fun assignItemsToFolder(
        folderId: Long?,
        bookIds: Collection<String>,
        authorKeys: Collection<String>
    ) {
        val cleanBooks = bookIds.filter { it.isNotBlank() }.distinct()
        val cleanAuthors = authorKeys.filter { it.isNotBlank() }.distinct()
        if (cleanBooks.isEmpty() && cleanAuthors.isEmpty()) return
        db.withTransaction {
            if (cleanBooks.isNotEmpty()) {
                bookmarkDao.updateFolderIds(cleanBooks, folderId)
            }
            if (cleanAuthors.isNotEmpty()) {
                favoriteAuthorDao.updateFolderIds(cleanAuthors, folderId)
            }
        }
    }

    suspend fun removeFavoritesBatch(
        bookIds: Collection<String>,
        authorKeys: Collection<String>
    ) {
        val cleanBooks = bookIds.filter { it.isNotBlank() }.distinct()
        val cleanAuthors = authorKeys.filter { it.isNotBlank() }.distinct()
        if (cleanBooks.isEmpty() && cleanAuthors.isEmpty()) return
        db.withTransaction {
            if (cleanBooks.isNotEmpty()) {
                bookmarkDao.deleteByBookIds(cleanBooks)
            }
            if (cleanAuthors.isNotEmpty()) {
                favoriteAuthorDao.deleteByKeys(cleanAuthors)
            }
        }
    }

    fun observeReadChapterIds(bookId: String): Flow<Set<String>> =
        readChapterDao.observeReadChapterIds(bookId).map { it.toSet() }

    fun markChapterReadAsync(bookId: String, chapterId: String) {
        if (bookId.isBlank() || chapterId.isBlank()) return
        persistenceScope.launch {
            runCatching {
                readChapterDao.upsert(
                    ReadChapterEntity(
                        bookId = bookId,
                        chapterId = chapterId,
                        readAt = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    fun observeChapterBookmarks(bookId: String): Flow<List<ChapterBookmarkEntity>> =
        chapterBookmarkDao.observeForBook(bookId)

    fun observeIsChapterBookmarked(bookId: String, chapterId: String): Flow<Boolean> =
        chapterBookmarkDao.observeIsBookmarked(bookId, chapterId)

    suspend fun toggleChapterBookmark(
        bookId: String,
        chapterId: String,
        chapterTitle: String,
        chapterIndex: Int
    ): Boolean {
        if (bookId.isBlank() || chapterId.isBlank()) return false
        return if (chapterBookmarkDao.isBookmarked(bookId, chapterId)) {
            chapterBookmarkDao.delete(bookId, chapterId)
            false
        } else {
            chapterBookmarkDao.upsert(
                ChapterBookmarkEntity(
                    bookId = bookId,
                    chapterId = chapterId,
                    chapterTitle = chapterTitle.ifBlank { "章节 $chapterId" },
                    chapterIndex = chapterIndex.coerceAtLeast(0),
                    addedAt = System.currentTimeMillis()
                )
            )
            true
        }
    }

    suspend fun removeChapterBookmark(bookId: String, chapterId: String) {
        chapterBookmarkDao.delete(bookId, chapterId)
    }

    suspend fun deleteHistory(bookId: String) = historyDao.deleteByBookId(bookId)

    suspend fun clearHistory() {
        historyDao.clearAll()
        readChapterDao.clearAll()
    }

    suspend fun clearChapterCache() {
        chapterCacheStore.clearAll()
        synchronized(catalogCacheLock) {
            bookCatalogCache.clear()
        }
    }

    suspend fun testDomainConnection(url: String): Result<Long> {
        val normalized = UserPreferencesRepository.normalizeBaseUrlOrEmpty(url)
        if (normalized.isBlank()) {
            return Result.failure(IOException("请先填写有效的书源域名"))
        }
        val result = siteClient.testConnection(normalized)
        result.onSuccess {
            mirrorRouter.markHealthy(normalized)
        }.onFailure { err ->
            if (err is SiteClient.ChallengeRequiredException) {
                notifyChallengeRequired(err.challengeUrl, err.host)
                return Result.failure(IOException("需完成网页人机验证"))
            }
            mirrorRouter.markFailed(normalized)
        }
        return result
    }
}
