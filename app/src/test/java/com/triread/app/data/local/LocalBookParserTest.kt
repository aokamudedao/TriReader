package com.triread.app.data.local

import com.triread.app.domain.model.Block
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalBookParserTest {
    @Test
    fun txtUtf8ChapterSplittingWorks() {
        val txt = """
            第一章 开始
            正文第一段。
            正文第二段。

            第二章 继续
            第二章正文。
        """.trimIndent().toByteArray(Charsets.UTF_8)
        val book = LocalBookParser.parse("我的书.txt", txt.inputStream())
        assertEquals("我的书", book.title)
        assertEquals(2, book.chapters.size)
        assertEquals("第一章 开始", book.chapters[0].title)
        assertEquals("第二章正文。", (book.chapters[1].blocks[0] as Block.Text).text)
    }

    @Test
    fun txtGbkEncodingIsSupported() {
        val txt = "第一章 测试\n中文内容无乱码\n第二章 第二\n继续阅读内容。"
        val book = LocalBookParser.parse("gbk书.txt", txt.toByteArray(charset("GBK")).inputStream())
        assertEquals(2, book.chapters.size)
        assertTrue((book.chapters[0].blocks[0] as Block.Text).text.contains("无乱码"))
    }

    @Test
    fun epubSpineOrderTitleAuthorAndCoverAreParsed() {
        val zip = ByteArrayOutputStream()
        ZipOutputStream(zip).use { z ->
            z.putNextEntry(ZipEntry("mimetype")); z.write("application/epub+zip".toByteArray()); z.closeEntry()
            z.putNextEntry(ZipEntry("META-INF/container.xml"))
            z.write("""<?xml version="1.0"?><container><rootfiles><rootfile full-path="OEBPS/content.opf"/></rootfiles></container>""".toByteArray()); z.closeEntry()
            z.putNextEntry(ZipEntry("OEBPS/content.opf"))
            z.write("""<?xml version="1.0"?><package xmlns="http://www.idpf.org/2007/opf" xmlns:dc="http://purl.org/dc/elements/1.1/">
                <metadata><dc:title>韩轻测试书</dc:title><dc:creator>作者君</dc:creator></metadata>
                <manifest>
                  <item id="c1" href="Text/ch1.xhtml" media-type="application/xhtml+xml"/>
                  <item id="c2" href="Text/ch2.xhtml" media-type="application/xhtml+xml"/>
                  <item id="cover" href="Images/cover.jpg" media-type="image/jpeg" properties="cover-image"/>
                </manifest>
                <spine><itemref idref="c2"/><itemref idref="c1"/></spine>
            </package>""".toByteArray()); z.closeEntry()
            z.putNextEntry(ZipEntry("OEBPS/Text/ch1.xhtml"))
            z.write("""<html><head><title>第一章</title></head><body><p>第一正文</p></body></html>""".toByteArray()); z.closeEntry()
            z.putNextEntry(ZipEntry("OEBPS/Text/ch2.xhtml"))
            z.write("""<html><head><title>第二章</title></head><body><p>第二正文</p></body></html>""".toByteArray()); z.closeEntry()
            z.putNextEntry(ZipEntry("OEBPS/Images/cover.jpg"))
            z.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())); z.closeEntry()
        }
        val book = LocalBookParser.parse("test.epub", zip.toByteArray().inputStream())
        assertEquals("韩轻测试书", book.title)
        assertEquals("作者君", book.author)
        assertEquals(2, book.chapters.size)
        assertEquals("第二章", book.chapters[0].title) // spine 顺序优先
        assertEquals("第二正文", (book.chapters[0].blocks.first { it is Block.Text } as Block.Text).text)
        assertTrue(book.coverBytes!!.isNotEmpty())
    }
}
