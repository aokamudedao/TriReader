package com.triread.app.domain.source

import com.triread.app.domain.model.BookKey

/** 统一的书源评论/书评条目（评论来源原站用户，本应用只负责展示与用户主动发送）。 */
data class SourceComment(
    val id: String,
    val author: String,
    val content: String,
    val createdAt: String = "",
    val floor: String? = null,
    val replyCount: Int = 0,
    val replies: List<SourceComment> = emptyList(),
    val title: String? = null,
    /** 文库8 书评列表中用于按需拉取全文的 reviewId。 */
    val reviewId: String? = null,
)

data class SourceCommentPage(
    val items: List<SourceComment>,
    val page: Int,
    val total: Int,
    val hasMore: Boolean,
)

/** 支持源站评论区拉取的书源接口；具备登录态的源可覆写 postComment 支持应用内发评。 */
interface CommentCapable {
    /** 是否支持在应用内发表评论（默认 false）。 */
    val canPostComments: Boolean get() = false

    /** [chapterId] 传入当前章节 ID（ESJ 按章节区分评论），[page] 从 0 开始。 */
    suspend fun comments(key: BookKey, chapterId: String?, page: Int): SourceCommentPage

    suspend fun postComment(key: BookKey, chapterId: String?, content: String, rootId: String? = null): Boolean =
        throw SourceError.Unsupported("该书源暂不支持在应用内发表评论")

    /** 按需获取某条书评的全文正文（文库8 书评列表只显示标题时使用）。 */
    suspend fun commentBody(key: BookKey, comment: SourceComment): String? = null
}
