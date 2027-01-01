package com.triread.app.domain.repository

import com.triread.app.data.local.CacheDao
import com.triread.app.data.local.CachedChapterEntity
import com.triread.app.data.local.CachedDetailEntity
import com.triread.app.data.local.DownloadDao
import com.triread.app.data.local.DownloadEntity
import com.triread.app.domain.model.Block
import com.triread.app.domain.model.BookDetail
import com.triread.app.domain.model.BookKey
import com.triread.app.domain.model.BookSummary
import com.triread.app.domain.model.ChapterDocument
import com.triread.app.domain.model.ChapterGroup
import com.triread.app.domain.model.ChapterRef
import com.triread.app.domain.model.DownloadStatus
import com.triread.app.domain.model.SourceFilters
import com.triread.app.domain.model.SourceId
import com.triread.app.domain.model.SourcePage
import com.triread.app.domain.source.BookSource
import com.triread.app.domain.source.SourceError
import com.triread.app.domain.source.SourceHealth
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class MemoryCacheDao : CacheDao {
    val chapters = ConcurrentHashMap<String, CachedChapterEntity>()
    val details = ConcurrentHashMap<String, CachedDetailEntity>()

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

    override suspend fun chapterPayloadBytes(): Long = chapters.values.sumOf { it.payload.length.toLong() }
    override suspend fun detailPayloadBytes(): Long = details.values.sumOf { it.payload.length.toLong() }
    override suspend fun detailCount(): Int = details.size
    override suspend fun clearChapters() {
        chapters.clear()
    }

    override suspend fun clearDetails() {
        details.clear()
    }
}

private class MemoryDownloadDao : DownloadDao {
    private val store = MutableStateFlow<List<DownloadEntity>>(emptyList())
    override fun observeAll(): Flow<List<DownloadEntity>> = store
    override fun observe(canonical: String): Flow<DownloadEntity?> = store.map { list -> list.firstOrNull { it.canonical == canonical } }
    override suspend fun get(canonical: String): DownloadEntity? = store.value.firstOrNull { it.canonical == canonical }
    override suspend fun list(): List<DownloadEntity> = store.value
    override suspend fun upsert(entity: DownloadEntity) {
        store.value = store.value.filterNot { it.canonical == entity.canonical } + entity
    }

    override suspend fun delete(canonical: String) {
        store.value = store.value.filterNot { it.canonical == canonical }
    }

    override suspend fun clear() {
        store.value = emptyList()
    }
}

private class DownloadSource(
    private val delayMs: Long = 0,
    private val failIds: Set<String> = emptySet(),
) : BookSource {
    override val id: SourceId = SourceId.WENKU8
    val requested = mutableListOf<String>()

    override suspend fun browse(page: Int, filters: SourceFilters): SourcePage = error("unused")
    override suspend fun search(query: String, page: Int, filters: SourceFilters): SourcePage = error("unused")
    override suspend fun detail(key: BookKey): BookDetail = error("unused")
    override suspend fun checkConnection(): SourceHealth = SourceHealth(id, true, message = "ok")

    override suspend fun chapter(key: BookKey, chapterId: String): ChapterDocument {
        synchronized(requested) { requested.add(chapterId) }
        if (delayMs > 0) delay(delayMs)
        if (chapterId in failIds) throw SourceError.Remote(503, "测试失败")
        return ChapterDocument(
            key = key,
            chapterId = chapterId,
            title = "第 $chapterId 章",
            original = listOf(Block.Text("正文 $chapterId")),
        )
    }
}

class DownloadManagerTest {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val key = BookKey.wenku8("2728")
    private var now = 10_000L

    private fun detail(chapters: Int) = BookDetail(
        key = key,
        title = "测试书",
        groups = listOf(
            ChapterGroup(
                title = "第一卷",
                chapters = (1..chapters).map { ChapterRef("c$it", "第 $it 章", it - 1) },
            ),
        ),
        sourceUrl = "http://www.wenku8.net/book/2728.htm",
    )

    // Use runBlocking scope so jobs are joined deterministically and don't leak.
    @Test
    fun `all chapters succeed and second run reuses cache`() = runBlocking {
        val source = DownloadSource()
        val cache = MemoryCacheDao()
        val downloads = MemoryDownloadDao()
        val registry = SourceRegistry(mapOf(SourceId.WENKU8 to source))
        val chapters = ChapterRepository(registry, cache, json, clock = { now })
        val manager = DownloadManager(chapters, downloads, this) { now }

        val job = manager.download(key, detail(4))
        assertNotNull(job)
        job!!.join()

        val state = manager.observe(key.canonical).first()
        assertEquals(DownloadStatus.DONE, state?.status)
        assertEquals(4, state?.done)
        assertEquals(0, state?.failed)
        assertEquals(4, cache.chapterCountByPrefix("wenku8:2728#"))
        assertEquals(4, source.requested.size)

        // Re-running with fresh cache must not hit the network again.
        val again = manager.download(key, detail(4))
        again!!.join()
        assertEquals(4, source.requested.size)
        val after = manager.observe(key.canonical).first()
        assertEquals(DownloadStatus.DONE, after?.status)
        assertEquals(4, after?.done)
    }

    @Test
    fun `partial failure stops after consecutive failures and resumes from cache`() = runBlocking {
        val failing = DownloadSource(failIds = (2..20).map { "c$it" }.toSet())
        val cache = MemoryCacheDao()
        val downloads = MemoryDownloadDao()
        val registry = SourceRegistry(mapOf(SourceId.WENKU8 to failing))
        val chapters = ChapterRepository(registry, cache, json, clock = { now })
        val manager = DownloadManager(chapters, downloads, this) { now }

        val job = manager.download(key, detail(8))
        job!!.join()

        val first = manager.observe(key.canonical).first()
        assertEquals(DownloadStatus.PARTIAL, first?.status)
        assertEquals(1, first?.done)
        // c1 ok, then c2..c6 fail = 5 consecutive failures -> abort (c7, c8 never requested)
        assertEquals(6, failing.requested.size)
        assertEquals(listOf("c1"), cache.chapters.keys.map { it.substringAfter("#") })

        // Resume with a healthy source: only the remaining chapters are fetched.
        val healthy = DownloadSource()
        val registry2 = SourceRegistry(mapOf(SourceId.WENKU8 to healthy))
        val chapters2 = ChapterRepository(registry2, cache, json, clock = { now })
        val manager2 = DownloadManager(chapters2, downloads, this) { now }
        val resume = manager2.download(key, detail(8))
        resume!!.join()

        val second = manager2.observe(key.canonical).first()
        assertEquals(DownloadStatus.DONE, second?.status)
        assertEquals(8, second?.done)
        assertEquals(0, second?.failed)
        assertEquals(7, healthy.requested.size) // c1 reused from cache
        assertEquals(8, cache.chapterCountByPrefix("wenku8:2728#"))
    }

    @Test
    fun `total failure marks FAILED and records attempts`() = runBlocking {
        val source = DownloadSource(failIds = (1..20).map { "c$it" }.toSet())
        val cache = MemoryCacheDao()
        val downloads = MemoryDownloadDao()
        val registry = SourceRegistry(mapOf(SourceId.WENKU8 to source))
        val chapters = ChapterRepository(registry, cache, json, clock = { now })
        val manager = DownloadManager(chapters, downloads, this) { now }

        manager.download(key, detail(20))!!.join()

        val state = manager.observe(key.canonical).first()
        assertEquals(DownloadStatus.FAILED, state?.status)
        assertEquals(0, state?.done)
        assertEquals(DownloadManager.MAX_CONSECUTIVE_FAILURES, state?.failed)
        assertEquals(DownloadManager.MAX_CONSECUTIVE_FAILURES, source.requested.size)
        assertEquals(0, cache.chapterCountByPrefix("wenku8:2728#"))
    }

    @Test
    fun `cancel stops the loop and keeps finished chapters as PARTIAL`() = runBlocking {
        val source = DownloadSource(delayMs = 40)
        val cache = MemoryCacheDao()
        val downloads = MemoryDownloadDao()
        val registry = SourceRegistry(mapOf(SourceId.WENKU8 to source))
        val chapters = ChapterRepository(registry, cache, json, clock = { now })
        val manager = DownloadManager(chapters, downloads, this) { now }

        val job = manager.download(key, detail(10))!!
        // Wait until at least one chapter is stored, then cancel.
        var waited = 0
        while (cache.chapters.isEmpty() && waited < 100) {
            delay(10)
            waited++
        }
        manager.cancel(key.canonical)
        job.join()

        val state = manager.observe(key.canonical).first()
        assertEquals(DownloadStatus.PARTIAL, state?.status)
        val doneNow = state?.done ?: 0
        assertTrue(doneNow in 1 until 10)
        assertEquals(doneNow, cache.chapters.size)
        assertTrue(source.requested.size < 10)

        // Removing deletes this book's cached chapters and the download record only.
        manager.remove(key)
        assertEquals(0, cache.chapterCountByPrefix("wenku8:2728#"))
        assertEquals(null, manager.observe(key.canonical).first())
    }
}
