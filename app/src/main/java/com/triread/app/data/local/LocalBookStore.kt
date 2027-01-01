package com.triread.app.data.local

import android.content.Context
import android.net.Uri
import com.triread.app.domain.model.Block
import com.triread.app.domain.model.BookDetail
import com.triread.app.domain.model.BookSummary
import com.triread.app.domain.model.BookKey
import com.triread.app.domain.model.ChapterDocument
import com.triread.app.domain.model.ChapterGroup
import com.triread.app.domain.model.ChapterRef
import com.triread.app.domain.model.SourceId
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** 本地导入书籍在应用私有目录中的持久化存储（目录 JSON + 每章正文 JSON + 封面/插图文件）。 */
class LocalBookStore(
    context: Context,
    private val json: Json,
) {
    private val rootDir: File = File(context.applicationContext.filesDir, "local_books")

    private fun bookDir(bookId: String): File = File(rootDir, bookId.safeName())

    suspend fun saveImported(imported: ImportedLocalBook) = withContext(Dispatchers.IO) {
        val dir = bookDir(imported.detail.key.bookId)
        dir.mkdirs()
        var coverPath: String? = imported.coverBytes?.let { bytes ->
            val name = imported.coverFileName ?: "cover.jpg"
            val f = File(dir, name)
            f.writeBytes(bytes)
            "file://${f.absolutePath}"
        }
        if (coverPath == null) {
            dir.listFiles { f -> f.name.startsWith("cover.") }?.firstOrNull()?.let { coverPath = "file://${it.absolutePath}" }
        }
        // 写入插图文件并替换 localimg:// 占位路径
        val resolvedChapters = imported.chapters.mapValues { (_, doc) ->
            val newBlocks = doc.original.map { block ->
                if (block is Block.Image && block.url.startsWith("localimg://")) {
                    val fname = block.url.removePrefix("localimg://")
                    val bytes = imported.images[fname]?.second
                    if (bytes != null) {
                        val imgFile = File(dir, fname)
                        imgFile.writeBytes(bytes)
                        block.copy(url = "file://${imgFile.absolutePath}", headers = emptyMap())
                    } else {
                        null
                    }
                } else {
                    block
                }
            }.filterNotNull()
            doc.copy(original = newBlocks)
        }
        val detail = imported.detail.copy(coverUrl = coverPath ?: imported.detail.coverUrl)
        writeTextAtomic(File(dir, "detail.json"), json.encodeToString(BookDetail.serializer(), detail))
        val chDir = File(dir, "chapters").apply { mkdirs() }
        resolvedChapters.forEach { (chapterId, doc) ->
            writeTextAtomic(File(chDir, "${chapterId.safeName()}.json"), json.encodeToString(ChapterDocument.serializer(), doc))
        }
        // 清理多余旧章节文件（同 bookId 重新导入时章节数可能变化）
        val validNames = resolvedChapters.keys.map { "${it.safeName()}.json" }.toSet()
        chDir.listFiles()?.forEach { if (it.name !in validNames) it.delete() }
    }

    fun readDetail(bookId: String): BookDetail? = runCatching {
        val f = File(bookDir(bookId), "detail.json")
        if (!f.exists()) null else json.decodeFromString(BookDetail.serializer(), f.readText(Charsets.UTF_8))
    }.getOrNull()

    fun readChapter(bookId: String, chapterId: String): ChapterDocument? = runCatching {
        val f = File(File(bookDir(bookId), "chapters"), "${chapterId.safeName()}.json")
        if (!f.exists()) null else json.decodeFromString(ChapterDocument.serializer(), f.readText(Charsets.UTF_8))
    }.getOrNull()

    fun deleteLocalBook(bookId: String): Boolean = bookDir(bookId).deleteRecursively()

    private fun writeTextAtomic(file: File, content: String) {
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(content, Charsets.UTF_8)
        if (file.exists()) file.delete()
        tmp.renameTo(file)
    }

    private fun String.safeName(): String = replace(Regex("[^a-zA-Z0-9_.-]"), "_").take(120)
}

data class ImportedLocalBook(
    val detail: BookDetail,
    val chapters: Map<String, ChapterDocument>,
    val coverBytes: ByteArray?,
    val coverFileName: String?,
    val images: Map<String, Pair<String, ByteArray>> = emptyMap(),
)

/** 把本地 Uri 解析成书籍并存入本地书库；返回可直接加入书架的 BookSummary。 */
class LocalBookImporter(
    private val context: Context,
    private val store: LocalBookStore,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    suspend fun importFromUri(uri: Uri): BookSummary = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        var displayName = "本地文件.txt"
        runCatching {
            resolver.query(uri, null, null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) displayName = cursor.getString(idx) ?: displayName
            }
        }
        val stream = resolver.openInputStream(uri) ?: throw IllegalArgumentException("无法读取所选文件")
        val parsed = stream.use { LocalBookParser.parse(displayName, it) }

        val key = BookKey(SourceId.LOCAL, parsed.bookId)
        val chapterRefs = parsed.chapters.mapIndexed { index, ch ->
            ChapterRef(id = "ch_$index", title = ch.title.ifBlank { "第 ${index + 1} 章" }, index = index)
        }
        val coverFileName = parsed.coverFileName
        val images = parsed.images
        val chaptersMap = LinkedHashMap<String, ChapterDocument>()
        parsed.chapters.forEachIndexed { index, ch ->
            val cid = chapterRefs[index].id
            chaptersMap[cid] = ChapterDocument(
                key = key,
                chapterId = cid,
                title = chapterRefs[index].title,
                original = ch.blocks,
                prevId = chapterRefs.getOrNull(index - 1)?.id,
                nextId = chapterRefs.getOrNull(index + 1)?.id,
            )
        }
        val detail = BookDetail(
            key = key,
            title = parsed.title,
            author = parsed.author,
            coverUrl = null,
            description = parsed.description,
            tags = listOf("本地导入"),
            groups = listOf(ChapterGroup(title = null, chapters = chapterRefs)),
            sourceUrl = "",
            isAdult = false,
        )
        store.saveImported(ImportedLocalBook(detail, chaptersMap, parsed.coverBytes, coverFileName, images))
        val coverPath = File(storeDir(), "${parsed.bookId}/$coverFileName")
        BookSummary(
            key = key,
            title = detail.title,
            author = detail.author,
            coverUrl = detail.coverUrl ?: parsed.coverBytes?.let { findSavedCover(parsed.bookId, coverFileName) },
            tags = detail.tags,
            chapterCount = chapterRefs.size,
        )
    }

    private fun storeDir(): File = File(context.filesDir, "local_books")

    private fun findSavedCover(bookId: String, name: String?): String? {
        if (name == null) return null
        val f = File(File(storeDir(), bookId), name)
        return if (f.exists()) "file://${f.absolutePath}" else null
    }
}
