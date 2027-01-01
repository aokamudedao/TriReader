package com.triread.app.domain.repository

import com.triread.app.data.local.BookmarkDao
import com.triread.app.data.local.CacheDao
import com.triread.app.domain.model.BookKey
import com.triread.app.domain.model.DownloadState
import kotlinx.coroutines.flow.first

data class StorageStats(
    val chapterCount: Int = 0,
    val detailCount: Int = 0,
    val chapterBytes: Long = 0L,
    val detailBytes: Long = 0L,
    val bookmarkCount: Int = 0,
    val downloads: List<DownloadState> = emptyList(),
) {
    val totalBytes: Long get() = chapterBytes + detailBytes
}

class StorageRepository(
    private val cacheDao: CacheDao,
    private val bookmarkDao: BookmarkDao,
    private val downloadManager: DownloadManager,
) {
    suspend fun stats(): StorageStats = runCatching {
        val downloads = runCatching { downloadManager.all.first() }.getOrDefault(emptyList())
        StorageStats(
            chapterCount = cacheDao.chapterCount(),
            detailCount = cacheDao.detailCount(),
            chapterBytes = cacheDao.chapterPayloadBytes(),
            detailBytes = cacheDao.detailPayloadBytes(),
            bookmarkCount = bookmarkDao.count(),
            downloads = downloads,
        )
    }.getOrDefault(StorageStats())

    /** Clears cached details/chapters and download records. Bookshelf, progress and bookmarks are kept. */
    suspend fun clearCache() {
        downloadManager.clearAll()
        runCatching { cacheDao.clearChapters() }
        runCatching { cacheDao.clearDetails() }
    }

    suspend fun removeDownload(key: BookKey) = downloadManager.remove(key)
}

