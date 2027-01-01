package com.triread.app.domain.repository

import com.triread.app.data.local.CacheDao
import com.triread.app.data.local.CachedChapterEntity
import com.triread.app.data.local.CachedDetailEntity
import com.triread.app.domain.model.BookDetail
import com.triread.app.domain.model.BookKey
import com.triread.app.domain.model.ChapterDocument
import com.triread.app.domain.source.SourceError
import com.triread.app.domain.source.isTransient
import kotlinx.serialization.json.Json
import com.triread.app.util.AppLog

class BookRepository(
    private val registry: SourceRegistry,
    private val dao: CacheDao,
    private val json: Json,
    private val clock: () -> Long = System::currentTimeMillis,
    private val detailTtlMs: Long = 30 * 60 * 1000L,
) {
    suspend fun detail(key: BookKey, forceRefresh: Boolean = false): BookDetail {
        val cacheKey = key.canonical
        val cachedRow = runCatching { dao.getDetail(cacheKey) }.getOrNull()
        val cached = cachedRow?.let { row ->
            runCatching { json.decodeFromString<BookDetail>(row.payload) }.getOrNull()
        }
        val now = clock()
        val fetchedAt = cachedRow?.fetchedAt
        if (!forceRefresh && cached != null && fetchedAt != null &&
            now - fetchedAt in 0..detailTtlMs
        ) {
            return cached
        }

        return try {
            val fresh = registry[key.source].detail(key)
            runCatching {
                dao.putDetail(
                    CachedDetailEntity(
                        cacheKey = cacheKey,
                        payload = json.encodeToString(BookDetail.serializer(), fresh),
                        fetchedAt = now,
                    ),
                )
            }
            fresh
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            val se: SourceError = e as? SourceError ?: SourceError.ParseFailed(key.source)
            AppLog.w("BookRepo", "详情加载失败 ${key.canonical}：${e.message}", e)
            if (!forceRefresh && cached != null && (e !is SourceError || e.isTransient)) {
                cached
            } else {
                throw se
            }
        }
    }

    suspend fun cachedDetail(key: BookKey): BookDetail? = runCatching {
        dao.getDetail(key.canonical)?.let { row ->
            json.decodeFromString<BookDetail>(row.payload)
        }
    }.getOrNull()
}

class ChapterRepository(
    private val registry: SourceRegistry,
    private val dao: CacheDao,
    private val json: Json,
    private val clock: () -> Long = System::currentTimeMillis,
    private val chapterTtlMs: Long = 6 * 60 * 60 * 1000L,
) {
    suspend fun chapter(
        key: BookKey,
        chapterId: String,
        forceRefresh: Boolean = false,
    ): ChapterDocument {
        val cacheKey = cacheKey(key, chapterId)
        val cachedRow = runCatching { dao.getChapter(cacheKey) }.getOrNull()
        val cached = cachedRow?.let { row ->
            runCatching { json.decodeFromString<ChapterDocument>(row.payload) }.getOrNull()
        }
        val now = clock()
        val fetchedAt = cachedRow?.fetchedAt
        if (!forceRefresh && cached != null && fetchedAt != null &&
            now - fetchedAt in 0..chapterTtlMs
        ) {
            return cached
        }

        return try {
            val fresh = registry[key.source].chapter(key, chapterId)
            runCatching {
                dao.putChapter(
                    CachedChapterEntity(
                        cacheKey = cacheKey,
                        payload = json.encodeToString(ChapterDocument.serializer(), fresh),
                        fetchedAt = now,
                    ),
                )
            }
            fresh
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            val se: SourceError = e as? SourceError ?: SourceError.ParseFailed(key.source)
            AppLog.w("ChapterRepo", "章节加载失败 ${key.canonical}#$chapterId：${e.message}", e)
            if (!forceRefresh && cached != null && (e !is SourceError || e.isTransient)) {
                cached
            } else {
                throw se
            }
        }
    }

    suspend fun cachedChapter(key: BookKey, chapterId: String): ChapterDocument? = runCatching {
        dao.getChapter(cacheKey(key, chapterId))?.let { row ->
            json.decodeFromString<ChapterDocument>(row.payload)
        }
    }.getOrNull()

    suspend fun cachedChapterCount(): Int = runCatching { dao.chapterCount() }.getOrDefault(0)

    suspend fun cachedChapterCountFor(key: BookKey): Int =
        runCatching { dao.chapterCountByPrefix(prefixFor(key)) }.getOrDefault(0)

    suspend fun isFreshCached(key: BookKey, chapterId: String): Boolean {
        val cacheKey = cacheKey(key, chapterId)
        val row = runCatching { dao.getChapter(cacheKey) }.getOrNull() ?: return false
        val age = clock() - row.fetchedAt
        return age in 0..chapterTtlMs
    }

    /** Makes sure the chapter is available offline; stale cache counts as available when the network fails. */
    suspend fun ensureCached(key: BookKey, chapterId: String): Boolean {
        if (isFreshCached(key, chapterId)) return true
        return try {
            chapter(key, chapterId, forceRefresh = false)
            true
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }

    suspend fun deleteCachedForBook(key: BookKey) {
        runCatching { dao.deleteChaptersByPrefix(prefixFor(key)) }
    }

    private fun prefixFor(key: BookKey): String =
        key.canonical.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "#"

    private fun cacheKey(key: BookKey, chapterId: String): String = "${key.canonical}#$chapterId"
}
