package com.triread.app.domain.repository

import com.triread.app.domain.model.BookDetail
import com.triread.app.domain.model.BookKey
import com.triread.app.domain.model.BookSummary
import com.triread.app.domain.model.ChapterDocument
import com.triread.app.domain.model.SourceFilters
import com.triread.app.domain.model.SourceId
import com.triread.app.domain.model.SourcePage
import com.triread.app.domain.source.BookSource
import com.triread.app.domain.source.SourceError
import com.triread.app.domain.source.SourceHealth
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeCatalogSource(
    override val id: SourceId,
    var items: List<BookSummary> = emptyList(),
    var failure: SourceError? = null,
    var pages: Int = 1,
) : BookSource {
    var lastQuery: String? = null
    var lastPage: Int = 0
    var lastFilters: SourceFilters? = null

    private fun page(page: Int): SourcePage {
        failure?.let { throw it }
        return SourcePage(items = items, page = page, hasMore = page + 1 < pages, totalPages = pages)
    }

    override suspend fun browse(page: Int, filters: SourceFilters): SourcePage {
        lastPage = page
        lastFilters = filters
        return page(page)
    }

    override suspend fun search(query: String, page: Int, filters: SourceFilters): SourcePage {
        lastQuery = query
        lastPage = page
        lastFilters = filters
        return page(page)
    }

    override suspend fun detail(key: BookKey): BookDetail = throw SourceError.NotFound()

    override suspend fun chapter(key: BookKey, chapterId: String): ChapterDocument = throw SourceError.NotFound()

    override suspend fun checkConnection(): SourceHealth = SourceHealth(id, true, message = "ok")
}

private fun summary(source: SourceId, id: String, adult: Boolean = false) = BookSummary(
    key = when (source) {
        SourceId.ESJ -> BookKey.esj(id)
        SourceId.WENKU8 -> BookKey.wenku8(id)
        SourceId.NOVELIA -> BookKey.novelia("syosetu", id)
        SourceId.LEGER -> BookKey(SourceId.LEGER, id)
        SourceId.LOCAL -> BookKey(SourceId.LOCAL, id)
        SourceId.PLUGIN -> BookKey(SourceId.PLUGIN, id, provider = "test")
    },
    title = "T$id",
    isAdult = adult,
)

class CatalogRepositoryTest {
    private fun registry(
        esj: FakeCatalogSource,
        wenku8: FakeCatalogSource,
        novelia: FakeCatalogSource,
    ) = SourceRegistry(mapOf(esj.id to esj, wenku8.id to wenku8, novelia.id to novelia))

    @Test
    fun `searchAll keeps healthy sources when one source fails`() = runBlocking {
        val esj = FakeCatalogSource(SourceId.ESJ, items = listOf(summary(SourceId.ESJ, "1")))
        val wenku8 = FakeCatalogSource(SourceId.WENKU8, failure = SourceError.NeedsVerification(SourceId.WENKU8))
        val novelia = FakeCatalogSource(SourceId.NOVELIA, items = listOf(summary(SourceId.NOVELIA, "n1")), pages = 3)
        val repo = CatalogRepository(registry(esj, wenku8, novelia))

        val results = repo.searchAll("魔法", sources = listOf(SourceId.ESJ, SourceId.WENKU8, SourceId.NOVELIA))

        assertEquals(listOf(SourceId.ESJ, SourceId.WENKU8, SourceId.NOVELIA), results.keys.toList())
        assertTrue(results.getValue(SourceId.ESJ).ok)
        assertEquals(1, results.getValue(SourceId.ESJ).items.size)
        assertTrue(results.getValue(SourceId.WENKU8).error is SourceError.NeedsVerification)
        assertTrue(results.getValue(SourceId.NOVELIA).ok)
        assertTrue(results.getValue(SourceId.NOVELIA).hasMore)
        assertEquals(3, results.getValue(SourceId.NOVELIA).totalPages)
        assertEquals("魔法", novelia.lastQuery)
    }

    @Test
    fun `hideAdult filters 18+ entries only when enabled`() = runBlocking {
        val esj = FakeCatalogSource(
            SourceId.ESJ,
            items = listOf(summary(SourceId.ESJ, "1"), summary(SourceId.ESJ, "2", adult = true)),
        )
        val repo = CatalogRepository(
            registry(esj, FakeCatalogSource(SourceId.WENKU8), FakeCatalogSource(SourceId.NOVELIA)),
        )

        val filtered = repo.search(SourceId.ESJ, "test", hideAdult = true)
        assertEquals(listOf("esj:1"), filtered.items.map { it.key.canonical })

        val unfiltered = repo.search(SourceId.ESJ, "test", hideAdult = false)
        assertEquals(2, unfiltered.items.size)
    }

    @Test
    fun `browse passes source filters and page through`() = runBlocking {
        val novelia = FakeCatalogSource(SourceId.NOVELIA, items = listOf(summary(SourceId.NOVELIA, "a")))
        val repo = CatalogRepository(
            registry(FakeCatalogSource(SourceId.ESJ), FakeCatalogSource(SourceId.WENKU8), novelia),
        )
        val filters = SourceFilters(noveliaSort = 2, noveliaType = 1)

        val result = repo.browse(SourceId.NOVELIA, page = 2, filters = filters)

        assertTrue(result.ok)
        assertEquals(2, result.page)
        assertEquals(2, novelia.lastPage)
        assertEquals(2, novelia.lastFilters?.noveliaSort)
        assertEquals(1, novelia.lastFilters?.noveliaType)
    }

    @Test
    fun `unsupported browse is captured as source error`() = runBlocking {
        val wenku8 = FakeCatalogSource(SourceId.WENKU8, failure = SourceError.Unsupported("文库8 榜单"))
        val repo = CatalogRepository(
            registry(FakeCatalogSource(SourceId.ESJ), wenku8, FakeCatalogSource(SourceId.NOVELIA)),
        )

        val result = repo.browse(SourceId.WENKU8)

        assertFalse(result.ok)
        assertTrue(result.error is SourceError.Unsupported)
        assertTrue(result.items.isEmpty())
    }

    @Test
    fun `unexpected exception is wrapped and does not escape`() = runBlocking {
        val broken = object : BookSource {
            override val id: SourceId = SourceId.WENKU8
            override suspend fun browse(page: Int, filters: SourceFilters): SourcePage = error("boom")
            override suspend fun search(query: String, page: Int, filters: SourceFilters): SourcePage = error("boom")
            override suspend fun detail(key: BookKey): BookDetail = error("boom")
            override suspend fun chapter(key: BookKey, chapterId: String): ChapterDocument = error("boom")
            override suspend fun checkConnection(): SourceHealth = error("boom")
        }
        val repo = CatalogRepository(SourceRegistry(mapOf(SourceId.WENKU8 to broken)))

        val result = repo.search(SourceId.WENKU8, "x")
        assertFalse(result.ok)
        assertTrue(result.error is SourceError.Remote)
        assertNull(result.items.firstOrNull())

        val health = repo.health(SourceId.WENKU8)
        assertFalse(health.ok)
    }
}
