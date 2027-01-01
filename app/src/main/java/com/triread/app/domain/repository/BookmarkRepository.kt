package com.triread.app.domain.repository

import com.triread.app.data.local.BookmarkDao
import com.triread.app.data.local.BookmarkEntity
import com.triread.app.domain.model.BookKey
import com.triread.app.domain.model.Bookmark
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class BookmarkRepository(
    private val dao: BookmarkDao,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    fun observe(canonical: String): Flow<List<Bookmark>> =
        dao.observeByBook(canonical).map { list -> list.map { it.toModel() } }

    /** Returns the new bookmark id, or -1 when a bookmark already exists at the same position. */
    suspend fun add(
        key: BookKey,
        chapterId: String,
        chapterTitle: String,
        chapterIndex: Int,
        blockIndex: Int,
        preview: String,
    ): Long {
        if (dao.countAt(key.canonical, chapterId, blockIndex) > 0) return -1L
        return dao.insert(
            BookmarkEntity(
                canonical = key.canonical,
                chapterId = chapterId,
                chapterTitle = chapterTitle,
                chapterIndex = chapterIndex,
                blockIndex = blockIndex.coerceAtLeast(0),
                preview = preview.trim().take(90),
                createdAt = clock(),
            ),
        )
    }

    suspend fun remove(id: Long) = dao.delete(id)

    suspend fun count(): Int = dao.count()

    private fun BookmarkEntity.toModel(): Bookmark = Bookmark(
        id = id,
        key = BookKey.parse(canonical) ?: BookKey.esj(canonical),
        chapterId = chapterId,
        chapterTitle = chapterTitle,
        chapterIndex = chapterIndex,
        blockIndex = blockIndex,
        preview = preview,
        createdAt = createdAt,
    )
}
