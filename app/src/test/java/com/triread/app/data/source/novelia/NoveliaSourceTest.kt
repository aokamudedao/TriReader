package com.triread.app.data.source.novelia

import com.triread.app.data.network.RateLimiter
import com.triread.app.domain.model.Block
import com.triread.app.domain.model.BookKey
import com.triread.app.domain.model.SourceFilters
import com.triread.app.domain.model.TranslationEngine
import com.triread.app.domain.source.SourceError
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NoveliaSourceTest {

    @Test
    fun `list detail chapter mapping and query parameters`() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val source = NoveliaSource(
                client = OkHttpClient.Builder().build(),
                baseUrl = server.url("/api/").toString(),
                rateLimiter = RateLimiter(0L),
            )

            server.enqueue(
                jsonResponse(
                    """
                    {"pageNumber":3,"items":[
                      {"providerId":"syosetu","novelId":"n1","titleJp":"原名","titleZh":"中文名","type":"連載中",
                       "keywords":["異世界","魔法"],"total":320,"jp":320,"gpt":318,"sakura":10,"youdao":2,
                       "updateAt":1767196800000,"unknownField":"ignored"},
                      {"providerId":"kakuyomu","novelId":"k2","titleJp":"カタカナ作品","titleZh":null,"keywords":null,
                       "total":5,"gpt":null,"extra":null}
                    ]}
                    """.trimIndent(),
                ),
            )
            val page = source.browse(
                page = 0,
                filters = SourceFilters(
                    noveliaProviders = setOf("syosetu", "kakuyomu"),
                    noveliaType = 2,
                    noveliaSort = 1,
                    noveliaTranslate = 1,
                ),
            )
            val listRequest = server.takeRequest()
            assertEquals("/api/novel", listRequest.requestUrl!!.encodedPath)
            val params = listRequest.requestUrl!!.queryParameterNames.associateWith { listRequest.requestUrl!!.queryParameter(it) }
            assertEquals("0", params["page"])
            assertEquals("20", params["pageSize"])
            assertEquals("", params["query"])
            assertEquals("syosetu,kakuyomu", params["provider"])
            assertEquals("2", params["type"])
            assertEquals("1", params["level"])
            assertEquals("1", params["translate"])
            assertEquals("1", params["sort"])

            assertEquals(2, page.items.size)
            assertEquals(3, page.totalPages)
            assertTrue(page.hasMore)
            val first = page.items[0]
            assertEquals(BookKey.novelia("syosetu", "n1"), first.key)
            assertEquals("中文名", first.title)
            assertEquals(listOf("異世界", "魔法"), first.tags)
            assertEquals(320, first.chapterCount)
            assertEquals(318, first.translatedCount)
            assertEquals("連載中", first.statusText)
            val second = page.items[1]
            assertEquals("カタカナ作品", second.title)
            assertTrue(second.tags.isEmpty())
            assertEquals(0, second.translatedCount)

            server.enqueue(
                jsonResponse(
                    """
                    {"titleJp":"原名","titleZh":"中文名","authors":[{"name":"作者A"},{"name":"作者B"}],
                     "keywords":["異世界"],"totalCharacters":123456,"introductionZh":"中文简介","introductionJp":"原文简介",
                     "toc":[
                       {"titleJp":"第一卷","chapterId":null},
                       {"titleJp":"第一章","titleZh":"第一章 中文","chapterId":"c1"},
                       {"titleJp":"第二章","chapterId":"c2"},
                       {"titleJp":"第二卷","chapterId":null},
                       {"titleJp":"第三章","chapterId":"c3"}
                     ],
                     "jp":3,"sakura":3,"gpt":2,"youdao":0,"visited":500,"updateAt":1767196800000,"wenkuId":null,"newField":1}
                    """.trimIndent(),
                ),
            )
            val key = BookKey.novelia("syosetu", "n1")
            val detail = source.detail(key)
            val detailRequest = server.takeRequest()
            assertEquals("/api/novel/syosetu/n1", detailRequest.requestUrl!!.encodedPath)

            assertEquals("中文名", detail.title)
            assertEquals("作者A / 作者B", detail.author)
            assertEquals("中文简介", detail.description)
            assertEquals(listOf("異世界"), detail.tags)
            assertEquals(500L, detail.stats.views)
            assertEquals(123456L, detail.stats.wordCount)
            assertEquals(3, detail.chapterCount)
            assertEquals(listOf("第一卷", "第二卷"), detail.groups.map { it.title })
            assertEquals(listOf("c1", "c2"), detail.groups[0].chapters.map { it.id })
            assertEquals(listOf("c3"), detail.groups[1].chapters.map { it.id })
            assertEquals(listOf(0, 0, 1), detail.chapters.map { it.groupIndex })
            assertEquals(listOf(0, 1, 2), detail.chapters.map { it.index })
            assertEquals(listOf(TranslationEngine.SAKURA, TranslationEngine.GPT), detail.availableTranslations)
            assertEquals("https://n.novelia.cc/novel/syosetu/n1", detail.sourceUrl)

            server.enqueue(
                jsonResponse(
                    """
                    {"titleJp":"第一章","titleZh":"第一章 中文","prevId":null,"nextId":"c2",
                     "paragraphs":["原文一","<图片>https://img.test/a.jpg","原文二"],
                     "sakuraParagraphs":["樱译一","<图片>https://img.test/a.jpg","樱译二"],
                     "gptParagraphs":["GPT一","<图片>https://img.test/a.jpg","GPT二"],
                     "youdaoParagraphs":null}
                    """.trimIndent(),
                ),
            )
            val chapter = source.chapter(key, "c1")
            val chapterRequest = server.takeRequest()
            assertEquals("/api/novel/syosetu/n1/chapter/c1", chapterRequest.requestUrl!!.encodedPath)

            assertEquals("第一章 中文", chapter.title)
            assertNull(chapter.prevId)
            assertEquals("c2", chapter.nextId)
            assertEquals(3, chapter.original.size)
            assertEquals("原文一", (chapter.original[0] as Block.Text).text)
            assertEquals("https://img.test/a.jpg", (chapter.original[1] as Block.Image).url)
            assertEquals("原文二", (chapter.original[2] as Block.Text).text)
            assertEquals(setOf(TranslationEngine.SAKURA, TranslationEngine.GPT), chapter.translations.keys)
            assertEquals(TranslationEngine.SAKURA, chapter.defaultEngine)
            assertTrue(chapter.hasTranslation)
            assertFalse(TranslationEngine.YOUDAO in chapter.translations)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `http errors map to domain errors`() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val source = NoveliaSource(
                client = OkHttpClient.Builder().build(),
                baseUrl = server.url("/api/").toString(),
                rateLimiter = RateLimiter(0L),
            )
            val key = BookKey.novelia("syosetu", "n1")

            server.enqueue(MockResponse().setResponseCode(429))
            val rateLimited = runCatching { source.search("x", 0, SourceFilters()) }.exceptionOrNull()
            assertTrue(rateLimited is SourceError.RateLimited)

            server.enqueue(MockResponse().setResponseCode(404))
            val notFound = runCatching { source.detail(key) }.exceptionOrNull()
            assertTrue(notFound is SourceError.NotFound)

            server.enqueue(MockResponse().setResponseCode(503))
            val remote = runCatching { source.detail(key) }.exceptionOrNull()
            assertTrue(remote is SourceError.Remote && remote.code == 503)

            server.enqueue(jsonResponse("""{"pageNumber":1,"items":[{"providerId":"syosetu","novelId":"n1"}]}"""))
            val page = source.browse(0, SourceFilters())
            assertEquals(1, page.items.size)
            assertFalse(page.hasMore)
            assertEquals(1, page.totalPages)
        } finally {
            server.shutdown()
        }
    }

    private fun jsonResponse(body: String): MockResponse = MockResponse()
        .setResponseCode(200)
        .setHeader("Content-Type", "application/json; charset=utf-8")
        .setBody(body)
}
