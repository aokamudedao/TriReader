package com.triread.app.domain.repository

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudShelfRepositoryTest {

    @Test
    fun `parseWenku8Bookcase extracts books and login status`() {
        val html = """
            <wml><card title="轻小说文库"><p>
            您好!<a href="/wap/userinfo.php?id=1">测试用户</a>,<a href="/wap/logout.php">退出</a><br/>
            可藏书600本，现藏3本<br/>
            <a href="articleinfo.php?id=4496">说不出的她</a>-12-30<anchor>[删]<go href="bookcase.php?delid=1"/></anchor><br/>
            <a href="articleinfo.php?id=2248">无尽连锁</a>-12-24<anchor>[删]</anchor><br/>
            <a href="articleinfo.php?id=2248">重复项</a>-12-24<br/>
            <a href="/wap/message.php">消息</a>
            </p></card></wml>
        """.trimIndent()
        val parsed = CloudShelfRepository.parseWenku8Bookcase(html)
        assertTrue(parsed.loggedIn)
        assertEquals(3, parsed.totalHint)
        assertEquals(listOf("4496" to "说不出的她", "2248" to "无尽连锁"), parsed.items)
    }

    @Test
    fun `parseWenku8Bookcase marks guest as not logged in`() {
        val html = """<wml><card><p>您好!游客,<a href="/wap/login.php">登录</a><br/>可藏书600本，现藏0本</p></card></wml>"""
        val parsed = CloudShelfRepository.parseWenku8Bookcase(html)
        assertFalse(parsed.loggedIn)
        assertTrue(parsed.items.isEmpty())
    }

    @Test
    fun `fetchNovelia merges folders and paginates`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """{"favoredWeb":[{"id":"default","title":"默认收藏夹"},{"id":"abc","title":"备用夹"}],"favoredWenku":[]}""",
                ),
            )
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """{"items":[{"providerId":"syosetu","novelId":"n1","titleJp":"タイトル","titleZh":"中文名","type":"连载中","total":20,"updateAt":1700000000}],"pageNumber":1}""",
                ),
            )
            // second folder has 2 pages
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """{"items":[{"providerId":"kakuyomu","novelId":"k1","titleJp":"作品B","titleZh":"","type":"連載中","total":10}],"pageNumber":2}""",
                ),
            )
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """{"items":[{"providerId":"syosetu","novelId":"n1","titleJp":"タイトル","titleZh":"中文名","total":20}],"pageNumber":2}""",
                ),
            )

            val repo = CloudShelfRepository(
                noveliaClient = OkHttpClient(),
                wenku8Client = OkHttpClient(),
                noveliaBaseUrl = server.url("/").toString().trimEnd('/'),
            )
            val result = repo.fetchNovelia()
            assertEquals(2, result.entries.size)
            val n1 = result.entries.first { it.summary.key.bookId == "n1" }
            assertEquals("中文名", n1.summary.title)
            assertEquals(listOf("默认收藏夹", "备用夹"), n1.folders)
            val b = result.entries.first { it.summary.key.bookId == "k1" }
            assertEquals("作品B", b.summary.title)
            assertEquals("kakuyomu", b.summary.key.provider)
            server.takeRequest() // favored list
            val page1 = server.takeRequest()
            assertTrue(page1.path.orEmpty().contains("user/favored-web/default"))
            assertEquals(4, server.requestCount)
        }
    }

    @Test
    fun `fetchWenku8 imports bookcase over http with cookie header`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """<wml><card><p><a href="/wap/userinfo.php?id=1">me</a><a href="/wap/logout.php">退出</a></p><a href="articleinfo.php?id=101">A书</a></card></wml>""",
                ),
            )
            val repo = CloudShelfRepository(
                noveliaClient = OkHttpClient(),
                wenku8Client = OkHttpClient(),
                prepareWenku8Cookies = {},
                wenku8BaseUrl = server.url("/").toString().trimEnd('/'),
            )
            val res = repo.fetchWenku8()
            assertEquals(1, res.entries.size)
            assertEquals("101", res.entries.first().summary.key.bookId)
        }
    }
}
