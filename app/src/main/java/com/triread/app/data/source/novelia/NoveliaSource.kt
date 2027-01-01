package com.triread.app.data.source.novelia

import com.triread.app.data.network.RateLimiter
import com.triread.app.domain.model.Block
import com.triread.app.domain.model.BookDetail
import com.triread.app.domain.model.BookKey
import com.triread.app.domain.model.BookStats
import com.triread.app.domain.model.BookSummary
import com.triread.app.domain.model.ChapterDocument
import com.triread.app.domain.model.ChapterGroup
import com.triread.app.domain.model.ChapterRef
import com.triread.app.domain.model.NOVELIA_ALL_PROVIDERS
import com.triread.app.domain.model.SourceFilters
import com.triread.app.domain.model.SourceId
import com.triread.app.domain.model.SourcePage
import com.triread.app.domain.model.TranslationEngine
import com.triread.app.domain.source.BookSource
import com.triread.app.domain.source.CommentCapable
import com.triread.app.domain.source.SourceComment
import com.triread.app.domain.source.SourceCommentPage
import com.triread.app.domain.source.SourceError
import com.triread.app.domain.source.SourceHealth
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

class NoveliaSource(
    private val client: OkHttpClient,
    baseUrl: String = DEFAULT_BASE_URL,
    private val rateLimiter: RateLimiter = RateLimiter(300L),
    private val json: Json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        explicitNulls = false
        isLenient = true
    },
) : BookSource, CommentCapable {
    override val id: SourceId = SourceId.NOVELIA

    private val apiBase: String = baseUrl.trimEnd('/') + "/"

    override suspend fun browse(page: Int, filters: SourceFilters): SourcePage =
        fetchList(query = "", page = page, filters = filters)

    override suspend fun search(query: String, page: Int, filters: SourceFilters): SourcePage =
        fetchList(query = query.trim(), page = page, filters = filters)

    override suspend fun detail(key: BookKey): BookDetail {
        requireSource(key)
        val provider = key.provider?.takeIf { it.isNotBlank() }
            ?: throw SourceError.NotFound("绿站作品缺少来源标识")
        val dto = get(
            path = "novel/$provider/${key.bookId}",
            params = emptyList(),
            deserializer = WebDetailDto.serializer(),
        )

        val groups = mutableListOf<ChapterGroup>()
        var pendingTitle: String? = null
        val pending = mutableListOf<ChapterRef>()
        var runningIndex = 0
        var groupIndex = 0

        fun flushGroup() {
            if (pending.isNotEmpty()) {
                groups.add(ChapterGroup(title = pendingTitle, chapters = pending.toList()))
                pending.clear()
            }
        }

        dto.toc.forEach { item ->
            val chapterId = item.chapterId?.takeIf { it.isNotBlank() }
            val itemTitle = item.titleZh?.takeIf { it.isNotBlank() } ?: item.titleJp
            if (chapterId == null) {
                flushGroup()
                pendingTitle = itemTitle.trim().ifEmpty { null }
                groupIndex = groups.size
            } else {
                pending.add(
                    ChapterRef(
                        id = chapterId,
                        title = itemTitle.trim().ifBlank { "第 ${runningIndex + 1} 章" },
                        index = runningIndex++,
                        groupIndex = groupIndex,
                    ),
                )
            }
        }
        flushGroup()

        val availableTranslations = buildList {
            if (dto.sakura > 0) add(TranslationEngine.SAKURA)
            if (dto.gpt > 0) add(TranslationEngine.GPT)
            if (dto.youdao > 0) add(TranslationEngine.YOUDAO)
            if (dto.baidu > 0) add(TranslationEngine.BAIDU)
        }

        return BookDetail(
            key = key,
            title = dto.titleZh?.takeIf { it.isNotBlank() } ?: dto.titleJp.trim().ifBlank { "未命名作品" },
            author = dto.authors.mapNotNull { it.name.takeIf(String::isNotBlank) }.joinToString(" / "),
            coverUrl = null,
            description = dto.introductionZh?.takeIf { it.isNotBlank() } ?: dto.introductionJp.trim(),
            tags = dto.keywords,
            stats = BookStats(
                views = dto.visited.takeIf { it > 0 },
                wordCount = dto.totalCharacters?.takeIf { it > 0 },
                chapterCount = runningIndex,
                updatedAt = dto.updateAt,
            ),
            groups = groups,
            sourceUrl = "https://n.novelia.cc/novel/$provider/${key.bookId}",
            isAdult = false,
            availableTranslations = availableTranslations,
        )
    }

    override suspend fun chapter(key: BookKey, chapterId: String): ChapterDocument {
        requireSource(key)
        val provider = key.provider?.takeIf { it.isNotBlank() }
            ?: throw SourceError.NotFound("绿站作品缺少来源标识")
        val dto = get(
            path = "novel/$provider/${key.bookId}/chapter/$chapterId",
            params = emptyList(),
            deserializer = ChapterDto.serializer(),
        )

        val original = toBlocks(dto.paragraphs)
        if (original.isEmpty()) throw SourceError.ParseFailed(SourceId.NOVELIA)

        val translations = buildMap {
            dto.sakuraParagraphs?.takeIf { it.isNotEmpty() }?.let {
                toBlocks(it).takeIf { blocks -> blocks.isNotEmpty() }?.let { blocks ->
                    put(TranslationEngine.SAKURA, blocks)
                }
            }
            dto.gptParagraphs?.takeIf { it.isNotEmpty() }?.let {
                toBlocks(it).takeIf { blocks -> blocks.isNotEmpty() }?.let { blocks ->
                    put(TranslationEngine.GPT, blocks)
                }
            }
            dto.youdaoParagraphs?.takeIf { it.isNotEmpty() }?.let {
                toBlocks(it).takeIf { blocks -> blocks.isNotEmpty() }?.let { blocks ->
                    put(TranslationEngine.YOUDAO, blocks)
                }
            }
            dto.baiduParagraphs?.takeIf { it.isNotEmpty() }?.let {
                toBlocks(it).takeIf { blocks -> blocks.isNotEmpty() }?.let { blocks ->
                    put(TranslationEngine.BAIDU, blocks)
                }
            }
        }

        return ChapterDocument(
            key = key,
            chapterId = chapterId,
            title = dto.titleZh?.takeIf { it.isNotBlank() } ?: dto.titleJp.trim().ifBlank { "第 $chapterId 章" },
            original = original,
            translations = translations,
            prevId = dto.prevId?.takeIf { it.isNotBlank() },
            nextId = dto.nextId?.takeIf { it.isNotBlank() },
        )
    }

    override suspend fun checkConnection(): SourceHealth {
        val start = System.currentTimeMillis()
        return try {
            val page = browse(0, SourceFilters(noveliaSort = 1))
            val route = lastRouteLabel
            SourceHealth(
                source = SourceId.NOVELIA,
                ok = true,
                message = buildString {
                    append("列表接口可用，返回 ").append(page.items.size).append(" 条")
                    if (route.isNotBlank()) append("（").append(route).append("）")
                },
                latencyMs = System.currentTimeMillis() - start,
            )
        } catch (e: SourceError) {
            SourceHealth(
                source = SourceId.NOVELIA,
                ok = false,
                message = e.message ?: "连接失败",
                latencyMs = System.currentTimeMillis() - start,
            )
        }
    }

    private suspend fun fetchList(query: String, page: Int, filters: SourceFilters): SourcePage {
        val safePage = page.coerceAtLeast(0)
        val providers = filters.noveliaProviders.ifEmpty { NOVELIA_ALL_PROVIDERS.toSet() }
            .filter { it in NOVELIA_ALL_PROVIDERS }
            .ifEmpty { NOVELIA_ALL_PROVIDERS }
        val params = listOf(
            "page" to safePage.toString(),
            "pageSize" to PAGE_SIZE.toString(),
            "query" to query,
            "provider" to providers.joinToString(","),
            "type" to filters.noveliaType.coerceIn(0, 3).toString(),
            "level" to "1",
            "translate" to filters.noveliaTranslate.coerceIn(0, 2).toString(),
            "sort" to filters.noveliaSort.coerceIn(0, 2).toString(),
        )
        val dto = get(
            path = "novel",
            params = params,
            deserializer = NoveliaPageDto.serializer(NovelOutlineDto.serializer()),
        )
        val items = dto.items.mapNotNull { item ->
            if (item.providerId.isBlank() || item.novelId.isBlank()) return@mapNotNull null
            BookSummary(
                key = BookKey.novelia(item.providerId, item.novelId),
                title = item.titleZh?.takeIf { it.isNotBlank() } ?: item.titleJp.trim(),
                tags = item.keywords.take(6),
                chapterCount = item.total.takeIf { it > 0 },
                translatedCount = maxOf(item.gpt, item.sakura, item.youdao),
                updatedAt = toEpochMillis(item.updateAt),
                statusText = item.type.takeIf { it.isNotBlank() },
                sourceExtra = mapOf("jp" to item.jp.toString()),
            )
        }
        val totalPages = maxOf(dto.pageNumber, if (items.isEmpty()) 0 else safePage + 1)
        return SourcePage(
            items = items,
            page = safePage,
            hasMore = safePage + 1 < totalPages,
            totalPages = totalPages,
        )
    }

    private suspend fun <T> get(
        path: String,
        params: List<Pair<String, String>>,
        deserializer: DeserializationStrategy<T>,
    ): T {
        val raw = getRaw(path, params)
        return try {
            json.decodeFromString(deserializer, raw)
        } catch (e: SerializationException) {
            throw SourceError.ParseFailed(SourceId.NOVELIA)
        } catch (e: IllegalArgumentException) {
            throw SourceError.ParseFailed(SourceId.NOVELIA)
        }
    }

    @Volatile
    private var lastRouteLabel: String = ""

    private suspend fun getRaw(path: String, params: List<Pair<String, String>>): String = withContext(Dispatchers.IO) {
        rateLimiter.acquire()
        val request = Request.Builder()
            .url(buildUrl(path, params))
            .get()
            .build()
        try {
            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                lastRouteLabel = when (response.header("X-TriReader-Novelia-Route")) {
                    "bridge" -> "智能直连通道"
                    "direct" -> "标准直连"
                    else -> lastRouteLabel
                }
                if (!response.isSuccessful) throw httpError(response.code, body)
                body
            }
        } catch (e: SourceError) {
            throw e
        } catch (e: IOException) {
            throw SourceError.Network(e)
        } catch (e: IllegalArgumentException) {
            throw SourceError.Remote(-1, "无效的绿站 API 基址")
        }
    }

    private fun buildUrl(path: String, params: List<Pair<String, String>>): HttpUrl {
        val builder = (apiBase.toHttpUrlOrNull() ?: throw SourceError.Remote(-1, "无效的绿站 API 基址"))
            .newBuilder()
        path.trim('/').split('/').filter { it.isNotEmpty() }.forEach { builder.addPathSegment(it) }
        params.forEach { (name, value) -> builder.addQueryParameter(name, value) }
        return builder.build()
    }

    private fun httpError(code: Int, body: String = ""): SourceError {
        val detail = serverMessage(body)
        return when (code) {
            401 -> SourceError.PermissionDenied(
                detail?.let { "绿站：$it（如刚登录可重试）" }
                    ?: "绿站接口需要登录，或登录已过期，请在「我的」中检查绿站账号",
            )
            403 -> SourceError.PermissionDenied(detail ?: "绿站拒绝访问（403），当前内容可能不可用")
            404 -> SourceError.NotFound(detail ?: "绿站作品或章节不存在")
            429 -> SourceError.RateLimited()
            in 500..599 -> SourceError.Remote(code, detail ?: "绿站服务暂时不可用（$code）")
            else -> SourceError.Remote(code, detail?.let { "绿站：$it（$code）" } ?: "绿站请求失败（$code）")
        }
    }

    private fun serverMessage(body: String): String? {
        val trimmed = body.trim()
        if (trimmed.isEmpty() || trimmed.startsWith("<")) return null
        runCatching {
            val obj = json.parseToJsonElement(trimmed) as? kotlinx.serialization.json.JsonObject
            for (key in listOf("message", "detail", "error", "msg")) {
                val text = obj?.get(key)?.toString()?.trim('"')
                if (!text.isNullOrBlank()) return text.take(100)
            }
        }
        return if (!trimmed.startsWith("{") && trimmed.length <= 100) trimmed else null
    }

    private fun requireSource(key: BookKey) {
        if (key.source != SourceId.NOVELIA) throw SourceError.Unsupported("绿站无法处理 ${key.source} 的请求")
    }

    /** The live API currently reports updateAt in seconds; normalize both seconds and millis to epoch millis. */
    private fun toEpochMillis(raw: Long?): Long? {
        val value = raw?.takeIf { it > 0L } ?: return null
        return if (value < 100_000_000_000L) value * 1000L else value
    }

    private fun toBlocks(paragraphs: List<String>): List<Block> = paragraphs.mapNotNull { raw ->
        val text = raw.trim()
        if (text.isEmpty()) return@mapNotNull null
        if (text.startsWith(IMAGE_PREFIX)) {
            val url = text.removePrefix(IMAGE_PREFIX).trim()
            if (url.startsWith("http://") || url.startsWith("https://")) {
                Block.Image(url)
            } else {
                Block.Text(text)
            }
        } else {
            Block.Text(text)
        }
    }


    private val commentJson = Json { ignoreUnknownKeys = true; coerceInputValues = true; explicitNulls = false }

    @Serializable
    private data class ForumPageDto(val total: Long = 0, val items: List<ForumCommentDto> = emptyList())

    @Serializable
    private data class ForumCommentDto(
        val id: Long,
        val rootId: Long? = null,
        val content: String = "",
        val authorUsername: String = "",
        val createdAt: String = "",
        val replyCount: Long? = null,
        val replies: ForumPageDto? = null,
    )

    @Serializable
    private data class ForumInput(val content: String, val rootId: Long? = null)

    override val canPostComments: Boolean get() = true

    private fun commentPath(key: BookKey): String {
        val provider = key.provider?.takeIf { it.isNotBlank() } ?: "syosetu"
        val subjectKey = java.net.URLEncoder.encode("web-$provider-${key.bookId}", "UTF-8").replace("+", "%20")
        return "external/comment/novel/$subjectKey"
    }

    private fun toSourceComment(dto: ForumCommentDto): SourceComment {
        val sub = dto.replies?.items.orEmpty().map(::toSourceComment)
        return SourceComment(
            id = "nv_${dto.id}",
            author = dto.authorUsername.ifBlank { "读者" },
            content = dto.content.trim(),
            createdAt = dto.createdAt.take(19).replace('T', ' '),
            replyCount = (dto.replyCount ?: sub.size.toLong()).toInt(),
            replies = sub,
        )
    }

    override suspend fun comments(key: BookKey, chapterId: String?, page: Int): SourceCommentPage {
        requireSource(key)
        val raw = getRaw(commentPath(key), listOf("page" to (page.coerceAtLeast(0) + 1).toString(), "page_size" to "20"))
        val parsed = runCatching { commentJson.decodeFromString(ForumPageDto.serializer(), raw) }.getOrElse {
            throw SourceError.ParseFailed(SourceId.NOVELIA)
        }
        val items = parsed.items.filter { it.content.isNotBlank() }.map(::toSourceComment)
        return SourceCommentPage(
            items = items,
            page = page.coerceAtLeast(0),
            total = parsed.total.toInt(),
            hasMore = (page.coerceAtLeast(0) + 1) * 20 < parsed.total.toInt(),
        )
    }

    override suspend fun postComment(key: BookKey, chapterId: String?, content: String, rootId: String?): Boolean {
        requireSource(key)
        val trimmed = content.trim()
        if (trimmed.isEmpty()) throw SourceError.Unsupported("评论内容不能为空")
        val bodyStr = commentJson.encodeToString(ForumInput(trimmed, rootId?.toLongOrNull()))
        val url = buildUrl(commentPath(key), emptyList())
        val responseBody = withContext(Dispatchers.IO) {
            rateLimiter.acquire()
            val request = Request.Builder()
                .url(url)
                .header("Content-Type", "application/json; charset=utf-8")
                .post(bodyStr.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            try {
                client.newCall(request).execute().use { resp ->
                    val text = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        throw httpError(resp.code, text)
                    }
                    true
                }
            } catch (e: SourceError) {
                throw e
            } catch (e: IOException) {
                throw SourceError.Network(e)
            }
        }
        return responseBody
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://n.novelia.cc/api/"
        const val PAGE_SIZE = 20
        private const val IMAGE_PREFIX = "<图片>"
    }
}
