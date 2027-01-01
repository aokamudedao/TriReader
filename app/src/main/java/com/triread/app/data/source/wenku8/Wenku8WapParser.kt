package com.triread.app.data.source.wenku8

import com.triread.app.domain.source.SourceComment

import com.triread.app.domain.model.Block
import com.triread.app.domain.model.BookDetail
import com.triread.app.domain.model.BookKey
import com.triread.app.domain.model.BookStats
import com.triread.app.domain.model.BookSummary
import com.triread.app.domain.model.ChapterDocument
import com.triread.app.domain.model.SourceId
import com.triread.app.domain.source.SourceError
import java.net.URL
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class Wenku8WapSearchResult(
    val items: List<BookSummary>,
    val totalPages: Int,
)

data class Wenku8TocEntry(
    val chapterId: String,
    val title: String,
    val url: String,
    val volumeTitle: String?,
)

data class Wenku8TocPage(
    val entries: List<Wenku8TocEntry>,
    val totalPages: Int,
    /** Last volume marker on this page, even when no chapter follows it before the page break. */
    val trailingVolume: String? = null,
)

/**
 * Parser for the legacy WAP site (wap.wenku8.com -> www.wenku8.net/wap/article/).
 * The WAP pages are WML 1.1 served as UTF-8 and are reachable without Cloudflare's
 * browser challenge, so they back the public reading path for Wenku8.
 */
object Wenku8WapParser {
    private val zeroWidthRegex = Regex("""[\u200B-\u200D\u2060\uFEFF]""")
    private val horizontalSpaceRegex = Regex("""[ \t\u00A0\u3000]+""")
    private val brRegex = Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE)
    private val blockEndRegex = Regex("""</(?:p|card|wml)>""", RegexOption.IGNORE_CASE)
    private val tagRegex = Regex("""<[^>]+>""")
    private val pageMarkerRegex = Regex("""\[\d+/\d+\]""")
    private val numericEntityRegex = Regex("""&#(x?[0-9a-fA-F]+);""")

    fun totalPages(html: String): Int =
        Regex("""\[(\d+)/(\d+)\]""").find(html)?.groupValues?.getOrNull(2)?.toIntOrNull()?.coerceAtLeast(1) ?: 1

    fun isLoginPage(html: String): Boolean {
        val lower = html.lowercase()
        return lower.contains("id=\"login.php\"") ||
            (lower.contains("name=\"password\"") && lower.contains("name=\"username\""))
    }

    fun isPureImageChapter(html: String): Boolean =
        html.contains("纯图片内容") || html.contains("純圖片內容")

    fun isErrorPage(html: String): Boolean {
        val cardTitle = cardTitle(html).orEmpty()
        return cardTitle.contains("提示") || cardTitle.contains("出错") ||
            html.contains("信息提示") || html.contains("你所访问的网址不存在")
    }

    fun parseSearch(html: String, baseUrl: String): Wenku8WapSearchResult {
        if (isLoginPage(html)) throw SourceError.PermissionDenied("文库8 搜索需要登录")
        val seen = linkedSetOf<String>()
        val items = mutableListOf<BookSummary>()
        val linkRegex = Regex(
            """<a[^>]+href="([^"]*articleinfo\.php\?id=(\d+)[^"]*)"[^>]*>([\s\S]*?)</a>""",
            RegexOption.IGNORE_CASE,
        )
        linkRegex.findAll(html).forEach { match ->
            val bookId = match.groupValues[2]
            if (!seen.add(bookId)) return@forEach
            val rawText = cleanText(stripTags(decodeEntities(match.groupValues[3])))
            if (rawText.isEmpty()) return@forEach
            val (title, author) = splitSearchCaption(rawText)
            if (title.isEmpty()) return@forEach
            items.add(
                BookSummary(
                    key = BookKey.wenku8(bookId),
                    title = title,
                    author = author,
                    sourceExtra = mapOf("detailUrl" to resolveUrl(match.groupValues[1], baseUrl).orEmpty()),
                ),
            )
        }
        return Wenku8WapSearchResult(
            items = items,
            totalPages = if (items.isEmpty()) 0 else 1,
        )
    }

    fun parseDetail(html: String, pageUrl: String, bookId: String): BookDetail {
        if (isLoginPage(html)) throw SourceError.PermissionDenied("文库8 要求登录后查看书籍详情")
        if (isErrorPage(html)) throw SourceError.NotFound("作品不存在，或已从文库8 下架")

        val lines = textLines(html)
        val titleFromBold = Regex("""<b>([\s\S]*?)</b>""").find(html)
            ?.groupValues?.get(1)?.let { cleanText(stripTags(decodeEntities(it))) }
            .orEmpty()
        val title = cleanText(cardTitle(html).orEmpty()).ifBlank { titleFromBold }.ifBlank { "未命名作品" }

        val coverUrl = Regex("""<img[^>]+src="([^"]+)"""", RegexOption.IGNORE_CASE)
            .findAll(html)
            .map { decodeEntities(it.groupValues[1]) }
            .mapNotNull { resolveUrl(it, pageUrl) }
            .firstOrNull { url ->
                !url.contains("51.la") && !url.contains("logo", ignoreCase = true) &&
                    (url.contains("img.wenku8.com") || url.contains("/image/") || url.contains("/pics/"))
            }

        var author = ""
        var category: String? = null
        var status: String? = null
        var wordCount: Long? = null
        var updatedAt: Long? = null

        lines.forEach { line ->
            when {
                author.isEmpty() && (line.startsWith("作者:") || line.startsWith("作者：")) ->
                    author = line.substringAfter(':').substringAfter('：').trim()

                category == null && (line.startsWith("类别:") || line.startsWith("类别：") || line.startsWith("類別:") || line.startsWith("類別：")) ->
                    category = line.substringAfter(':').substringAfter('：').trim().ifEmpty { null }

                status == null && (line.startsWith("状态:") || line.startsWith("状态：") || line.startsWith("狀態:") || line.startsWith("狀態：")) ->
                    status = line.substringAfter(':').substringAfter('：').trim().ifEmpty { null }

                wordCount == null && (line.startsWith("字数:") || line.startsWith("字数：") || line.startsWith("字數:") || line.startsWith("字數：")) ->
                    wordCount = line.substringAfter(':').substringAfter('：').filter { it.isDigit() }.toLongOrNull()

                updatedAt == null && (line.startsWith("更新:") || line.startsWith("更新：")) ->
                    updatedAt = parseShortDate(line.substringAfter(':').substringAfter('：').trim())
            }
        }

        val introIndex = lines.indexOfFirst { it.contains("[作品简介]") || it.contains("［作品简介］") }
        val description = if (introIndex >= 0) {
            lines.drop(introIndex + 1)
                .takeWhile { line -> footerMarkers.none { line.contains(it) } }
                .filter { it.isNotEmpty() }
                .joinToString("\n")
        } else {
            ""
        }

        val tags = buildList {
            category?.let { add("类别：$it") }
            status?.let { add("状态：$it") }
        }

        return BookDetail(
            key = BookKey.wenku8(bookId),
            title = title,
            author = author,
            coverUrl = coverUrl,
            description = description,
            tags = tags,
            stats = BookStats(
                wordCount = wordCount,
                updatedAt = updatedAt,
            ),
            groups = emptyList(),
            sourceUrl = "https://www.wenku8.net/book/$bookId.htm",
            isAdult = false,
        )
    }

    fun parseTocPage(html: String, tocUrl: String): Wenku8TocPage {
        if (isLoginPage(html)) throw SourceError.PermissionDenied("文库8 目录需要登录后查看")
        if (isErrorPage(html)) throw SourceError.NotFound("文库8 目录不存在，作品可能已更换版本")

        val tokenRegex = Regex(
            """〖([^〗]+)〗|<a[^>]+href="([^"]*readchapter\.php\?[^"]*?cid=(\d+)[^"]*)"[^>]*>([\s\S]*?)</a>""",
            RegexOption.IGNORE_CASE,
        )
        var currentVolume: String? = null
        var lastVolumeMarker: String? = null
        val entries = mutableListOf<Wenku8TocEntry>()

        tokenRegex.findAll(html).forEach { match ->
            if (match.groupValues[1].isNotEmpty()) {
                currentVolume = cleanText(match.groupValues[1]).ifEmpty { null }
                if (currentVolume != null) lastVolumeMarker = currentVolume
                return@forEach
            }
            val href = decodeEntities(match.groupValues[2])
            val chapterId = match.groupValues[3]
            val title = cleanChapterTitle(match.groupValues[4])
            if (title.isEmpty() || title in navTitles) return@forEach
            val url = resolveUrl(href, tocUrl) ?: return@forEach
            entries.add(
                Wenku8TocEntry(
                    chapterId = chapterId,
                    title = title,
                    url = url,
                    volumeTitle = currentVolume,
                ),
            )
        }

        return Wenku8TocPage(
            entries = entries,
            totalPages = totalPages(html),
            trailingVolume = lastVolumeMarker,
        )
    }

    fun parseChapterPages(
        pageHtmls: List<String>,
        chapterUrl: String,
        key: BookKey,
        chapterId: String,
    ): ChapterDocument {
        if (pageHtmls.isEmpty()) throw SourceError.ParseFailed(SourceId.WENKU8)
        if (pageHtmls.any(::isPureImageChapter)) {
            throw SourceError.Unsupported("文库8 插图章节（WAP 版不提供图片）")
        }
        if (pageHtmls.any(::isLoginPage)) {
            throw SourceError.PermissionDenied("该章节需要登录文库8 账号或更高权限")
        }
        if (pageHtmls.any(::isErrorPage)) {
            throw SourceError.NotFound("章节不存在，作品可能已更换版本")
        }

        val blocks = mutableListOf<Block>()
        val title = cleanText(cardTitle(pageHtmls.first()).orEmpty()).ifBlank { "第 $chapterId 章" }

        pageHtmls.forEach { html ->
            val lines = textLines(html)
            val titleLine = lines.firstOrNull { it.startsWith("《") && it.lastIndexOf('》') > 0 }
            val markerIndices = lines.indices.filter { pageMarkerRegex.containsMatchIn(lines[it]) }
            val titleLineIndex = if (titleLine != null) lines.indexOf(titleLine) else -1

            val startIndex = when {
                markerIndices.size >= 2 -> markerIndices.first() + 1
                markerIndices.size == 1 -> markerIndices.first() + 1
                titleLineIndex >= 0 -> titleLineIndex + 1
                else -> 0
            }
            val footerIndex = lines.indices.firstOrNull { index ->
                index > startIndex && (lines[index].startsWith("下章") || lines[index].startsWith("上章")) &&
                    lines[index].contains("书目")
            } ?: -1
            val endIndex = when {
                markerIndices.size >= 2 -> markerIndices.last().coerceAtLeast(startIndex)
                footerIndex > startIndex -> footerIndex
                else -> lines.size
            }

            for (index in startIndex until endIndex) {
                val line = cleanBodyLine(lines[index]) ?: continue
                if (isNavigationLine(line) || line == titleLine) continue
                blocks.add(Block.Text(line))
            }
        }

        if (blocks.isEmpty()) throw SourceError.ParseFailed(SourceId.WENKU8)
        return ChapterDocument(
            key = key,
            chapterId = chapterId,
            title = title,
            original = blocks,
        )
    }

    private fun splitSearchCaption(caption: String): Pair<String, String> {
        val text = caption.trim()
        if (!text.startsWith("《")) return text to ""
        val end = text.lastIndexOf('》')
        if (end <= 1) return text to ""
        val title = text.substring(1, end).trim()
        val author = text.substring(end + 1).trim()
        return title to author
    }

    private fun cardTitle(html: String): String? {
        val match = Regex("""<card[^>]*\btitle="([^"]*)"""", RegexOption.IGNORE_CASE).find(html) ?: return null
        return decodeEntities(match.groupValues[1])
    }

    private fun textLines(html: String): List<String> {
        val normalized = html
            .replace(brRegex, "\n")
            .replace(blockEndRegex, "\n")
            .replace(Regex("""(?is)<(script|style)[^>]*>.*?</\1>"""), "")
        return normalized
            .replace(tagRegex, "")
            .let(::decodeEntities)
            .split('\n')
            .map { cleanText(it) }
            .filter { it.isNotEmpty() }
    }

    private fun cleanChapterTitle(raw: String): String =
        cleanText(stripTags(decodeEntities(raw)))
            .trimStart('◇', '◆', '·', '　', ' ')

    private fun cleanBodyLine(raw: String): String? {
        val line = cleanText(raw)
        if (line.isEmpty()) return null
        return line
    }

    private fun isNavigationLine(line: String): Boolean {
        if (pageMarkerRegex.matches(line) || pageMarkerRegex.containsMatchIn(line) && line.length <= 24) return true
        if (line.startsWith("下章") && line.contains("书目")) return true
        if (line.startsWith("上章") && line.contains("书目")) return true
        if (line.contains("加入书签") || line.contains("打开书架")) return true
        if (line.startsWith("设置|") || line.startsWith("設置|")) return true
        if (Regex("""\d+字/页""").containsMatchIn(line) && line.length < 30) return true
        if (line.startsWith("报时:") || line.startsWith("報時:")) return true
        if (footerMarkers.any { line.contains(it) }) return true
        if (line == "首页" || line == "书目" || line == "书页") return true
        return false
    }

    private fun cleanText(raw: String): String =
        zeroWidthRegex.replace(raw, "")
            .replace('\u00A0', ' ')
            .replace(horizontalSpaceRegex, " ")
            .trim()

    private fun stripTags(raw: String): String = raw.replace(tagRegex, "")

    private fun decodeEntities(raw: String): String {
        var text = raw
            .replace("&nbsp;", " ")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#039;", "'")
            .replace("&apos;", "'")
            .replace("&ldquo;", "“")
            .replace("&rdquo;", "”")
            .replace("&hellip;", "…")
            .replace("&mdash;", "—")
        text = numericEntityRegex.replace(text) { match ->
            val value = match.groupValues[1]
            val codePoint = if (value.startsWith("x", ignoreCase = true)) {
                value.drop(1).toIntOrNull(16)
            } else {
                value.toIntOrNull()
            }
            codePoint?.takeIf { Character.isValidCodePoint(it) }?.let { String(Character.toChars(it)) } ?: ""
        }
        return text.replace("&amp;", "&")
    }

    private fun parseShortDate(raw: String): Long? = runCatching {
        val formatter = DateTimeFormatter.ofPattern("yy-MM-dd")
        LocalDate.parse(raw, formatter)
            .atStartOfDay(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
    }.getOrNull()

    private fun resolveUrl(raw: String, baseUrl: String): String? {
        val value = raw.trim()
        if (value.isEmpty()) return null
        return runCatching { URL(URL(baseUrl), value).toString() }.getOrNull()
    }

    private val footerMarkers = listOf("联系管理员", "聯繫管理員", "(c) 轻小说文库", "(c) 輕小說文庫", "进入电脑版文库", "進入電腦版文庫")
    private val navTitles = setOf("上章", "下章", "上一章", "下一章", "上一页", "下一页", "上页", "下页")

    data class Wenku8ReviewList(val items: List<SourceComment>, val totalPages: Int)

    private val reviewItemRegex = Regex(
        "<a\\s+href=\"/wap/userinfo\\.php\\?id=\\d+\"[^>]*>(.*?)</a>\\s*:\\s*<a\\s+href=\"[^\"]*reviewshow\\.php\\?rid=(\\d+)\"[^>]*>(.*?)</a>\\s*\\[(\\d+)回复/([^\\]]+)\\]",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
    )
    private val reviewPagesRegex = Regex("""\[(\d+)/(\d+)\]""")

    /** 解析文库8 WAP 书评列表（reviews.php?aid=..&type=all）。 */
    fun parseReviews(wml: String): Wenku8ReviewList {
        val items = reviewItemRegex.findAll(wml).map { m ->
            val author = cleanFragment(m.groupValues[1]).ifBlank { "匿名书友" }
            val rid = m.groupValues[2]
            val title = cleanFragment(m.groupValues[3])
            val replies = m.groupValues[4].toIntOrNull() ?: 0
            val date = m.groupValues[5].trim()
            SourceComment(
                id = "w8_$rid",
                author = author,
                content = title,
                title = title,
                createdAt = date,
                replyCount = replies,
                reviewId = rid,
            )
        }.distinctBy { it.id }.toList()
        val pages = reviewPagesRegex.findAll(wml).lastOrNull()?.groupValues?.get(2)?.toIntOrNull() ?: 1
        return Wenku8ReviewList(items = items, totalPages = pages.coerceAtLeast(1))
    }

    /** 解析文库8 书评正文页（reviewshow.php?rid=..）：返回主楼全文与各楼回复的纯文本组合。 */
    fun parseReviewBody(wml: String): String {
        val titleMatch = Regex("主题：([^<\\n]+)").find(wml)
        val title = titleMatch?.groupValues?.get(1)?.trim().orEmpty()
        val startAnchor = wml.indexOf("userinfo.php")
        val endAnchor = wml.indexOf("联系管理员").let { if (it > 0) it else wml.length }
        if (startAnchor < 0) return title
        val chunk = wml.substring(maxOf(0, startAnchor - 40), endAnchor)
        // 每位发言者的起始都是 <a ... userinfo.php...>用户名</a>: 标记
        val userTag = Regex("<a\\s+href=\"[^\"]*userinfo\\.php\\?id=\\d+\"[^>]*>(.*?)</a>\\s*:", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        val matches = userTag.findAll(chunk).toList()
        val lines = mutableListOf<String>()
        matches.forEachIndexed { idx, m ->
            val who = cleanFragment(m.groupValues[1])
            val segStart = m.range.last + 1
            val segEnd = if (idx + 1 < matches.size) matches[idx + 1].range.first else chunk.length
            val body = cleanFragment(chunk.substring(segStart, segEnd))
                .replace(Regex("""\[\d{4}-\d{2}-\d{2}\]\s*$"""), "")
                .trim()
            if (body.isNotEmpty()) {
                lines.add(if (idx == 0) body else "【$who】$body")
            }
        }
        val prefix = if (title.isNotEmpty()) "主题：$title\n\n" else ""
        return prefix + lines.joinToString("\n\n")
    }

    private fun cleanFragment(fragment: String): String =
        fragment.replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
            .split('\n')
            .map { org.jsoup.Jsoup.parse(it).text().trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
}
