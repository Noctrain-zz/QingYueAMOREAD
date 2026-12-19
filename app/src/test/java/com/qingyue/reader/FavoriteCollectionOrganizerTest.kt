package com.qingyue.reader

import com.qingyue.reader.data.local.BookmarkEntity
import com.qingyue.reader.data.local.FavoriteAuthorEntity
import com.qingyue.reader.data.local.FavoriteFolderEntity
import com.qingyue.reader.ui.screens.history.FavoriteCollectionOrganizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class FavoriteCollectionOrganizerTest {

    private fun folder(id: Long, name: String) = FavoriteFolderEntity(
        id = id,
        name = name,
        sortOrder = 0,
        createdAt = 1000L + id
    )

    private fun author(key: String, name: String, folderId: Long? = null) = FavoriteAuthorEntity(
        authorKey = key,
        sourceKind = "BACKUP",
        authorId = key,
        authorName = name,
        bookCount = 3,
        addedAt = 2000L,
        folderId = folderId
    )

    private fun book(id: String, title: String, folderId: Long? = null) = BookmarkEntity(
        bookId = id,
        title = title,
        author = "测试作者",
        category = "其他",
        coverUrl = null,
        intro = "",
        addedAt = 3000L,
        folderId = folderId
    )

    @Test
    fun organize_countsFolderItemsAndTreatsOrphanFolderIdsAsUnfiled() {
        val folders = listOf(folder(1L, "长篇精品"), folder(2L, "常看作者"))
        val authors = listOf(
            author("a1", "作者甲", folderId = 1L),
            author("a2", "作者乙", folderId = null),
            author("a3", "作者丙", folderId = 999L) // orphan folderId
        )
        val books = listOf(
            book("b1", "书籍一", folderId = 1L),
            book("b2", "书籍二", folderId = 2L),
            book("b3", "书籍三", folderId = null),
            book("b4", "书籍四", folderId = 888L) // orphan folderId
        )

        val snapshot = FavoriteCollectionOrganizer.organize(folders, authors, books)

        assertEquals(2, snapshot.folderSummaries.size)
        assertEquals(1, snapshot.folderSummaries[0].authorCount)
        assertEquals(1, snapshot.folderSummaries[0].bookCount)
        assertEquals(2, snapshot.folderSummaries[0].totalCount)

        assertEquals(0, snapshot.folderSummaries[1].authorCount)
        assertEquals(1, snapshot.folderSummaries[1].bookCount)
        assertEquals(1, snapshot.folderSummaries[1].totalCount)

        assertEquals(listOf("a2", "a3"), snapshot.unfiledAuthors.map { it.authorKey })
        assertEquals(listOf("b3", "b4"), snapshot.unfiledBooks.map { it.bookId })
        assertEquals(1, snapshot.filedAuthorCount)
        assertEquals(2, snapshot.filedBookCount)
        assertEquals(3, snapshot.totalAuthorCount)
        assertEquals(4, snapshot.totalBookCount)
    }

    @Test
    fun itemsInFolder_filtersAuthorsAndBooksMatchingFolderId() {
        val authors = listOf(
            author("a1", "作者甲", folderId = 1L),
            author("a2", "作者乙", folderId = 2L)
        )
        val books = listOf(
            book("b1", "书籍一", folderId = 1L),
            book("b2", "书籍二", folderId = null),
            book("b3", "书籍三", folderId = 1L)
        )

        val result = FavoriteCollectionOrganizer.itemsInFolder(1L, authors, books)
        assertEquals(listOf("a1"), result.authors.map { it.authorKey })
        assertEquals(listOf("b1", "b3"), result.books.map { it.bookId })
    }

    @Test
    fun validateFolderName_handlesBlankLengthDuplicatesAndRenameSelf() {
        val existing = listOf("精品短篇", "MyFavorites")

        assertNotNull(FavoriteCollectionOrganizer.validateFolderName("   ", existing))
        assertNotNull(FavoriteCollectionOrganizer.validateFolderName("一二三四五六七八九十一二三四五六七八九十一二三四五", existing))
        assertNotNull(FavoriteCollectionOrganizer.validateFolderName("myfavorites", existing))
        assertNotNull(FavoriteCollectionOrganizer.validateFolderName(" 精品短篇 ", existing))

        assertNull(FavoriteCollectionOrganizer.validateFolderName("MyFavorites", existing, ignoreName = "myfavorites"))
        assertNull(FavoriteCollectionOrganizer.validateFolderName("连载佳作", existing))
    }

    @Test
    fun pickerLabels_handlePublicAreaCustomFoldersAndMoveActions() {
        val folders = listOf(folder(1L, "精品短篇"), folder(2L, "连载追更"))

        assertEquals(
            FavoriteCollectionOrganizer.DEFAULT_COLLECTION_LABEL,
            FavoriteCollectionOrganizer.resolveFolderDisplayName(null, folders)
        )
        assertEquals(
            FavoriteCollectionOrganizer.DEFAULT_COLLECTION_LABEL,
            FavoriteCollectionOrganizer.resolveFolderDisplayName(999L, folders)
        )
        assertEquals(
            "精品短篇",
            FavoriteCollectionOrganizer.resolveFolderDisplayName(1L, folders)
        )

        assertEquals(
            "加入默认收藏",
            FavoriteCollectionOrganizer.buildPickerPrimaryActionLabel(false, null, null, folders)
        )
        assertEquals(
            "收藏至「精品短篇」",
            FavoriteCollectionOrganizer.buildPickerPrimaryActionLabel(false, null, 1L, folders)
        )
        assertEquals(
            "完成",
            FavoriteCollectionOrganizer.buildPickerPrimaryActionLabel(true, 1L, 1L, folders)
        )
        assertEquals(
            "移至「连载追更」",
            FavoriteCollectionOrganizer.buildPickerPrimaryActionLabel(true, 1L, 2L, folders)
        )
        assertEquals(
            "移至默认收藏",
            FavoriteCollectionOrganizer.buildPickerPrimaryActionLabel(true, 1L, null, folders)
        )
    }

    @Test
    fun batchSelectionHelpers_formatSummaryAndDetectAllSelected() {
        assertEquals("", FavoriteCollectionOrganizer.buildBatchSelectionSummary(0, 0))
        assertEquals("2 位作者", FavoriteCollectionOrganizer.buildBatchSelectionSummary(2, 0))
        assertEquals("3 本书", FavoriteCollectionOrganizer.buildBatchSelectionSummary(0, 3))
        assertEquals("2 位作者 · 3 本书", FavoriteCollectionOrganizer.buildBatchSelectionSummary(2, 3))

        val visibleAuthors = listOf("a1", "a2")
        val visibleBooks = listOf("b1", "b2")
        assertEquals(
            false,
            FavoriteCollectionOrganizer.isAllSelected(emptySet(), emptySet(), emptyList(), emptyList())
        )
        assertEquals(
            false,
            FavoriteCollectionOrganizer.isAllSelected(setOf("a1"), setOf("b1", "b2"), visibleAuthors, visibleBooks)
        )
        assertEquals(
            true,
            FavoriteCollectionOrganizer.isAllSelected(
                setOf("a1", "a2", "extra"),
                setOf("b1", "b2"),
                visibleAuthors,
                visibleBooks
            )
        )
    }

    @Test
    fun resolveInitialPickerFolderId_prefersLastFolderForNewItemsAndKeepsCurrentForExisting() {
        val folders = listOf(folder(1L, "精品短篇"), folder(2L, "连载追更"))

        // 新收藏：优先记住上次选择的文件夹
        assertEquals(
            2L,
            FavoriteCollectionOrganizer.resolveInitialPickerFolderId(
                isAlreadyFavorited = false,
                currentFolderId = null,
                lastSelectedFolderId = 2L,
                folders = folders
            )
        )
        // 新收藏：上次选择的文件夹已被删除时回退默认收藏
        assertNull(
            FavoriteCollectionOrganizer.resolveInitialPickerFolderId(
                isAlreadyFavorited = false,
                currentFolderId = null,
                lastSelectedFolderId = 999L,
                folders = folders
            )
        )
        // 新收藏：上次选择默认收藏（null）则仍选默认收藏
        assertNull(
            FavoriteCollectionOrganizer.resolveInitialPickerFolderId(
                isAlreadyFavorited = false,
                currentFolderId = null,
                lastSelectedFolderId = null,
                folders = folders
            )
        )
        // 已收藏条目：保持当前所在文件夹，不被上次选择覆盖
        assertEquals(
            1L,
            FavoriteCollectionOrganizer.resolveInitialPickerFolderId(
                isAlreadyFavorited = true,
                currentFolderId = 1L,
                lastSelectedFolderId = 2L,
                folders = folders
            )
        )
        // 已收藏条目在默认收藏时保持默认收藏
        assertNull(
            FavoriteCollectionOrganizer.resolveInitialPickerFolderId(
                isAlreadyFavorited = true,
                currentFolderId = null,
                lastSelectedFolderId = 2L,
                folders = folders
            )
        )
    }
}
