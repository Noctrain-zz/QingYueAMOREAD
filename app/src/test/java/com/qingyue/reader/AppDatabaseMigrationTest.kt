package com.qingyue.reader

import androidx.sqlite.db.SupportSQLiteDatabase
import com.qingyue.reader.data.local.AppDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy

class AppDatabaseMigrationTest {

    private fun recordingSqliteDb(executedSql: MutableList<String>): SupportSQLiteDatabase {
        return Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java)
        ) { _, method, args ->
            when (method.name) {
                "execSQL" -> {
                    val sql = args?.firstOrNull() as? String
                    if (sql != null) executedSql.add(sql)
                    Unit
                }
                "isOpen" -> true
                "inTransaction" -> false
                "isReadOnly" -> false
                "getVersion" -> 1
                else -> null
            }
        } as SupportSQLiteDatabase
    }

    @Test
    fun migrations1To5_executeExpectedTableAndIndexStatements() {
        val sqlStatements = mutableListOf<String>()
        val db = recordingSqliteDb(sqlStatements)

        assertEquals(1, AppDatabase.MIGRATION_1_2.startVersion)
        assertEquals(2, AppDatabase.MIGRATION_1_2.endVersion)
        assertEquals(2, AppDatabase.MIGRATION_2_3.startVersion)
        assertEquals(3, AppDatabase.MIGRATION_2_3.endVersion)
        assertEquals(3, AppDatabase.MIGRATION_3_4.startVersion)
        assertEquals(4, AppDatabase.MIGRATION_3_4.endVersion)
        assertEquals(4, AppDatabase.MIGRATION_4_5.startVersion)
        assertEquals(5, AppDatabase.MIGRATION_4_5.endVersion)
        assertEquals(5, AppDatabase.MIGRATION_5_6.startVersion)
        assertEquals(6, AppDatabase.MIGRATION_5_6.endVersion)

        AppDatabase.MIGRATION_1_2.migrate(db)
        AppDatabase.MIGRATION_2_3.migrate(db)
        AppDatabase.MIGRATION_3_4.migrate(db)
        AppDatabase.MIGRATION_4_5.migrate(db)
        AppDatabase.MIGRATION_5_6.migrate(db)

        val joined = sqlStatements.joinToString("\n")
        assertTrue(joined.contains("CREATE TABLE IF NOT EXISTS `favorite_authors`"))
        assertTrue(joined.contains("CREATE TABLE IF NOT EXISTS `read_chapters`"))
        assertTrue(joined.contains("CREATE TABLE IF NOT EXISTS `chapter_bookmarks`"))
        assertTrue(joined.contains("CREATE TABLE IF NOT EXISTS `favorite_folders`"))
        assertTrue(joined.contains("ALTER TABLE `bookmarks` ADD COLUMN `folderId` INTEGER"))
        assertTrue(joined.contains("ALTER TABLE `favorite_authors` ADD COLUMN `folderId` INTEGER"))
        assertTrue(
            sqlStatements.any {
                it.contains("CREATE INDEX IF NOT EXISTS `index_reading_history_lastReadAt`") &&
                    it.contains("ON `reading_history` (`lastReadAt`)")
            }
        )
        assertTrue(
            sqlStatements.any {
                it.contains("CREATE INDEX IF NOT EXISTS `index_chapter_cache_cachedAt`") &&
                    it.contains("ON `chapter_cache` (`cachedAt`)")
            }
        )
        assertTrue(
            sqlStatements.any {
                it.contains("CREATE INDEX IF NOT EXISTS `index_favorite_folders_order`") &&
                    it.contains("ON `favorite_folders` (`sortOrder`, `createdAt`)")
            }
        )
        assertTrue(
            sqlStatements.any {
                it.contains("CREATE INDEX IF NOT EXISTS `index_bookmarks_folderId`") &&
                    it.contains("ON `bookmarks` (`folderId`)")
            }
        )
        assertTrue(
            sqlStatements.any {
                it.contains("CREATE INDEX IF NOT EXISTS `index_favorite_authors_folderId`") &&
                    it.contains("ON `favorite_authors` (`folderId`)")
            }
        )
        assertTrue(joined.contains("ALTER TABLE `chapter_cache` ADD COLUMN `pinned` INTEGER NOT NULL DEFAULT 0"))
        assertTrue(
            sqlStatements.any {
                it.contains("CREATE INDEX IF NOT EXISTS `index_chapter_cache_bookId`") &&
                    it.contains("ON `chapter_cache` (`bookId`)")
            }
        )
    }

    @Test
    fun exportedRoomSchemaV6_containsAllTablesAndExpectedIndexes() {
        val candidates = listOf(
            File("schemas/com.qingyue.reader.data.local.AppDatabase/6.json"),
            File("app/schemas/com.qingyue.reader.data.local.AppDatabase/6.json")
        )
        val schemaFile = candidates.firstOrNull { it.isFile }
        assertTrue("Expected exported Room schema v6 JSON to exist", schemaFile != null)

        val schemaText = schemaFile!!.readText()
        assertTrue(schemaText.contains("\"version\": 6"))
        listOf(
            "reading_history",
            "bookmarks",
            "favorite_authors",
            "chapter_cache",
            "read_chapters",
            "chapter_bookmarks",
            "favorite_folders"
        ).forEach { tableName ->
            assertTrue("Missing table $tableName in schema v6", schemaText.contains("\"tableName\": \"$tableName\""))
        }
        assertTrue(schemaText.contains("\"columnName\": \"pinned\""))
        assertTrue(schemaText.contains("\"name\": \"index_reading_history_lastReadAt\""))
        assertTrue(schemaText.contains("\"name\": \"index_chapter_cache_cachedAt\""))
        assertTrue(schemaText.contains("\"name\": \"index_chapter_cache_bookId\""))
        assertTrue(schemaText.contains("\"name\": \"index_favorite_folders_order\""))
        assertTrue(schemaText.contains("\"name\": \"index_bookmarks_folderId\""))
        assertTrue(schemaText.contains("\"name\": \"index_favorite_authors_folderId\""))
    }
}
