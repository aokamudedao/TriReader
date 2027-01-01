package com.triread.app.domain.repository

import com.triread.app.data.local.CacheDao
import com.triread.app.data.local.CachedChapterEntity
import com.triread.app.data.local.CachedDetailEntity
import com.triread.app.domain.model.Block
import com.triread.app.domain.model.BookDetail
import com.triread.app.domain.model.BookKey
import com.triread.app.domain.model.ChapterDocument
import com.triread.app.domain.model.ChapterGroup
import com.triread.app.domain.model.ChapterRef
import com.triread.app.domain.model.SourceFilters
import com.triread.app.domain.model.SourceId
import com.triread.app.domain.model.SourcePage
import com.triread.app.domain.source.BookSource
import com.triread.app.domain.source.SourceError
import com.triread.app.domain.source.SourceHealth
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RepositoryCacheTest {
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        explicitNulls = false
        encodeDefaults = true
    }
    private val key = BookKey.esj("1001")

    @Test
    fun `book key canonical round trips`() {
        val keys = listOf(
            BookKey.esj("1788983302"),
            BookKey.wenku8("2728"),
            BookKey.novelia("syosetu", "n8439ed"),
        )
        keys.forEach { key ->
            assertEquals(key, BookKey.parse(key.canonical))
        }
        assertEquals("novelia:syosetu/n8439ed", keys[2].canonical)
        assertEquals(null, BookKey.parse("novelia:onlyprovider/"))
        assertEquals(null, BookKey.parse(""))
        assertEquals(null, BookKey.parse("unknown:1"))
    }

    @Test
    fun `detail is cached within ttl and refreshed when forced or expired`() = runBlocking {
        val source = FakeSource(SourceId.ESJ)
        val dao = FakeCacheDao()
        var now = 10_000L
        val repository = BookRepository(
            registry = SourceRegistry(mapOf(SourceId.ESJ to source)),
            dao = dao,
            json = json,
            clock = { now },
            detailTtlMs = 1_000L,
        )

        assertEquals("T", repository.detail(key).title)
        assertEquals("T", repository.detail(key).title)
        assertEquals(1, source.detailCalls)

        now = 11_500L
        assertEquals("T", repository.detail(key).title)
        assertEquals(2, source.detailCalls)

        assertEquals("T", repository.detail(key, forceRefresh = true).title)
        assertEquals(3, source.detailCalls)

        now = 13_000L
        repository.detail(key)
        assertEquals(4, source.detailCalls)
        assertNotNull(dao.getDetail(key.canonical))
    }

    @Test
    fun `detail falls back to cache on transient errors but not on verification or force refresh`() = runBlocking {
        val source = FakeSource(SourceId.ESJ)
        var now = 1_000L
        val repository = BookRepository(
            registry = SourceRegistry(mapOf(SourceId.ESJ to source)),
            dao = FakeCacheDao(),
            json = json,
            clock = { now },
        )
        repository.detail(key)
        assertEquals(1, source.detailCalls)

        // Move past the default 30 minute TTL so the repository has to hit the source.
        now = 1_000L + 30 * 60 * 1000L + 1L
        source.failDetail = SourceError.Network()
        assertEquals("T", repository.detail(key, forceRefresh = false).title)
        assertEquals(2, source.detailCalls)

        val forced = runCatching { repository.detail(key, forceRefresh = true) }.exceptionOrNull()
        assertTrue(forced is SourceError.Network)
        assertEquals(3, source.detailCalls)

        source.failDetail = SourceError.NeedsVerification(SourceId.ESJ)
        val verification = runCatching { repository.detail(key, forceRefresh = false) }.exceptionOrNull()
        assertTrue(verification is SourceError.NeedsVerification)
    }

    @Test
    fun `chapter is cached per chapter and falls back on transient failure`() = runBlocking {
        val source = FakeSource(SourceId.ESJ)
        var now = 5_000L
        val repository = ChapterRepository(
            registry = SourceRegistry(mapOf(SourceId.ESJ to source)),
            dao = FakeCacheDao(),
            json = json,
            clock = { now },
            chapterTtlMs = 1_000L,
        )

        val first = repository.chapter(key, "c1")
        assertEquals("c1", first.chapterId)
        assertEquals(1, source.chapterCalls)
        repository.chapter(key, "c1")
        assertEquals(1, source.chapterCalls)

        repository.chapter(key, "c2")
        assertEquals(2, source.chapterCalls)

        now = 7_000L
        repository.chapter(key, "c1")
        assertEquals(3, source.chapterCalls)
        repository.chapter(key, "c2")
        assertEquals(4, source.chapterCalls)

        now = 9_000L
        source.failChapter = SourceError.Remote(503)
        val cached = repository.chapter(key, "c1", forceRefresh = false)
        assertEquals("c1", cached.chapterId)
        assertEquals("hello", (cached.original.single() as Block.Text).text)
        assertEquals(5, source.chapterCalls)

        val forced = runCatching { repository.chapter(key, "c1", forceRefresh = true) }.exceptionOrNull()
        assertTrue(forced is SourceError.Remote)
    }

    private class FakeSource(override val id: SourceId) : BookSource {
        var detailCalls = 0
        var chapterCalls = 0
        var failDetail: SourceError? = null
        var failChapter: SourceError? = null

        override suspend fun browse(page: Int, filters: SourceFilters): SourcePage =
            SourcePage(emptyList(), page, hasMore = false)

        override suspend fun search(query: String, page: Int, filters: SourceFilters): SourcePage =
            SourcePage(emptyList(), page, hasMore = false)

        override suspend fun detail(key: BookKey): BookDetail {
            detailCalls++
            failDetail?.let { throw it }
            return BookDetail(
                key = key,
                title = "T",
                author = "A",
                description = "D",
                groups = listOf(ChapterGroup(title = null, chapters = listOf(ChapterRef("c1", "C1", 0)))),
                sourceUrl = "https://example.test/detail",
            )
        }

        override suspend fun chapter(key: BookKey, chapterId: String): ChapterDocument {
            chapterCalls++
            failChapter?.let { throw it }
            return ChapterDocument(
                key = key,
                chapterId = chapterId,
                title = "C-$chapterId",
                original = listOf(Block.Text("hello")),
            )
        }

        override suspend fun checkConnection(): SourceHealth = SourceHealth(id, true, message = "ok")
    }

    private class FakeCacheDao : CacheDao {
        private val details = mutableMapOf<String, CachedDetailEntity>()
        private val chapters = mutableMapOf<String, CachedChapterEntity>()

        override suspend fun getDetail(cacheKey: String): CachedDetailEntity? = details[cacheKey]
        override suspend fun putDetail(entity: CachedDetailEntity) {
            details[entity.cacheKey] = entity
        }

        override suspend fun deleteDetail(cacheKey: String) {
            details.remove(cacheKey)
        }

        override suspend fun getChapter(cacheKey: String): CachedChapterEntity? = chapters[cacheKey]
        override suspend fun putChapter(entity: CachedChapterEntity) {
            chapters[entity.cacheKey] = entity
        }

        override suspend fun deleteChapter(cacheKey: String) {
            chapters.remove(cacheKey)
        }

        override suspend fun chapterCount(): Int = chapters.size
        override suspend fun chapterCountByPrefix(prefix: String): Int = chapters.keys.count { it.startsWith(prefix) }
        override suspend fun deleteChaptersByPrefix(prefix: String) {
            chapters.keys.filter { it.startsWith(prefix) }.forEach { chapters.remove(it) }
        }

        override suspend fun chapterPayloadBytes(): Long = 0L
        override suspend fun detailPayloadBytes(): Long = 0L
        override suspend fun detailCount(): Int = details.size
        override suspend fun clearChapters() {
            chapters.clear()
        }

        override suspend fun clearDetails() {
            details.clear()
        }
    }
}
