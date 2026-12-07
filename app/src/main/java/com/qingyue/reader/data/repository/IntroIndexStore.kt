package com.qingyue.reader.data.repository

import com.qingyue.reader.data.model.BookDetail
import com.qingyue.reader.data.model.BookSummary
import com.qingyue.reader.data.model.HomeData
import com.qingyue.reader.data.model.SiteSourceKind
import com.qingyue.reader.data.model.SourceIds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

interface IntroIndexCodec {
    fun encode(books: Collection<BookSummary>): String
    fun decode(raw: String): List<BookSummary>
}

object OrgJsonIntroIndexCodec : IntroIndexCodec {
    override fun encode(books: Collection<BookSummary>): String {
        val array = JSONArray()
        books.forEach { book ->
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
        return array.toString()
    }

    override fun decode(raw: String): List<BookSummary> {
        if (raw.isBlank()) return emptyList()
        val array = JSONArray(raw)
        return buildList {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val bookId = obj.optString("bookId").trim()
                val title = obj.optString("title").trim()
                val summary = obj.optString("summary").trim()
                if (bookId.isEmpty() || title.isEmpty() || summary.isEmpty()) continue
                add(
                    BookSummary(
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
                )
            }
        }
    }
}

/**
 * Source-isolated local summary/intro index with capacity trimming and debounced disk persistence.
 */
class IntroIndexStore(
    private val indexFile: File?,
    private val scope: CoroutineScope,
    private val maxEntries: Int = MAX_INTRO_INDEX_SIZE,
    private val debounceMs: Long = DEFAULT_DEBOUNCE_MS,
    private val codec: IntroIndexCodec = OrgJsonIntroIndexCodec
) {
    private val lock = Any()
    private val entries = ConcurrentHashMap<String, BookSummary>()

    @Volatile
    private var persistJob: Job? = null

    fun size(): Int = entries.size

    fun indexHome(home: HomeData) {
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
            val prev = entries[summaryBook.bookId]
            if (prev == null || prev.summary != summaryBook.summary || prev.title != summaryBook.title) {
                entries[summaryBook.bookId] = summaryBook
                changed = true
            }
        }
        if (changed) {
            trimToLimit()
            schedulePersist()
        }
    }

    fun indexBookDetail(detail: BookDetail) {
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
        val prev = entries[detail.bookId]
        if (prev == null || prev.summary != cleanIntro || prev.title != detail.title) {
            entries[detail.bookId] = entry
            trimToLimit()
            schedulePersist()
        }
    }

    fun query(keyword: String, kind: SiteSourceKind): List<BookSummary> {
        val needle = keyword.trim()
        if (needle.isEmpty() || entries.isEmpty()) return emptyList()
        return entries.values.filter { book ->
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

    fun loadFromDisk() {
        val file = indexFile ?: return
        if (!file.isFile) return
        val raw = file.readText(Charsets.UTF_8)
        if (raw.isBlank()) return
        val decoded = codec.decode(raw)
        synchronized(lock) {
            decoded.forEach { book ->
                entries[book.bookId] = book
            }
        }
        trimToLimit()
    }

    fun persistNow() {
        val file = indexFile ?: return
        synchronized(lock) {
            trimToLimitLocked()
            file.parentFile?.mkdirs()
            file.writeText(codec.encode(entries.values), Charsets.UTF_8)
        }
    }

    private fun trimToLimit() {
        synchronized(lock) {
            trimToLimitLocked()
        }
    }

    private fun trimToLimitLocked() {
        if (entries.size > maxEntries) {
            val overflow = entries.size - maxEntries
            entries.keys.take(overflow).forEach { entries.remove(it) }
        }
    }

    private fun schedulePersist() {
        if (indexFile == null) return
        persistJob?.cancel()
        persistJob = scope.launch {
            if (debounceMs > 0L) {
                delay(debounceMs)
            }
            runCatching { persistNow() }
        }
    }

    companion object {
        const val MAX_INTRO_INDEX_SIZE = 600
        const val DEFAULT_DEBOUNCE_MS = 1500L
    }
}
