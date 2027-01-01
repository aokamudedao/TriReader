package com.triread.app.data.source.wenku8

import com.triread.app.domain.model.Block
import com.triread.app.domain.model.BookKey
import com.triread.app.domain.source.SourceError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Wenku8WapParserTest {
    private val articleBase = "http://www.wenku8.net/wap/article/"
    private val tocUrl = "${articleBase}readbook.php?aid=2728"
    private val chapterBase = "${articleBase}readchapter.php?aid=2728&cid=101"

    @Test
    fun `parseSearch splits title and author and dedupes`() {
        val html = """
            <wml><card id="search.php" title="搜索结果"><p>
            <a href="articleinfo.php?id=2728">《创约 魔法禁书目录》镰池和马</a><br/>
            <a href="/wap/article/articleinfo.php?id=4567">《魔法少女是大人的职责》多部キャノン</a><br/>
            <a href="articleinfo.php?id=2728">《重复条目》重复</a><br/>
            <a href="/wap/login.php">登录</a>
            </p></card></wml>
        """.trimIndent()

        val result = Wenku8WapParser.parseSearch(html, articleBase + "search.php")

        assertEquals(2, result.items.size)
        assertEquals(1, result.totalPages)
        val first = result.items[0]
        assertEquals(BookKey.wenku8("2728"), first.key)
        assertEquals("创约 魔法禁书目录", first.title)
        assertEquals("镰池和马", first.author)
        assertEquals("${articleBase}articleinfo.php?id=2728", first.sourceExtra["detailUrl"])
        assertEquals("魔法少女是大人的职责", result.items[1].title)
        assertEquals("多部キャノン", result.items[1].author)
    }

    @Test
    fun `parseDetail reads metadata cover and introduction until footer`() {
        val html = """
            <wml><card id="articleinfo.php_2728" title="创约 魔法禁书目录"><p>
            <b>创约 魔法禁书目录</b><br/>
            <img src="http://img.wenku8.com/image/2/2728/2728s.jpg" width="150px" alt="封面" /><br/>
            作者:镰池和马<br/>
            类别:电击文库<br/>
            状态:连载中<br/>
            字数:1542763字<br/>
            更新:26-12-31<br/>
            7469推 有14359位会员关注<br/>
            <a href="readbook.php?aid=2728">阅读该书</a><br/>
            [作品简介]<br/>
            第一行简介<br/>
            第二行简介<br/>
            <p align="center"><a href="/wap/newmessage.php?tosys=1">联系管理员</a><br/>(c) 轻小说文库<br/><a href="">进入电脑版文库</a></p>
            </p></card></wml>
        """.trimIndent()

        val detail = Wenku8WapParser.parseDetail(html, "${articleBase}articleinfo.php?id=2728", "2728")

        assertEquals("创约 魔法禁书目录", detail.title)
        assertEquals("镰池和马", detail.author)
        assertEquals("http://img.wenku8.com/image/2/2728/2728s.jpg", detail.coverUrl)
        assertEquals("第一行简介\n第二行简介", detail.description)
        assertEquals(listOf("类别：电击文库", "状态：连载中"), detail.tags)
        assertEquals(1542763L, detail.stats.wordCount)
        assertNotNull(detail.stats.updatedAt)
        assertEquals("https://www.wenku8.net/book/2728.htm", detail.sourceUrl)
    }

    @Test
    fun `parseTocPage tracks volumes across pages`() {
        val pageOne = """
            <wml><card title="书"><p>
            <a href="articleinfo.php?id=2728">书页</a><br/>
            〖第一卷〗<br/>
            ◇ <a href="readchapter.php?aid=2728&amp;cid=101">序章 开始</a><br/>
            ◇ <a href="readchapter.php?aid=2728&amp;cid=102">第一章 继续</a><br/>
            〖第二卷〗<br/>
            ◇ <a href="readchapter.php?aid=2728&amp;cid=103">第二章 新卷</a><br/>
            <a href="readbook.php?aid=2728&amp;page=1">&lt;&lt;</a>[1/8]
            </p></card></wml>
        """.trimIndent()
        val pageTwo = """
            <wml><card title="书"><p>
            ◇ <a href="readchapter.php?aid=2728&amp;cid=104">第三章 续卷</a><br/>
            〖第三卷〗<br/>
            ◇ <a href="readchapter.php?aid=2728&amp;cid=105">第四章 再一卷</a><br/>
            [2/8]
            </p></card></wml>
        """.trimIndent()

        val first = Wenku8WapParser.parseTocPage(pageOne, tocUrl)
        val second = Wenku8WapParser.parseTocPage(pageTwo, "$tocUrl&page=2")

        assertEquals(8, first.totalPages)
        assertEquals(3, first.entries.size)
        assertEquals(listOf("第一卷", "第一卷", "第二卷"), first.entries.map { it.volumeTitle })
        assertEquals("序章 开始", first.entries[0].title)
        assertEquals("${articleBase}readchapter.php?aid=2728&cid=101", first.entries[0].url)
        assertEquals("101", first.entries[0].chapterId)
        assertEquals(2, second.entries.size)
        assertNull(second.entries[0].volumeTitle)
        assertEquals("第三卷", second.entries[1].volumeTitle)
        assertEquals(8, second.totalPages)
    }

    @Test
    fun `parseChapterPages joins pages and removes navigation`() {
        val pageOne = chapterPage(page = 1, total = 2, body = "第一页第一段<br/><br/>第一页第二段")
        val pageTwo = chapterPage(page = 2, total = 2, body = "第二页第一段<br/>")

        val document = Wenku8WapParser.parseChapterPages(
            pageHtmls = listOf(pageOne, pageTwo),
            chapterUrl = chapterBase,
            key = BookKey.wenku8("2728"),
            chapterId = "101",
        )

        assertEquals("序章 开始", document.title)
        val texts = document.original.filterIsInstance<Block.Text>().map { it.text }
        assertEquals(listOf("第一页第一段", "第一页第二段", "第二页第一段"), texts)
        assertTrue(document.original.all { it is Block.Text })
    }

    @Test
    fun `pure image chapter reports unsupported`() {
        val html = """
            <wml><card id="readchapter.php-" title="插图"><p>
            本章节是纯图片内容，请访问文库电脑版网页浏览！<br/>
            </p></card></wml>
        """.trimIndent()
        val error = runCatching {
            Wenku8WapParser.parseChapterPages(listOf(html), chapterBase, BookKey.wenku8("2728"), "999")
        }.exceptionOrNull()
        assertTrue(error is SourceError.Unsupported)
    }

    @Test
    fun `login page is detected`() {
        val html = """
            <wml><card id="login.php" title="轻小说文库 - 登录"><p>
            帐号：<input name="username" /><br/>密码：<input name="password" type="password" />
            </p></card></wml>
        """.trimIndent()
        assertEquals(true, Wenku8WapParser.isLoginPage(html))
        val error = runCatching {
            Wenku8WapParser.parseChapterPages(listOf(html), chapterBase, BookKey.wenku8("2728"), "101")
        }.exceptionOrNull()
        assertTrue(error is SourceError.PermissionDenied)
    }

    @Test
    fun `error page maps to not found`() {
        val html = """<wml><card id="msgwin" title="轻小说文库 - 提示"><p>信息提示：你所访问的网址不存在</p></card></wml>"""
        assertTrue(Wenku8WapParser.isErrorPage(html))
        val error = runCatching {
            Wenku8WapParser.parseDetail(html, "${articleBase}articleinfo.php?id=404", "404")
        }.exceptionOrNull()
        assertTrue(error is SourceError.NotFound)
    }

    private fun chapterPage(page: Int, total: Int, body: String): String {
        val nextLink = if (page < total) "&amp;page=${page + 1}" else "&amp;page=${page - 1}"
        return """
            <wml><card id="readchapter.php-" title="序章 开始"><p>
            <a href="readchapter.php?aid=2728&amp;cid=102">下章</a> <a href="readbook.php?aid=2728">书目</a> <a href="articleinfo.php?id=2728">书页</a> <a href="/wap/">首页</a><br/>
            <anchor>加入书签<go href="addbookcase.php?bid=2728&amp;cid=101" /></anchor>|<a href="bookcase.php?id=2728">打开书架</a><br/>
            报时:12:13<br/>
            《创约 魔法禁书目录》序章 开始<br/>
            下页<a href="readchapter.php?aid=2728&amp;cid=101$nextLink">下一页</a>[$page/$total]<input name="page" /><br/>
            &nbsp;&nbsp;&nbsp;&nbsp;$body
            下页<a href="readchapter.php?aid=2728&amp;cid=101$nextLink">下一页</a>[$page/$total]<input name="page" /><br/>
            下章 书目 书页 首页<br/>
            加入书签|打开书架<br/>
            设置|大|中|小|20000字/页<br/>
            <p align="center"><a href="/wap/newmessage.php?tosys=1">联系管理员</a><br/>(c) 轻小说文库<br/><a href="">进入电脑版文库</a></p>
            </p></card></wml>
        """.trimIndent()
    }
}
