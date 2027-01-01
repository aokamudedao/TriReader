package com.triread.app.domain.source

import com.triread.app.domain.model.BookDetail
import com.triread.app.domain.model.BookKey
import com.triread.app.domain.model.ChapterDocument
import com.triread.app.domain.model.SourceFilters
import com.triread.app.domain.model.SourceId
import com.triread.app.domain.model.SourcePage

interface BookSource {
    val id: SourceId

    suspend fun browse(page: Int, filters: SourceFilters = SourceFilters()): SourcePage

    suspend fun search(query: String, page: Int, filters: SourceFilters = SourceFilters()): SourcePage

    suspend fun detail(key: BookKey): BookDetail

    suspend fun chapter(key: BookKey, chapterId: String): ChapterDocument

    suspend fun checkConnection(): SourceHealth
}

data class SourceHealth(
    val source: SourceId,
    val ok: Boolean,
    val needsVerification: Boolean = false,
    val message: String,
    val latencyMs: Long? = null,
)

sealed class SourceError(message: String?) : Exception(message) {
    class Network(val error: Throwable? = null) : SourceError("网络连接失败，请检查网络后重试")

    class NeedsVerification(val source: SourceId) :
        SourceError("需要在应用内完成人机验证")

    class NotFound(val reason: String? = null) : SourceError(reason ?: "内容不存在或已下架")

    class PermissionDenied(val reason: String? = null) :
        SourceError(reason ?: "该内容需要在原站登录或有更高权限")

    class RateLimited(val retryAfterSeconds: Long? = null) :
        SourceError("请求过于频繁，请稍后再试")

    class ParseFailed(val source: SourceId) :
        SourceError("页面结构可能已变化，暂时无法解析")

    class Unsupported(val feature: String) : SourceError("当前书源暂不支持：$feature")

    class Remote(val code: Int, val detail: String? = null) :
        SourceError(detail ?: "书源服务暂时不可用（$code）")
}

val SourceError.isTransient: Boolean
    get() = this is SourceError.Network || this is SourceError.Remote || this is SourceError.RateLimited
