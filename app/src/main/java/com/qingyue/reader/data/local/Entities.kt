package com.qingyue.reader.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "reading_history",
    indices = [Index(value = ["lastReadAt"], name = "index_reading_history_lastReadAt")]
)
data class ReadingHistoryEntity(
    @PrimaryKey val bookId: String,
    val title: String,
    val author: String,
    val category: String,
    val coverUrl: String?,
    val lastChapterId: String,
    val lastChapterTitle: String,
    val chapterIndex: Int,
    val totalChapters: Int,
    val scrollItemIndex: Int,
    val scrollItemOffset: Int,
    val progressPercent: Float,
    val lastReadAt: Long
)

@Entity(tableName = "bookmarks")
data class BookmarkEntity(
    @PrimaryKey val bookId: String,
    val title: String,
    val author: String,
    val category: String,
    val coverUrl: String?,
    val intro: String,
    val addedAt: Long
)

@Entity(tableName = "favorite_authors")
data class FavoriteAuthorEntity(
    @PrimaryKey val authorKey: String,
    val sourceKind: String,
    val authorId: String?,
    val authorName: String,
    val bookCount: Int,
    val addedAt: Long
)

@Entity(
    tableName = "chapter_cache",
    indices = [Index(value = ["cachedAt"], name = "index_chapter_cache_cachedAt")]
)
data class ChapterCacheEntity(
    @PrimaryKey val cacheKey: String,
    val chapterId: String,
    val bookId: String?,
    val bookTitle: String?,
    val title: String,
    val prevChapterId: String?,
    val nextChapterId: String?,
    val serializedParagraphs: String,
    val cachedAt: Long
)

@Entity(
    tableName = "read_chapters",
    primaryKeys = ["bookId", "chapterId"]
)
data class ReadChapterEntity(
    val bookId: String,
    val chapterId: String,
    val readAt: Long
)

@Entity(
    tableName = "chapter_bookmarks",
    primaryKeys = ["bookId", "chapterId"]
)
data class ChapterBookmarkEntity(
    val bookId: String,
    val chapterId: String,
    val chapterTitle: String,
    val chapterIndex: Int,
    val addedAt: Long
)
