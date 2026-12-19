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

    @Query("SELECT * FROM reading_history ORDER BY lastReadAt DESC")
    suspend fun getAll(): List<ReadingHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<ReadingHistoryEntity>)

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

    @Query("SELECT * FROM bookmarks ORDER BY addedAt DESC")
    suspend fun getAll(): List<BookmarkEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<BookmarkEntity>)

    @Query("SELECT * FROM bookmarks WHERE bookId = :bookId LIMIT 1")
    fun observeByBookId(bookId: String): Flow<BookmarkEntity?>

    @Query("SELECT * FROM bookmarks WHERE bookId = :bookId LIMIT 1")
    suspend fun getByBookId(bookId: String): BookmarkEntity?

    @Query("SELECT EXISTS(SELECT 1 FROM bookmarks WHERE bookId = :bookId)")
    fun observeIsBookmarked(bookId: String): Flow<Boolean>

    @Query("SELECT EXISTS(SELECT 1 FROM bookmarks WHERE bookId = :bookId)")
    suspend fun isBookmarked(bookId: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: BookmarkEntity)

    @Query("DELETE FROM bookmarks WHERE bookId = :bookId")
    suspend fun deleteByBookId(bookId: String)

    @Query("DELETE FROM bookmarks WHERE bookId IN (:bookIds)")
    suspend fun deleteByBookIds(bookIds: List<String>)

    @Query("UPDATE bookmarks SET folderId = :folderId WHERE bookId = :bookId")
    suspend fun updateFolderId(bookId: String, folderId: Long?)

    @Query("UPDATE bookmarks SET folderId = :folderId WHERE bookId IN (:bookIds)")
    suspend fun updateFolderIds(bookIds: List<String>, folderId: Long?)

    @Query("UPDATE bookmarks SET folderId = NULL WHERE folderId = :folderId")
    suspend fun clearFolderId(folderId: Long)
}

@Dao
interface FavoriteAuthorDao {
    @Query("SELECT * FROM favorite_authors ORDER BY addedAt DESC")
    fun observeAll(): Flow<List<FavoriteAuthorEntity>>

    @Query("SELECT * FROM favorite_authors ORDER BY addedAt DESC")
    suspend fun getAll(): List<FavoriteAuthorEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<FavoriteAuthorEntity>)

    @Query("SELECT * FROM favorite_authors WHERE authorKey = :authorKey LIMIT 1")
    fun observeByKey(authorKey: String): Flow<FavoriteAuthorEntity?>

    @Query("SELECT * FROM favorite_authors WHERE authorKey = :authorKey LIMIT 1")
    suspend fun getByKey(authorKey: String): FavoriteAuthorEntity?

    @Query("SELECT EXISTS(SELECT 1 FROM favorite_authors WHERE authorKey = :authorKey)")
    fun observeIsFavorited(authorKey: String): Flow<Boolean>

    @Query("SELECT EXISTS(SELECT 1 FROM favorite_authors WHERE authorKey = :authorKey)")
    suspend fun isFavorited(authorKey: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: FavoriteAuthorEntity)

    @Query("DELETE FROM favorite_authors WHERE authorKey = :authorKey")
    suspend fun deleteByKey(authorKey: String)

    @Query("DELETE FROM favorite_authors WHERE authorKey IN (:authorKeys)")
    suspend fun deleteByKeys(authorKeys: List<String>)

    @Query("UPDATE favorite_authors SET bookCount = :bookCount WHERE authorKey = :authorKey")
    suspend fun updateBookCount(authorKey: String, bookCount: Int)

    @Query("UPDATE favorite_authors SET folderId = :folderId WHERE authorKey = :authorKey")
    suspend fun updateFolderId(authorKey: String, folderId: Long?)

    @Query("UPDATE favorite_authors SET folderId = :folderId WHERE authorKey IN (:authorKeys)")
    suspend fun updateFolderIds(authorKeys: List<String>, folderId: Long?)

    @Query("UPDATE favorite_authors SET folderId = NULL WHERE folderId = :folderId")
    suspend fun clearFolderId(folderId: Long)
}

@Dao
interface FavoriteFolderDao {
    @Query("SELECT * FROM favorite_folders ORDER BY sortOrder ASC, createdAt DESC")
    fun observeAll(): Flow<List<FavoriteFolderEntity>>

    @Query("SELECT * FROM favorite_folders ORDER BY sortOrder ASC, createdAt DESC")
    suspend fun getAll(): List<FavoriteFolderEntity>

    @Query("SELECT * FROM favorite_folders WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): FavoriteFolderEntity?

    @Query("SELECT * FROM favorite_folders WHERE LOWER(TRIM(name)) = LOWER(TRIM(:name)) LIMIT 1")
    suspend fun findByNameIgnoreCase(name: String): FavoriteFolderEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: FavoriteFolderEntity): Long

    @Query("UPDATE favorite_folders SET name = :name WHERE id = :id")
    suspend fun rename(id: Long, name: String)

    @Query("DELETE FROM favorite_folders WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface ChapterCacheDao {
    @Query("SELECT * FROM chapter_cache WHERE cacheKey = :cacheKey LIMIT 1")
    suspend fun getByKey(cacheKey: String): ChapterCacheEntity?

    @Query("SELECT * FROM chapter_cache WHERE chapterId = :chapterId ORDER BY pinned DESC, cachedAt DESC LIMIT 1")
    suspend fun getByChapterId(chapterId: String): ChapterCacheEntity?

    @Query("SELECT DISTINCT chapterId FROM chapter_cache WHERE bookId = :bookId")
    fun observeCachedChapterIds(bookId: String): Flow<List<String>>

    @Query("SELECT DISTINCT chapterId FROM chapter_cache WHERE bookId = :bookId")
    suspend fun getCachedChapterIds(bookId: String): List<String>

    @Query("SELECT EXISTS(SELECT 1 FROM chapter_cache WHERE chapterId = :chapterId AND pinned = 1)")
    suspend fun hasPinnedByChapterId(chapterId: String): Boolean

    @Query("UPDATE chapter_cache SET pinned = 1 WHERE bookId = :bookId AND chapterId IN (:chapterIds)")
    suspend fun pinChapters(bookId: String, chapterIds: List<String>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ChapterCacheEntity)

    @Query("SELECT COUNT(*) FROM chapter_cache")
    fun observeCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM chapter_cache WHERE pinned = 1")
    fun observePinnedCount(): Flow<Int>

    @Query("UPDATE chapter_cache SET cachedAt = :now WHERE cacheKey = :cacheKey")
    suspend fun touch(cacheKey: String, now: Long)

    @Query(
        "DELETE FROM chapter_cache WHERE pinned = 0 AND cacheKey NOT IN (" +
            "SELECT cacheKey FROM chapter_cache WHERE pinned = 0 ORDER BY cachedAt DESC LIMIT :maxCount" +
            ")"
    )
    suspend fun trimToLimit(maxCount: Int = 250)

    @Query("DELETE FROM chapter_cache WHERE pinned = 0")
    suspend fun clearUnpinned()

    @Query("DELETE FROM chapter_cache")
    suspend fun clearAll()

    @Query("DELETE FROM chapter_cache WHERE cacheKey NOT LIKE :prefix || '%'")
    suspend fun deleteLegacyCache(prefix: String)
}

@Dao
interface ReadChapterDao {
    @Query("SELECT chapterId FROM read_chapters WHERE bookId = :bookId")
    fun observeReadChapterIds(bookId: String): Flow<List<String>>

    @Query("SELECT * FROM read_chapters WHERE bookId = :bookId")
    suspend fun getForBook(bookId: String): List<ReadChapterEntity>

    @Query("SELECT * FROM read_chapters")
    suspend fun getAll(): List<ReadChapterEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<ReadChapterEntity>)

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

    @Query("SELECT * FROM chapter_bookmarks ORDER BY bookId ASC, chapterIndex ASC")
    suspend fun getAll(): List<ChapterBookmarkEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<ChapterBookmarkEntity>)

    @Query("SELECT EXISTS(SELECT 1 FROM chapter_bookmarks WHERE bookId = :bookId AND chapterId = :chapterId)")
    fun observeIsBookmarked(bookId: String, chapterId: String): Flow<Boolean>

    @Query("SELECT EXISTS(SELECT 1 FROM chapter_bookmarks WHERE bookId = :bookId AND chapterId = :chapterId)")
    suspend fun isBookmarked(bookId: String, chapterId: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ChapterBookmarkEntity)

    @Query("DELETE FROM chapter_bookmarks WHERE bookId = :bookId AND chapterId = :chapterId")
    suspend fun delete(bookId: String, chapterId: String)
}
