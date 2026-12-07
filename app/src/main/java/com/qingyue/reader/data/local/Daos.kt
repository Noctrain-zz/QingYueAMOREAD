package com.qingyue.reader.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ReadingHistoryDao {
    @Query("SELECT * FROM reading_history ORDER BY lastReadAt DESC")
    fun observeAll(): Flow<List<ReadingHistoryEntity>>

    @Query("SELECT * FROM reading_history ORDER BY lastReadAt DESC LIMIT 1")
    fun observeLatest(): Flow<ReadingHistoryEntity?>

    @Query("SELECT * FROM reading_history WHERE bookId = :bookId LIMIT 1")
    suspend fun getByBookId(bookId: String): ReadingHistoryEntity?

    @Query("SELECT * FROM reading_history WHERE bookId = :bookId LIMIT 1")
    fun observeByBookId(bookId: String): Flow<ReadingHistoryEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ReadingHistoryEntity)

    @Query("DELETE FROM reading_history WHERE bookId = :bookId")
    suspend fun deleteByBookId(bookId: String)

    @Query("DELETE FROM reading_history")
    suspend fun clearAll()
}

@Dao
interface BookmarkDao {
    @Query("SELECT * FROM bookmarks ORDER BY addedAt DESC")
    fun observeAll(): Flow<List<BookmarkEntity>>

    @Query("SELECT EXISTS(SELECT 1 FROM bookmarks WHERE bookId = :bookId)")
    fun observeIsBookmarked(bookId: String): Flow<Boolean>

    @Query("SELECT EXISTS(SELECT 1 FROM bookmarks WHERE bookId = :bookId)")
    suspend fun isBookmarked(bookId: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: BookmarkEntity)

    @Query("DELETE FROM bookmarks WHERE bookId = :bookId")
    suspend fun deleteByBookId(bookId: String)
}

@Dao
interface FavoriteAuthorDao {
    @Query("SELECT * FROM favorite_authors ORDER BY addedAt DESC")
    fun observeAll(): Flow<List<FavoriteAuthorEntity>>

    @Query("SELECT EXISTS(SELECT 1 FROM favorite_authors WHERE authorKey = :authorKey)")
    fun observeIsFavorited(authorKey: String): Flow<Boolean>

    @Query("SELECT EXISTS(SELECT 1 FROM favorite_authors WHERE authorKey = :authorKey)")
    suspend fun isFavorited(authorKey: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: FavoriteAuthorEntity)

    @Query("DELETE FROM favorite_authors WHERE authorKey = :authorKey")
    suspend fun deleteByKey(authorKey: String)

    @Query("UPDATE favorite_authors SET bookCount = :bookCount WHERE authorKey = :authorKey")
    suspend fun updateBookCount(authorKey: String, bookCount: Int)
}

@Dao
interface ChapterCacheDao {
    @Query("SELECT * FROM chapter_cache WHERE cacheKey = :cacheKey LIMIT 1")
    suspend fun getByKey(cacheKey: String): ChapterCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ChapterCacheEntity)

    @Query("SELECT COUNT(*) FROM chapter_cache")
    fun observeCount(): Flow<Int>

    @Query("UPDATE chapter_cache SET cachedAt = :now WHERE cacheKey = :cacheKey")
    suspend fun touch(cacheKey: String, now: Long)

    @Query(
        "DELETE FROM chapter_cache WHERE cacheKey NOT IN (" +
            "SELECT cacheKey FROM chapter_cache ORDER BY cachedAt DESC LIMIT :maxCount" +
            ")"
    )
    suspend fun trimToLimit(maxCount: Int = 250)

    @Query("DELETE FROM chapter_cache")
    suspend fun clearAll()

    @Query("DELETE FROM chapter_cache WHERE cacheKey NOT LIKE :prefix || '%'")
    suspend fun deleteLegacyCache(prefix: String)
}

@Dao
interface ReadChapterDao {
    @Query("SELECT chapterId FROM read_chapters WHERE bookId = :bookId")
    fun observeReadChapterIds(bookId: String): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ReadChapterEntity)

    @Query("DELETE FROM read_chapters WHERE bookId = :bookId")
    suspend fun deleteForBook(bookId: String)

    @Query("DELETE FROM read_chapters")
    suspend fun clearAll()
}

@Dao
interface ChapterBookmarkDao {
    @Query("SELECT * FROM chapter_bookmarks WHERE bookId = :bookId ORDER BY chapterIndex ASC, addedAt DESC")
    fun observeForBook(bookId: String): Flow<List<ChapterBookmarkEntity>>

    @Query("SELECT EXISTS(SELECT 1 FROM chapter_bookmarks WHERE bookId = :bookId AND chapterId = :chapterId)")
    fun observeIsBookmarked(bookId: String, chapterId: String): Flow<Boolean>

    @Query("SELECT EXISTS(SELECT 1 FROM chapter_bookmarks WHERE bookId = :bookId AND chapterId = :chapterId)")
    suspend fun isBookmarked(bookId: String, chapterId: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ChapterBookmarkEntity)

    @Query("DELETE FROM chapter_bookmarks WHERE bookId = :bookId AND chapterId = :chapterId")
    suspend fun delete(bookId: String, chapterId: String)
}
