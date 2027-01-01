package com.triread.app.ui.reader

import com.triread.app.domain.model.Block
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeMeasure(
    private val charsPerLine: Int = 10,
    private val lineHeight: Int = 20,
) : TextMeasure {
    override fun measure(text: String, kind: PageTextKind, indentFirstLine: Boolean): MeasuredText {
        val capacityFirst = if (indentFirstLine && kind == PageTextKind.BODY) (charsPerLine - 2).coerceAtLeast(1) else charsPerLine
        var consumed = 0
        val ends = mutableListOf<Int>()
        var first = true
        var guard = 0
        while (consumed < text.length && guard++ < 10_000) {
            val capacity = if (first) capacityFirst else charsPerLine
            consumed = minOf(text.length, consumed + capacity)
            ends.add(consumed)
            first = false
        }
        if (ends.isEmpty()) ends.add(0)
        return object : MeasuredText {
            override val lineCount: Int get() = ends.size
            override fun lineBottom(line: Int): Int = (line + 1) * lineHeight
            override fun lineEnd(line: Int): Int = ends[line]
        }
    }
}

private fun textOf(entries: List<RenderEntry>): String = entries.joinToString("") { entry ->
    val primary = (entry.primary as? Block.Text)?.text.orEmpty()
    val secondary = (entry.secondary as? Block.Text)?.text.orEmpty()
    primary + secondary
}

private fun pagesText(paginated: PaginatedChapter): String = paginated.pages.joinToString("") { page ->
    page.items.joinToString("") { item -> (item as? PageItem.Text)?.text.orEmpty() }
}

class ReaderPaginatorTest {
    @Test
    fun `short paragraph fits one page with indent on first line`() {
        val entries = listOf(RenderEntry(Block.Text("一二三四五六七八九十"))) // 10 chars: indent line holds 8, then 2
        val result = paginateChapter(entries, heightPx = 60, paragraphSpacingPx = 10, measure = FakeMeasure())

        assertEquals(1, result.pages.size)
        val item = result.pages[0].items.single() as PageItem.Text
        assertEquals("一二三四五六七八九十", item.text)
        assertTrue(item.indentFirstLine)
        assertEquals(PageTextKind.BODY, item.kind)
        assertEquals(0, item.entryIndex)
    }

    @Test
    fun `long paragraph splits into pages and keeps continuation unindented`() {
        val text = (1..55).joinToString("") { (it % 10).toString() }
        val entries = listOf(RenderEntry(Block.Text(text)))
        val result = paginateChapter(entries, heightPx = 60, paragraphSpacingPx = 10, measure = FakeMeasure())

        assertTrue(result.pages.size >= 2)
        assertEquals(text, pagesText(result))
        val first = result.pages[0].items.first() as PageItem.Text
        assertTrue(first.indentFirstLine)
        val continuation = result.pages[1].items.first() as PageItem.Text
        assertFalse(continuation.indentFirstLine)
        assertEquals(0, continuation.entryIndex)
        result.pages.forEach { page ->
            page.items.forEach { item ->
                assertEquals(0, (item as PageItem.Text).entryIndex)
            }
        }
    }

    @Test
    fun `paragraph spacing is applied between segments and forces a page break when full`() {
        val entries = listOf(RenderEntry(Block.Text("abc")), RenderEntry(Block.Text("def")))

        val tight = paginateChapter(entries, heightPx = 40, paragraphSpacingPx = 10, measure = FakeMeasure())
        // First paragraph needs 1 line (20px); remaining 20px cannot fit gap(10) + next line(20) -> new page.
        assertEquals(2, tight.pages.size)
        assertEquals(1, tight.pages[0].items.size)
        assertEquals(1, tight.pages[1].items.size)

        val roomy = paginateChapter(entries, heightPx = 60, paragraphSpacingPx = 10, measure = FakeMeasure())
        assertEquals(1, roomy.pages.size)
        assertEquals(2, roomy.pages[0].items.size)
        assertEquals(listOf(0, 1), roomy.pages[0].items.map { it.entryIndex })
    }

    @Test
    fun `images get their own page and split surrounding text`() {
        val entries = listOf(
            RenderEntry(Block.Text("前文")),
            RenderEntry(Block.Image("https://example.com/a.png")),
            RenderEntry(Block.Text("后文")),
        )
        val result = paginateChapter(entries, heightPx = 200, paragraphSpacingPx = 0, measure = FakeMeasure())

        assertEquals(3, result.pages.size)
        assertTrue(result.pages[0].items.single() is PageItem.Text)
        val image = result.pages[1].items.single() as PageItem.Image
        assertEquals("https://example.com/a.png", image.url)
        assertEquals(1, image.entryIndex)
        assertTrue(result.pages[2].items.single() is PageItem.Text)
        assertEquals(1, result.pageForEntry(1))
        assertEquals(2, result.pageForEntry(2))
        assertEquals(0, result.pageForEntry(0))
    }

    @Test
    fun `bilingual translations follow the body with translation style and same entry index`() {
        val entries = listOf(
            RenderEntry(Block.Text("原文一"), secondary = Block.Text("译文一")),
            RenderEntry(Block.Text("原文二")),
        )
        val result = paginateChapter(entries, heightPx = 200, paragraphSpacingPx = 6, measure = FakeMeasure())

        assertEquals(1, result.pages.size)
        val items = result.pages[0].items.map { it as PageItem.Text }
        assertEquals(3, items.size)
        assertEquals(PageTextKind.BODY, items[0].kind)
        assertEquals("原文一", items[0].text)
        assertTrue(items[0].indentFirstLine)
        assertEquals(PageTextKind.TRANSLATION, items[1].kind)
        assertEquals("译文一", items[1].text)
        assertFalse(items[1].indentFirstLine)
        assertEquals(0, items[1].entryIndex)
        assertEquals(PageTextKind.BODY, items[2].kind)
        assertEquals(1, items[2].entryIndex)
    }

    @Test
    fun `empty entries return empty chapter and page lookups stay safe`() {
        val result = paginateChapter(emptyList(), heightPx = 100, paragraphSpacingPx = 0, measure = FakeMeasure())
        assertTrue(result.pages.isEmpty())
        assertEquals(0, result.pageForEntry(0))
    }

    @Test
    fun `tiny page height still makes progress without losing text`() {
        val text = "一二三四五六七八九十十一十二十三"
        val result = paginateChapter(
            listOf(RenderEntry(Block.Text(text))),
            heightPx = 5,
            paragraphSpacingPx = 0,
            measure = FakeMeasure(lineHeight = 20),
        )
        assertTrue(result.pages.isNotEmpty())
        assertEquals(text, pagesText(result))
    }

    @Test
    fun `surrogate pairs are never split across pages`() {
        // 9 ascii + emoji (2 chars) + more: the raw 10-char line boundary falls inside the surrogate pair.
        val text = "abcdefghi\uD83D\uDE00klmnopqrst"
        val result = paginateChapter(
            listOf(RenderEntry(Block.Text(text))),
            heightPx = 20,
            paragraphSpacingPx = 0,
            measure = FakeMeasure(charsPerLine = 10, lineHeight = 20),
        )
        assertTrue(result.pages.size >= 2)
        assertEquals(text, pagesText(result))
        result.pages.forEach { page ->
            val chunk = (page.items.first() as PageItem.Text).text
            assertFalse(
                "chunk must not start with a low surrogate",
                chunk.isNotEmpty() && Character.isLowSurrogate(chunk[0]),
            )
        }
    }
}
