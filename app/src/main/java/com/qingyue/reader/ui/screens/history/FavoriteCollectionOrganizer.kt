package com.qingyue.reader.ui.screens.history

import com.qingyue.reader.data.local.BookmarkEntity
import com.qingyue.reader.data.local.FavoriteAuthorEntity
import com.qingyue.reader.data.local.FavoriteFolderEntity

data class FolderSummary(
    val folder: FavoriteFolderEntity,
    val authorCount: Int,
    val bookCount: Int
) {
    val totalCount: Int
        get() = authorCount + bookCount
}

data class FavoriteCollectionSnapshot(
    val folderSummaries: List<FolderSummary>,
    val unfiledAuthors: List<FavoriteAuthorEntity>,
    val unfiledBooks: List<BookmarkEntity>,
    val totalAuthorCount: Int,
    val totalBookCount: Int
) {
    val filedAuthorCount: Int
        get() = totalAuthorCount - unfiledAuthors.size

    val filedBookCount: Int
        get() = totalBookCount - unfiledBooks.size
}

data class FolderItems(
    val authors: List<FavoriteAuthorEntity>,
    val books: List<BookmarkEntity>
)

object FavoriteCollectionOrganizer {
    const val MAX_FOLDER_NAME_LENGTH = 24
    const val DEFAULT_COLLECTION_LABEL = "默认收藏"

    fun resolveInitialPickerFolderId(
        isAlreadyFavorited: Boolean,
        currentFolderId: Long?,
        lastSelectedFolderId: Long?,
        folders: List<FavoriteFolderEntity>
    ): Long? {
        val candidate = if (isAlreadyFavorited) currentFolderId else lastSelectedFolderId
        return candidate?.takeIf { id -> folders.any { it.id == id } }
    }

    fun resolveFolderDisplayName(
        folderId: Long?,
        folders: List<FavoriteFolderEntity>
    ): String {
        if (folderId == null) return DEFAULT_COLLECTION_LABEL
        return folders.firstOrNull { it.id == folderId }?.name ?: DEFAULT_COLLECTION_LABEL
    }

    fun buildPickerPrimaryActionLabel(
        isAlreadyFavorited: Boolean,
        currentFolderId: Long?,
        selectedFolderId: Long?,
        folders: List<FavoriteFolderEntity>
    ): String {
        val normalizedSelected = selectedFolderId?.takeIf { id -> folders.any { it.id == id } }
        val targetName = resolveFolderDisplayName(normalizedSelected, folders)
        if (!isAlreadyFavorited) {
            return if (normalizedSelected == null) {
                "加入默认收藏"
            } else {
                "收藏至「$targetName」"
            }
        }
        val normalizedCurrent = currentFolderId?.takeIf { id -> folders.any { it.id == id } }
        return if (normalizedCurrent == normalizedSelected) {
            "完成"
        } else if (normalizedSelected == null) {
            "移至默认收藏"
        } else {
            "移至「$targetName」"
        }
    }

    fun organize(
        folders: List<FavoriteFolderEntity>,
        authors: List<FavoriteAuthorEntity>,
        books: List<BookmarkEntity>
    ): FavoriteCollectionSnapshot {
        val validFolderIds = folders.mapTo(HashSet(folders.size)) { it.id }
        val authorCounts = HashMap<Long, Int>()
        val bookCounts = HashMap<Long, Int>()
        val unfiledAuthors = ArrayList<FavoriteAuthorEntity>()
        val unfiledBooks = ArrayList<BookmarkEntity>()

        for (author in authors) {
            val fid = author.folderId
            if (fid != null && fid in validFolderIds) {
                authorCounts[fid] = (authorCounts[fid] ?: 0) + 1
            } else {
                unfiledAuthors.add(author)
            }
        }

        for (book in books) {
            val fid = book.folderId
            if (fid != null && fid in validFolderIds) {
                bookCounts[fid] = (bookCounts[fid] ?: 0) + 1
            } else {
                unfiledBooks.add(book)
            }
        }

        val summaries = folders.map { folder ->
            FolderSummary(
                folder = folder,
                authorCount = authorCounts[folder.id] ?: 0,
                bookCount = bookCounts[folder.id] ?: 0
            )
        }

        return FavoriteCollectionSnapshot(
            folderSummaries = summaries,
            unfiledAuthors = unfiledAuthors,
            unfiledBooks = unfiledBooks,
            totalAuthorCount = authors.size,
            totalBookCount = books.size
        )
    }

    fun itemsInFolder(
        folderId: Long,
        authors: List<FavoriteAuthorEntity>,
        books: List<BookmarkEntity>
    ): FolderItems {
        return FolderItems(
            authors = authors.filter { it.folderId == folderId },
            books = books.filter { it.folderId == folderId }
        )
    }

    fun validateFolderName(
        rawName: String,
        existingNames: Collection<String>,
        ignoreName: String? = null
    ): String? {
        val clean = rawName.trim()
        if (clean.isEmpty()) return "请输入文件夹名称"
        if (clean.length > MAX_FOLDER_NAME_LENGTH) return "文件夹名称最多 $MAX_FOLDER_NAME_LENGTH 个字"
        val normalizedIgnore = ignoreName?.trim()?.lowercase()
        val normalizedInput = clean.lowercase()
        val hasDuplicate = existingNames.any { existing ->
            val normalizedExisting = existing.trim().lowercase()
            normalizedExisting == normalizedInput && normalizedExisting != normalizedIgnore
        }
        if (hasDuplicate) return "已存在同名文件夹"
        return null
    }

    fun buildBatchSelectionSummary(authorCount: Int, bookCount: Int): String {
        val parts = buildList {
            if (authorCount > 0) add("$authorCount 位作者")
            if (bookCount > 0) add("$bookCount 本书")
        }
        return parts.joinToString(" · ")
    }

    fun isAllSelected(
        selectedAuthorKeys: Set<String>,
        selectedBookIds: Set<String>,
        visibleAuthorKeys: Collection<String>,
        visibleBookIds: Collection<String>
    ): Boolean {
        if (visibleAuthorKeys.isEmpty() && visibleBookIds.isEmpty()) return false
        return visibleAuthorKeys.all { it in selectedAuthorKeys } &&
            visibleBookIds.all { it in selectedBookIds }
    }
}
