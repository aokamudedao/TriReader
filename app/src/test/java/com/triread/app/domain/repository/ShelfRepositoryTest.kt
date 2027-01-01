package com.triread.app.domain.repository

import com.triread.app.data.local.ShelfBookEntity
import com.triread.app.data.local.ShelfDao
import com.triread.app.domain.model.BookDetail
import com.triread.app.domain.model.BookKey
import com.triread.app.domain.model.ChapterGroup
import com.triread.app.domain.model.ChapterRef
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class InMemoryShelfDao : ShelfDao {
    private val store = MutableStateFlow<List<ShelfBookEntity>>(emptyList())

    override fun observeAll(): Flow<List<ShelfBookEntity>> = store.map { list ->
        list.sortedWith(
            compareBy<ShelfBookEntity> { it.lastReadAt == null }
                .thenByDescending { it.lastReadAt ?: 0L }
                .thenByDescending { it.addedAt },
        )
    }

    override fun observe(canonical: String): Flow<ShelfBookEntity?> =
        store.map { list -> list.firstOrNull { it.canonical == canonical } }

    override suspend fun get(canonical: String): ShelfBookEntity? =
        store.value.firstOrNull { it.canonical == canonical }

    override suspend fun upsert(book: ShelfBookEntity) {
        store.value = store.value.filterNot { it.canonical == book.canonical } + book
    }

    override suspend fun delete(canonical: String) {
        store.value = store.value.filterNot { it.canonical == canonical }
    }

    override suspend fun syncMeta(
        canonical: String,
        title: String,
        author: String,
        coverUrl: String?,
        chapterCount: Int?,
    ) {
        store.value = store.value.map { row ->
            if (row.canonical == canonical) {
                row.copy(title = title, author = author, coverUrl = coverUrl, chapterCount = chapterCount ?: row.chapterCount)
            } else {
                row
            }
        }
    }

    override suspend fun updateProgress(
        canonical: String,
        chapterId: String,
        chapterTitle: String,
        chapterIndex: Int,
        blockIndex: Int,
        readAt: Long,
    ) {
        store.value = store.value.map { row ->
            if (row.canonical == canonical) {
                row.copy(
                    lastChapterId = chapterId,
                    lastChapterTitle = chapterTitle,
                    lastChapterIndex = chapterIndex,
                    lastBlockIndex = blockIndex,
                    lastReadAt = readAt,
                )
            } else {
                row
            }
        }
    }

    override suspend fun count(): Int = store.value.size
}

private fun detail(id: String = "2728", chapters: Int = 10) = BookDetail(
    key = BookKey.wenku8(id),
    title = "Re:CREATORS",
    author = "广江礼威",
    coverUrl = "https://img.wenku8.com/image/0/2728/2728s.jpg",
    description = "简介",
    groups = listOf(
        ChapterGroup(
            title = "第一卷",
            chapters = (0 until chapters).map { ChapterRef("c$it", "第 ${it + 1} 章", it) },
        ),
    ),
    sourceUrl = "http://www.wenku8.net/book/$id.htm",
)

class ShelfRepositoryTest {
    private var now = 1_000L

    @Test
    fun `add inserts book and keeps progress on re-add`() = runBlocking {
        val dao = InMemoryShelfDao()
        val repo = ShelfRepository(dao) { now }
        val book = detail()

        repo.add(book)
        val first = repo.get("wenku8:2728")
        assertNotNull(first)
        assertEquals("Re:CREATORS", first!!.title)
        assertEquals(10, first.chapterCount)
        assertEquals(1_000L, first.addedAt)
        assertFalse(first.hasProgress)
        assertNull(first.progress)

        repo.saveProgress(book.key, book, "c2", "第 3 章", 2, 7)
        now = 2_000L
        val updated = detail(chapters = 12)
        repo.add(updated)

        val after = repo.get("wenku8:2728")!!
        assertEquals("c2", after.lastChapterId)
        assertEquals("第 3 章", after.lastChapterTitle)
        assertEquals(7, after.lastBlockIndex)
        assertEquals(1_000L, after.addedAt)
        assertEquals(12, after.chapterCount)
        assertEquals(3f / 12f, after.progress!!, 0.0001f)
    }

    @Test
    fun `saveProgress auto-adds missing book when detail is provided`() = runBlocking {
        val dao = InMemoryShelfDao()
        val repo = ShelfRepository(dao) { now }
        val book = detail(chapters = 4)

        repo.saveProgress(book.key, book, "c1", "第 2 章", 1, 0)

        val saved = repo.get("wenku8:2728")!!
        assertTrue(saved.hasProgress)
        assertEquals("c1", saved.lastChapterId)
        assertEquals(0.5f, saved.progress!!, 0.0001f)
    }

    @Test
    fun `saveProgress without Shelf entry and without detail is a no-op`() = runBlocking {
        val dao = InMemoryShelfDao()
        val repo = ShelfRepository(dao) { now }

        repo.saveProgress(BookKey.esj("1"), null, "c1", "章", 0, 0)

        assertNull(repo.get("esj:1"))
        assertTrue(repo.books.first().isEmpty())
    }

    @Test
    fun `books are ordered by last read then added time and remove deletes row`() = runBlocking {
        val dao = InMemoryShelfDao()
        val repo = ShelfRepository(dao) { now }
        val a = detail(id = "a")
        val b = detail(id = "b")
        repo.add(a)
        now = 1_500L
        repo.add(b)

        assertEquals(listOf("wenku8:b", "wenku8:a"), repo.books.first().map { it.canonical })

        now = 2_000L
        repo.saveProgress(a.key, a, "c0", "第 1 章", 0, 3)
        assertEquals(listOf("wenku8:a", "wenku8:b"), repo.books.first().map { it.canonical })

        repo.remove("wenku8:a")
        assertEquals(listOf("wenku8:b"), repo.books.first().map { it.canonical })
    }

    @Test
    fun `novelia canonical with provider round trips through shelf entity`() = runBlocking {
        val dao = InMemoryShelfDao()
        val repo = ShelfRepository(dao) { now }
        val key = BookKey.novelia("syosetu", "n8439ed")
        val detail = BookDetail(
            key = key,
            title = "异世界",
            groups = listOf(ChapterGroup(chapters = (0 until 3).map { ChapterRef("$it", "第${it + 1}话", it) })),
            sourceUrl = "https://n.novelia.cc/novel/syosetu/n8439ed",
        )

        repo.add(detail)
        repo.saveProgress(key, detail, "2", "第3话", 2, 5)

        val saved = repo.get(key.canonical)!!
        assertEquals(key, saved.key)
        assertEquals("syosetu", saved.key.provider)
        assertEquals(1f, saved.progress!!, 0.0001f)
        assertEquals(5, saved.lastBlockIndex)
    }
}
