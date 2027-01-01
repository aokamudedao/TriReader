package com.triread.app.ui.reader

import com.triread.app.domain.model.Block
import com.triread.app.domain.model.ChapterDocument
import com.triread.app.domain.model.ReaderSettings
import com.triread.app.domain.model.TranslationEngine
import com.triread.app.domain.model.TranslationMode

/** One rendered paragraph (or image) in the reader; secondary holds the translated paragraph in bilingual mode. */
data class RenderEntry(val primary: Block, val secondary: Block? = null)

fun buildRenderEntries(
    doc: ChapterDocument,
    settings: ReaderSettings,
    engines: List<TranslationEngine>,
): List<RenderEntry> {
    if (engines.isEmpty()) return doc.original.map { RenderEntry(it) }
    val engine = effectiveEngine(settings, engines) ?: return doc.original.map { RenderEntry(it) }
    val translated = doc.translations[engine].orEmpty()
    return when (settings.translationMode) {
        TranslationMode.ORIGINAL -> doc.original.map { RenderEntry(it) }

        TranslationMode.TRANSLATION -> doc.original.mapIndexed { index, original ->
            val t = translated.getOrNull(index) as? Block.Text
            if (original is Block.Text && t != null) RenderEntry(t) else RenderEntry(original)
        }

        TranslationMode.BILINGUAL -> doc.original.mapIndexed { index, original ->
            val t = translated.getOrNull(index) as? Block.Text
            if (original is Block.Text && t != null) RenderEntry(original, t) else RenderEntry(original)
        }
    }
}
