package com.qingyue.reader.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ReadingHistoryEntity::class,
        BookmarkEntity::class,
        ChapterCacheEntity::class,
        FavoriteAuthorEntity::class,
        ReadChapterEntity::class,
        ChapterBookmarkEntity::class,
        FavoriteFolderEntity::class
    ],
    version = 6,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun readingHistoryDao(): ReadingHistoryDao
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun chapterCacheDao(): ChapterCacheDao
    abstract fun favoriteAuthorDao(): FavoriteAuthorDao
    abstract fun readChapterDao(): ReadChapterDao
    abstract fun chapterBookmarkDao(): ChapterBookmarkDao
    abstract fun favoriteFolderDao(): FavoriteFolderDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `favorite_authors` (
                        `authorKey` TEXT NOT NULL,
                        `sourceKind` TEXT NOT NULL,
                        `authorId` TEXT,
                        `authorName` TEXT NOT NULL,
                        `bookCount` INTEGER NOT NULL,
                        `addedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`authorKey`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `read_chapters` (
                        `bookId` TEXT NOT NULL,
                        `chapterId` TEXT NOT NULL,
                        `readAt` INTEGER NOT NULL,
                        PRIMARY KEY(`bookId`, `chapterId`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `chapter_bookmarks` (
                        `bookId` TEXT NOT NULL,
                        `chapterId` TEXT NOT NULL,
                        `chapterTitle` TEXT NOT NULL,
                        `chapterIndex` INTEGER NOT NULL,
                        `addedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`bookId`, `chapterId`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_reading_history_lastReadAt` ON `reading_history` (`lastReadAt`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_chapter_cache_cachedAt` ON `chapter_cache` (`cachedAt`)"
                )
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `favorite_folders` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `sortOrder` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_favorite_folders_order` ON `favorite_folders` (`sortOrder`, `createdAt`)"
                )
                db.execSQL("ALTER TABLE `bookmarks` ADD COLUMN `folderId` INTEGER")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_bookmarks_folderId` ON `bookmarks` (`folderId`)"
                )
                db.execSQL("ALTER TABLE `favorite_authors` ADD COLUMN `folderId` INTEGER")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_favorite_authors_folderId` ON `favorite_authors` (`folderId`)"
                )
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `chapter_cache` ADD COLUMN `pinned` INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_chapter_cache_bookId` ON `chapter_cache` (`bookId`)"
                )
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "qingyue_reader.db"
                )
                    .addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6
                    )
                    .build()
                    .also { instance = it }
            }
        }
    }
}
