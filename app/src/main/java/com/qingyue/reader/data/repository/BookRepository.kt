package com.qingyue.reader.data.repository

import com.qingyue.reader.data.local.AppDatabase
import com.qingyue.reader.data.local.BookmarkEntity
import com.qingyue.reader.data.local.ChapterCacheEntity
import com.qingyue.reader.data.local.ParagraphSerializer
import com.qingyue.reader.data.local.ReadingHistoryEntity
import com.qingyue.reader.data.local.UserPreferencesRepository
import com.qingyue.reader.data.model.BookDetail
import com.qingyue.reader.data.model.ChapterContent
import com.qingyue.reader.data.model.ChapterLoadResult
import com.qingyue.reader.data.model.ChapterParagraph
import com.qingyue.reader.data.model.HomeData
import com.qingyue.reader.data.model.MirrorEntry
import com.qingyue.reader.data.model.PagedBooks
import com.qingyue.reader.data.model.RankBoard
import com.qingyue.reader.data.model.SiteCatalog
import com.qingyue.reader.data.remote.SiteClient
import com.qingyue.reader.data.remote.SiteParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

class BookRepository(
    private val siteClient: SiteClient,
    private val db: AppDatabase,
    val preferences: UserPreferencesRepository
) {
    private val historyDao = db.readingHistoryDao()
    private val bookmarkDao = db.bookmarkDao()
    private val cacheDao = db.chapterCacheDao()
    private val persistenceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val memoryCacheLock = Any()
    private val memoryChapterCache = object : LinkedHashMap<String, ChapterContent>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ChapterContent>?): Boolean {
            return size > MAX_MEMORY_CHAPTERS
        }
    }
    private val pseudoStaticChapterRoute = ConcurrentHashMap<String, Boolean>()
    private val inFlightPrefetches = ConcurrentHashMap<String, Deferred<ChapterContent>>()

    @Volatile
    private var lastActiveBaseUrl: String? = null

    companion object {
        private const val CACHE_KEY_PREFIX = "v2|"
        private const val MAX_MEMORY_CHAPTERS = 12
    }

    init {
        persistenceScope.launch {
            runCatching { cacheDao.deleteLegacyCache(CACHE_KEY_PREFIX) }
        }
    }

    @Volatile
    private var cachedMirrors: List<MirrorEntry> = SiteCatalog.DEFAULT_MIRRORS.map {
        MirrorEntry(url = it, label = it.removePrefix("https://"), isAvailable = true)
    }

    fun getOkHttpClient() = siteClient.okHttpClient

    fun getKnownMirrors(): List<MirrorEntry> = cachedMirrors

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

    suspend fun getHome(): HomeData = withMirrorFailover { baseUrl ->
        val html = siteClient.getHtml(baseUrl, "/")
        SiteParser.parseHome(html, baseUrl)
    }

    suspend fun getShuku(
        categoryId: String,
        order: String,
        finishedOnly: Boolean,
        page: Int,
        explicitUrl: String? = null
    ): PagedBooks = withMirrorFailover { baseUrl ->
        if (!explicitUrl.isNullOrBlank()) {
            val html = siteClient.getHtml(baseUrl, explicitUrl)
            return@withMirrorFailover SiteParser.parseShuku(html, baseUrl, page)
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
                return@withMirrorFailover parsed
            }
            if (attempt.isFailure) {
                val err = attempt.exceptionOrNull()
                lastError = err
                // Abort same-host fallback if network timed out or failed (not HTTP 404)
                if (err !is SiteClient.HttpStatusException || err.code != 404) {
                    throw err!!
                }
            } else if (path == candidates.last() && parsed != null) {
                return@withMirrorFailover parsed
            }
        }
        throw (lastError ?: IOException("书库加载失败"))
    }

    suspend fun getTopRanks(): List<RankBoard> = withMirrorFailover { baseUrl ->
        try {
            val html = siteClient.getHtml(baseUrl, "/rank.html")
            val parsed = SiteParser.parseTop(html, baseUrl)
            if (parsed.isNotEmpty()) return@withMirrorFailover parsed
        } catch (e: SiteClient.HttpStatusException) {
            if (e.code != 404) throw e
        }

        val fallbackHtml = siteClient.getHtml(baseUrl, "/wap.php?action=top")
        SiteParser.parseTop(fallbackHtml, baseUrl)
    }

    suspend fun search(
        keyword: String,
        page: Int,
        nextUrl: String? = null,
        saveRecent: Boolean = true
    ): PagedBooks = withMirrorFailover { baseUrl ->
        if (page == 1 && saveRecent) {
            preferences.addRecentSearch(keyword)
        }
        val html = siteClient.postSearchHtml(baseUrl, keyword, page, nextUrl, useGbk = false)
        val parsed = SiteParser.parseSearch(html, baseUrl, page)
        if (page == 1 && parsed.books.isEmpty() && html.contains("GBK", ignoreCase = true)) {
            val gbkHtml = siteClient.postSearchHtml(baseUrl, keyword, page, nextUrl, useGbk = true)
            return@withMirrorFailover SiteParser.parseSearch(gbkHtml, baseUrl, page)
        }
        parsed
    }

    suspend fun getAuthorBooks(authorId: String?, authorName: String): PagedBooks =
        withMirrorFailover { baseUrl ->
            if (!authorId.isNullOrBlank()) {
                try {
                    val html = siteClient.getHtml(baseUrl, "/writer/$authorId.html")
                    val parsed = SiteParser.parseAuthorBooks(html, baseUrl, authorName)
                    if (parsed.books.isNotEmpty()) return@withMirrorFailover parsed
                } catch (e: SiteClient.HttpStatusException) {
                    if (e.code != 404) throw e
                }
                val wapHtml = siteClient.getHtml(baseUrl, "/wap.php?action=list&type=zuozhe&id=$authorId")
                return@withMirrorFailover SiteParser.parseAuthorBooks(wapHtml, baseUrl, authorName)
            }

            val cleanName = authorName.trim()
            if (cleanName.isEmpty()) {
                return@withMirrorFailover PagedBooks("作者作品集", emptyList(), 1, 1, null)
            }

            // Search by author name (without saving into user's search history)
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
                    return@withMirrorFailover writerResult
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
        }

    suspend fun getBookDetail(
        bookId: String,
        page: Int = 1,
        explicitUrl: String? = null
    ): BookDetail = withMirrorFailover { baseUrl ->
        if (!explicitUrl.isNullOrBlank()) {
            val html = siteClient.getHtml(baseUrl, explicitUrl)
            return@withMirrorFailover SiteParser.parseBookDetail(html, baseUrl, bookId, page)
        }

        if (page == 1) {
            try {
                val html = siteClient.getHtml(baseUrl, "/list/$bookId.html")
                val staticDetail = SiteParser.parseBookDetail(html, baseUrl, bookId, page)
                if (staticDetail.chapters.isNotEmpty() || staticDetail.intro.isNotBlank()) {
                    return@withMirrorFailover staticDetail
                }
            } catch (e: SiteClient.HttpStatusException) {
                if (e.code != 404) throw e
            }
        }

        val wapPath = buildString {
            append("/wap.php?action=list&id=$bookId")
            if (page > 1) append("&pageno=$page")
        }
        val wapHtml = siteClient.getHtml(baseUrl, wapPath)
        SiteParser.parseBookDetail(wapHtml, baseUrl, bookId, page)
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
        val currentBase = preferences.getBaseUrl()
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
                val stage1 = loadChapterFirstPageRemote(chapterId)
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
        val currentBase = preferences.getBaseUrl()
        if (currentBase.isBlank()) {
            throw IOException("尚未配置书源域名，请前往「设置 → 书源与网络」填写可用站点地址")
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

        return loadChapterFirstPageRemote(chapterId)
    }

    private suspend fun loadChapterFirstPageRemote(chapterId: String): ChapterLoadResult {
        val (firstPage, activeBase) = withMirrorFailoverWithBase { baseUrl ->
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

        val subPages = coroutineScope {
            remainingPageUrls.map { subUrl ->
                async {
                    runCatching {
                        val subHtml = siteClient.getHtml(activeBaseUrl, subUrl)
                        SiteParser.parseChapterPage(subHtml, activeBaseUrl, chapterId)
                    }.getOrNull()
                }
            }.awaitAll()
        }

        val loadedSubPages = subPages.filterNotNull()
        val pageParagraphLists = mutableListOf<List<ChapterParagraph>>()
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

    private suspend fun <T> withMirrorFailover(block: suspend (baseUrl: String) -> T): T {
        return withMirrorFailoverWithBase(block).first
    }

    private suspend fun <T> withMirrorFailoverWithBase(block: suspend (baseUrl: String) -> T): Pair<T, String> {
        val currentBase = preferences.getBaseUrl()
        if (currentBase.isBlank()) {
            val fallbackMirror = SiteCatalog.DEFAULT_MIRRORS
                .map { UserPreferencesRepository.normalizeBaseUrl(it) }
                .firstOrNull { it.isNotBlank() && it !in SiteCatalog.DEPRECATED_URLS }
                ?: throw IOException("尚未配置书源域名，请前往「设置 → 书源与网络」填写可用站点地址")
            val result = block(fallbackMirror)
            preferences.setBaseUrl(fallbackMirror)
            return result to fallbackMirror
        }

        val firstAttempt = runCatching { block(currentBase) }
        if (firstAttempt.isSuccess) {
            return firstAttempt.getOrThrow() to currentBase
        }

        val primaryErr = firstAttempt.exceptionOrNull()
        val releaseMirrors = if (SiteCatalog.RELEASE_PAGE_URL.isNotBlank()) {
            runCatching { syncMirrorsFromReleasePage().getOrNull() }.getOrNull().orEmpty()
        } else {
            emptyList()
        }
        val candidates = (
            releaseMirrors.filter { it.isAvailable }.map { it.url } +
                SiteCatalog.DEFAULT_MIRRORS
            )
            .map { UserPreferencesRepository.normalizeBaseUrl(it) }
            .distinct()
            .filter { it.isNotBlank() && it != currentBase && it !in SiteCatalog.DEPRECATED_URLS }
            .take(2)

        for (candidate in candidates) {
            val attempt = runCatching { block(candidate) }
            if (attempt.isSuccess) {
                preferences.setBaseUrl(candidate)
                return attempt.getOrThrow() to candidate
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

    suspend fun deleteHistory(bookId: String) = historyDao.deleteByBookId(bookId)

    suspend fun clearHistory() = historyDao.clearAll()

    suspend fun clearChapterCache() {
        synchronized(memoryCacheLock) {
            memoryChapterCache.clear()
        }
        cacheDao.clearAll()
    }

    suspend fun testDomainConnection(url: String): Result<Long> {
        val normalized = UserPreferencesRepository.normalizeBaseUrl(url)
        if (normalized.isBlank()) {
            return Result.failure(IOException("请先填写有效的书源域名"))
        }
        return siteClient.testConnection(normalized)
    }
}
