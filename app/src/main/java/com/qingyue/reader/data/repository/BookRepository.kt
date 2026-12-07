package com.qingyue.reader.data.repository

import com.qingyue.reader.data.local.AppDatabase
import com.qingyue.reader.data.local.BookmarkEntity
import com.qingyue.reader.data.local.ChapterCacheEntity
import com.qingyue.reader.data.local.FavoriteAuthorEntity
import com.qingyue.reader.data.local.ParagraphSerializer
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
import kotlinx.coroutines.Deferred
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONArray
import org.json.JSONObject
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
    private val introIndexFile: File? = null
) {
    private val historyDao = db.readingHistoryDao()
    private val bookmarkDao = db.bookmarkDao()
    private val cacheDao = db.chapterCacheDao()
    private val favoriteAuthorDao = db.favoriteAuthorDao()
    private val persistenceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val memoryCacheLock = Any()
    private val memoryChapterCache = object : LinkedHashMap<String, ChapterContent>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ChapterContent>?): Boolean {
            return size > MAX_MEMORY_CHAPTERS
        }
    }
    private val pseudoStaticChapterRoute = ConcurrentHashMap<String, Boolean>()
    private val inFlightPrefetches = ConcurrentHashMap<String, Deferred<ChapterContent>>()
    private val subPageSemaphore = Semaphore(4)
    private val prefetchSemaphore = Semaphore(2)
    private val introIndexLock = Any()
    private val introIndex = ConcurrentHashMap<String, BookSummary>()

    private val _pendingChallenge = MutableStateFlow<ChallengePrompt?>(null)
    val pendingChallenge: StateFlow<ChallengePrompt?> = _pendingChallenge.asStateFlow()

    private val _verificationVersion = MutableStateFlow(0)
    val verificationVersion: StateFlow<Int> = _verificationVersion.asStateFlow()

    @Volatile
    private var lastActiveBaseUrl: String? = null

    companion object {
        private const val CACHE_KEY_PREFIX = "v2|"
        private const val MAX_MEMORY_CHAPTERS = 12
        private const val MAX_INTRO_INDEX_SIZE = 600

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
        persistenceScope.launch {
            runCatching { cacheDao.deleteLegacyCache(CACHE_KEY_PREFIX) }
            runCatching { loadIntroIndexFromDisk() }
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

    @Volatile
    private var cachedMirrors: List<MirrorEntry> = SiteCatalog.DEFAULT_MIRRORS.map {
        MirrorEntry(url = it, label = it.removePrefix("https://"), isAvailable = true)
    }

    fun getOkHttpClient() = siteClient.okHttpClient

    fun getEffectiveUserAgent(): String = siteClient.getEffectiveUserAgent()

    fun getKnownMirrors(): List<MirrorEntry> = cachedMirrors

    fun hasClearanceCookie(baseUrl: String): Boolean = siteClient.hasClearanceCookie(baseUrl)

    fun clearSiteCookies(baseUrl: String) {
        siteClient.clearCookiesForHost(baseUrl)
    }

    fun notifyChallengeRequired(url: String, host: String) {
        val current = _pendingChallenge.value
        if (current != null) {
            return
        }
        _pendingChallenge.value = ChallengePrompt(url = url, host = host)
    }

    fun requestManualVerification(baseUrl: String) {
        val normalized = UserPreferencesRepository.normalizeBaseUrlOrEmpty(baseUrl)
        if (normalized.isBlank()) return
        val target = if (normalized.endsWith("/")) normalized else "$normalized/"
        val host = normalized.removePrefix("https://").removePrefix("http://").substringBefore("/").substringBefore(":")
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

    fun observeCacheCount(): Flow<Int> = cacheDao.observeCount()

    suspend fun getHistoryForBook(bookId: String): ReadingHistoryEntity? = historyDao.getByBookId(bookId)

    suspend fun syncMirrorsFromReleasePage(): Result<List<MirrorEntry>> = runCatching {
        if (SiteCatalog.RELEASE_PAGE_URL.isBlank()) {
            throw IOException("尚未配置发布页地址，请在设置中手动填写书源域名")
        }
        val html = siteClient.getRawHtml(SiteCatalog.RELEASE_PAGE_URL)
        val parsed = SiteParser.parseReleasePageMirrors(html)
        if (parsed.isNotEmpty()) {
            cachedMirrors = parsed
        }
        cachedMirrors
    }

    suspend fun getHome(): HomeData {
        val kind = preferences.getActiveSourceKind()
        return executeForSource(kind).let { (home, _) -> home }
    }

    private suspend fun executeForSource(kind: SiteSourceKind): Pair<HomeData, String> {
        return executeForSourceWithBase(kind) { baseUrl ->
            val html = siteClient.getHtml(baseUrl, "/")
            val home = if (kind == SiteSourceKind.PRIMARY_BRANCH) {
                BranchSiteParser.parseHome(html, baseUrl)
            } else {
                SiteParser.parseHome(html, baseUrl)
            }
            indexHomeSummaries(home)
            home
        }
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
                    if (err is SiteClient.ChallengeRequiredException) {
                        throw err
                    }
                    if (err !is SiteClient.HttpStatusException || err.code != 404) {
                        throw err!!
                    }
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

        val localMatches = queryIntroIndex(trimmed, kind)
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

    suspend fun getBookDetail(
        bookId: String,
        page: Int = 1,
        explicitUrl: String? = null
    ): BookDetail {
        val kind = SourceIds.kindOf(bookId)
        val detail = executeForSourceWithBase(kind) { baseUrl ->
            if (kind == SiteSourceKind.PRIMARY_BRANCH) {
                val rawBookId = SourceIds.decodeRawBookId(bookId)
                val targetPath = explicitUrl?.takeIf { it.isNotBlank() }
                    ?: SourceIds.primaryBookPath(rawBookId, page)
                val html = siteClient.getHtml(baseUrl, targetPath)
                val parsedDetail = BranchSiteParser.parseBookDetail(html, baseUrl, bookId, page)
                indexBookDetail(parsedDetail)
                return@executeForSourceWithBase parsedDetail
            }

            val parsedDetail = if (!explicitUrl.isNullOrBlank()) {
                val html = siteClient.getHtml(baseUrl, explicitUrl)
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
            indexBookDetail(parsedDetail)
            parsedDetail
        }.first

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
    fun getCachedChapterInMemory(chapterId: String, baseUrl: String? = null): ChapterContent? {
        if (chapterId.isBlank()) return null
        val targetBase = baseUrl ?: lastActiveBaseUrl
        synchronized(memoryCacheLock) {
            if (!targetBase.isNullOrBlank()) {
                memoryChapterCache["$targetBase#$chapterId"]?.let { return it }
            }
            val suffix = "#$chapterId"
            return memoryChapterCache.entries.lastOrNull { it.key.endsWith(suffix) }?.value
        }
    }

    private fun putChapterInMemory(baseUrl: String, content: ChapterContent) {
        if (baseUrl.isBlank() || content.paragraphs.isEmpty()) return
        lastActiveBaseUrl = baseUrl
        synchronized(memoryCacheLock) {
            memoryChapterCache["$baseUrl#${content.chapterId}"] = content
        }
    }

    /**
     * Quietly warms memory + Room cache for adjacent chapters so horizontal swiping feels instant.
     */
    suspend fun prefetchChapter(chapterId: String) {
        if (chapterId.isBlank()) return
        val kind = SourceIds.kindOf(chapterId)
        val currentBase = preferences.getBaseUrlFor(kind)
        if (currentBase.isBlank()) return
        lastActiveBaseUrl = currentBase

        if (getCachedChapterInMemory(chapterId, currentBase) != null) return

        val cacheKey = "$CACHE_KEY_PREFIX$currentBase#$chapterId"
        val fromRoom = runCatching {
            cacheDao.getByKey(cacheKey)?.let { cached ->
                ChapterContent(
                    chapterId = cached.chapterId,
                    bookId = cached.bookId,
                    bookTitle = cached.bookTitle,
                    title = cached.title,
                    prevChapterId = cached.prevChapterId,
                    nextChapterId = cached.nextChapterId,
                    paragraphs = ParagraphSerializer.deserialize(cached.serializedParagraphs)
                )
            }
        }.getOrNull()
        if (fromRoom != null && fromRoom.paragraphs.isNotEmpty()) {
            putChapterInMemory(currentBase, fromRoom)
            return
        }

        val prefetchKey = "$currentBase#$chapterId"
        val existing = inFlightPrefetches[prefetchKey]
        if (existing != null && existing.isActive) {
            runCatching { existing.await() }
            return
        }

        val deferred = persistenceScope.async {
            try {
                prefetchSemaphore.withPermit {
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
            } finally {
                inFlightPrefetches.remove(prefetchKey)
            }
        }
        val prev = inFlightPrefetches.putIfAbsent(prefetchKey, deferred)
        val activeDeferred = if (prev != null) {
            deferred.cancel()
            prev
        } else {
            deferred
        }
        runCatching { activeDeferred.await() }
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
        lastActiveBaseUrl = currentBase

        if (!forceRefresh) {
            getCachedChapterInMemory(chapterId, currentBase)?.let { inMemory ->
                return ChapterLoadResult(inMemory, emptyList(), currentBase)
            }

            val prefetchKey = "$currentBase#$chapterId"
            inFlightPrefetches[prefetchKey]?.let { inflight ->
                val prefetched = runCatching { inflight.await() }.getOrNull()
                if (prefetched != null && prefetched.paragraphs.isNotEmpty()) {
                    putChapterInMemory(currentBase, prefetched)
                    return ChapterLoadResult(prefetched, emptyList(), lastActiveBaseUrl ?: currentBase)
                }
            }

            val cacheKey = "$CACHE_KEY_PREFIX$currentBase#$chapterId"
            cacheDao.getByKey(cacheKey)?.let { cached ->
                val content = ChapterContent(
                    chapterId = cached.chapterId,
                    bookId = cached.bookId,
                    bookTitle = cached.bookTitle,
                    title = cached.title,
                    prevChapterId = cached.prevChapterId,
                    nextChapterId = cached.nextChapterId,
                    paragraphs = ParagraphSerializer.deserialize(cached.serializedParagraphs)
                )
                putChapterInMemory(currentBase, content)
                return ChapterLoadResult(content, emptyList(), currentBase)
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

        lastActiveBaseUrl = activeBase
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
            saveChapterToCache(activeBase, content)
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
                    subPageSemaphore.withPermit {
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
            saveChapterToCache(activeBaseUrl, fullContent)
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

    private suspend fun saveChapterToCache(baseUrl: String, content: ChapterContent) {
        putChapterInMemory(baseUrl, content)
        cacheDao.upsert(
            ChapterCacheEntity(
                cacheKey = "$CACHE_KEY_PREFIX$baseUrl#${content.chapterId}",
                chapterId = content.chapterId,
                bookId = content.bookId,
                bookTitle = content.bookTitle,
                title = content.title,
                prevChapterId = content.prevChapterId,
                nextChapterId = content.nextChapterId,
                serializedParagraphs = ParagraphSerializer.serialize(content.paragraphs),
                cachedAt = System.currentTimeMillis()
            )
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
            val fallbackMirror = SiteCatalog.DEFAULT_MIRRORS
                .map { UserPreferencesRepository.normalizeBaseUrlOrEmpty(it) }
                .firstOrNull { it.isNotBlank() && it !in SiteCatalog.DEPRECATED_URLS }
                ?: throw IOException("尚未配置备用书源域名，请前往「设置 → 书源与网络」填写可用站点地址")
            return try {
                val result = block(fallbackMirror)
                preferences.setBackupBaseUrl(fallbackMirror)
                result to fallbackMirror
            } catch (e: SiteClient.ChallengeRequiredException) {
                if (notifyChallenge) {
                    notifyChallengeRequired(e.challengeUrl, e.host)
                }
                throw e
            }
        }

        val firstAttempt = runCatching { block(currentBase) }
        if (firstAttempt.isSuccess) {
            return firstAttempt.getOrThrow() to currentBase
        }

        val primaryErr = firstAttempt.exceptionOrNull()
        if (primaryErr is SiteClient.ChallengeRequiredException) {
            if (notifyChallenge) {
                notifyChallengeRequired(primaryErr.challengeUrl, primaryErr.host)
            }
            throw primaryErr
        }

        val releaseMirrors = if (SiteCatalog.RELEASE_PAGE_URL.isNotBlank()) {
            runCatching { syncMirrorsFromReleasePage().getOrNull() }.getOrNull().orEmpty()
        } else {
            emptyList()
        }
        val candidates = (
            releaseMirrors.filter { it.isAvailable }.map { it.url } +
                SiteCatalog.DEFAULT_MIRRORS
            )
            .map { UserPreferencesRepository.normalizeBaseUrlOrEmpty(it) }
            .distinct()
            .filter { it.isNotBlank() && it != currentBase && it !in SiteCatalog.DEPRECATED_URLS }
            .take(2)

        for (candidate in candidates) {
            val attempt = runCatching { block(candidate) }
            if (attempt.isSuccess) {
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

    fun observeIsAuthorFavorited(authorKey: String): Flow<Boolean> =
        favoriteAuthorDao.observeIsFavorited(authorKey)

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

    suspend fun deleteHistory(bookId: String) = historyDao.deleteByBookId(bookId)

    suspend fun clearHistory() = historyDao.clearAll()

    suspend fun clearChapterCache() {
        synchronized(memoryCacheLock) {
            memoryChapterCache.clear()
        }
        cacheDao.clearAll()
    }

    suspend fun testDomainConnection(url: String): Result<Long> {
        val normalized = UserPreferencesRepository.normalizeBaseUrlOrEmpty(url)
        if (normalized.isBlank()) {
            return Result.failure(IOException("请先填写有效的书源域名"))
        }
        val result = siteClient.testConnection(normalized)
        result.exceptionOrNull()?.let { err ->
            if (err is SiteClient.ChallengeRequiredException) {
                notifyChallengeRequired(err.challengeUrl, err.host)
                return Result.failure(IOException("需完成网页人机验证"))
            }
        }
        return result
    }

    private fun indexHomeSummaries(home: HomeData) {
        val candidates = buildList {
            home.hotFeatured?.let { add(it) }
            addAll(home.featuredBanners)
            addAll(home.hotList)
            addAll(home.newBooks)
            addAll(home.finishedBooks)
            addAll(home.recentUpdates)
        }.filter { it.bookId.isNotBlank() && it.summary.isNotBlank() }
        if (candidates.isEmpty()) return

        var changed = false
        candidates.forEach { summaryBook ->
            val prev = introIndex[summaryBook.bookId]
            if (prev == null || prev.summary != summaryBook.summary || prev.title != summaryBook.title) {
                introIndex[summaryBook.bookId] = summaryBook
                changed = true
            }
        }
        if (changed) {
            trimAndPersistIntroIndexAsync()
        }
    }

    private fun indexBookDetail(detail: BookDetail) {
        val cleanIntro = detail.intro.trim()
        if (detail.bookId.isBlank() || cleanIntro.isBlank()) return
        val entry = BookSummary(
            bookId = detail.bookId,
            title = detail.title,
            author = detail.author,
            authorId = detail.authorId,
            category = detail.category,
            coverUrl = detail.coverUrl,
            summary = cleanIntro,
            wordCount = detail.wordCount,
            updatedAt = detail.updatedAt,
            status = detail.status
        )
        val prev = introIndex[detail.bookId]
        if (prev == null || prev.summary != cleanIntro || prev.title != detail.title) {
            introIndex[detail.bookId] = entry
            trimAndPersistIntroIndexAsync()
        }
    }

    private fun queryIntroIndex(keyword: String, kind: SiteSourceKind): List<BookSummary> {
        val needle = keyword.trim()
        if (needle.isEmpty() || introIndex.isEmpty()) return emptyList()
        return introIndex.values.filter { book ->
            SourceIds.kindOf(book.bookId) == kind && (
                book.summary.contains(needle, ignoreCase = true) ||
                    book.title.contains(needle, ignoreCase = true) ||
                    book.author.contains(needle, ignoreCase = true)
                )
        }.sortedByDescending { book ->
            (if (book.summary.contains(needle, ignoreCase = true)) 2 else 0) +
                (if (book.title.contains(needle, ignoreCase = true)) 1 else 0)
        }
    }

    private fun trimAndPersistIntroIndexAsync() {
        if (introIndexFile == null) return
        persistenceScope.launch {
            runCatching {
                synchronized(introIndexLock) {
                    if (introIndex.size > MAX_INTRO_INDEX_SIZE) {
                        val overflow = introIndex.size - MAX_INTRO_INDEX_SIZE
                        introIndex.keys.take(overflow).forEach { introIndex.remove(it) }
                    }
                    val array = JSONArray()
                    introIndex.values.forEach { book ->
                        array.put(
                            JSONObject().apply {
                                put("bookId", book.bookId)
                                put("title", book.title)
                                put("author", book.author)
                                put("authorId", book.authorId.orEmpty())
                                put("category", book.category)
                                put("coverUrl", book.coverUrl.orEmpty())
                                put("summary", book.summary)
                                put("wordCount", book.wordCount)
                                put("updatedAt", book.updatedAt)
                                put("status", book.status)
                            }
                        )
                    }
                    introIndexFile.parentFile?.mkdirs()
                    introIndexFile.writeText(array.toString(), Charsets.UTF_8)
                }
            }
        }
    }

    private fun loadIntroIndexFromDisk() {
        val file = introIndexFile ?: return
        if (!file.isFile) return
        val raw = file.readText(Charsets.UTF_8)
        if (raw.isBlank()) return
        val array = JSONArray(raw)
        synchronized(introIndexLock) {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val bookId = obj.optString("bookId").trim()
                val title = obj.optString("title").trim()
                val summary = obj.optString("summary").trim()
                if (bookId.isEmpty() || title.isEmpty() || summary.isEmpty()) continue
                introIndex[bookId] = BookSummary(
                    bookId = bookId,
                    title = title,
                    author = obj.optString("author"),
                    authorId = obj.optString("authorId").takeIf { it.isNotBlank() },
                    category = obj.optString("category"),
                    coverUrl = obj.optString("coverUrl").takeIf { it.isNotBlank() },
                    summary = summary,
                    wordCount = obj.optString("wordCount"),
                    updatedAt = obj.optString("updatedAt"),
                    status = obj.optString("status")
                )
            }
        }
    }
}
