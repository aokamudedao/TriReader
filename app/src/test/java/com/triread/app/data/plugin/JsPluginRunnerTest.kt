package com.triread.app.data.plugin

import com.triread.app.data.source.plugin.PluginDataMapper
import com.triread.app.domain.model.BookKey
import com.triread.app.domain.model.SourceId
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mozilla.javascript.NativeObject

class JsPluginRunnerTest {
    private val fakeBridge = object : PluginBridge {
        override fun httpGet(url: String, headers: String?): NativeObject {
            val o = NativeObject()
            o.put("code", o, 200)
            val body = if (url.contains("api")) """{"books":[{"id":"b9","title":"接口书"}]}""" else "<html><div class='item'>HTML书名</div></html>"
            o.put("body", o, body)
            o.put("ok", o, true)
            return o
        }
        override fun httpPost(url: String, body: String, headers: String?): NativeObject = httpGet(url, headers)
        override fun writeLog(message: String) {}
    }

    private fun demoScript(): String {
        val c1 = File("src/main/assets/plugins/demo_source.js")
        val f = if (c1.exists()) c1 else File("app/src/main/assets/plugins/demo_source.js")
        return f.readText(Charsets.UTF_8)
    }

    @Test
    fun demoPluginCoversAllBookAndCommentInterfaces() {
        val script = demoScript()
        val manifest = JsPluginRunner.parseManifest(script, fakeBridge)
        assertEquals("demo_offline", manifest.id)
        assertTrue(manifest.canComments)
        assertTrue(manifest.canPostComment)

        val runner = JsPluginRunner(script, fakeBridge)
        // 搜索与列表映射 + canonical BookKey 双向解析
        val items = PluginDataMapper.toSummaries(runner.rawSearch("星际", 0), manifest.id, 0)
        assertEquals(1, items.size)
        val key = items[0].key
        assertEquals(SourceId.PLUGIN, key.source)
        assertEquals("demo_offline", key.provider)
        val parsed = BookKey.parse(key.canonical)
        assertNotNull(parsed)
        assertEquals(key.canonical, parsed!!.canonical)

        // 详情与目录
        val detail = PluginDataMapper.toDetail(runner.rawDetail(key.bookId), key)
        assertEquals(3, detail.chapters.size)
        assertEquals("c1", detail.chapters[0].id)

        // 正文与前后章链
        val ch = PluginDataMapper.toChapter(runner.rawChapter(key.bookId, "c1"), key, "c1")
        assertTrue(ch.original.isNotEmpty())
        assertEquals("c2", ch.nextId)

        // 评论与展开/发表
        val comments = PluginDataMapper.toComments(runner.rawComments(key.bookId, "c1", 0), 0)
        assertEquals(2, comments.items.size)
        assertTrue(runner.rawPostComment(key.bookId, "c1", "测试评论", ""))
    }

    @Test
    fun httpBridgeAndHtmlFacadeAreUsableFromJs() {
        val script = """
            var plugin = { id: "http_demo", name: "HTTP示例", version: "1.0.0" };
            function search(q, page) {
                var r = http.get("https://example.com/api?q=" + util.urlEncode(q));
                var data = JSON.parse(r.body);
                var arr = [];
                for (var i = 0; i < data.books.length; i++) {
                    arr.push({ bookId: data.books[i].id, title: data.books[i].title });
                }
                var htmlTitles = html.allText("<div class='item'>网页标题</div>", "div.item");
                arr.push({ bookId: "h1", title: htmlTitles[0] });
                return { items: arr, hasMore: false };
            }
        """.trimIndent()
        val runner = JsPluginRunner(script, fakeBridge)
        val list = PluginDataMapper.toSummaries(runner.rawSearch("测试", 0), "http_demo", 0)
        assertEquals(2, list.size)
        assertEquals("接口书", list[0].title)
        assertEquals("网页标题", list[1].title)
    }

    @Test
    fun infiniteLoopIsStoppedByTimeoutGuard() {
        val script = """
            var plugin = { id: "loop_demo", name: "循环测试", version: "1.0.0" };
            function search(q, p) { while (true) { var x = 1 + 1; } }
        """.trimIndent()
        val runner = JsPluginRunner(script, fakeBridge, timeoutMs = 400L)
        val start = System.currentTimeMillis()
        val threw = runCatching { runner.rawSearch("x", 0) }.isFailure
        val elapsed = System.currentTimeMillis() - start
        assertTrue("死循环插件应被超时保护终止", threw)
        assertTrue("超时应在合理时间内触发: ${elapsed}ms", elapsed < 3000L)
    }

    @Test
    fun invalidManifestRejectedWithoutCrashing() {
        val bad = """var plugin = { id: "INVALID ID", name: "" };"""
        val ok = runCatching { JsPluginRunner.parseManifest(bad, fakeBridge) }.isFailure
        assertTrue(ok)
    }
}
