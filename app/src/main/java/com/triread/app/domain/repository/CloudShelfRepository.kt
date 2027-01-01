package com.triread.app.domain.repository

import com.triread.app.domain.model.BookKey
import com.triread.app.domain.model.BookSummary
import com.triread.app.domain.model.SourceId
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jsoup.Jsoup
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder

data class CloudShelfEntry(
    val summary: BookSummary,
    val folders: List<String> = emptyList(),
)

data class CloudShelfFetchResult(
    val entries: List<CloudShelfEntry>,
    val folderNames: List<String>,
    val totalHint: Int? = null,
)

/** Pulls cloud favorites from Novelia (绿站) and Wenku8 (文库8) for local shelf import. */
class CloudShelfRepository(
    private val noveliaClient: OkHttpClient,
    private val wenku8Client: OkHttpClient,
    private val prepareWenku8Cookies: suspend () -> Unit = {},
    private val hasNoveliaToken: () -> Boolean = { true },
    private val noveliaBaseUrl: String = "https://n.novelia.cc",
    private val wenku8BaseUrl: String = "http://www.wenku8.net",
    private val json: Json = Json { ignoreUnknownKeys = true },
) {
    suspend fun fetchNovelia(): CloudShelfFetchResult = withContext(Dispatchers.IO) {
        if (!hasNoveliaToken()) {
            throw CloudImportError("未登录绿站。请先在「我的 → 绿站 Novelia」登录后再导入云端收藏。")
        }
        val foldersJson = getJson("$noveliaBaseUrl/api/user/favored")
        val favoredWeb = foldersJson["favoredWeb"]?.jsonArray ?: JsonArray(emptyList())
        val folders = favoredWeb.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val id = obj["id"]?.jsonPrimitive?.content?.trim().orEmpty()
            val title = obj["title"]?.jsonPrimitive?.content?.trim().orEmpty().ifBlank { "默认收藏夹" }
            if (id.isEmpty()) null else id to title
        }.distinctBy { it.first }.ifEmpty { listOf("default" to "默认收藏夹") }

        val merged = LinkedHashMap<String, CloudShelfEntry>()
        val providerParam = "kakuyomu,syosetu,novelup,hameln,pixiv,alphapolis"
        for ((folderId, folderTitle) in folders.take(20)) {
            var page = 0
            while (page < 40) {
                val encodedId = URLEncoder.encode(folderId, "UTF-8")
                val url = "$noveliaBaseUrl/api/user/favored-web/$encodedId" +
                    "?page=$page&pageSize=50&query=&provider=$providerParam&type=0&level=0&translate=0&sort=update"
                val body = getJson(url)
                val items = body["items"]?.jsonArray.orEmpty()
                for (el in items) {
                    val obj = el as? JsonObject ?: continue
                    val provider = obj.string("providerId")
                    val novelId = obj.string("novelId")
                    if (provider.isBlank() || novelId.isBlank()) continue
                    val titleZh = obj.string("titleZh")
                    val titleJp = obj.string("titleJp")
                    val title = titleZh.ifBlank { titleJp }.ifBlank { novelId }
                    val summary = BookSummary(
                        key = BookKey.novelia(provider, novelId),
                        title = title,
                        chapterCount = obj["total"]?.jsonPrimitive?.intOrNull?.takeIf { it > 0 },
                        statusText = obj.string("type").takeIf { it.isNotBlank() },
                    )
                    val canonical = summary.key.canonical
                    val prev = merged[canonical]
                    merged[canonical] = if (prev == null) {
                        CloudShelfEntry(summary, listOf(folderTitle))
                    } else {
                        prev.copy(folders = (prev.folders + folderTitle).distinct())
                    }
                }
                val totalPages = objInt(body, "pageNumber") ?: 1
                page++
                if (items.isEmpty() || page >= totalPages.coerceAtLeast(1)) break
                delay(120)
            }
        }
        CloudShelfFetchResult(
            entries = merged.values.toList(),
            folderNames = folders.map { it.second },
        )
    }

    suspend fun fetchWenku8(): CloudShelfFetchResult = withContext(Dispatchers.IO) {
        prepareWenku8Cookies()
        val merged = LinkedHashMap<String, CloudShelfEntry>()
        var totalHint: Int? = null
        var lastHtml = ""

        for (page in 1..10) {
            val url = if (page == 1) "$wenku8BaseUrl/wap/article/bookcase.php"
            else "$wenku8BaseUrl/wap/article/bookcase.php?page=$page"
            val html = getText(url, isWenku8 = true)
            lastHtml = html
            val parsed = parseWenku8Bookcase(html)
            totalHint = totalHint ?: parsed.totalHint
            if (!parsed.loggedIn && parsed.items.isEmpty()) {
                throw CloudImportError("文库8 当前为游客状态或登录已失效。请先在「我的 → 轻小说文库」登录后再导入。")
            }
            if (parsed.items.isEmpty()) break
            val before = merged.size
            for ((id, title) in parsed.items) {
                val key = BookKey.wenku8(id)
                merged.putIfAbsent(key.canonical, CloudShelfEntry(BookSummary(key = key, title = title)))
            }
            if (merged.size == before) break // 分页参数无效导致重复第 1 页
            // 若本页不满 30 条一般已到末页（杰奇 WAP 书架单页 30 或全量展示）
            if (parsed.items.size < 25) break
            delay(250)
        }

        CloudShelfFetchResult(
            entries = merged.values.toList(),
            folderNames = listOf("云端书架"),
            totalHint = totalHint,
        )
    }

    private suspend fun getJson(url: String): JsonObject {
        val text = getText(url, isWenku8 = false)
        return runCatching { json.parseToJsonElement(text).jsonObject }.getOrElse {
            throw CloudImportError("绿站返回了无法解析的数据")
        }
    }

    private suspend fun getText(url: String, isWenku8: Boolean): String = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url).get().build()
        try {
            val client = if (isWenku8) wenku8Client else noveliaClient
            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                when {
                    response.code == 401 -> throw CloudImportError("登录状态已过期（401），请重新登录后再试。")
                    response.code == 403 -> throw CloudImportError("访问被拒绝（403），请重新登录或完成网页验证后再试。")
                    response.code == 404 -> throw CloudImportError("云端书架接口不存在（404）。")
                    response.code !in 200..299 -> throw CloudImportError("云端接口请求失败（HTTP ${response.code}）。")
                    isWenku8 && (response.request.url.encodedPath.contains("login.php") || (body.contains("name=\"login\"") && !body.contains("articleinfo.php?id="))) ->
                        throw CloudImportError("文库8 跳转到了登录页，请先在「我的 → 轻小说文库」登录。")
                    else -> body
                }
            }
        } catch (e: CloudImportError) {
            throw e
        } catch (e: IOException) {
            throw CloudImportError(if (isWenku8) "文库8 网络连接失败：${e.message}" else "绿站网络连接失败：${e.message}", e)
        }
    }

    private fun JsonObject.string(key: String): String = this[key]?.jsonPrimitive?.content.orEmpty()
    private fun objInt(obj: JsonObject, key: String): Int? = obj[key]?.jsonPrimitive?.intOrNull

    data class Wenku8BookcaseParse(
        val loggedIn: Boolean,
        val totalHint: Int?,
        val items: List<Pair<String, String>>,
    )

    companion object {
        private val BOOK_ID_REGEX = Regex("""articleinfo\.php\?id=(\d+)""")
        private val COUNT_HINT_REGEX = Regex("""现藏\s*(\d+)\s*本""")

        fun parseWenku8Bookcase(html: String): Wenku8BookcaseParse {
            val doc = Jsoup.parse(html)
            val loggedIn = html.contains("/wap/logout.php") || html.contains("userinfo.php?id=")
            val totalHint = COUNT_HINT_REGEX.find(html)?.groupValues?.getOrNull(1)?.toIntOrNull()
            val items = LinkedHashMap<String, String>()
            for (a in doc.select("a[href*=articleinfo.php?id=]")) {
                val href = a.attr("href")
                val id = BOOK_ID_REGEX.find(href)?.groupValues?.getOrNull(1) ?: continue
                val title = a.text().trim()
                if (title.isNotEmpty()) items.putIfAbsent(id, title)
            }
            return Wenku8BookcaseParse(loggedIn = loggedIn, totalHint = totalHint, items = items.map { it.key to it.value })
        }

        /** Convenience mapper kept internal for tests. */
        internal fun sourceOf(entry: CloudShelfEntry): SourceId = entry.summary.key.source
    }
}

class CloudImportError(message: String, cause: Throwable? = null) : Exception(message, cause)
