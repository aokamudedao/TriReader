package com.triread.app.data.source

import com.triread.app.data.source.esj.EsjParser
import com.triread.app.data.source.wenku8.Wenku8WapParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceCommentParserTest {
    @Test
    fun esjCommentsAreParsedWithAuthorFloorDateAndBody() {
        val html = """
            <html><body>
            <section class="padding-top-1x comments-section comments-page-1" id="comments">
              <div class="comment" id="comment-66268">
                <div class="comment-body">
                  <div class="comment-header">
                    <span class="comment-title"> ranko963 </span>
                    <span class="comment-meta m-r-10 comment-floor">#1</span>
                    <span class="comment-meta">2020-02-10 23:24</span>
                  </div>
                  <p class="comment-text ">这难道是传说中的 我 打 我 自 己 !？</p>
                </div>
              </div>
              <div class="comment" id="comment-66268"></div>
            </section>
            </body></html>
        """.trimIndent()
        val list = EsjParser.parseComments(html)
        assertEquals(1, list.size)
        assertEquals("ranko963", list[0].author)
        assertEquals("#1", list[0].floor)
        assertEquals("2020-02-10 23:24", list[0].createdAt)
        assertTrue(list[0].content.replace(" ", "").contains("自己"))
    }

    @Test
    fun wenku8ReviewsAndBodyAreParsed() {
        val wml = """
            <?xml version="1.0" encoding="utf-8"?><wml><card title="书评">
            《书名》书评列表<br/>
            <a href="/wap/userinfo.php?id=816085">emondante</a>:
            <a href="/wap/article/reviewshow.php?rid=314054">不说别的，一说到法兰西共和国我就想笑</a>
            [16回复/2026-10-01]<br/><br/>
            <a href="/wap/userinfo.php?id=1000844">e123623</a>:
            <a href="/wap/article/reviewshow.php?rid=313780">我覺得很棒</a>
            [2回复/2026-09-27]<br/>
            到第<input name="page" />页<a href="reviews.php?aid=4220&amp;page=2">2</a>[1/5]<br/>
            <a href="/wap/newmessage.php?tosys=1">联系管理员</a>
            </card></wml>
        """.trimIndent()
        val list = Wenku8WapParser.parseReviews(wml)
        assertEquals(2, list.items.size)
        assertEquals(5, list.totalPages)
        assertEquals("emondante", list.items[0].author)
        assertEquals("314054", list.items[0].reviewId)
        assertEquals(16, list.items[0].replyCount)

        val detailWml = """
            <wml><card>主题：不错的书<br/><br/>
            <a href="/wap/userinfo.php?id=1">作者甲</a>:第一行看法<br />第二行补充<br />[2026-10-01]<br/><br/>
            <a href="/wap/userinfo.php?id=2">读者乙</a>:顶一下<br />[2026-10-02]<br/>
            到第<input />页<br/><a href="/wap/newmessage.php">联系管理员</a></card></wml>
        """.trimIndent()
        val body = Wenku8WapParser.parseReviewBody(detailWml)
        assertTrue(body.contains("第一行看法\n第二行补充"))
        assertTrue(body.contains("【读者乙】顶一下"))
    }
}
