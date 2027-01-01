package com.triread.app.domain.repository

import com.triread.app.data.local.DownloadDao
import com.triread.app.data.local.DownloadEntity
import com.triread.app.domain.model.BookDetail
import com.triread.app.domain.model.BookKey
import com.triread.app.domain.model.DownloadState
import com.triread.app.domain.model.DownloadStatus
import java.util.concurrent.ConcurrentHashMap
import com.triread.app.util.AppLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/**
 * Sequential offline downloader backed by the Room chapter cache.
 * Progress is persisted per chapter so a cancelled/failed job can resume and the UI can observe it.
 */
class DownloadManager(
    private val chapterRepository: ChapterRepository,
    private val downloadDao: DownloadDao,
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val jobs = ConcurrentHashMap<String, Job>()

    fun observe(canonical: String): Flow<DownloadState?> =
        downloadDao.observe(canonical).map { it?.toModel() }

    val all: Flow<List<DownloadState>> =
        downloadDao.observeAll().map { list -> list.map { it.toModel() } }

    fun isActive(canonical: String): Boolean = jobs[canonical]?.isActive == true

    /** Starts or resumes a download. Returns the running job, or null when there is nothing to download. */
    fun download(key: BookKey, detail: BookDetail): Job? {
        val canonical = key.canonical
        val running = jobs[canonical]
        if (running?.isActive == true) return running
        val chapters = detail.chapters
        if (chapters.isEmpty()) return null
        val job = scope.launch {
            var done = 0
            var failed = 0
            var consecutiveFailures = 0

            suspend fun persist(status: DownloadStatus) {
                runCatching {
                    downloadDao.upsert(
                        DownloadEntity(
                            canonical = canonical,
                            source = key.source.name,
                            bookId = key.bookId,
                            provider = key.provider,
                            title = detail.title,
                            total = chapters.size,
                            done = done,
                            failed = failed,
                            status = status.name,
                            updatedAt = clock(),
                        ),
                    )
                }
            }

            AppLog.i("Download", "开始缓存《${detail.title}》共 ${chapters.size} 章")
            try {
                persist(DownloadStatus.RUNNING)
                for (chapter in chapters) {
                    coroutineContext.ensureActive()
                    val ok = chapterRepository.ensureCached(key, chapter.id)
                    if (ok) {
                        done++
                        consecutiveFailures = 0
                    } else {
                        failed++
                        consecutiveFailures++
                        AppLog.w("Download", "章节缓存失败：《${detail.title}》第 ${chapter.index + 1} 章（${chapter.title}）")
                    }
                    persist(DownloadStatus.RUNNING)
                    if (consecutiveFailures >= MAX_CONSECUTIVE_FAILURES) break
                }
                val status = when {
                    failed == 0 && done >= chapters.size -> DownloadStatus.DONE
                    done > 0 -> DownloadStatus.PARTIAL
                    else -> DownloadStatus.FAILED
                }
                persist(status)
                AppLog.i("Download", "缓存结束《${detail.title}》：$status，成功 $done/${chapters.size}，失败 $failed")
            } catch (e: CancellationException) {
                AppLog.i("Download", "缓存已暂停《${detail.title}》：已完成 $done/${chapters.size}")
                withContext(NonCancellable) {
                    persist(if (done > 0) DownloadStatus.PARTIAL else DownloadStatus.CANCELLED)
                }
                throw e
            } finally {
                jobs.remove(canonical)
            }
        }
        jobs[canonical] = job
        return job
    }

    fun cancel(canonical: String) {
        jobs[canonical]?.cancel()
    }

    suspend fun remove(key: BookKey) {
        cancel(key.canonical)
        chapterRepository.deleteCachedForBook(key)
        runCatching { downloadDao.delete(key.canonical) }
    }

    suspend fun clearAll() {
        jobs.keys.toList().forEach { cancel(it) }
        runCatching { downloadDao.clear() }
    }

    private fun DownloadEntity.toModel(): DownloadState {
        val key = BookKey.parse(canonical) ?: BookKey(
            source = com.triread.app.domain.model.SourceId.valueOf(source),
            bookId = bookId,
            provider = provider,
        )
        return DownloadState(
            key = key,
            title = title,
            total = total,
            done = done,
            failed = failed,
            status = runCatching { DownloadStatus.valueOf(status) }.getOrDefault(DownloadStatus.PARTIAL),
            updatedAt = updatedAt,
        )
    }

    companion object {
        const val MAX_CONSECUTIVE_FAILURES = 5
    }
}
