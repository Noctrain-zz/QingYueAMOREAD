package com.qingyue.reader.data.local

import androidx.room.withTransaction
import com.qingyue.reader.data.model.AppThemeMode
import com.qingyue.reader.data.model.ReaderTheme
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject

data class BackupPreferencesSnapshot(
    val readerThemeId: String = ReaderTheme.WHITE.id,
    val fontSizeSp: Float = 19f,
    val lineHeightMultiplier: Float = 1.75f,
    val appThemeModeId: String = AppThemeMode.SYSTEM.id,
    val privacyBlurEnabled: Boolean = false,
    val keepScreenOn: Boolean = false,
    val tapToScrollEnabled: Boolean = true,
    val volumeKeyPagingEnabled: Boolean = false,
    val autoScrollSpeedLevel: Int = 2,
    val recentSearches: List<String> = emptyList()
)

data class LocalBackupPayload(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val exportedAt: Long,
    val folders: List<FavoriteFolderEntity>,
    val bookmarks: List<BookmarkEntity>,
    val favoriteAuthors: List<FavoriteAuthorEntity>,
    val readingHistory: List<ReadingHistoryEntity>,
    val readChapters: List<ReadChapterEntity>,
    val chapterBookmarks: List<ChapterBookmarkEntity>,
    val preferences: BackupPreferencesSnapshot?
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
    }
}

data class BackupImportSummary(
    val foldersImported: Int,
    val bookmarksImported: Int,
    val authorsImported: Int,
    val historyImported: Int,
    val chapterBookmarksImported: Int
)

interface LocalBackupCodec {
    fun encode(payload: LocalBackupPayload): String
    fun decode(raw: String): LocalBackupPayload
}

object OrgJsonLocalBackupCodec : LocalBackupCodec {
    override fun encode(payload: LocalBackupPayload): String {
        val root = JSONObject()
        root.put("app", "QingYue")
        root.put("schemaVersion", payload.schemaVersion)
        root.put("exportedAt", payload.exportedAt)

        root.put(
            "folders",
            JSONArray().apply {
                payload.folders.forEach { folder ->
                    put(
                        JSONObject().apply {
                            put("id", folder.id)
                            put("name", folder.name)
                            put("sortOrder", folder.sortOrder)
                            put("createdAt", folder.createdAt)
                        }
                    )
                }
            }
        )

        root.put(
            "bookmarks",
            JSONArray().apply {
                payload.bookmarks.forEach { item ->
                    put(
                        JSONObject().apply {
                            put("bookId", item.bookId)
                            put("title", item.title)
                            put("author", item.author)
                            put("category", item.category)
                            put("coverUrl", item.coverUrl ?: JSONObject.NULL)
                            put("intro", item.intro)
                            put("addedAt", item.addedAt)
                            put("folderId", item.folderId ?: JSONObject.NULL)
                        }
                    )
                }
            }
        )

        root.put(
            "favoriteAuthors",
            JSONArray().apply {
                payload.favoriteAuthors.forEach { item ->
                    put(
                        JSONObject().apply {
                            put("authorKey", item.authorKey)
                            put("sourceKind", item.sourceKind)
                            put("authorId", item.authorId ?: JSONObject.NULL)
                            put("authorName", item.authorName)
                            put("bookCount", item.bookCount)
                            put("addedAt", item.addedAt)
                            put("folderId", item.folderId ?: JSONObject.NULL)
                        }
                    )
                }
            }
        )

        root.put(
            "readingHistory",
            JSONArray().apply {
                payload.readingHistory.forEach { item ->
                    put(
                        JSONObject().apply {
                            put("bookId", item.bookId)
                            put("title", item.title)
                            put("author", item.author)
                            put("category", item.category)
                            put("coverUrl", item.coverUrl ?: JSONObject.NULL)
                            put("lastChapterId", item.lastChapterId)
                            put("lastChapterTitle", item.lastChapterTitle)
                            put("chapterIndex", item.chapterIndex)
                            put("totalChapters", item.totalChapters)
                            put("scrollItemIndex", item.scrollItemIndex)
                            put("scrollItemOffset", item.scrollItemOffset)
                            put("progressPercent", safeFiniteDouble(item.progressPercent, 0f, 0f, 1f))
                            put("lastReadAt", item.lastReadAt)
                        }
                    )
                }
            }
        )

        root.put(
            "readChapters",
            JSONArray().apply {
                payload.readChapters.forEach { item ->
                    put(
                        JSONObject().apply {
                            put("bookId", item.bookId)
                            put("chapterId", item.chapterId)
                            put("readAt", item.readAt)
                        }
                    )
                }
            }
        )

        root.put(
            "chapterBookmarks",
            JSONArray().apply {
                payload.chapterBookmarks.forEach { item ->
                    put(
                        JSONObject().apply {
                            put("bookId", item.bookId)
                            put("chapterId", item.chapterId)
                            put("chapterTitle", item.chapterTitle)
                            put("chapterIndex", item.chapterIndex)
                            put("addedAt", item.addedAt)
                        }
                    )
                }
            }
        )

        payload.preferences?.let { p ->
            root.put(
                "preferences",
                JSONObject().apply {
                    put("readerThemeId", p.readerThemeId)
                    put("fontSizeSp", safeFiniteDouble(p.fontSizeSp, 19f, 14f, 30f))
                    put("lineHeightMultiplier", safeFiniteDouble(p.lineHeightMultiplier, 1.75f, 1.35f, 2.3f))
                    put("appThemeModeId", p.appThemeModeId)
                    put("privacyBlurEnabled", p.privacyBlurEnabled)
                    put("keepScreenOn", p.keepScreenOn)
                    put("tapToScrollEnabled", p.tapToScrollEnabled)
                    put("volumeKeyPagingEnabled", p.volumeKeyPagingEnabled)
                    put("autoScrollSpeedLevel", p.autoScrollSpeedLevel)
                    put(
                        "recentSearches",
                        JSONArray().apply { p.recentSearches.forEach { put(it) } }
                    )
                }
            )
        }

        return root.toString(2)
    }

    override fun decode(raw: String): LocalBackupPayload {
        if (raw.isBlank()) throw IllegalArgumentException("备份文件内容为空")
        val root = JSONObject(raw)
        val appTag = root.optSafeString("app").trim()
        if (appTag != "QingYue") {
            throw IllegalArgumentException("不是有效的情阅备份文件")
        }
        val schemaVersion = root.optInt("schemaVersion", 0)
        if (schemaVersion <= 0 || schemaVersion > LocalBackupPayload.CURRENT_SCHEMA_VERSION) {
            throw IllegalArgumentException("不支持的备份文件格式或版本")
        }

        val folders = buildList {
            val arr = root.optJSONArray("folders") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val name = obj.optSafeString("name").trim()
                if (name.isEmpty()) continue
                add(
                    FavoriteFolderEntity(
                        id = obj.optLong("id", 0L),
                        name = name.take(24),
                        sortOrder = obj.optInt("sortOrder", 0),
                        createdAt = obj.optLong("createdAt", System.currentTimeMillis())
                    )
                )
            }
        }

        val bookmarks = buildList {
            val arr = root.optJSONArray("bookmarks") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val bookId = obj.optSafeString("bookId").trim()
                val title = obj.optSafeString("title").trim()
                if (bookId.isEmpty() || title.isEmpty()) continue
                add(
                    BookmarkEntity(
                        bookId = bookId,
                        title = title,
                        author = obj.optSafeString("author"),
                        category = obj.optSafeString("category"),
                        coverUrl = obj.optNullableString("coverUrl"),
                        intro = obj.optSafeString("intro"),
                        addedAt = obj.optLong("addedAt", System.currentTimeMillis()),
                        folderId = obj.optNullableLong("folderId")
                    )
                )
            }
        }

        val favoriteAuthors = buildList {
            val arr = root.optJSONArray("favoriteAuthors") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val key = obj.optSafeString("authorKey").trim()
                val name = obj.optSafeString("authorName").trim()
                if (key.isEmpty() || name.isEmpty()) continue
                add(
                    FavoriteAuthorEntity(
                        authorKey = key,
                        sourceKind = obj.optSafeString("sourceKind"),
                        authorId = obj.optNullableString("authorId"),
                        authorName = name,
                        bookCount = obj.optInt("bookCount", 0),
                        addedAt = obj.optLong("addedAt", System.currentTimeMillis()),
                        folderId = obj.optNullableLong("folderId")
                    )
                )
            }
        }

        val readingHistory = buildList {
            val arr = root.optJSONArray("readingHistory") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val bookId = obj.optSafeString("bookId").trim()
                val lastChapterId = obj.optSafeString("lastChapterId").trim()
                if (bookId.isEmpty() || lastChapterId.isEmpty()) continue
                add(
                    ReadingHistoryEntity(
                        bookId = bookId,
                        title = obj.optSafeString("title").ifBlank { "未知书名" },
                        author = obj.optSafeString("author"),
                        category = obj.optSafeString("category"),
                        coverUrl = obj.optNullableString("coverUrl"),
                        lastChapterId = lastChapterId,
                        lastChapterTitle = obj.optSafeString("lastChapterTitle"),
                        chapterIndex = obj.optInt("chapterIndex", 0).coerceAtLeast(0),
                        totalChapters = obj.optInt("totalChapters", 1).coerceAtLeast(1),
                        scrollItemIndex = obj.optInt("scrollItemIndex", 0).coerceAtLeast(0),
                        scrollItemOffset = obj.optInt("scrollItemOffset", 0).coerceAtLeast(0),
                        progressPercent = obj.optFiniteFloat("progressPercent", 0f, 0f, 1f),
                        lastReadAt = obj.optLong("lastReadAt", System.currentTimeMillis())
                    )
                )
            }
        }

        val readChapters = buildList {
            val arr = root.optJSONArray("readChapters") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val bookId = obj.optSafeString("bookId").trim()
                val chapterId = obj.optSafeString("chapterId").trim()
                if (bookId.isEmpty() || chapterId.isEmpty()) continue
                add(
                    ReadChapterEntity(
                        bookId = bookId,
                        chapterId = chapterId,
                        readAt = obj.optLong("readAt", System.currentTimeMillis())
                    )
                )
            }
        }

        val chapterBookmarks = buildList {
            val arr = root.optJSONArray("chapterBookmarks") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val bookId = obj.optSafeString("bookId").trim()
                val chapterId = obj.optSafeString("chapterId").trim()
                if (bookId.isEmpty() || chapterId.isEmpty()) continue
                add(
                    ChapterBookmarkEntity(
                        bookId = bookId,
                        chapterId = chapterId,
                        chapterTitle = obj.optSafeString("chapterTitle").ifBlank { "章节 $chapterId" },
                        chapterIndex = obj.optInt("chapterIndex", 0).coerceAtLeast(0),
                        addedAt = obj.optLong("addedAt", System.currentTimeMillis())
                    )
                )
            }
        }

        val prefObj = root.optJSONObject("preferences")
        val preferences = prefObj?.let { obj ->
            val searches = buildList {
                val arr = obj.optJSONArray("recentSearches") ?: JSONArray()
                for (i in 0 until arr.length()) {
                    val term = if (arr.isNull(i)) "" else arr.optString(i, "").trim()
                    if (term.isNotEmpty()) add(term)
                }
            }
            BackupPreferencesSnapshot(
                readerThemeId = obj.optSafeString("readerThemeId").ifBlank { ReaderTheme.WHITE.id },
                fontSizeSp = obj.optFiniteFloat("fontSizeSp", 19f, 14f, 30f),
                lineHeightMultiplier = obj.optFiniteFloat("lineHeightMultiplier", 1.75f, 1.35f, 2.3f),
                appThemeModeId = obj.optSafeString("appThemeModeId").ifBlank { AppThemeMode.SYSTEM.id },
                privacyBlurEnabled = obj.optBoolean("privacyBlurEnabled", false),
                keepScreenOn = obj.optBoolean("keepScreenOn", false),
                tapToScrollEnabled = obj.optBoolean("tapToScrollEnabled", true),
                volumeKeyPagingEnabled = obj.optBoolean("volumeKeyPagingEnabled", false),
                autoScrollSpeedLevel = obj.optInt("autoScrollSpeedLevel", 2).coerceIn(1, 5),
                recentSearches = searches
            )
        }

        return LocalBackupPayload(
            schemaVersion = schemaVersion,
            exportedAt = root.optLong("exportedAt", System.currentTimeMillis()),
            folders = folders,
            bookmarks = bookmarks,
            favoriteAuthors = favoriteAuthors,
            readingHistory = readingHistory,
            readChapters = readChapters,
            chapterBookmarks = chapterBookmarks,
            preferences = preferences
        )
    }

    private fun safeFiniteDouble(value: Float, default: Float, min: Float, max: Float): Double =
        (if (value.isFinite()) value.coerceIn(min, max) else default).toDouble()

    private fun JSONObject.optSafeString(key: String, default: String = ""): String {
        if (!has(key) || isNull(key)) return default
        return optString(key, default)
    }

    private fun JSONObject.optFiniteFloat(key: String, default: Float, min: Float, max: Float): Float {
        if (!has(key) || isNull(key)) return default
        val raw = optDouble(key, default.toDouble())
        return if (raw.isFinite()) raw.toFloat().coerceIn(min, max) else default
    }

    private fun JSONObject.optNullableString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        return optString(key).takeIf { it.isNotBlank() }
    }

    private fun JSONObject.optNullableLong(key: String): Long? {
        if (!has(key) || isNull(key)) return null
        return optLong(key)
    }
}

class LocalBackupManager(
    private val db: AppDatabase,
    private val preferences: UserPreferencesRepository,
    private val codec: LocalBackupCodec = OrgJsonLocalBackupCodec
) {
    suspend fun exportJson(): String {
        val prefs = preferences.preferencesFlow.first()
        val payload = LocalBackupPayload(
            exportedAt = System.currentTimeMillis(),
            folders = db.favoriteFolderDao().getAll(),
            bookmarks = db.bookmarkDao().getAll(),
            favoriteAuthors = db.favoriteAuthorDao().getAll(),
            readingHistory = db.readingHistoryDao().getAll(),
            readChapters = db.readChapterDao().getAll(),
            chapterBookmarks = db.chapterBookmarkDao().getAll(),
            preferences = BackupPreferencesSnapshot(
                readerThemeId = prefs.readerTheme.id,
                fontSizeSp = prefs.fontSizeSp,
                lineHeightMultiplier = prefs.lineHeightMultiplier,
                appThemeModeId = prefs.appThemeMode.id,
                privacyBlurEnabled = prefs.privacyBlurEnabled,
                keepScreenOn = prefs.keepScreenOn,
                tapToScrollEnabled = prefs.tapToScrollEnabled,
                volumeKeyPagingEnabled = prefs.volumeKeyPagingEnabled,
                autoScrollSpeedLevel = prefs.autoScrollSpeedLevel,
                recentSearches = prefs.recentSearches
            )
        )
        return codec.encode(payload)
    }

    suspend fun importJson(rawJson: String): BackupImportSummary {
        val payload = codec.decode(rawJson)
        var foldersAdded = 0
        var historyMergedCount = 0

        db.withTransaction {
            val folderDao = db.favoriteFolderDao()
            val bookmarkDao = db.bookmarkDao()
            val authorDao = db.favoriteAuthorDao()
            val historyDao = db.readingHistoryDao()
            val readDao = db.readChapterDao()
            val chapterBmDao = db.chapterBookmarkDao()

            // 按名称匹配或新建收藏夹，构造旧 folderId -> 新 folderId 映射表，避免主键冲突或悬空引用
            val folderIdMap = mutableMapOf<Long, Long>()
            payload.folders.forEach { folder ->
                val existing = folderDao.findByNameIgnoreCase(folder.name)
                val targetId = if (existing != null) {
                    existing.id
                } else {
                    foldersAdded++
                    folderDao.insert(
                        FavoriteFolderEntity(
                            name = folder.name,
                            sortOrder = folder.sortOrder,
                            createdAt = folder.createdAt
                        )
                    )
                }
                if (folder.id > 0L) {
                    folderIdMap[folder.id] = targetId
                }
            }

            if (payload.bookmarks.isNotEmpty()) {
                val remapped = payload.bookmarks.map { item ->
                    item.copy(folderId = item.folderId?.let { folderIdMap[it] })
                }
                bookmarkDao.upsertAll(remapped)
            }

            if (payload.favoriteAuthors.isNotEmpty()) {
                val remapped = payload.favoriteAuthors.map { item ->
                    item.copy(folderId = item.folderId?.let { folderIdMap[it] })
                }
                authorDao.upsertAll(remapped)
            }

            if (payload.readingHistory.isNotEmpty()) {
                val existingByBook = historyDao.getAll().associateBy { it.bookId }
                val toUpsert = payload.readingHistory.filter { incoming ->
                    val existing = existingByBook[incoming.bookId]
                    existing == null || incoming.lastReadAt >= existing.lastReadAt
                }
                historyMergedCount = toUpsert.size
                if (toUpsert.isNotEmpty()) {
                    historyDao.upsertAll(toUpsert)
                }
            }

            if (payload.readChapters.isNotEmpty()) {
                readDao.upsertAll(payload.readChapters)
            }

            if (payload.chapterBookmarks.isNotEmpty()) {
                chapterBmDao.upsertAll(payload.chapterBookmarks)
            }
        }

        payload.preferences?.let { p ->
            preferences.restoreBackupPreferences(
                readerTheme = ReaderTheme.fromId(p.readerThemeId),
                fontSizeSp = p.fontSizeSp,
                lineHeightMultiplier = p.lineHeightMultiplier,
                appThemeMode = AppThemeMode.fromId(p.appThemeModeId),
                privacyBlurEnabled = p.privacyBlurEnabled,
                keepScreenOn = p.keepScreenOn,
                tapToScrollEnabled = p.tapToScrollEnabled,
                volumeKeyPagingEnabled = p.volumeKeyPagingEnabled,
                autoScrollSpeedLevel = p.autoScrollSpeedLevel,
                recentSearches = p.recentSearches
            )
        }

        return BackupImportSummary(
            foldersImported = foldersAdded,
            bookmarksImported = payload.bookmarks.size,
            authorsImported = payload.favoriteAuthors.size,
            historyImported = historyMergedCount,
            chapterBookmarksImported = payload.chapterBookmarks.size
        )
    }
}
