package com.triread.app.ui.reader

import com.triread.app.domain.model.Block
import com.triread.app.domain.model.BookKey
import com.triread.app.domain.model.ChapterDocument
import com.triread.app.domain.model.ReaderSettings
import com.triread.app.domain.model.TranslationEngine
import com.triread.app.domain.model.TranslationMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderContentTest {
    private val key = BookKey.novelia("syosetu", "n1")
    private val doc = ChapterDocument(
        key = key,
        chapterId = "1",
        title = "第一章",
        original = listOf(
            Block.Text("原文一"),
            Block.Image("https://example.com/a.png"),
            Block.Text("原文二"),
            Block.Text("原文三"),
        ),
        translations = mapOf(
            TranslationEngine.SAKURA to listOf(
                Block.Text("樱译一"),
                Block.Text("樱译图"),
                Block.Text("樱译二"),
                Block.Text("樱译三"),
            ),
            TranslationEngine.GPT to listOf(
                Block.Text("GPT一"),
                Block.Text("GPT图"),
                Block.Text("GPT二"),
                Block.Text("GPT三"),
            ),
        ),
    )
    private val engines = listOf(TranslationEngine.SAKURA, TranslationEngine.GPT)

    @Test
    fun `original mode keeps source blocks even when translations exist`() {
        val entries = buildRenderEntries(doc, ReaderSettings(translationMode = TranslationMode.ORIGINAL), engines)
        assertEquals(4, entries.size)
        assertEquals("原文一", (entries[0].primary as Block.Text).text)
        assertTrue(entries[1].primary is Block.Image)
        entries.forEach { assertNull(it.secondary) }
    }

    @Test
    fun `translation mode defaults to Sakura and keeps images from original`() {
        val entries = buildRenderEntries(doc, ReaderSettings(translationMode = TranslationMode.TRANSLATION), engines)
        assertEquals("樱译一", (entries[0].primary as Block.Text).text)
        assertTrue(entries[1].primary is Block.Image)
        assertEquals("樱译二", (entries[2].primary as Block.Text).text)
        entries.forEach { assertNull(it.secondary) }
    }

    @Test
    fun `explicit engine selection wins and unknown engine falls back to first available`() {
        val gpt = buildRenderEntries(
            doc,
            ReaderSettings(translationMode = TranslationMode.TRANSLATION, translationEngine = TranslationEngine.GPT),
            engines,
        )
        assertEquals("GPT一", (gpt[0].primary as Block.Text).text)

        val fallback = buildRenderEntries(
            doc,
            ReaderSettings(translationMode = TranslationMode.TRANSLATION, translationEngine = TranslationEngine.BAIDU),
            engines,
        )
        assertEquals("樱译一", (fallback[0].primary as Block.Text).text)
    }

    @Test
    fun `bilingual mode pairs original and translation and leaves images single`() {
        val entries = buildRenderEntries(doc, ReaderSettings(translationMode = TranslationMode.BILINGUAL), engines)
        assertEquals(4, entries.size)
        assertEquals("原文一", (entries[0].primary as Block.Text).text)
        assertEquals("樱译一", (entries[0].secondary as Block.Text).text)
        assertTrue(entries[1].primary is Block.Image)
        assertNull(entries[1].secondary)
        assertEquals("原文二", (entries[2].primary as Block.Text).text)
        assertEquals("樱译二", (entries[2].secondary as Block.Text).text)
    }

    @Test
    fun `chapter without translations renders original in every mode`() {
        val noTranslation = doc.copy(translations = emptyMap())
        TranslationMode.entries.forEach { mode ->
            val entries = buildRenderEntries(noTranslation, ReaderSettings(translationMode = mode), emptyList())
            assertEquals(4, entries.size)
            assertEquals("原文一", (entries[0].primary as Block.Text).text)
            assertNull(entries[0].secondary)
        }
    }

    @Test
    fun `shorter translation list falls back to original per paragraph`() {
        val partial = doc.copy(
            translations = mapOf(
                TranslationEngine.SAKURA to listOf(Block.Text("只有第一段"), Block.Text("图片位")),
            ),
        )
        val entries = buildRenderEntries(
            partial,
            ReaderSettings(translationMode = TranslationMode.TRANSLATION),
            listOf(TranslationEngine.SAKURA),
        )
        assertEquals("只有第一段", (entries[0].primary as Block.Text).text)
        assertTrue(entries[1].primary is Block.Image)
        assertEquals("原文二", (entries[2].primary as Block.Text).text)
        assertEquals("原文三", (entries[3].primary as Block.Text).text)
    }

    @Test
    fun `sanitizeImageHeaders strips cross site referer and keeps same site and pixiv`() {
        // Old cached ESJ blocks carry esjzone referer on third-party imgur.la -> must be stripped
        val cleaned = sanitizeImageHeaders(
            "https://imgur.la/images/1.png",
            mapOf("Referer" to "https://www.esjzone.one/forum/1791517117/595474.html"),
        )
        assertTrue(cleaned.isEmpty())

        // Same site referer is preserved
        val same = sanitizeImageHeaders(
            "https://www.esjzone.one/img/a.png",
            mapOf("Referer" to "https://www.esjzone.one/forum/1/2.html"),
        )
        assertEquals("https://www.esjzone.one/forum/1/2.html", same["Referer"])

        // Pixiv host gets pixiv referer even from cached wrong referer
        val px = sanitizeImageHeaders(
            "https://i.pximg.net/img-original/x.png",
            mapOf("Referer" to "https://www.esjzone.one/forum/1/2.html"),
        )
        assertEquals("https://www.pixiv.net/", px["Referer"])
    }
}
