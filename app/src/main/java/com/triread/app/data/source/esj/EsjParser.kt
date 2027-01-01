package com.triread.app.data.source.esj

import com.triread.app.domain.source.SourceComment

import com.triread.app.domain.model.Block
import com.triread.app.domain.model.BookDetail
import com.triread.app.domain.model.BookKey
import com.triread.app.domain.model.BookStats
import com.triread.app.domain.model.BookSummary
import com.triread.app.domain.model.ChapterDocument
import com.triread.app.domain.model.ChapterGroup
import com.triread.app.domain.model.ChapterRef
import com.triread.app.domain.model.SourceId
import com.triread.app.domain.source.SourceError
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode

object EsjParser {
    private val detailIdRegex = Regex("""/detail/(\d+)\.html""")
    private val forumRegex = Regex("""/forum/(\d+)/(\d+)\.html""")
    private val zeroWidthRegex = Regex("""[\u200B-\u200D\u2060\uFEFF]""")
    private val horizontalSpaceRegex = Regex("""[ \t\u00A0\u3000]+""")

    fun parseList(html: String, baseUrl: String): List<BookSummary> {
        val doc = Jsoup.parse(html, baseUrl)
        return doc.select("div.card.mb-30").mapNotNull { card ->
            val link = card.selectFirst("h5.card-title a")
                ?: card.selectFirst("a.card-img-tiles")
                ?: return@mapNotNull null
            val match = detailIdRegex.find(link.attr("href")) ?: return@mapNotNull null
            val bookId = match.groupValues[1]
            val title = cleanTitle(link.text()).ifBlank { cleanTitle(card.attr("title")) }
            if (title.isBlank()) return@mapNotNull null

            val rawCover = card.selectFirst("div.main-img img")?.let { img ->
                img.absUrl("src").ifBlank { img.attr("data-src") }
            } ?: card.selectFirst("div.lazyload")?.attr("data-src").orEmpty()
            val cover = normalizeImageUrl(rawCover.orEmpty(), baseUrl)?.takeIf { !it.contains("/assets/img/empty") }
            val author = card.selectFirst("div.card-author a")?.text()?.let(::cleanTitle).orEmpty()
            val wordCount = card.select("div.card-other div.column")
                .firstOrNull { it.selectFirst("i.icon-file-text") != null }
                ?.text()
                ?.let(::parseCount)
            val latestChapter = card.selectFirst("div.card-ep a")?.text()?.let(::cleanTitle)?.takeIf { it.isNotEmpty() }
            val isAdult = card.selectFirst("div.product-badge")?.text()?.contains("18+") == true

            BookSummary(
                key = BookKey.esj(bookId),
                title = title,
                author = author,
                coverUrl = cover,
                wordCount = wordCount,
                isAdult = isAdult,
                latestChapter = latestChapter,
            )
        }.distinctBy { it.key.canonical }
    }

    fun parseDetail(html: String, baseUrl: String, bookId: String): BookDetail {
        val doc = Jsoup.parse(html, baseUrl)
        val detailBlock = doc.selectFirst("div.book-detail")
        val chapterRoot = doc.getElementById("chapterList")
        if (detailBlock == null || chapterRoot == null) {
            throw SourceError.NotFound("作品不存在，或已从 ESJ 下架")
        }

        val title = cleanTitle(detailBlock.selectFirst("h2")?.text().orEmpty())
            .ifBlank { cleanTitle(doc.title().substringBefore(" - ")) }
            .ifBlank { "未命名作品" }

        val rawCover = doc.selectFirst("div.product-gallery img")?.let { img ->
            img.absUrl("src").ifBlank { img.attr("data-src") }
        }
        val cover = normalizeImageUrl(rawCover.orEmpty(), baseUrl)?.takeIf { !it.contains("/assets/img/empty") }

        var author = ""
        var updatedAt: Long? = null
        detailBlock.select("ul.list-unstyled li").forEach { li ->
            val text = cleanTitle(li.text())
            when {
                text.startsWith("作者:") || text.startsWith("作者：") ->
                    author = text.substringAfter(':').substringAfter('：').trim().ifBlank {
                        li.selectFirst("a")?.text()?.trim().orEmpty()
                    }

                text.startsWith("更新日期:") || text.startsWith("更新日期：") -> {
                    val raw = text.substringAfter(':').substringAfter('：').trim()
                    updatedAt = runCatching {
                        java.time.LocalDate.parse(raw)
                            .atStartOfDay(java.time.ZoneId.systemDefault())
                            .toInstant()
                            .toEpochMilli()
                    }.getOrNull()
                }
            }
        }
        if (author.isBlank()) {
            author = cleanTitle(detailBlock.selectFirst("ul.list-unstyled li a")?.text().orEmpty())
        }

        val views = parseCount(doc.getElementById("vtimes")?.text())
        val favorites = parseCount(doc.getElementById("favorite")?.text())
        val wordCount = parseCount(doc.getElementById("txt")?.text())

        val tags = doc.select("section.widget-tags a.tag")
            .map { cleanTitle(it.text()) }
            .filter { it.isNotEmpty() }
            .distinct()

        val descriptionElement = doc.selectFirst("div.description")
        val description = if (descriptionElement != null) {
            val paragraphs = descriptionElement.select("p").map { it.text().trim() }.filter { it.isNotEmpty() }
            if (paragraphs.isNotEmpty()) paragraphs.joinToString("\n\n") else descriptionElement.text().trim()
        } else {
            ""
        }

        val groups = mutableListOf<ChapterGroup>()
        var pendingTitle: String? = null
        val pendingChapters = mutableListOf<ChapterRef>()
        var runningIndex = 0
        var groupIndex = 0

        fun flushGroup() {
            if (pendingChapters.isNotEmpty()) {
                groups.add(ChapterGroup(title = pendingTitle, chapters = pendingChapters.toList()))
                pendingChapters.clear()
            }
        }

        chapterRoot.select("summary, a[href]").forEach { element ->
            if (element.normalName() == "summary") {
                flushGroup()
                pendingTitle = cleanTitle(element.text()).ifEmpty { null }
                groupIndex = groups.size
            } else {
                val match = forumRegex.find(element.attr("href")) ?: return@forEach
                val chapterId = match.groupValues[2]
                val chapterTitle = cleanTitle(element.attr("data-title"))
                    .ifBlank { cleanTitle(element.text()) }
                    .ifBlank { "第 ${runningIndex + 1} 章" }
                pendingChapters.add(
                    ChapterRef(
                        id = chapterId,
                        title = chapterTitle,
                        index = runningIndex++,
                        groupIndex = groupIndex,
                    ),
                )
            }
        }
        flushGroup()

        val isAdult = tags.any { it.equals("R18", ignoreCase = true) || it.contains("18+") } ||
            doc.getElementById("ticrf") != null

        return BookDetail(
            key = BookKey.esj(bookId),
            title = title,
            author = author,
            coverUrl = cover,
            description = description,
            tags = tags,
            stats = BookStats(
                views = views,
                favorites = favorites,
                wordCount = wordCount,
                chapterCount = groups.sumOf { it.chapters.size },
                updatedAt = updatedAt,
            ),
            groups = groups,
            sourceUrl = "${baseUrl.trimEnd('/')}/detail/$bookId.html",
            isAdult = isAdult,
        )
    }

    fun parseChapter(
        html: String,
        chapterUrl: String,
        key: BookKey,
        chapterId: String,
        fallbackTitle: String = "",
    ): ChapterDocument {
        val doc = Jsoup.parse(html, chapterUrl)
        val content = doc.selectFirst("div.forum-content")
        if (content == null) {
            val pageText = doc.text()
            if (pageText.contains("權限不足") || pageText.contains("权限不足") ||
                pageText.contains("請先登入") || pageText.contains("请先登录") ||
                pageText.contains("登入後") || pageText.contains("登录后")
            ) {
                throw SourceError.PermissionDenied("该章节需要登录 ESJ 或更高权限")
            }
            throw SourceError.ParseFailed(SourceId.ESJ)
        }

        val titleFromH2 = doc.select("h2")
            .map { cleanTitle(it.text()) }
            .firstOrNull { it.isNotEmpty() && it != "輕小說" && it != "轻小说" }
        val titleFromDocument = doc.title().split(" - ")
            .map { it.trim() }
            .let { parts -> parts.getOrNull(1).orEmpty().substringBefore("||").trim() }
        val title = titleFromH2 ?: titleFromDocument.ifBlank { fallbackTitle }.ifBlank { "章节 $chapterId" }

        val blocks = extractBlocks(content, chapterUrl)
        if (blocks.isEmpty()) throw SourceError.ParseFailed(SourceId.ESJ)

        return ChapterDocument(
            key = key,
            chapterId = chapterId,
            title = title,
            original = blocks,
        )
    }

    private fun extractBlocks(content: Element, chapterUrl: String): List<Block> {
        val blocks = mutableListOf<Block>()

        fun appendTexts(raw: String) {
            raw.split('\n').forEach { line ->
                val cleaned = cleanLine(line)
                if (cleaned.isNotEmpty()) blocks.add(Block.Text(cleaned))
            }
        }

        fun appendImages(element: Element) {
            element.select("img").forEach { img ->
                val raw = img.absUrl("src")
                    .ifBlank { img.absUrl("data-src") }
                    .ifBlank { img.attr("data-src") }
                    .ifBlank { img.attr("src") }
                val url = normalizeImageUrl(raw, chapterUrl) ?: return@forEach
                if (url.startsWith("data:")) return@forEach
                blocks.add(Block.Image(url = url, headers = imageHeadersFor(url, chapterUrl)))
            }
        }

        content.children().forEach { child ->
            when (child.normalName()) {
                "script", "style", "iframe", "ins", "noscript", "form", "button" -> Unit
                "img" -> {
                    val raw = child.absUrl("src")
                        .ifBlank { child.absUrl("data-src") }
                        .ifBlank { child.attr("data-src") }
                    normalizeImageUrl(raw, chapterUrl)?.let { url ->
                        blocks.add(Block.Image(url = url, headers = imageHeadersFor(url, chapterUrl)))
                    }
                }

                else -> {
                    appendTexts(textWithBreaks(child))
                    appendImages(child)
                }
            }
        }

        // Some older chapters place bare text directly under .forum-content.
        if (blocks.isEmpty()) {
            appendTexts(textWithBreaks(content))
        }
        return blocks
    }

    // 防盗链 Referer 策略：pixiv 图床要求 pixiv Referer；ESJ 自家图带章节 Referer；
    // 第三方图床（如 imgur.la）带 esjzone Referer 会被判盗链返回 403，不带 Referer 才能正常加载。
    private fun imageHeadersFor(url: String, chapterUrl: String): Map<String, String> = when {
        url.contains("pximg.net", ignoreCase = true) -> mapOf("Referer" to "https://www.pixiv.net/")
        url.contains("esjzone", ignoreCase = true) -> mapOf("Referer" to chapterUrl)
        else -> emptyMap()
    }

    private fun textWithBreaks(element: Element): String {
        val builder = StringBuilder()
        fun walk(node: Node) {
            when (node) {
                is TextNode -> builder.append(node.wholeText)
                is Element -> {
                    when (node.normalName()) {
                        "br" -> builder.append('\n')
                        "script", "style", "img" -> Unit
                        else -> {
                            node.childNodes().forEach(::walk)
                            if (node.normalName() in blockTags) builder.append('\n')
                        }
                    }
                }
            }
        }
        element.childNodes().forEach(::walk)
        return builder.toString()
    }

    private val blockTags = setOf(
        "p", "div", "blockquote", "section", "article", "li", "ul", "ol",
        "h1", "h2", "h3", "h4", "h5", "h6", "tr", "table",
    )

    private fun cleanTitle(raw: String): String =
        zeroWidthRegex.replace(raw, "").replace('\u00A0', ' ').trim()

    private fun cleanLine(raw: String): String =
        zeroWidthRegex.replace(raw, "")
            .replace('\u00A0', ' ')
            .replace(horizontalSpaceRegex, " ")
            .trim()

    private fun parseCount(raw: String?): Long? =
        raw?.filter { it.isDigit() }?.takeIf { it.isNotEmpty() }?.toLongOrNull()

    private fun normalizeImageUrl(raw: String, baseUrl: String): String? {
        val value = raw.trim()
        if (value.isEmpty()) return null
        return when {
            value.startsWith("http://") || value.startsWith("https://") -> value
            value.startsWith("//") -> "https:$value"
            value.startsWith("/") -> baseUrl.trimEnd('/').let { base ->
                val schemeEnd = base.indexOf("://")
                val hostEnd = if (schemeEnd >= 0) base.indexOf('/', schemeEnd + 3) else -1
                val origin = if (hostEnd >= 0) base.substring(0, hostEnd) else base
                origin + value
            }

            else -> baseUrl.trimEnd('/') + "/" + value.trimStart('/')
        }
    }

    /** 解析 ESJ 章节页内嵌的源站评论区（div.comment，前端 bootpag 分页故全部内嵌在 HTML 中）。 */
    fun parseComments(html: String): List<SourceComment> {
        val doc = Jsoup.parse(html)
        return doc.select("section#comments div.comment").mapNotNull { node ->
            val content = node.selectFirst("p.comment-text")?.text()?.trim().orEmpty()
            if (content.isEmpty()) return@mapNotNull null
            val rawId = node.id().removePrefix("comment-")
            val author = node.selectFirst(".comment-title")?.text()?.trim()?.ifEmpty { "匿名用户" } ?: "匿名用户"
            val floor = node.selectFirst(".comment-floor")?.text()?.trim()?.takeIf { it.isNotEmpty() }
            val date = node.select(".comment-meta")
                .firstOrNull { !it.hasClass("comment-floor") }
                ?.text()?.trim().orEmpty()
            SourceComment(
                id = if (rawId.isNotEmpty()) "esj_$rawId" else "esj_${author}_${content.hashCode()}",
                author = author,
                content = content,
                createdAt = date,
                floor = floor,
            )
        }.distinctBy { it.id }
    }
}
