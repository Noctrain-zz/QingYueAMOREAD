package com.qingyue.reader.data.model

import com.qingyue.reader.BuildConfig

data class BookSummary(
    val bookId: String,
    val title: String,
    val author: String = "",
    val authorId: String? = null,
    val category: String = "",
    val coverUrl: String? = null,
    val summary: String = "",
    val latestChapterTitle: String = "",
    val latestChapterId: String? = null,
    val wordCount: String = "",
    val updatedAt: String = "",
    val status: String = ""
)

data class HomeData(
    val featuredBanners: List<BookSummary>,
    val hotFeatured: BookSummary?,
    val hotList: List<BookSummary>,
    val newBooks: List<BookSummary>,
    val finishedBooks: List<BookSummary>,
    val rankBoards: List<RankBoard>,
    val recentUpdates: List<BookSummary>
)

data class RankItem(
    val rank: Int,
    val bookId: String,
    val title: String,
    val author: String
)

data class RankTab(
    val title: String,
    val items: List<RankItem>
)

data class RankBoard(
    val boardTitle: String,
    val tabs: List<RankTab>
)

data class PagedBooks(
    val title: String,
    val books: List<BookSummary>,
    val currentPage: Int,
    val totalPages: Int,
    val nextPageUrl: String?,
    val prevPageUrl: String? = null,
    val pageUrls: Map<Int, String> = emptyMap()
)

data class ChapterItem(
    val chapterId: String,
    val title: String,
    val updatedAt: String = ""
)

data class BookDetail(
    val bookId: String,
    val title: String,
    val author: String,
    val authorId: String?,
    val category: String,
    val wordCount: String,
    val popularity: String,
    val status: String,
    val isSerialized: Boolean,
    val coverUrl: String?,
    val updatedAt: String,
    val intro: String,
    val firstChapterId: String?,
    val latestChapters: List<ChapterItem>,
    val chapters: List<ChapterItem>,
    val currentPage: Int,
    val totalPages: Int,
    val nextPageUrl: String?,
    val pageUrls: Map<Int, String> = emptyMap(),
    val relatedBooks: List<BookSummary> = emptyList()
)

sealed interface ParagraphToken {
    data class Text(val text: String) : ParagraphToken
    data class InlineImage(
        val url: String,
        val alt: String = "",
        val widthHint: Int? = null,
        val heightHint: Int? = null
    ) : ParagraphToken
}

data class ChapterParagraph(
    val tokens: List<ParagraphToken>
) {
    val isPlainText: Boolean
        get() = tokens.all { it is ParagraphToken.Text }

    fun plainText(): String = buildString {
        tokens.forEach { token ->
            when (token) {
                is ParagraphToken.Text -> append(token.text)
                is ParagraphToken.InlineImage -> append(token.alt.ifBlank { "[图]" })
            }
        }
    }
}

data class ParsedChapterPage(
    val chapterId: String,
    val title: String,
    val bookId: String?,
    val bookTitle: String?,
    val prevChapterId: String?,
    val nextChapterId: String?,
    val paragraphs: List<ChapterParagraph>,
    val remainingPageUrls: List<String>
)

data class ChapterContent(
    val chapterId: String,
    val bookId: String?,
    val bookTitle: String?,
    val title: String,
    val prevChapterId: String?,
    val nextChapterId: String?,
    val paragraphs: List<ChapterParagraph>,
    /** 多分页章节中重试后仍未能抓取的子分页数；> 0 表示内容不完整，禁止写入缓存。 */
    val missingSubPages: Int = 0
) {
    val isComplete: Boolean
        get() = missingSubPages <= 0
}

data class ChapterLoadResult(
    val content: ChapterContent,
    val remainingPageUrls: List<String>,
    val activeBaseUrl: String
)

enum class ReaderTheme(val id: String, val label: String) {
    WHITE("white", "纯白"),
    GREEN("green", "护眼"),
    BLACK("black", "纯黑");

    companion object {
        fun fromId(id: String?): ReaderTheme = entries.firstOrNull { it.id == id } ?: WHITE
    }
}

enum class AppThemeMode(val id: String, val label: String) {
    SYSTEM("system", "跟随系统"),
    LIGHT("light", "始终浅色"),
    DARK("dark", "始终深色");

    companion object {
        fun fromId(id: String?): AppThemeMode = entries.firstOrNull { it.id == id } ?: SYSTEM
    }
}

data class CategoryOption(
    val id: String,
    val label: String
)

data class SortOption(
    val order: String,
    val label: String
)

data class MirrorEntry(
    val url: String,
    val label: String,
    val isAvailable: Boolean
)

enum class SiteSourceKind(val id: String, val label: String) {
    PRIMARY_BRANCH("primary", "主书源"),
    BACKUP_LEGACY("backup", "备用书源");

    companion object {
        fun fromId(id: String?): SiteSourceKind = entries.firstOrNull { it.id == id }
            ?: SiteCatalog.DEFAULT_SOURCE_KIND
    }
}

object SourceIds {
    const val PRIMARY_PREFIX = "b1_"

    fun isPrimaryId(id: String): Boolean = id.startsWith(PRIMARY_PREFIX)

    fun kindOf(id: String): SiteSourceKind =
        if (isPrimaryId(id)) SiteSourceKind.PRIMARY_BRANCH else SiteSourceKind.BACKUP_LEGACY

    fun encodePrimaryBookId(rawBookId: String): String {
        val clean = rawBookId.trim()
        return if (clean.isEmpty() || isPrimaryId(clean)) clean else "$PRIMARY_PREFIX$clean"
    }

    fun decodeRawBookId(bookId: String): String = bookId.removePrefix(PRIMARY_PREFIX)

    fun encodePrimaryChapterId(rawBookId: String, rawChapterId: String): String {
        val cleanBook = decodeRawBookId(rawBookId).trim()
        val cleanChapter = rawChapterId.trim()
        if (cleanBook.isEmpty() || cleanChapter.isEmpty()) return cleanChapter
        return "$PRIMARY_PREFIX${cleanBook}_$cleanChapter"
    }

    fun decodePrimaryChapterId(chapterId: String): Pair<String, String>? {
        if (!isPrimaryId(chapterId)) return null
        val rest = chapterId.removePrefix(PRIMARY_PREFIX)
        val sep = rest.indexOf('_')
        if (sep <= 0 || sep >= rest.lastIndex) return null
        val rawBookId = rest.substring(0, sep)
        val rawChapterId = rest.substring(sep + 1)
        if (rawBookId.isBlank() || rawChapterId.isBlank()) return null
        return rawBookId to rawChapterId
    }

    fun bucketOf(rawBookId: String): String {
        val clean = decodeRawBookId(rawBookId).trim()
        return ((clean.toLongOrNull() ?: 0L) / 1000L).toString()
    }

    fun primaryBookPath(rawBookId: String, page: Int = 1): String {
        val clean = decodeRawBookId(rawBookId).trim()
        val bucket = bucketOf(clean)
        return if (page <= 1) "/$bucket/$clean/" else "/$bucket/${clean}_$page/"
    }

    fun primaryChapterPath(rawBookId: String, rawChapterId: String): String {
        val cleanBook = decodeRawBookId(rawBookId).trim()
        val bucket = bucketOf(cleanBook)
        return "/$bucket/$cleanBook/${rawChapterId.trim()}.html"
    }
}

object SiteCatalog {
    val PRIMARY_BASE_URL: String = BuildConfig.PRIMARY_BASE_URL.trim()
    val DEFAULT_BASE_URL: String = BuildConfig.DEFAULT_BASE_URL.trim()
    val RELEASE_PAGE_URL: String = BuildConfig.RELEASE_PAGE_URL.trim()

    val DEFAULT_SOURCE_KIND: SiteSourceKind
        get() = if (PRIMARY_BASE_URL.isNotBlank()) SiteSourceKind.PRIMARY_BRANCH else SiteSourceKind.BACKUP_LEGACY

    val DEFAULT_MIRRORS: List<String> = BuildConfig.DEFAULT_MIRRORS
        .split(",")
        .map { it.trim() }
        .filter { it.isNotEmpty() }

    val DEPRECATED_URLS: Set<String> = BuildConfig.DEPRECATED_URLS
        .split(",")
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .toSet()

    val primaryCategories = listOf(
        CategoryOption("", "全部"),
        CategoryOption("1", "玄幻·奇幻"),
        CategoryOption("2", "仙侠·武侠"),
        CategoryOption("3", "都市·言情"),
        CategoryOption("4", "穿越·历史"),
        CategoryOption("5", "科幻·灵异"),
        CategoryOption("6", "藏经阁"),
        CategoryOption("7", "其他类别")
    )

    val primarySortOptions = listOf(
        SortOption("lastupdate", "最近更新"),
        SortOption("allvisit", "总点击"),
        SortOption("monthvisit", "月点击"),
        SortOption("size", "字数"),
        SortOption("postdate", "最新入库")
    )

    val categories = listOf(
        CategoryOption("", "全部"),
        CategoryOption("8", "其他小说"),
        CategoryOption("2", "都市·言情"),
        CategoryOption("3", "仙侠·武侠"),
        CategoryOption("4", "玄幻·奇幻"),
        CategoryOption("1", "穿越·历史"),
        CategoryOption("6", "科幻·灵异")
    )

    val sortOptions = listOf(
        SortOption("0", "默认"),
        SortOption("2", "热门"),
        SortOption("3", "最新"),
        SortOption("4", "字数")
    )

    fun categoriesFor(kind: SiteSourceKind): List<CategoryOption> =
        if (kind == SiteSourceKind.PRIMARY_BRANCH) primaryCategories else categories

    fun sortOptionsFor(kind: SiteSourceKind): List<SortOption> =
        if (kind == SiteSourceKind.PRIMARY_BRANCH) primarySortOptions else sortOptions

    fun defaultOrderFor(kind: SiteSourceKind): String =
        if (kind == SiteSourceKind.PRIMARY_BRANCH) "lastupdate" else "0"
}
