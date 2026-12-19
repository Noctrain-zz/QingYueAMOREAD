package com.qingyue.reader.ui.screens.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.qingyue.reader.data.local.ReadingHistoryEntity
import com.qingyue.reader.data.model.BookDetail
import com.qingyue.reader.data.model.ChapterContent
import com.qingyue.reader.data.model.ChapterItem
import com.qingyue.reader.data.model.ChapterLoadResult
import com.qingyue.reader.data.model.ChapterParagraph
import com.qingyue.reader.data.model.ParagraphToken
import com.qingyue.reader.data.remote.SiteClient
import com.qingyue.reader.data.repository.BookRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

sealed interface ReaderRow {
    data class ChapterHeader(
        val chapterId: String,
        val title: String,
        val chapterIndex: Int
    ) : ReaderRow

    data class ParagraphRow(
        val chapterId: String,
        val chapterTitle: String,
        val chapterIndex: Int,
        val paragraphIndex: Int,
        val paragraph: ChapterParagraph
    ) : ReaderRow

    data class ChapterEndDivider(
        val chapterId: String,
        val hasNext: Boolean
    ) : ReaderRow
}

/** LazyColumn 稳定 key；同时用于数据变更时按锚点行精确保持阅读位置。 */
internal val ReaderRow.stableKey: String
    get() = when (this) {
        is ReaderRow.ChapterHeader -> "h_$chapterId"
        is ReaderRow.ParagraphRow -> "p_${chapterId}_$paragraphIndex"
        is ReaderRow.ChapterEndDivider -> "d_$chapterId"
    }

data class ReaderProgressSnapshot(
    val chapter: ChapterContent,
    val chapterIndex: Int,
    val totalChapters: Int,
    val scrollItemIndex: Int,
    val scrollItemOffset: Int,
    val progressPercent: Float
)

data class ReaderUiState(
    val bookDetail: BookDetail? = null,
    val catalogTracker: ReaderCatalogTracker = ReaderCatalogTracker(),
    val loadedChapters: List<ChapterContent> = emptyList(),
    val isLoadingInitial: Boolean = true,
    val isRefreshingChapter: Boolean = false,
    val isLoadingSubPages: Boolean = false,
    val isAppendingNext: Boolean = false,
    val appendNextError: String? = null,
    val appendNextIsChallengeError: Boolean = false,
    val errorMessage: String? = null,
    val isChallengeError: Boolean = false,
    val lastFailedChapterId: String = "",
    val isLoadingCatalogMore: Boolean = false,
    val isLoadingAllCatalog: Boolean = false,
    val isLoadingCatalogPage: Boolean = false,
    val catalogPageError: String? = null,
    val isCheckingUpdates: Boolean = false,
    val selectedCatalogPage: Int = 1,
    val isCatalogReversed: Boolean = false,
    val tocScrollTarget: Pair<Long, Int>? = null,
    val pendingRestoreOffset: Pair<Int, Int>? = null,
    val scrollResetSignal: Int = 0,
    val toastMessage: String? = null
) {
    val catalogChapters: List<ChapterItem>
        get() = catalogTracker.chapters
}

internal interface ReaderDataSource {
    fun getCachedBookCatalogPages(bookId: String): Map<Int, BookDetail>
    fun markChapterReadAsync(bookId: String, chapterId: String)
    fun getCachedChapterInMemory(chapterId: String, baseUrl: String? = null): ChapterContent?
    suspend fun getHistoryForBook(bookId: String): ReadingHistoryEntity?
    suspend fun getChapterFirstPage(chapterId: String, forceRefresh: Boolean = false): ChapterLoadResult
    suspend fun fetchChapterRemainingPages(
        chapterId: String,
        activeBaseUrl: String,
        baseContent: ChapterContent,
        remainingPageUrls: List<String>
    ): ChapterContent
    suspend fun getBookDetail(
        bookId: String,
        page: Int = 1,
        explicitUrl: String? = null,
        forceRefresh: Boolean = false
    ): BookDetail
    suspend fun toggleChapterBookmark(
        bookId: String,
        chapterId: String,
        chapterTitle: String,
        chapterIndex: Int
    ): Boolean
    suspend fun removeChapterBookmark(bookId: String, chapterId: String)
    suspend fun getChapterContent(chapterId: String, forceRefresh: Boolean = false): ChapterContent
    suspend fun prefetchChapter(chapterId: String)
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
    )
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
    )
    suspend fun toggleBookmark(
        bookId: String,
        title: String,
        author: String,
        category: String,
        coverUrl: String?,
        intro: String
    ): Boolean
}

private class RepositoryReaderDataSource(
    private val repo: BookRepository
) : ReaderDataSource {
    override fun getCachedBookCatalogPages(bookId: String): Map<Int, BookDetail> =
        repo.getCachedBookCatalogPages(bookId)

    override fun markChapterReadAsync(bookId: String, chapterId: String) =
        repo.markChapterReadAsync(bookId, chapterId)

    override fun getCachedChapterInMemory(chapterId: String, baseUrl: String?): ChapterContent? =
        repo.getCachedChapterInMemory(chapterId, baseUrl)

    override suspend fun getHistoryForBook(bookId: String): ReadingHistoryEntity? =
        repo.getHistoryForBook(bookId)

    override suspend fun getChapterFirstPage(chapterId: String, forceRefresh: Boolean): ChapterLoadResult =
        repo.getChapterFirstPage(chapterId, forceRefresh)

    override suspend fun fetchChapterRemainingPages(
        chapterId: String,
        activeBaseUrl: String,
        baseContent: ChapterContent,
        remainingPageUrls: List<String>
    ): ChapterContent = repo.fetchChapterRemainingPages(chapterId, activeBaseUrl, baseContent, remainingPageUrls)

    override suspend fun getBookDetail(
        bookId: String,
        page: Int,
        explicitUrl: String?,
        forceRefresh: Boolean
    ): BookDetail = repo.getBookDetail(bookId, page, explicitUrl, forceRefresh)

    override suspend fun toggleChapterBookmark(
        bookId: String,
        chapterId: String,
        chapterTitle: String,
        chapterIndex: Int
    ): Boolean = repo.toggleChapterBookmark(bookId, chapterId, chapterTitle, chapterIndex)

    override suspend fun removeChapterBookmark(bookId: String, chapterId: String) =
        repo.removeChapterBookmark(bookId, chapterId)

    override suspend fun getChapterContent(chapterId: String, forceRefresh: Boolean): ChapterContent =
        repo.getChapterContent(chapterId, forceRefresh)

    override suspend fun prefetchChapter(chapterId: String) =
        repo.prefetchChapter(chapterId)

    override suspend fun saveReadingProgress(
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
    ) = repo.saveReadingProgress(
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

    override fun saveReadingProgressAsync(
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
    ) = repo.saveReadingProgressAsync(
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

    override suspend fun toggleBookmark(
        bookId: String,
        title: String,
        author: String,
        category: String,
        coverUrl: String?,
        intro: String
    ): Boolean = repo.toggleBookmark(bookId, title, author, category, coverUrl, intro)
}

class ReaderViewModel internal constructor(
    private val dataSource: ReaderDataSource,
    private val bookId: String,
    private val customScope: CoroutineScope? = null
) : ViewModel() {

    constructor(repository: BookRepository, bookId: String) : this(
        dataSource = RepositoryReaderDataSource(repository),
        bookId = bookId,
        customScope = null
    )

    private val vmScope: CoroutineScope
        get() = customScope ?: viewModelScope

    private val _uiState = MutableStateFlow(ReaderUiState())
    val uiState: StateFlow<ReaderUiState> = _uiState.asStateFlow()

    private var initializedKey: String? = null
    private var chapterLoadJob: Job? = null
    private var catalogJob: Job? = null
    private var catalogPageJob: Job? = null
    private var chaseJob: Job? = null
    private var appendJob: Job? = null
    private var prefetchJob: Job? = null
    private var tocScrollSeq: Long = 0L

    @Volatile
    private var latestProgressSnapshot: ReaderProgressSnapshot? = null

    fun initialize(initialChapterId: String, restoreSavedOffset: Boolean) {
        val key = "$bookId|$initialChapterId"
        if (initializedKey == key && (_uiState.value.loadedChapters.isNotEmpty() || _uiState.value.isLoadingInitial)) {
            return
        }
        initializedKey = key

        val cachedPages = dataSource.getCachedBookCatalogPages(bookId)
        if (cachedPages.isNotEmpty()) {
            val seedDetail = cachedPages[1] ?: cachedPages.values.firstOrNull()
            _uiState.update { state ->
                val seededTracker = state.catalogTracker.seedFromCachedDetails(cachedPages)
                val targetPage = seededTracker.pageOfChapter(initialChapterId) ?: 1
                state.copy(
                    bookDetail = state.bookDetail ?: seedDetail,
                    catalogTracker = seededTracker,
                    selectedCatalogPage = targetPage
                )
            }
        }

        openChapterFresh(
            targetChapterId = initialChapterId,
            restoreOffset = restoreSavedOffset,
            forceRefresh = false
        )
    }

    fun onVerificationUpdated() {
        val state = _uiState.value
        if (state.loadedChapters.isEmpty() && state.errorMessage != null) {
            val targetId = state.lastFailedChapterId
            if (targetId.isNotBlank()) {
                openChapterFresh(targetId, restoreOffset = false, forceRefresh = false)
            }
            return
        }
        // 子分页因人机验证缺页或追加下一章失败时，验证通过后自动恢复
        val incomplete = state.loadedChapters.firstOrNull { !it.isComplete }
        if (incomplete != null && state.loadedChapters.size == 1) {
            openChapterFresh(incomplete.chapterId, restoreOffset = false, forceRefresh = true)
            return
        }
        if (state.appendNextError != null) {
            _uiState.update { it.copy(appendNextError = null, appendNextIsChallengeError = false) }
        }
    }

    fun markChapterRead(chapterId: String) {
        if (chapterId.isBlank()) return
        dataSource.markChapterReadAsync(bookId, chapterId)
    }

    fun openChapterFresh(
        targetChapterId: String,
        restoreOffset: Boolean,
        forceRefresh: Boolean = false
    ) {
        chapterLoadJob?.cancel()
        appendJob?.cancel()
        _uiState.update {
            it.copy(
                appendNextError = null,
                appendNextIsChallengeError = false,
                errorMessage = null,
                isChallengeError = false,
                isAppendingNext = false,
                pendingRestoreOffset = null,
                lastFailedChapterId = targetChapterId
            )
        }

        if (!forceRefresh) {
            val inMemory = _uiState.value.loadedChapters.firstOrNull {
                it.chapterId == targetChapterId && it.paragraphs.isNotEmpty() && it.isComplete
            } ?: dataSource.getCachedChapterInMemory(targetChapterId)

            if (inMemory != null && inMemory.paragraphs.isNotEmpty() && inMemory.isComplete) {
                markChapterRead(inMemory.chapterId)
                if (!restoreOffset) {
                    _uiState.update { state ->
                        state.copy(
                            loadedChapters = listOf(inMemory),
                            isLoadingInitial = false,
                            isRefreshingChapter = false,
                            isLoadingSubPages = false,
                            pendingRestoreOffset = null,
                            scrollResetSignal = state.scrollResetSignal + 1
                        )
                    }
                    chapterLoadJob = vmScope.launch {
                        ensureBookDetailAndChaseAsync(targetChapterId, null)
                    }
                } else {
                    chapterLoadJob = vmScope.launch {
                        val saved = dataSource.getHistoryForBook(bookId)
                        val restorePair = if (saved != null && saved.lastChapterId == targetChapterId) {
                            saved.scrollItemIndex.coerceAtLeast(0) to saved.scrollItemOffset
                        } else {
                            null
                        }
                        _uiState.update { state ->
                            state.copy(
                                loadedChapters = listOf(inMemory),
                                isLoadingInitial = false,
                                isRefreshingChapter = false,
                                isLoadingSubPages = false,
                                pendingRestoreOffset = restorePair,
                                scrollResetSignal = if (restorePair == null) state.scrollResetSignal + 1 else state.scrollResetSignal
                            )
                        }
                        ensureBookDetailAndChaseAsync(targetChapterId, saved?.chapterIndex)
                    }
                }
                return
            }
        }

        chapterLoadJob = vmScope.launch {
            _uiState.update {
                it.copy(
                    isLoadingInitial = !forceRefresh || it.loadedChapters.isEmpty(),
                    isRefreshingChapter = forceRefresh,
                    isLoadingSubPages = false
                )
            }

            val saved = if (restoreOffset && !forceRefresh) dataSource.getHistoryForBook(bookId) else null
            val restorePair = if (saved != null && saved.lastChapterId == targetChapterId) {
                saved.scrollItemIndex.coerceAtLeast(0) to saved.scrollItemOffset
            } else {
                null
            }
            _uiState.update { it.copy(pendingRestoreOffset = restorePair) }

            val stage1Result = runCatching {
                dataSource.getChapterFirstPage(targetChapterId, forceRefresh = forceRefresh)
            }

            stage1Result.onSuccess { stage1 ->
                val hasRemainingSubPages = stage1.remainingPageUrls.isNotEmpty()
                markChapterRead(stage1.content.chapterId)
                _uiState.update { state ->
                    state.copy(
                        loadedChapters = listOf(stage1.content),
                        isLoadingInitial = false,
                        isRefreshingChapter = false,
                        // 与 Stage 1 原子写入 isLoadingSubPages，避免一帧空窗导致提前消费偏移或追加下一章
                        isLoadingSubPages = hasRemainingSubPages,
                        scrollResetSignal = if (restorePair == null) state.scrollResetSignal + 1 else state.scrollResetSignal,
                        toastMessage = if (forceRefresh && !hasRemainingSubPages) "已重新加载本章" else state.toastMessage
                    )
                }
                ensureBookDetailAndChaseAsync(targetChapterId, saved?.chapterIndex)

                if (hasRemainingSubPages) {
                    runCatching {
                        dataSource.fetchChapterRemainingPages(
                            chapterId = targetChapterId,
                            activeBaseUrl = stage1.activeBaseUrl,
                            baseContent = stage1.content,
                            remainingPageUrls = stage1.remainingPageUrls
                        )
                    }.onSuccess { fullChapter ->
                        val displayChapter = withMissingSubPageNotice(fullChapter)
                        _uiState.update { state ->
                            state.copy(
                                loadedChapters = state.loadedChapters.map { ch ->
                                    if (ch.chapterId == displayChapter.chapterId) displayChapter else ch
                                },
                                toastMessage = when {
                                    !fullChapter.isComplete -> "本章有 ${fullChapter.missingSubPages} 页加载失败，可点顶栏刷新重试"
                                    forceRefresh -> "已重新加载本章"
                                    else -> state.toastMessage
                                }
                            )
                        }
                    }.onFailure { err ->
                        // 切章取消时 runCatching 会吞掉 CancellationException，必须重抛，
                        // 否则会弹出「…was cancelled」提示并把新章节的 isLoadingSubPages 错误置为 false
                        if (err is CancellationException) throw err
                        _uiState.update { state ->
                            state.copy(toastMessage = err.message ?: "本章后续分页加载失败，可点顶栏刷新重试")
                        }
                    }
                    _uiState.update { it.copy(isLoadingSubPages = false) }
                }
            }.onFailure { err ->
                if (err is CancellationException) throw err
                _uiState.update {
                    it.copy(
                        isLoadingInitial = false,
                        isRefreshingChapter = false,
                        isChallengeError = err is SiteClient.ChallengeRequiredException ||
                            err.message?.contains("人机验证") == true,
                        errorMessage = err.message ?: "章节加载失败",
                        toastMessage = if (forceRefresh) (err.message ?: "刷新本章失败") else it.toastMessage
                    )
                }
                ensureBookDetailAndChaseAsync(targetChapterId, saved?.chapterIndex)
            }
        }
    }

    fun refreshCurrentChapter(activeChapterId: String?) {
        val targetId = activeChapterId
            ?: _uiState.value.loadedChapters.firstOrNull()?.chapterId
            ?: _uiState.value.lastFailedChapterId
        if (targetId.isBlank()) return
        openChapterFresh(targetChapterId = targetId, restoreOffset = false, forceRefresh = true)
    }

    fun consumePendingRestoreOffset() {
        _uiState.update { it.copy(pendingRestoreOffset = null) }
    }

    fun clearToast() {
        _uiState.update { it.copy(toastMessage = null) }
    }

    fun consumeTocScrollTarget(seqId: Long) {
        _uiState.update { state ->
            if (state.tocScrollTarget?.first == seqId) state.copy(tocScrollTarget = null) else state
        }
    }

    fun retryAppendNext(activeChapterId: String? = null) {
        _uiState.update { it.copy(appendNextError = null, appendNextIsChallengeError = false) }
        appendNextChapter(activeChapterId)
    }

    fun syncTocSelectionOnOpen(activeChapterId: String?) {
        val state = _uiState.value
        if (state.isCatalogReversed) return
        val activePage = activeChapterId?.let { state.catalogTracker.pageOfChapter(it) } ?: return
        val pageChapters = state.catalogTracker.loadedPages[activePage].orEmpty()
        val localIdx = pageChapters.indexOfFirst { it.chapterId == activeChapterId }
        val scrollTarget = if (localIdx >= 0) ++tocScrollSeq to (localIdx - 2).coerceAtLeast(0) else null
        _uiState.update {
            it.copy(
                selectedCatalogPage = activePage,
                tocScrollTarget = scrollTarget
            )
        }
    }

    fun selectCatalogPage(
        page: Int,
        highlightLocalIndex: Int? = null,
        useReversedForHighlight: Boolean? = null
    ) {
        val safePage = page.coerceIn(1, _uiState.value.catalogTracker.totalPages.coerceAtLeast(1))
        val existing = _uiState.value.catalogTracker.loadedPages[safePage]
        if (existing != null) {
            catalogPageJob?.cancel()
            val scrollTarget = highlightLocalIndex?.let { rawIdx ->
                val rev = useReversedForHighlight ?: _uiState.value.isCatalogReversed
                val clamped = rawIdx.coerceIn(0, maxOf(0, existing.lastIndex))
                val targetIdx = if (rev) (existing.lastIndex - clamped).coerceAtLeast(0) else clamped
                ++tocScrollSeq to targetIdx
            } ?: (++tocScrollSeq to 0)
            _uiState.update {
                it.copy(
                    selectedCatalogPage = safePage,
                    isLoadingCatalogPage = false,
                    catalogPageError = null,
                    tocScrollTarget = scrollTarget
                )
            }
            return
        }

        catalogPageJob?.cancel()
        catalogPageJob = vmScope.launch {
            _uiState.update {
                it.copy(
                    selectedCatalogPage = safePage,
                    isLoadingCatalogPage = true,
                    catalogPageError = null
                )
            }
            val tracker = _uiState.value.catalogTracker
            val explicitUrl = tracker.pageUrlFor(safePage)
            runCatching {
                dataSource.getBookDetail(bookId, safePage, explicitUrl)
            }.onSuccess { detail ->
                _uiState.update { state ->
                    val updatedTracker = state.catalogTracker.withPage(
                        page = safePage,
                        pageChapters = detail.chapters,
                        reportedTotalPages = detail.totalPages,
                        nextPageUrl = detail.nextPageUrl,
                        reportedPageUrls = detail.pageUrls
                    )
                    val scrollTarget = highlightLocalIndex?.let { rawIdx ->
                        val rev = useReversedForHighlight ?: state.isCatalogReversed
                        val clamped = rawIdx.coerceIn(0, maxOf(0, detail.chapters.lastIndex))
                        val targetIdx = if (rev) (detail.chapters.lastIndex - clamped).coerceAtLeast(0) else clamped
                        ++tocScrollSeq to targetIdx
                    } ?: (++tocScrollSeq to 0)
                    state.copy(
                        catalogTracker = updatedTracker,
                        selectedCatalogPage = safePage,
                        isLoadingCatalogPage = false,
                        catalogPageError = null,
                        tocScrollTarget = scrollTarget
                    )
                }
            }.onFailure { err ->
                if (err is CancellationException) throw err
                val msg = err.message ?: "目录第 $safePage 页加载失败"
                _uiState.update {
                    it.copy(
                        isLoadingCatalogPage = false,
                        catalogPageError = msg,
                        toastMessage = msg
                    )
                }
            }
        }
    }

    fun toggleCatalogReverse(activeChapterId: String?) {
        val state = _uiState.value
        val nextReversed = !state.isCatalogReversed
        val totalPages = state.catalogTracker.totalPages.coerceAtLeast(1)
        _uiState.update { it.copy(isCatalogReversed = nextReversed) }
        if (nextReversed && totalPages > 1) {
            selectCatalogPage(totalPages)
        } else if (!nextReversed && totalPages > 1) {
            val targetPage = activeChapterId?.let { state.catalogTracker.pageOfChapter(it) } ?: 1
            selectCatalogPage(targetPage)
        } else {
            _uiState.update { it.copy(tocScrollTarget = ++tocScrollSeq to 0) }
        }
    }

    fun locateCurrentChapterInCatalog(activeChapterId: String?) {
        val targetId = activeChapterId ?: return
        val state = _uiState.value
        val page = state.catalogTracker.pageOfChapter(targetId)
        if (page != null) {
            val list = state.catalogTracker.loadedPages[page].orEmpty()
            val rawIdx = list.indexOfFirst { it.chapterId == targetId }.coerceAtLeast(0)
            val centeredRaw = rawIdx
            selectCatalogPage(page = page, highlightLocalIndex = centeredRaw)
            return
        }
        chaseCatalogForTarget(targetId, hintedChapterIndex = null, autoSelectOnFound = true)
    }

    fun jumpToChapterNumber(oneBasedChapterNumber: Int) {
        val tracker = _uiState.value.catalogTracker
        val (targetPage, localIdx) = tracker.estimatePageForChapterNumber(oneBasedChapterNumber)
        _uiState.update { it.copy(isCatalogReversed = false) }
        selectCatalogPage(
            page = targetPage,
            highlightLocalIndex = localIdx,
            useReversedForHighlight = false
        )
    }

    fun toggleChapterBookmark(chapterId: String, chapterTitle: String, chapterIndex: Int) {
        vmScope.launch {
            val added = dataSource.toggleChapterBookmark(
                bookId = bookId,
                chapterId = chapterId,
                chapterTitle = chapterTitle,
                chapterIndex = chapterIndex
            )
            _uiState.update {
                it.copy(toastMessage = if (added) "已标记关键章" else "已取消关键章标记")
            }
        }
    }

    fun removeChapterBookmark(chapterId: String) {
        vmScope.launch {
            dataSource.removeChapterBookmark(bookId, chapterId)
            _uiState.update { it.copy(toastMessage = "已取消关键章标记") }
        }
    }

    fun ensureChapterInCatalog(chapterId: String) {
        val tracker = _uiState.value.catalogTracker
        if (chapterId.isBlank() || tracker.loadedPages.isEmpty() || tracker.hasChapter(chapterId)) return
        if (chaseJob?.isActive == true) return
        val currentIdx = tracker.locateChapter(chapterId)?.globalIndex
        chaseCatalogForTarget(chapterId, currentIdx, autoSelectOnFound = false)
    }

    private fun ensureBookDetailAndChaseAsync(targetChapterId: String, hintedChapterIndex: Int?) {
        val existingDetail = _uiState.value.bookDetail
        if (existingDetail != null && _uiState.value.catalogTracker.loadedPages.containsKey(1)) {
            chaseCatalogForTarget(targetChapterId, hintedChapterIndex, autoSelectOnFound = false)
            return
        }
        if (catalogJob?.isActive == true) return
        catalogJob = vmScope.launch {
            val detail = runCatching { dataSource.getBookDetail(bookId, 1) }.getOrNull()
            if (detail != null) {
                _uiState.update { state ->
                    val updatedTracker = state.catalogTracker.withPage(
                        page = detail.currentPage,
                        pageChapters = detail.chapters,
                        reportedTotalPages = detail.totalPages,
                        nextPageUrl = detail.nextPageUrl,
                        reportedPageUrls = detail.pageUrls
                    )
                    state.copy(bookDetail = detail, catalogTracker = updatedTracker)
                }
                chaseCatalogForTarget(targetChapterId, hintedChapterIndex, autoSelectOnFound = false)
            }
        }
    }

    private fun chaseCatalogForTarget(
        targetChapterId: String,
        hintedChapterIndex: Int?,
        autoSelectOnFound: Boolean
    ) {
        chaseJob?.cancel()
        chaseJob = vmScope.launch {
            while (true) {
                val tracker = _uiState.value.catalogTracker
                val nextPage = tracker.nextPageToFetchForTarget(targetChapterId, hintedChapterIndex) ?: break
                val seqExplicitUrl = tracker.pageUrlFor(nextPage)
                val fetched = runCatching {
                    dataSource.getBookDetail(bookId, nextPage, seqExplicitUrl)
                }.getOrNull() ?: break

                var stopped = false
                _uiState.update { state ->
                    val updated = state.catalogTracker.withPage(
                        page = nextPage,
                        pageChapters = fetched.chapters,
                        reportedTotalPages = fetched.totalPages,
                        nextPageUrl = fetched.nextPageUrl,
                        reportedPageUrls = fetched.pageUrls,
                        isAutoChase = true
                    )
                    if (fetched.chapters.isEmpty() || updated.hasChapter(targetChapterId)) {
                        stopped = true
                    }
                    state.copy(catalogTracker = updated)
                }
                if (stopped) {
                    if (autoSelectOnFound) {
                        val foundPage = _uiState.value.catalogTracker.pageOfChapter(targetChapterId)
                        if (foundPage != null) {
                            val list = _uiState.value.catalogTracker.loadedPages[foundPage].orEmpty()
                            val rawIdx = list.indexOfFirst { it.chapterId == targetIdSafe(targetChapterId) }.coerceAtLeast(0)
                            selectCatalogPage(page = foundPage, highlightLocalIndex = rawIdx)
                        }
                    }
                    break
                }
            }
        }
    }

    private fun targetIdSafe(id: String): String = id

    fun loadMoreCatalogPage() {
        val tracker = _uiState.value.catalogTracker
        val nextPage = tracker.nextSequentialPage ?: return
        if (_uiState.value.isLoadingCatalogMore || _uiState.value.isLoadingAllCatalog) return

        vmScope.launch {
            _uiState.update { it.copy(isLoadingCatalogMore = true) }
            val explicitUrl = tracker.pageUrlFor(nextPage)
            runCatching {
                dataSource.getBookDetail(bookId, nextPage, explicitUrl)
            }.onSuccess { d ->
                _uiState.update { state ->
                    state.copy(
                        catalogTracker = state.catalogTracker.withPage(
                            page = nextPage,
                            pageChapters = d.chapters,
                            reportedTotalPages = d.totalPages,
                            nextPageUrl = d.nextPageUrl,
                            reportedPageUrls = d.pageUrls
                        )
                    )
                }
            }.onFailure { err ->
                _uiState.update { it.copy(toastMessage = err.message ?: "目录加载失败") }
            }
            _uiState.update { it.copy(isLoadingCatalogMore = false) }
        }
    }

    fun loadRemainingCatalogPages() {
        val currentTracker = _uiState.value.catalogTracker
        if (_uiState.value.isLoadingAllCatalog || currentTracker.isFullyLoaded) return
        vmScope.launch {
            _uiState.update { it.copy(isLoadingAllCatalog = true) }
            val missingPages = (1..currentTracker.totalPages).filter { !currentTracker.loadedPages.containsKey(it) }
            val semaphore = Semaphore(3)
            val fetchedPairs = missingPages.map { p ->
                async {
                    semaphore.withPermit {
                        p to runCatching {
                            dataSource.getBookDetail(bookId, p, currentTracker.pageUrlFor(p))
                        }.getOrNull()
                    }
                }
            }.awaitAll()

            _uiState.update { state ->
                var updated = state.catalogTracker
                fetchedPairs.forEach { (page, detail) ->
                    if (detail != null && detail.chapters.isNotEmpty()) {
                        updated = updated.withPage(
                            page = page,
                            pageChapters = detail.chapters,
                            reportedTotalPages = detail.totalPages,
                            nextPageUrl = detail.nextPageUrl,
                            reportedPageUrls = detail.pageUrls
                        )
                    }
                }
                state.copy(
                    catalogTracker = updated,
                    isLoadingAllCatalog = false,
                    toastMessage = "已加载全部目录"
                )
            }
        }
    }

    fun checkForUpdates() {
        if (_uiState.value.isCheckingUpdates) return
        val oldTracker = _uiState.value.catalogTracker
        val oldTotalPages = oldTracker.totalPages
        val hadOldTailLoaded = oldTracker.loadedPages.containsKey(oldTotalPages)
        val oldTailChapterId = if (hadOldTailLoaded) {
            oldTracker.loadedPages[oldTotalPages]?.lastOrNull()?.chapterId
        } else {
            null
        }

        vmScope.launch {
            _uiState.update { it.copy(isCheckingUpdates = true) }
            runCatching {
                val page1 = dataSource.getBookDetail(bookId, 1, forceRefresh = true)
                val refreshedPages = linkedMapOf<Int, BookDetail>()
                refreshedPages[page1.currentPage.coerceAtLeast(1)] = page1

                var tempTracker = ReaderCatalogTracker().withPage(
                    page = page1.currentPage,
                    pageChapters = page1.chapters,
                    reportedTotalPages = page1.totalPages,
                    nextPageUrl = page1.nextPageUrl,
                    reportedPageUrls = page1.pageUrls
                )
                val newTotalPages = tempTracker.totalPages
                val tailPagesToRefresh = linkedSetOf<Int>()
                if (newTotalPages > 1) {
                    if (oldTotalPages in 2..newTotalPages) {
                        tailPagesToRefresh.add(oldTotalPages)
                    }
                    tailPagesToRefresh.add(newTotalPages)
                }

                // 强制刷新原末页与最新末页，确保多页长篇可以及时发现新章节
                tailPagesToRefresh.sorted().forEach { targetPage ->
                    val explicitUrl = tempTracker.pageUrlFor(targetPage) ?: oldTracker.pageUrlFor(targetPage)
                    val refreshed = dataSource.getBookDetail(
                        bookId = bookId,
                        page = targetPage,
                        explicitUrl = explicitUrl,
                        forceRefresh = true
                    )
                    refreshedPages[targetPage] = refreshed
                    tempTracker = tempTracker.withPage(
                        page = targetPage,
                        pageChapters = refreshed.chapters,
                        reportedTotalPages = refreshed.totalPages,
                        nextPageUrl = refreshed.nextPageUrl,
                        reportedPageUrls = refreshed.pageUrls
                    )
                }

                Triple(page1, refreshedPages, tempTracker.totalPages)
            }.onSuccess { (page1, refreshedPages, newTotalPages) ->
                val newTailChapterId = refreshedPages[newTotalPages]?.chapters?.lastOrNull()?.chapterId
                    ?: page1.chapters.lastOrNull()?.chapterId
                val hasNewChapters = newTotalPages > oldTotalPages ||
                    (hadOldTailLoaded && newTailChapterId != null && newTailChapterId != oldTailChapterId)
                _uiState.update { state ->
                    var merged = state.catalogTracker
                    refreshedPages.entries.sortedBy { it.key }.forEach { (p, detail) ->
                        merged = merged.withPage(
                            page = p,
                            pageChapters = detail.chapters,
                            reportedTotalPages = maxOf(detail.totalPages, newTotalPages),
                            nextPageUrl = detail.nextPageUrl,
                            reportedPageUrls = detail.pageUrls
                        )
                    }
                    state.copy(
                        bookDetail = page1,
                        catalogTracker = merged,
                        isCheckingUpdates = false,
                        appendNextError = if (hasNewChapters) null else state.appendNextError,
                        toastMessage = if (hasNewChapters) "发现新章节，继续下滑即可阅读" else "已是最新目录"
                    )
                }
            }.onFailure { err ->
                if (err is CancellationException) throw err
                _uiState.update {
                    it.copy(
                        isCheckingUpdates = false,
                        toastMessage = err.message ?: "检查更新失败"
                    )
                }
            }
        }
    }

    fun appendNextChapter(activeChapterId: String?) {
        val state = _uiState.value
        // 首章或上一批续章仍在拉取后续分页时不追加下一章：否则分页内容会插入到读者当前位置上方并引起跳动
        if (state.isLoadingInitial || state.isLoadingSubPages || state.isAppendingNext || state.appendNextError != null) return
        val tail = state.loadedChapters.lastOrNull() ?: return
        val nextId = resolveNextChapterId(tail, state.catalogTracker) ?: return
        if (state.loadedChapters.any { it.chapterId == nextId }) return

        appendJob?.cancel()
        appendJob = vmScope.launch {
            _uiState.update {
                it.copy(
                    isAppendingNext = true,
                    appendNextError = null,
                    appendNextIsChallengeError = false
                )
            }
            val stage1Result = runCatching { dataSource.getChapterFirstPage(nextId) }
            stage1Result.onSuccess { stage1 ->
                val hasRemainingSubPages = stage1.remainingPageUrls.isNotEmpty()
                _uiState.update { cur ->
                    if (cur.loadedChapters.any { it.chapterId == stage1.content.chapterId }) {
                        return@update cur.copy(isAppendingNext = false)
                    }
                    var updatedChapters = cur.loadedChapters + stage1.content
                    while (updatedChapters.size > MAX_LOADED_CHAPTERS) {
                        val head = updatedChapters.first()
                        val secondId = updatedChapters.getOrNull(1)?.chapterId
                        if (head.chapterId != activeChapterId && secondId != activeChapterId) {
                            // 阅读位置由 ReaderScreen 按锚点行 key 重新定位，不再用行数差值二次补偿
                            updatedChapters = updatedChapters.drop(1)
                        } else {
                            break
                        }
                    }
                    cur.copy(
                        loadedChapters = updatedChapters,
                        isAppendingNext = false,
                        isLoadingSubPages = hasRemainingSubPages,
                        appendNextError = null,
                        appendNextIsChallengeError = false
                    )
                }

                if (hasRemainingSubPages) {
                    try {
                        runCatching {
                            dataSource.fetchChapterRemainingPages(
                                chapterId = nextId,
                                activeBaseUrl = stage1.activeBaseUrl,
                                baseContent = stage1.content,
                                remainingPageUrls = stage1.remainingPageUrls
                            )
                        }.onSuccess { fullChapter ->
                            val displayChapter = withMissingSubPageNotice(fullChapter)
                            _uiState.update { cur ->
                                cur.copy(
                                    loadedChapters = cur.loadedChapters.map { ch ->
                                        if (ch.chapterId == displayChapter.chapterId) displayChapter else ch
                                    },
                                    toastMessage = if (!fullChapter.isComplete) {
                                        "本章有 ${fullChapter.missingSubPages} 页加载失败，可点顶栏刷新重试"
                                    } else {
                                        cur.toastMessage
                                    }
                                )
                            }
                        }.onFailure { err ->
                            if (err is CancellationException) throw err
                            _uiState.update { cur ->
                                cur.copy(toastMessage = err.message ?: "下一章后续分页加载失败，可点顶栏刷新重试")
                            }
                        }
                    } finally {
                        _uiState.update { it.copy(isLoadingSubPages = false) }
                    }
                }
            }.onFailure { err ->
                // 被 openChapterFresh 取消时不得写入 appendNextError，否则后续章节会被卡住直到手动重试
                if (err is CancellationException) throw err
                _uiState.update {
                    it.copy(
                        isAppendingNext = false,
                        appendNextIsChallengeError = err is SiteClient.ChallengeRequiredException ||
                            err.message?.contains("人机验证") == true,
                        appendNextError = err.message ?: "下一章加载失败"
                    )
                }
            }
        }
    }

    fun scheduleAdjacentPrefetch(activeChapterId: String?, prevChapterId: String?, nextChapterId: String?) {
        val state = _uiState.value
        if (state.isLoadingInitial || state.isLoadingSubPages || state.isAppendingNext || activeChapterId == null) return
        prefetchJob?.cancel()
        prefetchJob = vmScope.launch {
            delay(900L)
            nextChapterId?.let { runCatching { dataSource.prefetchChapter(it) } }
            prevChapterId?.let { runCatching { dataSource.prefetchChapter(it) } }
        }
    }

    fun updateLatestProgressSnapshot(snapshot: ReaderProgressSnapshot) {
        latestProgressSnapshot = snapshot
    }

    suspend fun persistProgress(snapshot: ReaderProgressSnapshot) {
        latestProgressSnapshot = snapshot
        persistProgress(
            chapter = snapshot.chapter,
            chapterIndex = snapshot.chapterIndex,
            totalChapters = snapshot.totalChapters,
            scrollItemIndex = snapshot.scrollItemIndex,
            scrollItemOffset = snapshot.scrollItemOffset,
            progressPercent = snapshot.progressPercent
        )
    }

    fun saveProgressAsync(snapshot: ReaderProgressSnapshot) {
        latestProgressSnapshot = snapshot
        saveProgressAsync(
            chapter = snapshot.chapter,
            chapterIndex = snapshot.chapterIndex,
            totalChapters = snapshot.totalChapters,
            scrollItemIndex = snapshot.scrollItemIndex,
            scrollItemOffset = snapshot.scrollItemOffset,
            progressPercent = snapshot.progressPercent
        )
    }

    fun flushLatestProgressAsync() {
        val snap = latestProgressSnapshot ?: return
        saveProgressAsync(snap)
    }

    override fun onCleared() {
        super.onCleared()
        flushLatestProgressAsync()
    }

    suspend fun persistProgress(
        chapter: ChapterContent,
        chapterIndex: Int,
        totalChapters: Int,
        scrollItemIndex: Int,
        scrollItemOffset: Int,
        progressPercent: Float
    ) {
        val detail = _uiState.value.bookDetail
        dataSource.saveReadingProgress(
            bookId = bookId,
            title = detail?.title ?: chapter.bookTitle ?: "未知书名",
            author = detail?.author.orEmpty(),
            category = detail?.category.orEmpty(),
            coverUrl = detail?.coverUrl,
            chapterId = chapter.chapterId,
            chapterTitle = chapter.title,
            chapterIndex = chapterIndex,
            totalChapters = totalChapters,
            scrollItemIndex = scrollItemIndex,
            scrollItemOffset = scrollItemOffset,
            progressPercent = progressPercent
        )
    }

    fun saveProgressAsync(
        chapter: ChapterContent,
        chapterIndex: Int,
        totalChapters: Int,
        scrollItemIndex: Int,
        scrollItemOffset: Int,
        progressPercent: Float
    ) {
        val detail = _uiState.value.bookDetail
        dataSource.saveReadingProgressAsync(
            bookId = bookId,
            title = detail?.title ?: chapter.bookTitle ?: "未知书名",
            author = detail?.author.orEmpty(),
            category = detail?.category.orEmpty(),
            coverUrl = detail?.coverUrl,
            chapterId = chapter.chapterId,
            chapterTitle = chapter.title,
            chapterIndex = chapterIndex,
            totalChapters = totalChapters,
            scrollItemIndex = scrollItemIndex,
            scrollItemOffset = scrollItemOffset,
            progressPercent = progressPercent
        )
    }

    fun toggleBookmark(activeChapter: ChapterContent?) {
        vmScope.launch {
            val detail = _uiState.value.bookDetail
            dataSource.toggleBookmark(
                bookId = bookId,
                title = detail?.title ?: activeChapter?.bookTitle ?: "书籍 $bookId",
                author = detail?.author.orEmpty(),
                category = detail?.category.orEmpty(),
                coverUrl = detail?.coverUrl,
                intro = detail?.intro.orEmpty()
            )
        }
    }

    companion object {
        private const val MAX_LOADED_CHAPTERS = 6

        /** 分页重试后仍不完整时，在章末追加醒目提示段落，避免读者无感知地跳过缺失内容。 */
        internal fun withMissingSubPageNotice(content: ChapterContent): ChapterContent {
            if (content.isComplete) return content
            val notice = ChapterParagraph(
                listOf(
                    ParagraphToken.Text(
                        "（本章有 ${content.missingSubPages} 页内容加载失败，请点击屏幕呼出菜单后使用顶栏「刷新本章」重试）"
                    )
                )
            )
            return content.copy(paragraphs = content.paragraphs + notice)
        }

        fun resolveNextChapterId(current: ChapterContent, tracker: ReaderCatalogTracker): String? {
            return tracker.adjacentChapterId(current.chapterId, +1) ?: current.nextChapterId
        }

        fun resolvePrevChapterId(current: ChapterContent, tracker: ReaderCatalogTracker): String? {
            return tracker.adjacentChapterId(current.chapterId, -1) ?: current.prevChapterId
        }

        fun resolveNextChapterId(current: ChapterContent, catalog: List<ChapterItem>): String? {
            val idx = catalog.indexOfFirst { it.chapterId == current.chapterId }
            if (idx >= 0 && idx + 1 < catalog.size) {
                return catalog[idx + 1].chapterId
            }
            return current.nextChapterId
        }

        fun resolvePrevChapterId(current: ChapterContent, catalog: List<ChapterItem>): String? {
            val idx = catalog.indexOfFirst { it.chapterId == current.chapterId }
            if (idx > 0) {
                return catalog[idx - 1].chapterId
            }
            return current.prevChapterId
        }

        fun factory(repository: BookRepository, bookId: String): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return ReaderViewModel(repository, bookId) as T
                }
            }
    }
}
