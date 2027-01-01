package com.triread.app.ui.reader

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.sp
import com.triread.app.domain.model.Block
import com.triread.app.domain.model.ReaderSettings
import kotlin.math.roundToInt

enum class PageTextKind { BODY, TRANSLATION }

sealed interface PageItem {
    val entryIndex: Int

    data class Text(
        val text: String,
        val kind: PageTextKind,
        val indentFirstLine: Boolean,
        override val entryIndex: Int,
    ) : PageItem

    data class Image(
        val url: String,
        override val entryIndex: Int,
        val headers: Map<String, String> = emptyMap(),
    ) : PageItem
}

data class ReaderPage(val items: List<PageItem>)

data class PaginatedChapter(val pages: List<ReaderPage>) {
    /** First page showing the given render-entry index (or the last page when out of range). */
    fun pageForEntry(entryIndex: Int): Int {
        if (pages.isEmpty()) return 0
        val index = pages.indexOfFirst { page -> page.items.any { it.entryIndex >= entryIndex } }
        return if (index >= 0) index else pages.lastIndex
    }
}

interface MeasuredText {
    val lineCount: Int
    fun lineBottom(line: Int): Int
    fun lineEnd(line: Int): Int
}

fun interface TextMeasure {
    fun measure(text: String, kind: PageTextKind, indentFirstLine: Boolean): MeasuredText
}

/**
 * Splits rendered entries (including optional bilingual translations) into fixed-height pages.
 * Pure logic: line metrics come from [TextMeasure] so it can be unit tested on the JVM.
 */
fun paginateChapter(
    entries: List<RenderEntry>,
    heightPx: Int,
    paragraphSpacingPx: Int,
    measure: TextMeasure,
): PaginatedChapter {
    if (entries.isEmpty()) return PaginatedChapter(emptyList())
    val safeHeight = heightPx.coerceAtLeast(40)
    val pages = mutableListOf<ReaderPage>()
    var current = mutableListOf<PageItem>()
    var remaining = safeHeight

    fun flushPage() {
        if (current.isNotEmpty()) {
            pages.add(ReaderPage(current.toList()))
            current = mutableListOf()
        }
        remaining = safeHeight
    }

    fun appendText(text: String, kind: PageTextKind, indent: Boolean, entryIndex: Int) {
        var rest = text
        var first = true
        var guard = 0
        while (rest.isNotEmpty() && guard++ < 10_000) {
            val useIndent = indent && first
            val measured = measure.measure(rest, kind, useIndent)
            val gap = if (current.isNotEmpty()) paragraphSpacingPx else 0
            val available = remaining - gap
            var fitLines = 0
            for (line in 0 until measured.lineCount) {
                if (measured.lineBottom(line) <= available) fitLines = line + 1 else break
            }
            if (fitLines == 0) {
                if (current.isNotEmpty()) {
                    flushPage()
                    continue
                }
                fitLines = 1 // page shorter than one line: force progress
            }
            val fitLineIndex = (fitLines - 1).coerceIn(0, measured.lineCount - 1)
            val rawEnd = if (fitLines >= measured.lineCount) rest.length else measured.lineEnd(fitLineIndex)
            val end = adjustSplit(rest, rawEnd.coerceIn(1, rest.length))
            val chunk = rest.substring(0, end)
            val usedHeight = measured.lineBottom(fitLineIndex).coerceAtLeast(0)
            current.add(PageItem.Text(chunk, kind, useIndent, entryIndex))
            if (end >= rest.length) {
                remaining = (available - usedHeight).coerceAtLeast(0)
                rest = ""
            } else {
                rest = rest.substring(end)
                flushPage()
            }
            first = false
        }
    }

    entries.forEachIndexed { index, entry ->
        when (val primary = entry.primary) {
            is Block.Text -> {
                if (primary.text.isNotEmpty()) {
                    appendText(primary.text, PageTextKind.BODY, indent = true, entryIndex = index)
                }
                val secondary = entry.secondary
                if (secondary is Block.Text && secondary.text.isNotEmpty()) {
                    appendText(secondary.text, PageTextKind.TRANSLATION, indent = false, entryIndex = index)
                }
            }

            is Block.Image -> {
                if (current.isNotEmpty()) flushPage()
                current.add(PageItem.Image(primary.url, index, primary.headers))
                flushPage()
            }
        }
    }
    flushPage()
    if (pages.isEmpty()) pages.add(ReaderPage(emptyList()))
    return PaginatedChapter(pages)
}

private fun adjustSplit(text: String, end: Int): Int {
    if (end <= 0 || end >= text.length) return end.coerceIn(1, text.length)
    var candidate = end
    if (Character.isHighSurrogate(text[candidate - 1]) && Character.isLowSurrogate(text[candidate])) {
        candidate -= 1
    }
    return candidate.coerceAtLeast(1)
}

@Composable
fun rememberTextMeasure(widthPx: Int, settings: ReaderSettings): TextMeasure {
    val textMeasurer = rememberTextMeasurer()
    val bodySize = settings.fontSizeSp
    val transSize = (bodySize * 0.92f).coerceAtLeast(11f)
    return remember(textMeasurer, widthPx, bodySize, settings.lineHeight) {
        val bodyBase = TextStyle(
            fontSize = bodySize.sp,
            lineHeight = (bodySize * settings.lineHeight).sp,
            letterSpacing = 0.2.sp,
        )
        val transBase = TextStyle(
            fontSize = transSize.sp,
            lineHeight = (transSize * settings.lineHeight).sp,
            letterSpacing = 0.2.sp,
        )
        TextMeasure { text, kind, indentFirstLine ->
            val base = if (kind == PageTextKind.BODY) bodyBase else transBase
            val style = base.copy(
                textIndent = if (kind == PageTextKind.BODY && indentFirstLine) {
                    TextIndent(firstLine = (bodySize * 2).sp)
                } else {
                    TextIndent.None
                },
            )
            val layout = textMeasurer.measure(
                text = AnnotatedString(text),
                style = style,
                constraints = Constraints(maxWidth = widthPx.coerceAtLeast(1)),
            )
            object : MeasuredText {
                override val lineCount: Int get() = layout.lineCount
                override fun lineBottom(line: Int): Int = layout.getLineBottom(line).roundToInt()
                override fun lineEnd(line: Int): Int = layout.getLineEnd(line, visibleEnd = false)
            }
        }
    }
}
