package com.triread.app.data.source.novalpie

import com.triread.app.data.network.RateLimiter
import com.triread.app.util.AppLog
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
import java.io.IOException
import java.util.Collections
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.jsoup.Jsoup

/**
 * 韩轻站书源适配器（后端站点 Novalpie https://novalpie.cc，接口与加密参考自 Leger 客户端）。
 * 公开搜索/详情/目录直接请求；正文通过带客户端签名的会话密钥换取 sessionId，并使用 AES-GCM 解密。
 */
class NovalpieSource(
    private val client: OkHttpClient,
    private val baseUrl: String = NovalpieCrypto.BASE_URL,
    private val tokenProvider: () -> String? = { null },
    private val rateLimiter: RateLimiter = RateLimiter(350L),
    private val json: Json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        explicitNulls = false
        isLenient = true
    },
) : BookSource, CommentCapable {
    override val id: SourceId = SourceId.LEGER

    private val base: String = baseUrl.trimEnd('/')

    @Serializable
    private data class SearchItemDto(
        val id: JsonElement? = null,
        val title: String = "",
        @SerialName("author_name") val authorName: String? = null,
        val description: String? = null,
        @SerialName("photo_url") val photoUrl: String? = null,
        val tags: JsonElement? = null,
        @SerialName("word_count") val wordCount: JsonElement? = null,
    )

    @Serializable
    private data class SearchPageDto(
        val results: List<SearchItemDto> = emptyList(),
        val total: JsonElement? = null,
        @SerialName("total_pages") val totalPages: JsonElement? = null,
        val page: JsonElement? = null,
    )

    @Serializable
    private data class DetailDto(
        val title: String = "",
        val authorName: String = "",
        val photoUrl: String? = null,
        val photoTrueUrl: String? = null,
        val description: String? = null,
        val tags: JsonElement? = null,
        val chapterNum: JsonElement? = null,
        val wordCount: JsonElement? = null,
        val novelType: JsonElement? = null,
        val up: JsonElement? = null,
    )

    @Serializable
    private data class CatalogChapterDto(
        val id: JsonElement? = null,
        @SerialName("chapter_number") val chapterNumber: JsonElement? = null,
        val title: String? = null,
        val adult: JsonElement? = null,
    )

    @Serializable
    private data class CatalogDataDto(val chapters: List<CatalogChapterDto> = emptyList())

    @Serializable
    private data class CatalogDto(val data: CatalogDataDto? = null)

    @Serializable
    private data class SessionKeyDto(
        @SerialName("session_id") val sessionId: String? = null,
        @SerialName("session_key") val sessionKey: String? = null,
        val expires: Long? = null,
        val ttl: Long? = null,
        val timestamp: Long? = null,
    )

    @Serializable
    private data class ChapterContentDto(
        val title: String? = null,
        val content: String? = null,
        val iv: String? = null,
        val tag: String? = null,
        val encrypted: JsonElement? = null,
        val novelTitle: String? = null,
    )

    // ---- 源站评论 ----
    @Serializable
    private data class CommentDto(
        val id: JsonElement? = null,
        val authorName: String = "",
        val content: String = "",
        val createdAt: String = "",
        val likeCount: Int? = null,
        val replyCount: Int? = null,
        val replies: List<CommentReplyDto> = emptyList(),
    )

    @Serializable
    private data class CommentReplyDto(
        val id: JsonElement? = null,
        val authorName: String = "",
        val content: String = "",
        val createdAt: String = "",
        val replyToName: String? = null,
    )

    @Serializable
    private data class CommentsDto(
        val comments: List<CommentDto> = emptyList(),
        val pagination: JsonElement? = null,
    )

    @Serializable
    private data class CommentBody(val novel_id: JsonElement, val content: String)

    @Serializable
    private data class ReplyBody(val content: String)

    override val canPostComments: Boolean get() = true

    private val sessionMutex = Mutex()
    @Volatile private var cachedSessionId: String? = null
    @Volatile private var cachedSessionKey: String? = null
    @Volatile private var sessionExpireAtMs: Long = 0L

    // 缓存目录顺序以便为正文生成 nextId/prevId（支持多章链式预取）。
    private val tocCache = Collections.synchronizedMap(object : LinkedHashMap<String, List<String>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<String>>?): Boolean = size > 32
    })
    private val titleCache = Collections.synchronizedMap(mutableMapOf<String, String>())

    override suspend fun browse(page: Int, filters: SourceFilters): SourcePage {
        val raw = requestText("GET", "/api/search", searchQueryParams(null, page, filters))
        val dto = safeDecode(raw, SearchPageDto.serializer())
        val items = dto.results.map(::toSummary)
        val totalPages = elementLong(dto.totalPages)?.toInt() ?: 1
        return SourcePage(items = items, page = page, hasMore = page + 1 < totalPages, totalPages = totalPages)
    }

    override suspend fun search(query: String, page: Int, filters: SourceFilters): SourcePage {
        val q = query.trim()
        if (q.isEmpty()) return browse(page, filters)
        val raw = requestText("GET", "/api/search", searchQueryParams(q, page, filters))
        val dto = safeDecode(raw, SearchPageDto.serializer())
        val items = dto.results.map(::toSummary)
        val totalPages = elementLong(dto.totalPages)?.toInt() ?: if (items.size >= 20) page + 2 else page + 1
        return SourcePage(items = items, page = page, hasMore = page + 1 < totalPages, totalPages = totalPages)
    }

    private fun searchQueryParams(q: String?, page: Int, filters: SourceFilters): List<Pair<String, String>> = buildList {
        add("page" to (page.coerceAtLeast(0) + 1).toString())
        add("limit" to "20")
        add("scope" to "all")
        add("match_type" to "fuzzy_strict")
        add("sort_by" to "relevance")
        add("sort_order" to "desc")
        if (!q.isNullOrBlank()) add("q" to q.trim())
        // adult_filter 仅在用户明确选择隐藏成人内容时收紧（官方值为 all / hide 等，保守用参数白名单）
    }

    override suspend fun detail(key: BookKey): BookDetail {
        requireSource(key)
        val raw = requestText("GET", "/api/novels/${key.bookId}/detail")
        val dto = safeDecode(raw, DetailDto.serializer())
        val catRaw = requestText("GET", "/api/v2/novels/${key.bookId}/chapters")
        val catDto = safeDecode(catRaw, CatalogDto.serializer())
        val chapters = catDto.data?.chapters.orEmpty().mapIndexed { index, c ->
            val id = elementString(c.id)
            val chTitle = (c.title ?: "").trim()
            titleCache["${key.bookId}#$id"] = chTitle
            ChapterRef(
                id = id,
                title = chTitle.ifBlank { "第 ${elementLong(c.chapterNumber) ?: (index + 1)} 章" },
                index = index,
            )
        }
        tocCache[key.bookId] = chapters.map { it.id }
        val tags = extractTags(dto.tags)
        val isAdult = tags.any { it.contains("R18", true) || it.contains("18禁") || it.contains("成人") } ||
            catDto.data?.chapters.orEmpty().any { elementBool(it.adult) }
        val cover = (dto.photoTrueUrl?.takeIf { it.isNotBlank() } ?: dto.photoUrl)?.let(::resolveImageUrl)
        return BookDetail(
            key = key,
            title = dto.title.trim().ifBlank { "作品 ${key.bookId}" },
            author = dto.authorName.trim(),
            coverUrl = cover,
            description = cleanHtmlToText(dto.description.orEmpty()),
            tags = tags,
            stats = BookStats(wordCount = elementLong(dto.wordCount), chapterCount = chapters.size.coerceAtLeast(elementLong(dto.chapterNum)?.toInt() ?: 0)),
            groups = listOf(ChapterGroup(title = null, chapters = chapters)),
            sourceUrl = "$base/book/${key.bookId}",
            isAdult = isAdult,
        )
    }

    override suspend fun chapter(key: BookKey, chapterId: String): ChapterDocument {
        requireSource(key)
        // 若目录尚未加载（如直接恢复历史阅读），先尝试拿目录补齐前后章 ID。
        if (tocCache[key.bookId].isNullOrEmpty()) {
            runCatching { detail(key) }
        }
        val (sessionId, sessionKey) = getValidSession()
        val raw = try {
            requestText(
                "GET",
                "/api/chapters/$chapterId/content",
                listOf("session" to sessionId, "show_images" to "0"),
            )
        } catch (e: SourceError.PermissionDenied) {
            // 会话密钥过期或权限变化时重新换取一次 session 重试。
            invalidateSession()
            val (sid2, _) = getValidSession()
            runCatching {
                requestText("GET", "/api/chapters/$chapterId/content", listOf("session" to sid2, "show_images" to "0"))
            }.getOrElse { throw e }
        }
        val dto = safeDecode(raw, ChapterContentDto.serializer())
        val rawContent = dto.content.orEmpty()
        val plain = if (elementBool(dto.encrypted)) {
            val keyStr = cachedSessionKey ?: sessionKey
            NovalpieCrypto.decryptChapter(keyStr, rawContent, dto.iv.orEmpty(), dto.tag.orEmpty())
        } else {
            rawContent
        }
        val blocks = parseContentBlocks(plain)
        if (blocks.isEmpty()) throw SourceError.ParseFailed(SourceId.LEGER)

        val ids = tocCache[key.bookId].orEmpty()
        val idx = ids.indexOf(chapterId)
        val prevId = when {
            idx > 0 -> ids[idx - 1]
            else -> null
        }
        val nextId = when {
            idx >= 0 && idx < ids.lastIndex -> ids[idx + 1]
            else -> null
        }
        return ChapterDocument(
            key = key,
            chapterId = chapterId,
            title = dto.title.orEmpty().trim().ifBlank { titleCache["${key.bookId}#$chapterId"] ?: "章节 $chapterId" },
            original = blocks,
            prevId = prevId,
            nextId = nextId,
        )
    }

    override suspend fun checkConnection(): SourceHealth {
        val start = System.currentTimeMillis()
        return try {
            val page = search("魔法", 0)
            SourceHealth(
                source = SourceId.LEGER,
                ok = true,
                message = "韩轻（Novalpie）搜索接口可用，返回 ${page.items.size} 条",
                latencyMs = System.currentTimeMillis() - start,
            )
        } catch (e: SourceError) {
            SourceHealth(
                source = SourceId.LEGER,
                ok = false,
                message = e.message ?: "连接失败",
                latencyMs = System.currentTimeMillis() - start,
            )
        }
    }

    // ---- 韩轻源站评论 ----
    @Serializable
    private data class PaginationDto(val pages: Int? = null, val total: Int? = null)

    private fun parseCommentsPayload(raw: String, page: Int): SourceCommentPage {
        val obj = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
            ?: throw SourceError.ParseFailed(SourceId.LEGER)
        // 兼容 {success, comments, pagination} 与 {success, data: {comments...}} 或纯数组
        val container: JsonObject? = (obj["data"] as? JsonObject)?.takeIf { it["comments"] != null } ?: obj
        val arr: JsonArray = when {
            container?.get("comments") is JsonArray -> container!!["comments"] as JsonArray
            else -> JsonArray(emptyList())
        }
        val list = arr.mapNotNull { el ->
            val item = runCatching { json.decodeFromString(CommentDto.serializer(), el.jsonObject.toString()) }.getOrNull()
            item?.takeIf { it.content.isNotBlank() }
        }.map { c ->
            SourceComment(
                id = "lg_${elementString(c.id)}",
                author = c.authorName.ifBlank { "书友" },
                content = cleanHtmlToText(c.content),
                createdAt = formatIsoDate(c.createdAt),
                replyCount = c.replyCount ?: c.replies.size,
                replies = c.replies.map { r ->
                    SourceComment(
                        id = "lg_r_${elementString(r.id)}",
                        author = r.authorName.ifBlank { "书友" },
                        content = cleanHtmlToText(r.content).let { txt -> r.replyToName?.let { "回复 @$it：$txt" } ?: txt },
                        createdAt = formatIsoDate(r.createdAt),
                    )
                },
            )
        }
        val pgObj = container?.get("pagination") as? JsonObject
        val pages = pgObj?.get("pages")?.jsonPrimitive?.longOrNull?.toInt()
            ?: pgObj?.get("totalPages")?.jsonPrimitive?.longOrNull?.toInt()
        val total = pgObj?.get("total")?.jsonPrimitive?.longOrNull?.toInt()
        return SourceCommentPage(
            items = list,
            page = page.coerceAtLeast(0),
            total = total ?: (pages?.times(20)) ?: list.size,
            hasMore = if (pages != null) page.coerceAtLeast(0) + 1 < pages else list.size >= 20,
        )
    }

    override suspend fun comments(key: BookKey, chapterId: String?, page: Int): SourceCommentPage {
        requireSource(key)
        val p = (page.coerceAtLeast(0) + 1).toString()
        val cid = chapterId?.takeIf { it.isNotBlank() && !it.startsWith("preface") }
        if (cid != null) {
            val chapterRes = runCatching {
                val raw = requestText(
                    "GET",
                    "/api/comments",
                    listOf("type" to "chapter", "book_id" to key.bookId, "chapter_id" to cid, "page" to p, "limit" to "20"),
                )
                parseCommentsPayload(raw, page)
            }.getOrNull()
            if (chapterRes != null && (chapterRes.items.isNotEmpty() || page > 0)) return chapterRes
        }
        val raw = requestText(
            "GET",
            "/api/comments",
            listOf("type" to "book", "book_id" to key.bookId, "page" to p, "limit" to "20"),
        )
        return parseCommentsPayload(raw, page)
    }

    override suspend fun postComment(key: BookKey, chapterId: String?, content: String, rootId: String?): Boolean {
        if (tokenProvider().isNullOrBlank()) throw SourceError.PermissionDenied("请先登录韩轻账号后再发表评论")
        val bodyStr = if (rootId.isNullOrBlank()) {
            val nid: JsonElement = key.bookId.toLongOrNull()?.let { JsonPrimitive(it) } ?: JsonPrimitive(key.bookId)
            json.encodeToString(CommentBody.serializer(), CommentBody(nid, content.trim()))
        } else {
            json.encodeToString(ReplyBody.serializer(), ReplyBody(content.trim()))
        }
        val path = if (rootId.isNullOrBlank()) "/api/comments" else "/api/comments/$rootId/replies"
        requestText("POST", path, emptyList(), bodyStr)
        return true
    }

    // ---- 内部工具 ----
    private suspend fun getValidSession(): Pair<String, String> {
        sessionMutex.withLock {
            val sid = cachedSessionId
            val skey = cachedSessionKey
            if (sid != null && skey != null && System.currentTimeMillis() < sessionExpireAtMs) {
                return sid to skey
            }
            val raw = requestText(
                "GET",
                "/api/reader/session-key",
                extraHeaders = NovalpieCrypto.sessionKeyHeaders(),
            )
            val dto = safeDecode(raw, SessionKeyDto.serializer())
            val newSid = dto.sessionId?.takeIf { it.isNotBlank() } ?: throw SourceError.Remote(-1, "韩轻阅读会话缺少 sessionId")
            val newKey = dto.sessionKey?.takeIf { it.isNotBlank() }
                ?: throw SourceError.Remote(-1, "韩轻阅读会话缺少 sessionKey")
            val now = System.currentTimeMillis()
            val expireMs = when {
                dto.expires != null && dto.expires > 1_000_000_000L -> dto.expires * 1000L - 60_000L
                dto.ttl != null && dto.ttl > 0 -> now + dto.ttl * 1000L - 30_000L
                else -> now + 240_000L
            }
            cachedSessionId = newSid
            cachedSessionKey = newKey
            sessionExpireAtMs = expireMs.coerceAtLeast(now + 30_000L)
            return newSid to newKey
        }
    }

    private fun invalidateSession() {
        sessionExpireAtMs = 0L
    }

    private suspend fun requestText(
        method: String,
        path: String,
        query: List<Pair<String, String>> = emptyList(),
        jsonBody: String? = null,
        extraHeaders: Map<String, String> = emptyMap(),
    ): String = withContext(Dispatchers.IO) {
        rateLimiter.acquire()
        val urlBuilder = ("$base$path").toHttpUrl().newBuilder()
        query.forEach { (k, v) -> urlBuilder.addQueryParameter(k, v) }
        val builder = Request.Builder().url(urlBuilder.build()).apply {
            extraHeaders.forEach { (k, v) -> header(k, v) }
        }
        if (method == "POST") {
            builder.post((jsonBody.orEmpty()).toRequestBody("application/json; charset=utf-8".toMediaType()))
        } else {
            builder.get()
        }
        try {
            client.newCall(builder.build()).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    AppLog.w("Novalpie", "HTTP ${resp.code} on $path: ${body.take(180).replace('\n', ' ')}")
                    throw when (resp.code) {
                        401 -> SourceError.PermissionDenied("韩轻（Novalpie）需要登录或登录已过期，请在「我的 → 书源账号」登录")
                        403 -> {
                            if (body.contains("Cloudflare", true) || body.contains("Attention Required", true)) {
                                SourceError.Remote(403, "韩轻站 Cloudflare 防护拦截，请稍后重试或先登录")
                            } else {
                                SourceError.PermissionDenied("韩轻站拒绝访问（可能需要购买或权限章节）")
                            }
                        }
                        404 -> SourceError.NotFound("韩轻站内容不存在")
                        429 -> SourceError.RateLimited(resp.header("Retry-After")?.toLongOrNull())
                        in 500..599 -> SourceError.Remote(resp.code, "韩轻服务器繁忙（${resp.code}）")
                        else -> SourceError.Remote(resp.code, extractServerMessage(body) ?: "韩轻请求失败（${resp.code}）")
                    }
                }
                // 部分业务接口以 HTTP 200 + success=false 返回错误
                runCatching {
                    val obj = json.parseToJsonElement(body) as? JsonObject
                    if (obj != null && obj["success"]?.jsonPrimitive?.contentOrNull == "false") {
                        throw SourceError.Remote(200, obj["message"]?.jsonPrimitive?.contentOrNull ?: obj["msg"]?.jsonPrimitive?.contentOrNull ?: "韩轻请求未成功")
                    }
                }.onFailure { e -> if (e is SourceError) throw e }
                body
            }
        } catch (e: SourceError) {
            throw e
        } catch (e: IOException) {
            throw SourceError.Network(e)
        } catch (e: kotlinx.serialization.SerializationException) {
            AppLog.w("Novalpie", "JSON decode failed on $path", e)
            throw SourceError.ParseFailed(SourceId.LEGER)
        }
    }

    private fun extractServerMessage(body: String): String? = runCatching {
        (json.parseToJsonElement(body) as? JsonObject)?.let { obj ->
            obj["message"]?.jsonPrimitive?.contentOrNull ?: obj["msg"]?.jsonPrimitive?.contentOrNull
        }
    }.getOrNull()

    private fun elementString(el: JsonElement?): String = el?.jsonPrimitive?.contentOrNull.orEmpty()

    private fun elementLong(el: JsonElement?): Long? = runCatching {
        when (el) {
            is JsonPrimitive -> el.content.replace(",", "").trim().toDoubleOrNull()?.toLong()
            else -> null
        }
    }.getOrNull()

    private fun extractTags(el: JsonElement?): List<String> = when (el) {
        is JsonArray -> el.mapNotNull { item ->
            when (item) {
                is JsonPrimitive -> item.contentOrNull?.trim()?.takeIf { s -> s.isNotEmpty() }
                is JsonObject -> (item["name"] ?: item["title"])?.jsonPrimitive?.contentOrNull
                else -> null
            }
        }.distinct().take(12)
        else -> emptyList()
    }

    private fun resolveImageUrl(url: String): String = when {
        url.startsWith("//") -> "https:$url"
        url.startsWith("http://") || url.startsWith("https://") -> url
        url.startsWith("/") -> base + url
        else -> "$base/$url"
    }

    private fun toSummary(dto: SearchItemDto): BookSummary {
        val tags = extractTags(dto.tags)
        val adult = tags.any { it.contains("R18", true) || it.contains("18禁") || it.contains("成人") }
        return BookSummary(
            key = BookKey(SourceId.LEGER, elementString(dto.id)),
            title = dto.title.trim().ifBlank { "未命名作品" },
            author = dto.authorName?.trim().orEmpty(),
            coverUrl = dto.photoUrl?.takeIf { it.isNotBlank() }?.let(::resolveImageUrl),
            tags = tags,
            wordCount = elementLong(dto.wordCount),
            isAdult = adult,
            statusText = cleanHtmlToText(dto.description.orEmpty()).take(60).takeIf { it.isNotEmpty() },
        )
    }

    private fun <T> safeDecode(raw: String, serializer: kotlinx.serialization.DeserializationStrategy<T>): T =
        runCatching { json.decodeFromString(serializer, raw) }.getOrElse { e ->
            AppLog.w("Novalpie", "decode error (${e.message?.take(160)}): ${raw.take(200).replace('\n', ' ')}")
            throw SourceError.ParseFailed(SourceId.LEGER)
        }

    private fun elementInt(el: JsonElement?): Int? = elementLong(el)?.toInt()

    private fun elementBool(el: JsonElement?): Boolean {
        val s = (el as? JsonPrimitive)?.contentOrNull?.trim()?.lowercase() ?: return false
        return s == "true" || s == "1" || s == "yes"
    }

    private fun cleanHtmlToText(html: String): String {
        if (html.isBlank()) return ""
        val withBr = html.replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "__TR_BR__")
        val decoded = if (withBr.contains('<') || withBr.contains('&')) Jsoup.parse(withBr).text() else withBr
        return decoded.replace("__TR_BR__", "\n")
            .replace(Regex("[ \\t]*\\n[ \\t]*"), "\n")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
    }

    private fun parseContentBlocks(content: String): List<Block> {
        if (content.isBlank()) return emptyList()
        val lines: List<String> = if (content.contains("<p") || content.contains("<br")) {
            val doc = Jsoup.parse(content)
            val ps = doc.select("p").map { it.text().trim() }.filter { it.isNotEmpty() }
            if (ps.isNotEmpty()) ps else doc.text().split('\n').map { it.trim() }
        } else {
            content.split(Regex("\\r?\\n+")).map { it.trim() }
        }
        return lines
            .map { line -> cleanHtmlToText(line).replace(Regex("\\s*\\n\\s*"), " ").trim() }
            .filter { it.isNotEmpty() && !it.startsWith("本章完") }
            .map { Block.Text(it) }
    }

    private fun formatIsoDate(raw: String): String =
        if (raw.contains('T')) raw.take(16).replace('T', ' ') else raw.take(16)

    private fun requireSource(key: BookKey) {
        if (key.source != SourceId.LEGER) throw SourceError.Unsupported("韩轻书源无法处理 ${key.source} 的请求")
    }
}
