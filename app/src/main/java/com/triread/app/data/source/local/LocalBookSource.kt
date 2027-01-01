package com.triread.app.data.source.local

import com.triread.app.data.local.LocalBookStore
import com.triread.app.domain.model.BookDetail
import com.triread.app.domain.model.BookKey
import com.triread.app.domain.model.ChapterDocument
import com.triread.app.domain.model.SourceFilters
import com.triread.app.domain.model.SourceId
import com.triread.app.domain.model.SourcePage
import com.triread.app.domain.source.BookSource
import com.triread.app.domain.source.SourceError
import com.triread.app.domain.source.SourceHealth

/** 本地导入文件书源：所有正文与目录均读取应用私有目录中的持久化 JSON，天然支持离线阅读。 */
class LocalBookSource(
    private val store: LocalBookStore,
) : BookSource {
    override val id: SourceId = SourceId.LOCAL

    override suspend fun browse(page: Int, filters: SourceFilters): SourcePage =
        SourcePage(items = emptyList(), page = page, hasMore = false, totalPages = 0)

    override suspend fun search(query: String, page: Int, filters: SourceFilters): SourcePage =
        SourcePage(items = emptyList(), page = page, hasMore = false, totalPages = 0)

    override suspend fun detail(key: BookKey): BookDetail {
        if (key.source != SourceId.LOCAL) throw SourceError.Unsupported("本地书源仅处理 local: 书籍")
        return store.readDetail(key.bookId) ?: throw SourceError.NotFound("本地书籍文件已不存在")
    }

    override suspend fun chapter(key: BookKey, chapterId: String): ChapterDocument {
        if (key.source != SourceId.LOCAL) throw SourceError.Unsupported("本地书源仅处理 local: 书籍")
        return store.readChapter(key.bookId, chapterId)
            ?: throw SourceError.NotFound("本地章节不存在（可能被移除后重新导入）")
    }

    override suspend fun checkConnection(): SourceHealth =
        SourceHealth(source = SourceId.LOCAL, ok = true, message = "本地书源就绪，文件存于本机私有目录")
}
