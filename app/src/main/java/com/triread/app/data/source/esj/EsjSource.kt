package com.triread.app.data.source.esj

import com.triread.app.data.network.RateLimiter
import com.triread.app.domain.model.BookDetail
import com.triread.app.domain.model.BookKey
import com.triread.app.domain.model.ChapterDocument
import com.triread.app.domain.model.SourceFilters
import com.triread.app.domain.model.SourceId
import com.triread.app.domain.model.SourcePage
import com.triread.app.domain.source.BookSource
import com.triread.app.domain.source.CommentCapable
import com.triread.app.domain.source.SourceCommentPage
import java.util.Collections
import java.util.LinkedHashMap
import com.triread.app.domain.source.SourceError
import com.triread.app.domain.source.SourceHealth
import java.io.IOException
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

class EsjSource(
    private val client: OkHttpClient,
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val rateLimiter: RateLimiter = RateLimiter(700L),
) : BookSource, CommentCapable {
    override val id: SourceId = SourceId.ESJ

    private val base: String = baseUrl.trimEnd('/')

    override suspend fun browse(page: Int, filters: SourceFilters): SourcePage {
        if (page > 0) return SourcePage(emptyList(), page, hasMore = false, totalPages = 1)
        val path = filters.esjBrowsePath
            .takeIf { it.startsWith("/") && !it.startsWith("//") && "://" !in it }
            ?: "/list/1/"
        val fetched = getHtml(base + path, referer = "$base/")
        val items = EsjParser.parseList(fetched.body, base)
        return SourcePage(items = items, page = 0, hasMore = false, totalPages = 1)
    }

    override suspend fun search(query: String, page: Int, filters: SourceFilters): SourcePage {
        val keyword = query.trim()
        if (keyword.isEmpty()) return browse(page, filters)
        if (page > 0) return SourcePage(emptyList(), page, hasMore = false, totalPages = 1)
        val encoded = URLEncoder.encode(keyword, Charsets.UTF_8.name()).replace("+", "%20")
        val fetched = getHtml("$base/tags/$encoded/", referer = "$base/")
        val items = EsjParser.parseList(fetched.body, base)
        return SourcePage(items = items, page = 0, hasMore = false, totalPages = 1)
    }

    override suspend fun detail(key: BookKey): BookDetail {
        requireSource(key)
        val fetched = getHtml("$base/detail/${key.bookId}.html", referer = "$base/")
        return EsjParser.parseDetail(fetched.body, base, key.bookId)
    }

    override suspend fun chapter(key: BookKey, chapterId: String): ChapterDocument {
        requireSource(key)
        val detailUrl = "$base/detail/${key.bookId}.html"
        val chapterUrl = "$base/forum/${key.bookId}/$chapterId.html"
        val fetched = getHtml(chapterUrl, referer = detailUrl)
        return EsjParser.parseChapter(
            html = fetched.body,
            chapterUrl = chapterUrl,
            key = key,
            chapterId = chapterId,
        )
    }

    override suspend fun checkConnection(): SourceHealth {
        val start = System.currentTimeMillis()
        return try {
            val fetched = getHtml("$base/list/1/", referer = "$base/")
            val items = EsjParser.parseList(fetched.body, base)
            if (items.isEmpty()) throw SourceError.ParseFailed(SourceId.ESJ)
            SourceHealth(
                source = SourceId.ESJ,
                ok = true,
                message = "列表页可用，解析到 ${items.size} 条",
                latencyMs = System.currentTimeMillis() - start,
            )
        } catch (e: SourceError) {
            SourceHealth(
                source = SourceId.ESJ,
                ok = false,
                message = e.message ?: "连接失败",
                latencyMs = System.currentTimeMillis() - start,
            )
        }
    }

    private fun requireSource(key: BookKey) {
        if (key.source != SourceId.ESJ) throw SourceError.Unsupported("ESJ 无法处理 ${key.source} 的请求")
    }

    private suspend fun getHtml(url: String, referer: String? = null): FetchedPage = withContext(Dispatchers.IO) {
        rateLimiter.acquire()
        val request = Request.Builder()
            .url(url)
            .get()
            .apply { referer?.let { header("Referer", it) } }
            .build()
        try {
            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw when (response.code) {
                        401, 403 -> SourceError.PermissionDenied("ESJ 拒绝了请求，可能需要登录或权限不足")
                        404 -> SourceError.NotFound("作品或章节不存在")
                        429 -> SourceError.RateLimited(
                            response.header("Retry-After")?.toLongOrNull(),
                        )

                        in 500..599 -> SourceError.Remote(response.code, "ESJ 服务暂时不可用（${response.code}）")
                        else -> SourceError.Remote(response.code, "ESJ 请求失败（${response.code}）")
                    }
                }
                FetchedPage(response.request.url.toString(), body)
            }
        } catch (e: SourceError) {
            throw e
        } catch (e: IOException) {
            throw SourceError.Network(e)
        } catch (e: IllegalArgumentException) {
            throw SourceError.Remote(-1, "无效的 ESJ 地址")
        }
    }

    private data class FetchedPage(val finalUrl: String, val body: String)


    // 缓存最近 12 个章节解析出的完整评论列表（ESJ 评论内嵌在章节 HTML 中，翻页本地切片无需重复请求）。
    private val commentCache = Collections.synchronizedMap(object : LinkedHashMap<String, List<com.triread.app.domain.source.SourceComment>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<com.triread.app.domain.source.SourceComment>>?): Boolean = size > 12
    })

    override suspend fun comments(key: BookKey, chapterId: String?, page: Int): SourceCommentPage {
        requireSource(key)
        val cid = chapterId?.takeIf { it.isNotBlank() }
            ?: throw SourceError.Unsupported("ESJ 评论需要指定章节")
        val cacheKey = "${key.bookId}#$cid"
        val all = commentCache[cacheKey] ?: run {
            val fetched = getHtml("$base/forum/${key.bookId}/$cid.html", referer = "$base/detail/${key.bookId}.html")
            val parsed = EsjParser.parseComments(fetched.body)
            commentCache[cacheKey] = parsed
            parsed
        }
        val size = 20
        val from = (page.coerceAtLeast(0) * size).coerceAtMost(all.size)
        val to = (from + size).coerceAtMost(all.size)
        return SourceCommentPage(
            items = all.subList(from, to),
            page = page.coerceAtLeast(0),
            total = all.size,
            hasMore = to < all.size,
        )
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://www.esjzone.one"
    }
}
