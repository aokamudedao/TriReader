package com.triread.app.data.local

import com.triread.app.domain.model.Block
import com.triread.app.domain.model.BookKey
import com.triread.app.domain.model.SourceId
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.parser.Parser

/** 本地解析后的单章内容。 */
data class ParsedLocalChapter(
    val title: String,
    val blocks: List<Block>,
)

data class ParsedLocalBook(
    val bookId: String,
    val title: String,
    val author: String,
    val description: String,
    val coverFileName: String?,
    val coverBytes: ByteArray?,
    val chapters: List<ParsedLocalChapter>,
    val images: Map<String, Pair<String, ByteArray>> = emptyMap(),
)

/** 纯 JVM 本地 TXT / EPUB 解析器（不依赖 Android API，可离线单元测试）。 */
object LocalBookParser {

    fun parse(fileName: String, input: InputStream): ParsedLocalBook {
        val bytes = input.readBytes()
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val isZip = bytes.size >= 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()
        return if (isZip || ext == "epub") parseEpub(fileName, bytes) else parseTxt(fileName, bytes)
    }

    // ---------------- TXT ----------------
    fun decodeText(bytes: ByteArray): String {
        val utf8 = runCatching {
            val decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            decoder.decode(java.nio.ByteBuffer.wrap(bytes)).toString()
        }.getOrNull()
        if (utf8 != null && !utf8.contains('�')) return utf8.trimStart('﻿')
        return String(bytes, Charset.forName("GBK")).trimStart('﻿')
    }

    private val chapterRegex = Regex(
        """^[ \t　]*(?:第[0-9零一二三四五六七八九十百千万两〇]+[章节回卷集部篇][^\r\n]{0,48}|(?:Chapter|CHAPTER|chapter)\s+\d+[^\r\n]{0,48}|楔子|序章|序言|序|尾声|后记|番外[^\r\n]{0,30})[ \t　]*$""",
        RegexOption.MULTILINE,
    )

    fun parseTxt(fileName: String, bytes: ByteArray): ParsedLocalBook {
        val text = decodeText(bytes).replace("\r\n", "\n").replace('\r', '\n')
        val fallbackTitle = fileName.substringBeforeLast('.').ifBlank { "本地小说" }
        val matches = chapterRegex.findAll(text).filter { m ->
            val line = m.value.trim()
            // 排除正文句子被误判（如「第二章正文。」）：标题不宜过长、不以句末标点结尾
            line.length <= 32 && !line.endsWith("。") && !line.endsWith("！") && !line.endsWith("？") && !line.endsWith("…")
        }.toList()
        val chapters = mutableListOf<ParsedLocalChapter>()

        fun paragraphsToBlocks(chunk: String): List<Block> =
            chunk.split('\n').map { it.trim() }.filter { it.isNotEmpty() }.map { Block.Text(it) }

        if (matches.size >= 2) {
            val preface = text.substring(0, matches.first().range.first).trim()
            if (preface.length > 30) {
                chapters.add(ParsedLocalChapter("前言", paragraphsToBlocks(preface)))
            }
            matches.forEachIndexed { index, m ->
                val start = m.range.last + 1
                val end = if (index + 1 < matches.size) matches[index + 1].range.first else text.length
                val body = text.substring(start, end)
                val blocks = paragraphsToBlocks(body)
                if (blocks.isNotEmpty()) {
                    chapters.add(ParsedLocalChapter(m.value.trim().take(80), blocks))
                }
            }
        }
        if (chapters.isEmpty()) {
            val clean = text.trim()
            if (clean.length > 12000) {
                val paragraphs = clean.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
                var current = StringBuilder()
                var section = 1
                for (line in paragraphs) {
                    if (current.length + line.length > 4800 && current.isNotEmpty()) {
                        chapters.add(ParsedLocalChapter("第 $section 节", paragraphsToBlocks(current.toString())))
                        current = StringBuilder()
                        section++
                    }
                    current.append(line).append('\n')
                }
                if (current.isNotBlank()) chapters.add(ParsedLocalChapter("第 $section 节", paragraphsToBlocks(current.toString())))
            } else {
                val blocks = paragraphsToBlocks(clean)
                chapters.add(ParsedLocalChapter(fallbackTitle, if (blocks.isNotEmpty()) blocks else listOf(Block.Text("（空文件）"))))
            }
        }
        val id = shortHash("$fallbackTitle:${bytes.size}:${text.take(200)}")
        return ParsedLocalBook(
            bookId = id,
            title = fallbackTitle,
            author = "本地导入",
            description = "本地导入 TXT 文件：$fileName",
            coverFileName = null,
            coverBytes = null,
            chapters = chapters,
        )
    }

    // ---------------- EPUB ----------------
    fun parseEpub(fileName: String, bytes: ByteArray): ParsedLocalBook {
        val entries = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            var entry = zis.nextEntry
            val entryList = mutableListOf<String>()
            while (entry != null) {
                entryList.add(entry.name)
                entry = zis.nextEntry
            }
            // 第二遍按顺序读入需要的文本文件（图片封面按需单独提取）
            val wanted = entryList.filter {
                val low = it.lowercase()
                low.endsWith(".opf") || low.endsWith(".xml") || low.endsWith(".xhtml") || low.endsWith(".html") || low.endsWith(".htm")
            }.toSet()
            val zis2 = ZipInputStream(ByteArrayInputStream(bytes))
            var e2 = zis2.nextEntry
            while (e2 != null) {
                if (!e2.isDirectory && e2.name in wanted) entries[e2.name] = zis2.readBytes()
                e2 = zis2.nextEntry
            }
        }

        val containerXml = entries["META-INF/container.xml"]?.let { String(it, Charsets.UTF_8) }
            ?: throw IllegalArgumentException("EPUB 文件损坏：缺少 META-INF/container.xml")
        val containerDoc = Jsoup.parse(containerXml, "", Parser.xmlParser())
        val rootfilePath = containerDoc.selectFirst("rootfile")?.attr("full-path")?.let(::decodeUriPath)
            ?: entries.keys.firstOrNull { it.lowercase().endsWith(".opf") }
            ?: throw IllegalArgumentException("EPUB 中未找到内容描述文件（.opf）")
        val opfDir = rootfilePath.substringBeforeLast('/', "")
        val opfText = entries[rootfilePath]?.let { String(it, Charsets.UTF_8) }
            ?: throw IllegalArgumentException("EPUB 缺少 OPF 文件：$rootfilePath")
        val opf = Jsoup.parse(opfText, "", Parser.xmlParser())

        val title = opf.select("metadata dc|title, metadata title").firstOrNull()?.text()?.trim()?.ifBlank { null }
            ?: opf.selectFirst("title")?.text()?.trim()
            ?: fileName.substringBeforeLast('.')
        val author = opf.select("metadata dc|creator, metadata creator").firstOrNull()?.text()?.trim().orEmpty()
        val description = opf.select("metadata dc|description, metadata description").firstOrNull()?.text()?.trim().orEmpty()

        val manifest = HashMap<String, Pair<String, String>>() // id -> (resolvedPath, properties)
        val mediaTypeMap = HashMap<String, String>()
        for (item in opf.select("manifest item")) {
            val id = item.attr("id")
            val href = item.attr("href")
            val path = resolveZipPath(opfDir, decodeUriPath(href))
            manifest[id] = path to item.attr("properties")
            mediaTypeMap[path] = item.attr("media-type").lowercase()
        }

        // 封面查找：properties="cover-image" 或 id 含 cover 的图片项
        val coverIdMeta = opf.select("metadata meta[name=cover], metadata meta").firstOrNull {
            it.attr("name").equals("cover", true)
        }?.attr("content").orEmpty()
        var coverPath: String? = manifest.entries.firstOrNull { (_, v) -> v.second.contains("cover-image") }?.value?.first
            ?: manifest[coverIdMeta]?.first
            ?: manifest.entries.firstOrNull { (k, v) -> k.contains("cover", true) && mediaTypeMap[v.first].orEmpty().startsWith("image/") }?.value?.first

        var coverBytes: ByteArray? = null
        var coverFileName: String? = null
        if (coverPath != null) {
            coverBytes = readZipEntryBytes(bytes, coverPath)
            if (coverBytes != null) {
                val ext = coverPath.substringAfterLast('.', "jpg").lowercase().let { if (it == "jpeg") "jpg" else it }
                coverFileName = "cover.$ext"
            } else {
                coverPath = null
            }
        }

        val spineIdRefs = opf.select("spine itemref").map { it.attr("idref") }.filter { it.isNotBlank() }
        val spinePaths = spineIdRefs.mapNotNull { manifest[it]?.first }.filter { entries.containsKey(it) }
        val chapters = mutableListOf<ParsedLocalChapter>()
        // 额外提取插图并保存为本地缓存路径映射（存储在 bookId 目录下，由 Importer 写盘）
        val imageMap = mutableMapOf<String, Pair<String, ByteArray>>() // placeholder fileName -> (ext, bytes)

        spinePaths.forEachIndexed { index, path ->
            val rawHtml = String(entries[path] ?: return@forEachIndexed, StandardCharsets.UTF_8)
            val doc = Jsoup.parse(rawHtml, "")
            val body = doc.body() ?: doc
            val docTitle = doc.title().trim().ifBlank {
                body.selectFirst("h1, h2, h3, h4")?.text()?.trim().orEmpty()
            }
            val blocks = mutableListOf<Block>()
            val paragraphs = body.select("p")
            if (paragraphs.isNotEmpty()) {
                for (p in paragraphs) {
                    val text = p.text().trim()
                    val imgEl = p.selectFirst("img")
                    if (imgEl != null) {
                        val src = decodeUriPath(imgEl.attr("src"))
                        val resolved = resolveZipPath(path.substringBeforeLast('/', ""), src)
                        val imgData = readZipEntryBytes(bytes, resolved)
                        if (imgData != null && imgData.isNotEmpty()) {
                            val ext = resolved.substringAfterLast('.', "jpg").lowercase()
                            val imgName = "img_${path.hashCode().toUInt().toString(16)}_${index}.${if (ext == "jpeg") "jpg" else ext}"
                            imageMap[imgName] = path to imgData
                            // 用占位前缀，Importer 写盘时替换为真实 file:// 路径
                            blocks.add(Block.Image("localimg://$imgName"))
                        }
                    }
                    if (text.isNotEmpty()) blocks.add(Block.Text(text))
                }
            } else {
                val text = body.text().trim()
                text.split(Regex("[\\n\\r]+|(?<=。)" )).map { it.trim() }.filter { it.length > 1 }
                    .forEach { blocks.add(Block.Text(it)) }
            }
            if (blocks.isNotEmpty()) {
                val fallback = blocks.filterIsInstance<Block.Text>().firstOrNull()?.text?.take(16) ?: "第 ${index + 1} 节"
                chapters.add(ParsedLocalChapter(docTitle.ifBlank { fallback }.take(90), blocks))
            }
        }

        if (chapters.isEmpty()) throw IllegalArgumentException("EPUB 正文为空或受 DRM 保护，无法导入")

        // 将 imageMap 以临时编码挂入（Importer 只处理 localimg:// 前缀并写盘替换）；通过 blocks 内嵌信息保存
        val id = shortHash("$title:${bytes.size}:${chapters.size}")
        return ParsedLocalBook(
            bookId = id,
            title = title.take(120),
            author = author.take(80).ifBlank { "本地导入" },
            description = description,
            coverFileName = coverFileName,
            coverBytes = coverBytes,
            chapters = chapters,
            images = imageMap,
        )
    }
}

private fun readZipEntryBytes(bytes: ByteArray, targetPath: String): ByteArray? {
    ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
        var entry = zis.nextEntry
        while (entry != null) {
            if (entry.name == targetPath || entry.name.trimStart('/') == targetPath.trimStart('/')) return zis.readBytes()
            entry = zis.nextEntry
        }
    }
    return null
}

internal fun decodeUriPath(raw: String): String = runCatching {
    java.net.URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8")
}.getOrDefault(raw)

internal fun resolveZipPath(baseDir: String, relative: String): String {
    if (relative.startsWith("http://") || relative.startsWith("https://")) return relative
    val stack = ArrayList<String>()
    if (baseDir.isNotEmpty() && !relative.startsWith("/")) {
        stack.addAll(baseDir.trim('/').split('/').filter { it.isNotEmpty() })
    }
    for (seg in relative.trim('/').split('/')) {
        when (seg) {
            "", "." -> Unit
            ".." -> if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex)
            else -> stack.add(seg)
        }
    }
    return stack.joinToString("/")
}

internal fun shortHash(text: String): String =
    MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }.take(12)
