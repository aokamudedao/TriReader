package com.triread.app.domain.repository

import com.triread.app.data.local.BookmarkDao
import com.triread.app.data.local.BookmarkEntity
import com.triread.app.domain.model.BookKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private class InMemoryBookmarkDao : BookmarkDao {
    private val store = MutableStateFlow<List<BookmarkEntity>>(emptyList())
    private var nextId = 1L

    override fun observeByBook(canonical: String): Flow<List<BookmarkEntity>> = store.map { list ->
        list.filter { it.canonical == canonical }.sortedWith(
            compareBy<BookmarkEntity> { it.chapterIndex }.thenBy { it.blockIndex }.thenByDescending { it.createdAt },
        )
    }

    override suspend fun listByBook(canonical: String): List<BookmarkEntity> = observeByBook(canonical).first()

    override suspend fun countAt(canonical: String, chapterId: String, blockIndex: Int): Int =
        store.value.count { it.canonical == canonical && it.chapterId == chapterId && it.blockIndex == blockIndex }

    override suspend fun insert(entity: BookmarkEntity): Long {
        val id = nextId++
        store.value = store.value + entity.copy(id = id)
        return id
    }

    override suspend fun delete(id: Long) {
        store.value = store.value.filterNot { it.id == id }
    }

    override suspend fun deleteByBook(canonical: String) {
        store.value = store.value.filterNot { it.canonical == canonical }
    }

    override suspend fun count(): Int = store.value.size

    override suspend fun clear() {
        store.value = emptyList()
    }
}

class BookmarkRepositoryTest {
    private var now = 5_000L

    @Test
    fun `add dedupes same position and keeps different positions`() = runBlocking {
        val repo = BookmarkRepository(InMemoryBookmarkDao()) { now }
        val key = BookKey.wenku8("2728")

        val first = repo.add(key, "c1", "第一章", 0, 5, "第一段内容")
        assertTrue(first > 0)
        val duplicate = repo.add(key, "c1", "第一章", 0, 5, "其它内容")
        assertEquals(-1L, duplicate)

        now = 6_000L
        val second = repo.add(key, "c2", "第二章", 1, 0, "第二章开头")
        assertTrue(second > first)

        val list = repo.observe(key.canonical).first()
        assertEquals(2, list.size)
        assertEquals("c1", list[0].chapterId)
        assertEquals(5, list[0].blockIndex)
        assertEquals("c2", list[1].chapterId)
    }

    @Test
    fun `bookmarks are isolated per book and removable`() = runBlocking {
        val dao = InMemoryBookmarkDao()
        val repo = BookmarkRepository(dao) { now }
        val a = BookKey.esj("1")
        val b = BookKey.wenku8("2")

        val idA = repo.add(a, "c1", "章", 0, 1, "预览 A")
        repo.add(b, "c1", "章", 0, 1, "预览 B")

        assertEquals(listOf("预览 A"), repo.observe(a.canonical).first().map { it.preview })
        assertEquals(listOf("预览 B"), repo.observe(b.canonical).first().map { it.preview })
        assertEquals(2, repo.count())

        repo.remove(idA)
        assertTrue(repo.observe(a.canonical).first().isEmpty())
        assertEquals(1, repo.count())
    }

    @Test
    fun `preview is trimmed and truncated to 90 chars`() = runBlocking {
        val repo = BookmarkRepository(InMemoryBookmarkDao()) { now }
        val key = BookKey.novelia("syosetu", "n1")
        val longText = "  " + "字".repeat(120) + "  "

        repo.add(key, "1", "第一话", 0, 0, longText)

        val saved = repo.observe(key.canonical).first().single()
        assertEquals(90, saved.preview.length)
        assertEquals("字".repeat(90), saved.preview)
        assertEquals(key, saved.key)
    }
}
