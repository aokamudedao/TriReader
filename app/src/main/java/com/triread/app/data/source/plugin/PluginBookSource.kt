package com.triread.app.data.source.plugin

import com.triread.app.data.plugin.PluginManager
import com.triread.app.domain.model.Block
import com.triread.app.domain.model.BookDetail
import com.triread.app.domain.model.BookKey
import com.triread.app.domain.model.BookStats
import com.triread.app.domain.model.BookSummary
import com.triread.app.domain.model.ChapterDocument
import com.triread.app.domain.model.ChapterGroup
import com.triread.app.domain.model.ChapterRef
import com.triread.app.domain.model.SourceFilters
import com.triread.app.domain.model.SourceId
import com.triread.app.domain.model.SourcePage
import com.triread.app.domain.source.BookSource
import com.triread.app.domain.source.CommentCapable
import com.triread.app.domain.source.SourceComment
import com.triread.app.domain.source.SourceCommentPage
import com.triread.app.domain.source.SourceError
import com.triread.app.domain.source.SourceHealth
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

private val mapperJson = Json { ignoreUnknownKeys = true; isLenient = true }

private fun JsonObject.str(key: String): String = (this[key] as? JsonElement)?.jsonPrimitive?.contentOrNull.orEmpty()
private fun JsonObject.intOrNull(key: String): Int? = (this[key] as? JsonPrimitive)?.let { it.contentOrNull?.replace(",", "")?.toDoubleOrNull()?.toInt() }
private fun JsonObject.longVal(key: String): Long? = (this[key] as? JsonPrimitive)?.contentOrNull?.replace(",", "")?.toDoubleOrNull()?.toLong()
private fun JsonObject.bool(key: String, default: Boolean = false): Boolean = when (val v = (this[key] as? JsonPrimitive)?.contentOrNull?.lowercase()) {
    null -> default
    "true", "1", "yes" -> true
    "false", "0", "no" -> false
    else -> default
}

private fun JsonObject.tagsList(): List<String> {
    val arr = this["tags"] as? JsonArray ?: return emptyList()
    return arr.mapNotNull { el ->
        when (val p = el as? JsonPrimitive) {
            null -> null
            else -> p.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        }
    }.distinct().take(16)
}

/** 纯函数映射器：把插件接口返回的 JSON 映射为宿主模型（支持 JVM 单测）。 */
object PluginDataMapper {
    fun toSummaries(obj: JsonObject, pluginId: String, page: Int): List<BookSummary> {
        val arr = obj["items"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { item ->
            val o = item as? JsonObject ?: return@mapNotNull null
            val bookId = o.str("bookId").ifBlank { o.str("id") }.trim()
            if (bookId.isEmpty()) return@mapNotNull null
            BookSummary(
                key = BookKey(SourceId.PLUGIN, bookId, provider = pluginId),
                title = o.str("title").ifBlank { "未命名作品" },
                author = o.str("author").ifBlank { o.str("writer") },
                coverUrl = o.str("coverUrl").ifBlank { o.str("cover").ifBlank { o.str("photoUrl") } }.takeIf { it.isNotBlank() },
                tags = o.tagsList(),
                wordCount = o.longVal("wordCount"),
                isAdult = o.bool("isAdult", false),
                statusText = o.str("statusText").ifBlank { o.str("status") }.takeIf { it.isNotBlank() },
            )
        }
    }

    fun toDetail(obj: JsonObject, key: BookKey): BookDetail {
        require(key.source == SourceId.PLUGIN)
        var indexCounter = 0
        val groups: List<ChapterGroup> = when {
            (obj["groups"] as? JsonArray) != null -> {
                (obj["groups"] as JsonArray).mapNotNull { g ->
                    val go = g as? JsonObject ?: return@mapNotNull null
                    val chs = (go["chapters"] as? JsonArray)?.mapNotNull { c ->
                        val co = c as? JsonObject ?: return@mapNotNull null
                        val cid = co.str("id").ifBlank { co.str("chapterId") }
                        if (cid.isBlank()) return@mapNotNull null
                        ChapterRef(id = cid, title = co.str("title").ifBlank { "第 ${indexCounter + 1} 章" }, index = indexCounter++)
                    }.orEmpty()
                    ChapterGroup(title = go.str("title").takeIf { it.isNotBlank() }, chapters = chs)
                }
            }
            else -> {
                val chs = (obj["chapters"] as? JsonArray)?.mapNotNull { c ->
                    val co = c as? JsonObject ?: return@mapNotNull null
                    val cid = co.str("id").ifBlank { co.str("chapterId") }
                    if (cid.isBlank()) return@mapNotNull null
                    ChapterRef(id = cid, title = co.str("title").ifBlank { "第 ${indexCounter + 1} 章" }, index = indexCounter++)
                }.orEmpty()
                listOf(ChapterGroup(title = null, chapters = chs))
            }
        }.filter { it.chapters.isNotEmpty() }
        val totalChapters = groups.sumOf { it.chapters.size }
        val fallbackUrl = (obj.str("sourceUrl")).ifBlank { (obj.str("baseUrl")).ifBlank { "plugin://${key.provider}" } }
        return BookDetail(
            key = key,
            title = obj.str("title").ifBlank { "作品 ${key.bookId}" },
            author = obj.str("author"),
            coverUrl = obj.str("coverUrl").takeIf { it.isNotBlank() },
            description = obj.str("description"),
            tags = obj.tagsList(),
            stats = BookStats(wordCount = obj.longVal("wordCount"), chapterCount = totalChapters.coerceAtLeast(obj.intOrNull("chapterNum") ?: 0)),
            groups = groups,
            sourceUrl = fallbackUrl,
            isAdult = obj.bool("isAdult", false),
        )
    }

    fun toChapter(obj: JsonObject, key: BookKey, chapterId: String): ChapterDocument {
        val blocks = mutableListOf<Block>()
        val arr = obj["blocks"] as? JsonArray
        if (arr != null) {
            arr.forEach { b ->
                val bo = b as? JsonObject ?: return@forEach
                when (bo.str("type")) {
                    "image", "img" -> {
                        val u = bo.str("url").ifBlank { bo.str("src") }
                        if (u.isNotBlank()) blocks.add(Block.Image(url = u))
                    }
                    else -> {
                        val t = bo.str("text").trim()
                        if (t.isNotEmpty()) blocks.add(Block.Text(t))
                    }
                }
            }
        } else {
            val content = obj.str("content")
            content.split(Regex("\\r?\\n+")).map { it.trim() }.filter { it.isNotEmpty() }.forEach { line ->
                blocks.add(Block.Text(line))
            }
        }
        if (blocks.isEmpty()) throw SourceError.ParseFailed(SourceId.PLUGIN)
        val prev = obj.str("prevId").takeIf { it.isNotBlank() }
        val next = obj.str("nextId").takeIf { it.isNotBlank() }
        return ChapterDocument(
            key = key,
            chapterId = chapterId,
            title = obj.str("title").ifBlank { "章节 $chapterId" },
            original = blocks,
            prevId = prev,
            nextId = next,
        )
    }

    fun toComments(obj: JsonObject, page: Int): SourceCommentPage {
        val arr = obj["items"] as? JsonArray ?: return SourceCommentPage(emptyList(), page, 0, false)
        fun parseItem(el: JsonElement): SourceComment? {
            val o = el as? JsonObject ?: return null
            val content = o.str("content").trim()
            if (content.isEmpty()) return null
            val replies = (o["replies"] as? JsonArray)?.mapNotNull(::parseItem).orEmpty()
            val cid = o.str("id").ifBlank { "c_${content.hashCode()}" }
            return SourceComment(
                id = cid,
                author = o.str("author").ifBlank { o.str("authorName").ifBlank { "读者" } },
                content = content,
                createdAt = o.str("createdAt").ifBlank { o.str("time") },
                floor = o.str("floor").takeIf { it.isNotBlank() },
                replyCount = o.intOrNull("replyCount") ?: replies.size,
                replies = replies,
                title = o.str("title").takeIf { it.isNotBlank() },
                reviewId = o.str("reviewId").takeIf { it.isNotBlank() },
            )
        }
        val items = arr.mapNotNull(::parseItem)
        val total = obj.intOrNull("total") ?: items.size
        val hasMore = obj.bool("hasMore", items.size >= 20)
        return SourceCommentPage(items = items, page = page, total = total, hasMore = hasMore)
    }
}

class PluginBookSource(
    private val pluginManager: PluginManager,
) : BookSource, CommentCapable {
    override val id: SourceId = SourceId.PLUGIN

    override suspend fun browse(page: Int, filters: SourceFilters): SourcePage {
        val first = pluginManager.enabledRecords().firstOrNull() ?: return SourcePage(items = emptyList(), page = page, hasMore = false, totalPages = null)
        val obj = pluginManager.getRunner(first.manifest.id).rawBrowse(page)
        val items = PluginDataMapper.toSummaries(obj, first.manifest.id, page)
        return SourcePage(items = items, page = page, hasMore = obj.bool("hasMore", items.size >= 20), totalPages = null)
    }

    override suspend fun search(query: String, page: Int, filters: SourceFilters): SourcePage {
        val first = pluginManager.enabledRecords().firstOrNull() ?: return SourcePage(items = emptyList(), page = page, hasMore = false, totalPages = null)
        return searchInPlugin(first.manifest.id, query, page)
    }

    suspend fun searchInPlugin(pluginId: String, query: String, page: Int): SourcePage {
        val runner = pluginManager.getRunner(pluginId)
        val obj = if (query.isBlank()) runner.rawBrowse(page) else runner.rawSearch(query, page)
        val items = PluginDataMapper.toSummaries(obj, pluginId, page)
        return SourcePage(items = items, page = page, hasMore = obj.bool("hasMore", items.size >= 20), totalPages = null)
    }

    private fun pluginIdOf(key: BookKey): String =
        key.provider?.takeIf { it.isNotBlank() }
            ?: throw SourceError.Unsupported("插件书籍缺少 pluginId 路由信息")

    override suspend fun detail(key: BookKey): BookDetail {
        requireSource(key)
        val obj = pluginManager.getRunner(pluginIdOf(key)).rawDetail(key.bookId)
        return PluginDataMapper.toDetail(obj, key)
    }

    override suspend fun chapter(key: BookKey, chapterId: String): ChapterDocument {
        requireSource(key)
        val obj = pluginManager.getRunner(pluginIdOf(key)).rawChapter(key.bookId, chapterId)
        return PluginDataMapper.toChapter(obj, key, chapterId)
    }

    override suspend fun checkConnection(): SourceHealth {
        val start = System.currentTimeMillis()
        val enabled = pluginManager.enabledRecords()
        return SourceHealth(
            source = SourceId.PLUGIN,
            ok = true,
            message = "插件书源：已启用 ${enabled.size} 个插件" + if (enabled.isNotEmpty()) "（${enabled.joinToString("、") { it.manifest.name }}）" else "",
            latencyMs = System.currentTimeMillis() - start,
        )
    }

    override val canPostComments: Boolean get() = true

    override suspend fun comments(key: BookKey, chapterId: String?, page: Int): SourceCommentPage {
        requireSource(key)
        val manifest = pluginManager.findRecord(pluginIdOf(key))?.manifest ?: throw SourceError.Unsupported("插件不存在")
        if (!manifest.canComments) throw SourceError.Unsupported("该插件未提供源站评论接口")
        val obj = pluginManager.getRunner(manifest.id).rawComments(key.bookId, chapterId.orEmpty(), page)
        return PluginDataMapper.toComments(obj, page)
    }

    override suspend fun commentBody(key: BookKey, comment: SourceComment): String? {
        requireSource(key)
        val manifest = pluginManager.findRecord(pluginIdOf(key))?.manifest ?: return null
        val runner = pluginManager.getRunner(manifest.id)
        if (!runner.hasFunction("commentBody")) return null
        return runCatching { runner.rawCommentBody(key.bookId, comment.reviewId ?: comment.id) }.getOrNull()
    }

    override suspend fun postComment(key: BookKey, chapterId: String?, content: String, rootId: String?): Boolean {
        requireSource(key)
        val manifest = pluginManager.findRecord(pluginIdOf(key))?.manifest ?: throw SourceError.Unsupported("插件不存在")
        if (!manifest.canPostComment) throw SourceError.Unsupported("该插件未开启发表评论能力")
        return pluginManager.getRunner(manifest.id).rawPostComment(key.bookId, chapterId.orEmpty(), content.trim(), rootId.orEmpty())
    }

    private fun requireSource(key: BookKey) {
        if (key.source != SourceId.PLUGIN) throw SourceError.Unsupported("插件书源无法处理 ${key.source} 的请求")
    }
}
