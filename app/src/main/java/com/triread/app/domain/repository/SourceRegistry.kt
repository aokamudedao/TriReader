package com.triread.app.domain.repository

import com.triread.app.domain.model.SourceId
import com.triread.app.domain.source.BookSource
import com.triread.app.domain.source.SourceError

class SourceRegistry(sources: Map<SourceId, BookSource>) {
    private val sources: Map<SourceId, BookSource> = LinkedHashMap(sources)

    operator fun get(id: SourceId): BookSource =
        sources[id] ?: throw SourceError.Unsupported("未注册书源：${id.displayName}")

    val all: List<BookSource> get() = sources.values.toList()
}
