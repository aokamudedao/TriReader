package com.triread.app.domain.repository

import com.triread.app.domain.model.BookSummary
import com.triread.app.domain.model.SourceFilters
import com.triread.app.domain.model.DISCOVER_SOURCES
import com.triread.app.domain.model.SourceId
import com.triread.app.domain.source.SourceError
import com.triread.app.domain.source.SourceHealth
import com.triread.app.util.AppLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

data class CatalogResult(
    val items: List<BookSummary> = emptyList(),
    val error: Throwable? = null,
    val page: Int = 0,
    val hasMore: Boolean = false,
    val totalPages: Int? = null,
) {
    val ok: Boolean get() = error == null
}

/**
 * Aggregates the three sources. A failure in one source is captured in its own CatalogResult
 * so the other sections of the discover page keep rendering.
 */
class CatalogRepository(private val registry: SourceRegistry) {

    suspend fun search(
        source: SourceId,
        query: String,
        page: Int = 0,
        filters: SourceFilters = SourceFilters(),
        hideAdult: Boolean = true,
    ): CatalogResult = call(source) { registry[source].search(query, page, filters) }.filtered(hideAdult)

    suspend fun browse(
        source: SourceId,
        page: Int = 0,
        filters: SourceFilters = SourceFilters(),
        hideAdult: Boolean = true,
    ): CatalogResult = call(source) { registry[source].browse(page, filters) }.filtered(hideAdult)

    suspend fun searchAll(
        query: String,
        filters: SourceFilters = SourceFilters(),
        hideAdult: Boolean = true,
        sources: List<SourceId> = DISCOVER_SOURCES,
    ): Map<SourceId, CatalogResult> = coroutineScope {
        sources.map { source ->
            async { source to search(source, query, 0, filters, hideAdult) }
        }.awaitAll().toMap()
    }

    suspend fun browseMany(
        filters: SourceFilters = SourceFilters(),
        hideAdult: Boolean = true,
        sources: List<SourceId> = DISCOVER_SOURCES,
    ): Map<SourceId, CatalogResult> = coroutineScope {
        sources.map { source ->
            async { source to browse(source, 0, filters, hideAdult) }
        }.awaitAll().toMap()
    }

    suspend fun health(source: SourceId): SourceHealth = try {
        registry[source].checkConnection()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        SourceHealth(source, ok = false, message = e.message ?: "连接失败")
    }

    private suspend fun call(
        source: SourceId,
        block: suspend () -> com.triread.app.domain.model.SourcePage,
    ): CatalogResult {
        return try {
            val page = block()
            CatalogResult(
                items = page.items,
                error = null,
                page = page.page,
                hasMore = page.hasMore,
                totalPages = page.totalPages,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: SourceError) {
            AppLog.w("Catalog", "${source.displayName} 请求失败：${e.message ?: e.javaClass.simpleName}")
            CatalogResult(error = e)
        } catch (e: Exception) {
            AppLog.e("Catalog", "${source.displayName} 请求异常", e)
            CatalogResult(error = SourceError.Remote(-1, "书源返回异常：${e.javaClass.simpleName}"))
        }
    }

    private fun CatalogResult.filtered(hideAdult: Boolean): CatalogResult =
        if (!hideAdult) this else copy(items = items.filterNot { it.isAdult })
}
