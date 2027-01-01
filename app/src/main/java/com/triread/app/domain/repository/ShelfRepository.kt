package com.triread.app.domain.repository

import com.triread.app.data.local.ShelfBookEntity
import com.triread.app.data.local.ShelfDao
import com.triread.app.domain.model.BookDetail
import com.triread.app.domain.model.BookKey
import com.triread.app.domain.model.BookSummary
import com.triread.app.domain.model.ShelfBook
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Local, login-free bookshelf. Progress is stored per book and survives restarts. */
class ShelfRepository(
    private val dao: ShelfDao,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    val books: Flow<List<ShelfBook>> = dao.observeAll().map { list -> list.map { it.toModel() } }

    fun observe(canonical: String): Flow<ShelfBook?> = dao.observe(canonical).map { it?.toModel() }

    suspend fun get(canonical: String): ShelfBook? = dao.get(canonical)?.toModel()

    /** Adds the book if missing; otherwise refreshes metadata without touching reading progress. */
    suspend fun add(detail: BookDetail) {
        val canonical = detail.key.canonical
        val existing = dao.get(canonical)
        if (existing == null) {
            dao.upsert(
                ShelfBookEntity(
                    canonical = canonical,
                    source = detail.key.source.name,
                    bookId = detail.key.bookId,
                    provider = detail.key.provider,
                    title = detail.title,
                    author = detail.author,
                    coverUrl = detail.coverUrl,
                    chapterCount = detail.chapterCount.takeIf { it > 0 },
                    addedAt = clock(),
                    lastReadAt = null,
                    lastChapterId = null,
                    lastChapterTitle = null,
                    lastChapterIndex = 0,
                    lastBlockIndex = 0,
                ),
            )
        } else {
            dao.syncMeta(
                canonical = canonical,
                title = detail.title,
                author = detail.author,
                coverUrl = detail.coverUrl,
                chapterCount = detail.chapterCount.takeIf { it > 0 } ?: existing.chapterCount,
            )
        }
    }

    /** Adds a cloud-imported summary; existing books keep reading progress and non-null covers/counts. */
    suspend fun addSummary(summary: BookSummary): Boolean {
        val canonical = summary.key.canonical
        val existing = dao.get(canonical)
        if (existing == null) {
            dao.upsert(
                ShelfBookEntity(
                    canonical = canonical,
                    source = summary.key.source.name,
                    bookId = summary.key.bookId,
                    provider = summary.key.provider,
                    title = summary.title,
                    author = summary.author,
                    coverUrl = summary.coverUrl,
                    chapterCount = summary.chapterCount?.takeIf { it > 0 },
                    addedAt = clock(),
                    lastReadAt = null,
                    lastChapterId = null,
                    lastChapterTitle = null,
                    lastChapterIndex = 0,
                    lastBlockIndex = 0,
                ),
            )
            return true
        }
        dao.syncMeta(
            canonical = canonical,
            title = summary.title.ifBlank { existing.title },
            author = summary.author.ifBlank { existing.author },
            coverUrl = summary.coverUrl ?: existing.coverUrl,
            chapterCount = summary.chapterCount?.takeIf { it > 0 } ?: existing.chapterCount,
        )
        return false
    }

    suspend fun remove(canonical: String) = dao.delete(canonical)

    suspend fun saveProgress(
        key: BookKey,
        detail: BookDetail?,
        chapterId: String,
        chapterTitle: String,
        chapterIndex: Int,
        blockIndex: Int,
    ) {
        val canonical = key.canonical
        if (dao.get(canonical) == null) {
            if (detail != null) add(detail) else return
        }
        dao.updateProgress(
            canonical = canonical,
            chapterId = chapterId,
            chapterTitle = chapterTitle,
            chapterIndex = chapterIndex,
            blockIndex = blockIndex,
            readAt = clock(),
        )
    }

    private fun ShelfBookEntity.toModel(): ShelfBook {
        val key = BookKey.parse(canonical) ?: BookKey(
            source = com.triread.app.domain.model.SourceId.valueOf(source),
            bookId = bookId,
            provider = provider,
        )
        return ShelfBook(
            key = key,
            title = title,
            author = author,
            coverUrl = coverUrl,
            chapterCount = chapterCount,
            addedAt = addedAt,
            lastReadAt = lastReadAt,
            lastChapterId = lastChapterId,
            lastChapterTitle = lastChapterTitle,
            lastChapterIndex = lastChapterIndex,
            lastBlockIndex = lastBlockIndex,
        )
    }
}
