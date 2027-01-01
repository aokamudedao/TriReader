package com.triread.app.data.source.wenku8

import com.triread.app.data.network.RateLimiter
import com.triread.app.domain.model.BookDetail
import com.triread.app.domain.model.BookKey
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
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Wenku8 public reading path backed by the WAP site.
 * wap.wenku8.com redirects to http://www.wenku8.net/wap/article/, which serves UTF-8 WML
 * without Cloudflare's JS challenge. Public search/detail/TOC/chapter all work anonymously.
 * Account-only chapters still require logging in through the WebView flow.
 */
class Wenku8Source(
    private val client: OkHttpClient,
    baseUrl: String = WAP_ARTICLE_BASE,
    private val rateLimiter: RateLimiter = RateLimiter(300L),
) : BookSource, CommentCapable {
    override val id: SourceId = SourceId.WENKU8

    private val base: String = baseUrl.trimEnd('/') + "/"
    private val chapterUrls = ConcurrentHashMap<String, Map<String, String>>()

    override suspend fun browse(page: Int, filters: SourceFilters): SourcePage {
        throw SourceError.Unsupported("文库8 榜单浏览")
    }

    override suspend fun search(query: String, page: Int, filters: SourceFilters): SourcePage {
        val keyword = query.trim()
        if (keyword.isEmpty() || page > 0) {
            return SourcePage(emptyList(), page, hasMore = false, totalPages = 0)
        }
        val encoded = URLEncoder.encode(keyword, "UTF-8").replace("+", "%20")
        val url = "${base}search.php?action=search&searchtype=articlename&searchkey=$encoded"
        val fetched = fetch(url)
        ensureOk(fetched)
        val parsed = Wenku8WapParser.parseSearch(fetched.body, fetched.finalUrl)
        return SourcePage(
            items = parsed.items,
            page = 0,
            hasMore = false,
            totalPages = parsed.totalPages,
        )
    }

    override suspend fun detail(key: BookKey): BookDetail {
        requireSource(key)
        val infoUrl = "${base}articleinfo.php?id=${key.bookId}"
        val info = fetch(infoUrl)
        ensureOk(info)
        val detail = Wenku8WapParser.parseDetail(info.body, info.finalUrl, key.bookId)

        val firstToc = fetch("${base}readbook.php?aid=${key.bookId}")
        ensureOk(firstToc)
        val firstPage = Wenku8WapParser.parseTocPage(firstToc.body, firstToc.finalUrl)
        val totalTocPages = firstPage.totalPages.coerceIn(1, MAX_TOC_PAGES)
        val remainingPages = if (totalTocPages > 1) {
            coroutineScope {
                (2..totalTocPages).map { pageNumber ->
                    async {
                        val fetched = fetch("${base}readbook.php?aid=${key.bookId}&page=$pageNumber")
                        ensureOk(fetched)
                        Wenku8WapParser.parseTocPage(fetched.body, fetched.finalUrl)
                    }
                }.awaitAll()
            }
        } else {
            emptyList()
        }

        val groups = mutableListOf<ChapterGroup>()
        var currentVolume: String? = null
        var currentChapters: MutableList<ChapterRef>? = null
        var carryVolume: String? = null
        val urls = linkedMapOf<String, String>()
        var runningIndex = 0

        fun flushCurrentGroup() {
            val chapters = currentChapters ?: return
            if (chapters.isNotEmpty()) {
                groups.add(ChapterGroup(title = currentVolume, chapters = chapters.toList()))
            }
        }

        (listOf(firstPage) + remainingPages).forEach { tocPage ->
            tocPage.entries.forEach { entry ->
                // A volume marker can sit at the end of the previous page with no chapter after it.
                val effectiveVolume = entry.volumeTitle ?: carryVolume ?: currentVolume
                carryVolume = null
                val volumeChanged = currentChapters != null && effectiveVolume != currentVolume
                if (currentChapters == null || volumeChanged) {
                    flushCurrentGroup()
                    currentVolume = effectiveVolume
                    currentChapters = mutableListOf()
                }
                currentChapters!!.add(
                    ChapterRef(
                        id = entry.chapterId,
                        title = entry.title,
                        index = runningIndex++,
                        groupIndex = groups.size,
                    ),
                )
                urls[entry.chapterId] = entry.url
            }
            carryVolume = tocPage.trailingVolume ?: carryVolume
        }
        flushCurrentGroup()

        if (runningIndex == 0 || urls.isEmpty()) {
            throw SourceError.ParseFailed(SourceId.WENKU8)
        }
        chapterUrls[key.canonical] = urls

        return detail.copy(
            groups = groups,
            stats = detail.stats.copy(chapterCount = runningIndex),
        )
    }

    override suspend fun chapter(key: BookKey, chapterId: String): ChapterDocument {
        requireSource(key)
        var urls = chapterUrls[key.canonical]
        if (urls == null) {
            detail(key)
            urls = chapterUrls[key.canonical]
        }
        val chapterUrl = urls?.get(chapterId)
            ?: throw SourceError.NotFound("未找到该章节，请刷新目录后重试")

        val pagedUrl = appendQuery(chapterUrl, "psize=$PAGE_SIZE_PARAM")
        val first = fetch(pagedUrl)
        ensureOk(first)
        if (Wenku8WapParser.isPureImageChapter(first.body)) {
            throw SourceError.Unsupported("文库8 插图章节（WAP 版不提供图片）")
        }
        val totalPages = Wenku8WapParser.totalPages(first.body).coerceIn(1, MAX_CHAPTER_PAGES)
        val remainingPages = if (totalPages > 1) {
            coroutineScope {
                (2..totalPages).map { pageNumber ->
                    async {
                        val fetched = fetch(appendQuery(chapterUrl, "psize=$PAGE_SIZE_PARAM&page=$pageNumber"))
                        ensureOk(fetched)
                        fetched.body
                    }
                }.awaitAll()
            }
        } else {
            emptyList()
        }

        return Wenku8WapParser.parseChapterPages(
            pageHtmls = listOf(first.body) + remainingPages,
            chapterUrl = chapterUrl,
            key = key,
            chapterId = chapterId,
        )
    }

    override suspend fun checkConnection(): SourceHealth {
        val start = System.currentTimeMillis()
        return try {
            val page = search("魔法", 0, SourceFilters())
            SourceHealth(
                source = SourceId.WENKU8,
                ok = true,
                message = "WAP 搜索可用，解析到 ${page.items.size} 条",
                latencyMs = System.currentTimeMillis() - start,
            )
        } catch (e: SourceError) {
            SourceHealth(
                source = SourceId.WENKU8,
                ok = false,
                message = e.message ?: "连接失败",
                latencyMs = System.currentTimeMillis() - start,
            )
        }
    }

    private fun requireSource(key: BookKey) {
        if (key.source != SourceId.WENKU8) throw SourceError.Unsupported("文库8 无法处理 ${key.source} 的请求")
    }

    private fun ensureOk(fetched: Fetched) {
        if (fetched.code !in 200..299) throw httpError(fetched.code)
        if (fetched.finalUrl.contains("login.php") || Wenku8WapParser.isLoginPage(fetched.body)) {
            throw SourceError.PermissionDenied("文库8 要求登录后访问该内容")
        }
    }

    private fun httpError(code: Int): SourceError = when (code) {
        401, 403 -> SourceError.PermissionDenied("文库8 拒绝了请求（$code），可能需要登录或权限不足")
        404 -> SourceError.NotFound("文库8 内容不存在")
        429 -> SourceError.RateLimited()
        in 500..599 -> SourceError.Remote(code, "文库8 服务暂时不可用（$code）")
        else -> SourceError.Remote(code, "文库8 请求失败（$code）")
    }

    private fun appendQuery(url: String, query: String): String =
        if (url.contains('?')) "$url&$query" else "$url?$query"

    private suspend fun fetch(url: String): Fetched = withContext(Dispatchers.IO) {
        rateLimiter.acquire()
        val request = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "text/vnd.wap.wml,text/html;q=0.9,*/*;q=0.8")
            .build()
        try {
            client.newCall(request).execute().use { response ->
                val bytes = response.body?.bytes() ?: ByteArray(0)
                Fetched(
                    code = response.code,
                    location = response.header("Location"),
                    body = String(bytes, Charsets.UTF_8),
                    finalUrl = response.request.url.toString(),
                )
            }
        } catch (e: IOException) {
            throw SourceError.Network(e)
        } catch (e: IllegalArgumentException) {
            throw SourceError.Remote(-1, "无效的文库8 WAP 地址")
        }
    }

    private data class Fetched(
        val code: Int,
        val location: String?,
        val body: String,
        val finalUrl: String,
    )


    override suspend fun comments(key: BookKey, chapterId: String?, page: Int): SourceCommentPage {
        requireSource(key)
        val p = page.coerceAtLeast(0) + 1
        val fetched = fetch("${base}reviews.php?aid=${key.bookId}&type=all&page=$p")
        ensureOk(fetched)
        if (fetched.code >= 400) throw SourceError.Remote(fetched.code, "文库8 书评请求失败（${fetched.code}）")
        val parsed = Wenku8WapParser.parseReviews(fetched.body)
        return SourceCommentPage(
            items = parsed.items,
            page = page.coerceAtLeast(0),
            total = if (parsed.totalPages > 1) parsed.totalPages * 10 else parsed.items.size,
            hasMore = p < parsed.totalPages,
        )
    }

    override suspend fun commentBody(key: BookKey, comment: SourceComment): String? {
        val rid = comment.reviewId ?: return null
        val fetched = fetch("${base}reviewshow.php?rid=$rid")
        if (fetched.code >= 400) return null
        return runCatching { Wenku8WapParser.parseReviewBody(fetched.body).ifBlank { null } }.getOrNull()
    }

    companion object {
        const val WAP_ARTICLE_BASE = "http://www.wenku8.net/wap/article/"
        private const val PAGE_SIZE_PARAM = 20000
        private const val MAX_TOC_PAGES = 80
        private const val MAX_CHAPTER_PAGES = 12
    }
}
