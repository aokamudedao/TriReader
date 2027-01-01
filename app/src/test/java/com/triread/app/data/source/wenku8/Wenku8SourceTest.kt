package com.triread.app.data.source.wenku8

import com.triread.app.data.network.RateLimiter
import com.triread.app.domain.model.Block
import com.triread.app.domain.model.BookKey
import com.triread.app.domain.model.SourceFilters
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Wenku8SourceTest {

    @Test
    fun `search detail and paginated chapter run against wap endpoints`() = runBlocking {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.requestUrl ?: return MockResponse().setResponseCode(400)
                val path = url.encodedPath
                return when {
                    path.endsWith("/search.php") -> ok(searchHtml())
                    path.endsWith("/articleinfo.php") -> ok(infoHtml())
                    path.endsWith("/readbook.php") -> {
                        val page = url.queryParameter("page")?.toIntOrNull() ?: 1
                        ok(tocPage(page))
                    }

                    path.endsWith("/readchapter.php") && url.queryParameter("cid") == "101" -> {
                        val page = url.queryParameter("page")?.toIntOrNull() ?: 1
                        if (url.queryParameter("psize") != "20000") {
                            MockResponse().setResponseCode(400)
                        } else {
                            ok(chapterPage(page))
                        }
                    }

                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        try {
            val source = Wenku8Source(
                client = OkHttpClient.Builder().build(),
                baseUrl = server.url("/wap/article/").toString(),
                rateLimiter = RateLimiter(0L),
            )

            val search = source.search("魔法", 0, SourceFilters())
            val searchRequest = server.takeRequest()
            assertEquals("/wap/article/search.php", searchRequest.requestUrl!!.encodedPath)
            assertEquals("search", searchRequest.requestUrl!!.queryParameter("action"))
            assertEquals("articlename", searchRequest.requestUrl!!.queryParameter("searchtype"))
            assertEquals("魔法", searchRequest.requestUrl!!.queryParameter("searchkey"))
            assertEquals(listOf("创约 魔法禁书目录", "魔法少女是大人的职责"), search.items.map { it.title })

            val detail = source.detail(BookKey.wenku8("2728"))
            assertEquals("创约 魔法禁书目录", detail.title)
            assertEquals(3, detail.chapterCount)
            assertEquals(listOf("第一卷", "第二卷"), detail.groups.map { it.title })
            assertEquals(listOf("101", "102"), detail.groups[0].chapters.map { it.id })
            assertEquals(listOf("103"), detail.groups[1].chapters.map { it.id })
            assertEquals(listOf(0, 1, 2), detail.chapters.map { it.index })
            assertEquals(listOf(0, 0, 1), detail.chapters.map { it.groupIndex })

            val chapter = source.chapter(BookKey.wenku8("2728"), "101")
            assertEquals("序章 开始", chapter.title)
            val texts = chapter.original.filterIsInstance<Block.Text>().map { it.text }
            assertEquals(listOf("第一页第一段", "第二页第一段"), texts)
            assertTrue(chapter.original.none { it is Block.Image })
        } finally {
            server.shutdown()
        }
    }

    private fun ok(body: String): MockResponse = MockResponse()
        .setResponseCode(200)
        .setHeader("Content-Type", "text/vnd.wap.wml; charset=utf-8")
        .setBody(body)

    private fun searchHtml(): String = """
        <wml><card id="search.php" title="搜索结果"><p>
        <a href="articleinfo.php?id=2728">《创约 魔法禁书目录》镰池和马</a><br/>
        <a href="articleinfo.php?id=4567">《魔法少女是大人的职责》多部キャノン</a><br/>
        </p></card></wml>
    """.trimIndent()

    private fun infoHtml(): String = """
        <wml><card id="articleinfo.php_2728" title="创约 魔法禁书目录"><p>
        <b>创约 魔法禁书目录</b><br/>
        <img src="http://img.wenku8.com/image/2/2728/2728s.jpg" /><br/>
        作者:镰池和马<br/>
        类别:电击文库<br/>
        状态:连载中<br/>
        字数:1542763字<br/>
        更新:26-12-31<br/>
        [作品简介]<br/>
        简介第一行<br/>
        <p align="center"><a href="/wap/newmessage.php?tosys=1">联系管理员</a><br/>(c) 轻小说文库</p>
        </p></card></wml>
    """.trimIndent()

    private fun tocPage(page: Int): String = if (page == 1) {
        """
        <wml><card title="书"><p>
        〖第一卷〗<br/>
        ◇ <a href="readchapter.php?aid=2728&amp;cid=101">序章 开始</a><br/>
        ◇ <a href="readchapter.php?aid=2728&amp;cid=102">第一章 继续</a><br/>
        〖第二卷〗<br/>
        [1/2]
        </p></card></wml>
        """.trimIndent()
    } else {
        """
        <wml><card title="书"><p>
        ◇ <a href="readchapter.php?aid=2728&amp;cid=103">第二章 新卷</a><br/>
        [2/2]
        </p></card></wml>
        """.trimIndent()
    }

    private fun chapterPage(page: Int): String {
        val body = if (page == 1) "第一页第一段" else "第二页第一段"
        val next = if (page == 1) 2 else 1
        return """
            <wml><card id="readchapter.php-" title="序章 开始"><p>
            <a href="readchapter.php?aid=2728&amp;cid=102">下章</a> <a href="readbook.php?aid=2728">书目</a><br/>
            报时:12:13<br/>
            《创约 魔法禁书目录》序章 开始<br/>
            下页<a href="readchapter.php?aid=2728&amp;cid=101&amp;page=$next">下一页</a>[$page/2]<br/>
            &nbsp;&nbsp;$body<br/>
            下页<a href="readchapter.php?aid=2728&amp;cid=101&amp;page=$next">下一页</a>[$page/2]<br/>
            下章 书目 书页 首页<br/>
            加入书签|打开书架<br/>
            设置|大|中|小|20000字/页<br/>
            联系管理员<br/>(c) 轻小说文库<br/>
            </p></card></wml>
        """.trimIndent()
    }
}
