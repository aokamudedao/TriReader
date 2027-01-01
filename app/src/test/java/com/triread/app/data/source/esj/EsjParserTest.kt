package com.triread.app.data.source.esj

import com.triread.app.domain.model.Block
import com.triread.app.domain.model.BookKey
import com.triread.app.domain.source.SourceError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EsjParserTest {
    private val base = "https://www.esjzone.one"

    @Test
    fun `parseList extracts cards and adult flag`() {
        val html = """
            <div class="card mb-30" title="安全作品">
              <a class="card-img-tiles" href="/detail/1001.html">
                <div class="main-img"><div class="lazyload" data-src="/cover/1001.jpg"></div></div>
              </a>
              <div class="card-body">
                <h5 class="card-title"><a href="/detail/1001.html">安全作品</a></h5>
                <div class="card-ep mt-2"><a href="https://www.esjzone.one/forum/1001/2001.html">第一章</a></div>
                <div class="card-author"><a href="/tags/作者甲/">作者甲</a></div>
                <div class="card-other"><div class="column"><i class="icon-file-text"></i>12,345</div></div>
                <div class="card-other"><div class="column"><i class="icon-eye"></i> 88</div></div>
              </div>
            </div>
            <div class="card mb-30" title="成人作品">
              <div class="product-badge top">18+</div>
              <a class="card-img-tiles" href="/detail/1002.html">
                <div class="main-img"><div class="lazyload" data-src="/assets/img/empty.jpg"></div></div>
              </a>
              <div class="card-body">
                <h5 class="card-title"><a href="/detail/1002.html">成人作品</a></h5>
                <div class="card-author"><a href="/tags/作者乙/">作者乙</a></div>
              </div>
            </div>
        """.trimIndent()

        val items = EsjParser.parseList(html, base)

        assertEquals(2, items.size)
        val first = items[0]
        assertEquals(BookKey.esj("1001"), first.key)
        assertEquals("安全作品", first.title)
        assertEquals("作者甲", first.author)
        assertEquals("https://www.esjzone.one/cover/1001.jpg", first.coverUrl)
        assertEquals(12345L, first.wordCount)
        assertEquals("第一章", first.latestChapter)
        assertFalse(first.isAdult)

        val second = items[1]
        assertEquals(BookKey.esj("1002"), second.key)
        assertTrue(second.isAdult)
        assertNull(second.coverUrl)
    }

    @Test
    fun `parseDetail extracts metadata groups and chapters`() {
        val html = """
            <html><head><title>作品名 - 第九话 - ESJ Zone</title></head><body>
            <div class="product-gallery"><a href="/cover/orig.jpg"><img src="/cover/900.jpg"></a></div>
            <div class="col-md-9 book-detail">
              <label><span id="vtimes">30,415</span></label>
              <label><span id="favorite">362</span></label>
              <label><span id="txt">757,752</span></label>
              <h2>作品名</h2>
              <ul class="list-unstyled mb-2 book-detail">
                <li><strong>類型:</strong> 原創</li>
                <li><strong>作者:</strong> <a href="/tags/作者/">作者</a></li>
                <li><strong>更新日期:</strong> 2026-12-31</li>
              </ul>
            </div>
            <section class="widget widget-tags"><a class="tag" href="/tags/魔法/">魔法</a><a class="tag" href="/tags/日常/">日常</a></section>
            <div class="description"><p>第一段简介</p><p>第二段简介</p></div>
            <div id="chapterList">
              <a href="https://www.esjzone.one/forum/900/8001.html" data-title="人物插图"><p>人物插图</p></a>
              <details><summary>第一卷</summary>
                <a href="https://www.esjzone.cc/forum/900/8002.html" data-title="第一章 开始"><p>第一章 开始</p></a>
                <a href="/forum/900/8003.html" data-title="第二章 继续"><p>第二章 继续</p></a>
              </details>
              <details><summary>第二卷</summary>
                <a href="/forum/900/8004.html" data-title="第三章 结束"><p>第三章 结束</p></a>
              </details>
            </div>
            </body></html>
        """.trimIndent()

        val detail = EsjParser.parseDetail(html, base, "900")

        assertEquals("作品名", detail.title)
        assertEquals("作者", detail.author)
        assertEquals("https://www.esjzone.one/cover/900.jpg", detail.coverUrl)
        assertEquals("第一段简介\n\n第二段简介", detail.description)
        assertEquals(listOf("魔法", "日常"), detail.tags)
        assertEquals(30415L, detail.stats.views)
        assertEquals(362L, detail.stats.favorites)
        assertEquals(757752L, detail.stats.wordCount)
        assertEquals(4, detail.stats.chapterCount)
        assertFalse(detail.isAdult)
        assertEquals("https://www.esjzone.one/detail/900.html", detail.sourceUrl)

        assertEquals(3, detail.groups.size)
        assertNull(detail.groups[0].title)
        assertEquals(listOf("人物插图"), detail.groups[0].chapters.map { it.title })
        assertEquals("第一卷", detail.groups[1].title)
        assertEquals(listOf("8002", "8003"), detail.groups[1].chapters.map { it.id })
        assertEquals(listOf(1, 2), detail.groups[1].chapters.map { it.index })
        assertEquals(listOf(1, 1), detail.groups[1].chapters.map { it.groupIndex })
        assertEquals("第二卷", detail.groups[2].title)
        assertEquals(3, detail.groups[2].chapters.single().index)
        assertEquals(2, detail.groups[2].chapters.single().groupIndex)
    }

    @Test
    fun `parseDetail maps forum fallback page to NotFound`() {
        val fallback = """<html><head><title>論壇 - ESJ Zone</title></head><body><div class="forum-home">forum</div></body></html>"""
        val error = runCatching { EsjParser.parseDetail(fallback, base, "404404") }.exceptionOrNull()
        assertTrue(error is SourceError.NotFound)
    }

    @Test
    fun `parseDetail marks R18 from tags`() {
        val html = """
            <div class="col-md-9 book-detail"><h2>书</h2><ul class="list-unstyled"><li>作者: 甲</li></ul></div>
            <section class="widget widget-tags"><a class="tag">R18</a></section>
            <div id="chapterList"><a href="/forum/1/2.html" data-title="章">章</a></div>
        """.trimIndent()
        val detail = EsjParser.parseDetail(html, base, "1")
        assertTrue(detail.isAdult)
        assertEquals("甲", detail.author)
    }

    @Test
    fun `parseChapter splits breaks strips zero width and keeps images`() {
        val html = """
            <html><head><title>作品 - 第一章 - ESJ Zone</title></head><body>
            <div class="single-post-meta"><h2>第一章 开始</h2></div>
            <div class="forum-content mt-3">
              <p>第一行<br>第二行</p>
              <p><br></p>
              <p>有零宽字符&#8203;的段落</p>
              <p><img src="/img/ill.jpg" alt="插图"></p>
            </div>
            </body></html>
        """.trimIndent()

        val doc = EsjParser.parseChapter(html, "$base/forum/900/8002.html", BookKey.esj("900"), "8002")

        assertEquals("第一章 开始", doc.title)
        assertEquals("8002", doc.chapterId)
        val texts = doc.original.filterIsInstance<Block.Text>().map { it.text }
        assertEquals(listOf("第一行", "第二行", "有零宽字符的段落"), texts)
        val image = doc.original.filterIsInstance<Block.Image>().single()
        assertEquals("https://www.esjzone.one/img/ill.jpg", image.url)
        assertEquals("$base/forum/900/8002.html", image.headers["Referer"])
    }

    @Test
    fun `parseChapter assigns proper referer per image host`() {
        val html = """
            <html><body>
            <div class="forum-content">
              <p><img src="https://imgur.la/images/2026/10/09/work-1.md.png"></p>
              <p><img src="https://i.pximg.net/img-original/img/2026/01/01/img-p0.png"></p>
              <p><img src="/assets/self.png"></p>
            </div>
            </body></html>
        """.trimIndent()
        val doc = EsjParser.parseChapter(html, "$base/forum/1791517117/595474.html", BookKey.esj("1791517117"), "595474")
        val imgs = doc.original.filterIsInstance<Block.Image>()
        assertEquals(3, imgs.size)
        // imgur.la rejects esjzone referer with 403; must send no referer
        assertTrue(imgs[0].headers.isEmpty())
        // pixiv requires pixiv referer
        assertEquals("https://www.pixiv.net/", imgs[1].headers["Referer"])
        // own domain keeps chapter referer
        assertEquals("$base/forum/1791517117/595474.html", imgs[2].headers["Referer"])
    }

    @Test
    fun `parseChapter reports permission page`() {
        val html = "<html><body><div class='alert'>權限不足，請先登入</div></body></html>"
        val error = runCatching {
            EsjParser.parseChapter(html, "$base/forum/1/2.html", BookKey.esj("1"), "2")
        }.exceptionOrNull()
        assertTrue(error is SourceError.PermissionDenied)
    }
}
