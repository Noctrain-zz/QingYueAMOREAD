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
import java.util.concurrent.atomic.AtomicLong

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
    private val ioLock = Any()
    private val entries = LinkedHashMap<String, BookSummary>(maxEntries.coerceAtLeast(16), 0.75f, true)
    private val generation = AtomicLong(0L)
    private val clearGeneration = AtomicLong(0L)

    @Volatile
    private var persistJob: Job? = null

    fun size(): Int = synchronized(lock) { entries.size }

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
        synchronized(lock) {
            candidates.forEach { summaryBook ->
                val prev = entries[summaryBook.bookId]
                if (prev == null || prev.summary != summaryBook.summary || prev.title != summaryBook.title) {
                    entries[summaryBook.bookId] = summaryBook
                    changed = true
                }
            }
            if (changed) {
                generation.incrementAndGet()
                trimToLimitLocked()
            }
        }
        if (changed) {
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
        var changed = false
        synchronized(lock) {
            val prev = entries[detail.bookId]
            if (prev == null || prev.summary != cleanIntro || prev.title != detail.title) {
                entries[detail.bookId] = entry
                generation.incrementAndGet()
                trimToLimitLocked()
                changed = true
            }
        }
        if (changed) {
            schedulePersist()
        }
    }

    fun query(keyword: String, kind: SiteSourceKind): List<BookSummary> {
        val needle = keyword.trim()
        if (needle.isEmpty()) return emptyList()
        val snapshot = synchronized(lock) {
            if (entries.isEmpty()) return emptyList()
            entries.values.toList()
        }
        return snapshot.filter { book ->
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
        val startClearGen = clearGeneration.get()
        val raw = synchronized(ioLock) {
            if (clearGeneration.get() != startClearGen) return
            if (!file.isFile) return
            runCatching { file.readText(Charsets.UTF_8) }.getOrNull().orEmpty()
        }
        if (raw.isBlank()) return
        val decoded = runCatching { codec.decode(raw) }.getOrElse { emptyList() }
        synchronized(lock) {
            // 若读盘期间触发过 clear()，丢弃过期快照避免已清空索引复活
            if (clearGeneration.get() != startClearGen) return
            // 先放磁盘旧书、再覆盖写回并发写入的新书，确保新书排在 LRU 末尾不被误淘汰
            val newerInMemory = entries.toMap()
            entries.clear()
            decoded.forEach { book ->
                entries[book.bookId] = book
            }
            newerInMemory.forEach { (id, book) ->
                entries[id] = book
            }
            trimToLimitLocked()
        }
    }

    fun persistNow() {
        val file = indexFile ?: return
        synchronized(ioLock) {
            val capturedGen = generation.get()
            val (payload, isEmpty) = synchronized(lock) {
                trimToLimitLocked()
                codec.encode(entries.values.toList()) to entries.isEmpty()
            }
            if (capturedGen != generation.get()) return
            if (isEmpty && !file.exists()) return
            file.parentFile?.mkdirs()
            val tmpFile = File(file.parentFile, "${file.name}.tmp")
            tmpFile.writeText(payload, Charsets.UTF_8)
            if (capturedGen != generation.get()) {
                runCatching { tmpFile.delete() }
                return
            }
            if (!tmpFile.renameTo(file)) {
                file.writeText(payload, Charsets.UTF_8)
                tmpFile.delete()
            }
        }
    }

    fun clear() {
        synchronized(lock) {
            persistJob?.cancel()
            persistJob = null
            entries.clear()
            generation.incrementAndGet()
            clearGeneration.incrementAndGet()
        }
        val file = indexFile ?: return
        synchronized(ioLock) {
            runCatching { file.delete() }
            runCatching { File(file.parentFile, "${file.name}.tmp").delete() }
        }
    }

    private fun trimToLimitLocked() {
        if (entries.size > maxEntries) {
            val iterator = entries.entries.iterator()
            var overflow = entries.size - maxEntries
            while (overflow > 0 && iterator.hasNext()) {
                iterator.next()
                iterator.remove()
                overflow--
            }
        }
    }

    private fun schedulePersist() {
        if (indexFile == null) return
        synchronized(lock) {
            persistJob?.cancel()
            persistJob = scope.launch {
                if (debounceMs > 0L) {
                    delay(debounceMs)
                }
                runCatching { persistNow() }
            }
        }
    }

    companion object {
        const val MAX_INTRO_INDEX_SIZE = 600
        const val DEFAULT_DEBOUNCE_MS = 1500L
    }
}
