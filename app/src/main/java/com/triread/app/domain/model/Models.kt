package com.triread.app.domain.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class SourceId(val displayName: String) {
    ESJ("ESJ"),
    WENKU8("文库8"),
    NOVELIA("绿站"),
    LEGER("韩轻"),
    LOCAL("本地"),
    PLUGIN("插件"),
}

/** 参与发现页搜索与榜单的远程书源（本地导入文件书源不参与发现页远程拉取）。 */
val DISCOVER_SOURCES: List<SourceId> = listOf(SourceId.ESJ, SourceId.WENKU8, SourceId.NOVELIA, SourceId.LEGER)

/** 拥有账号登录能力的书源（「我的 → 书源账号」展示用，本地书源无需账号）。 */
val ACCOUNT_SOURCES: List<SourceId> = listOf(SourceId.ESJ, SourceId.WENKU8, SourceId.NOVELIA, SourceId.LEGER)

/** 支持远程连接诊断的书源。 */
val REMOTE_DIAGNOSTIC_SOURCES: List<SourceId> = ACCOUNT_SOURCES

/**
 * Stable identity of a book across sources.
 * Canonical forms: esj:{detailId}, wenku8:{bookId}, novelia:{provider}/{novelId}
 */
@Serializable
data class BookKey(
    val source: SourceId,
    val bookId: String,
    val provider: String? = null,
) {
    val canonical: String
        get() = when (source) {
            SourceId.ESJ -> "esj:$bookId"
            SourceId.WENKU8 -> "wenku8:$bookId"
            SourceId.NOVELIA -> "novelia:${provider.orEmpty()}/$bookId"
            SourceId.LEGER -> "leger:$bookId"
            SourceId.LOCAL -> "local:$bookId"
            SourceId.PLUGIN -> "plugin:${provider.orEmpty()}/$bookId"
        }

    companion object {
        fun esj(detailId: String) = BookKey(SourceId.ESJ, detailId)

        fun wenku8(bookId: String) = BookKey(SourceId.WENKU8, bookId)

        fun novelia(provider: String, novelId: String) = BookKey(SourceId.NOVELIA, novelId, provider)

        fun parse(canonical: String): BookKey? {
            val sourcePart = canonical.substringBefore(':', missingDelimiterValue = "")
            val rest = canonical.substringAfter(':', missingDelimiterValue = "")
            if (sourcePart.isEmpty() || rest.isEmpty()) return null
            return when (sourcePart) {
                "esj" -> BookKey.esj(rest)
                "wenku8" -> BookKey.wenku8(rest)
                "novelia" -> {
                    val provider = rest.substringBefore('/', missingDelimiterValue = "")
                    val novelId = rest.substringAfter('/', missingDelimiterValue = "")
                    if (provider.isEmpty() || novelId.isEmpty()) null else BookKey.novelia(provider, novelId)
                }

                "leger" -> BookKey(SourceId.LEGER, rest)
                "local" -> BookKey(SourceId.LOCAL, rest)
                "plugin" -> {
                    val pluginId = rest.substringBefore('/', missingDelimiterValue = "")
                    val innerId = rest.substringAfter('/', missingDelimiterValue = "")
                    if (pluginId.isEmpty() || innerId.isEmpty()) null else BookKey(SourceId.PLUGIN, innerId, pluginId)
                }
                else -> null
            }
        }
    }
}

@Serializable
data class BookSummary(
    val key: BookKey,
    val title: String,
    val author: String = "",
    val coverUrl: String? = null,
    val tags: List<String> = emptyList(),
    val chapterCount: Int? = null,
    val wordCount: Long? = null,
    val translatedCount: Int? = null,
    val updatedAt: Long? = null,
    val isAdult: Boolean = false,
    val statusText: String? = null,
    val latestChapter: String? = null,
    val sourceExtra: Map<String, String> = emptyMap(),
)

@Serializable
data class BookStats(
    val views: Long? = null,
    val favorites: Long? = null,
    val wordCount: Long? = null,
    val chapterCount: Int? = null,
    val updatedAt: Long? = null,
)

@Serializable
data class BookDetail(
    val key: BookKey,
    val title: String,
    val author: String = "",
    val coverUrl: String? = null,
    val description: String = "",
    val tags: List<String> = emptyList(),
    val stats: BookStats = BookStats(),
    val groups: List<ChapterGroup> = emptyList(),
    val sourceUrl: String,
    val isAdult: Boolean = false,
    val availableTranslations: List<TranslationEngine> = emptyList(),
) {
    val chapters: List<ChapterRef> get() = groups.flatMap { it.chapters }
    val chapterCount: Int get() = chapters.size
}

@Serializable
data class ChapterGroup(
    val title: String? = null,
    val chapters: List<ChapterRef> = emptyList(),
)

@Serializable
data class ChapterRef(
    val id: String,
    val title: String,
    val index: Int,
    val groupIndex: Int = 0,
)

@Serializable
sealed interface Block {
    @Serializable
    @SerialName("text")
    data class Text(val text: String) : Block

    @Serializable
    @SerialName("image")
    data class Image(
        val url: String,
        val headers: Map<String, String> = emptyMap(),
    ) : Block
}

@Serializable
enum class TranslationEngine(val label: String) {
    SAKURA("Sakura"),
    GPT("GPT"),
    YOUDAO("有道"),
    BAIDU("百度"),
}

/**
 * For ESJ and Wenku8, original is the chapter body and translations is empty.
 * For Novelia, original is the source-language text and translations holds the engine variants.
 */
@Serializable
data class ChapterDocument(
    val key: BookKey,
    val chapterId: String,
    val title: String,
    val original: List<Block> = emptyList(),
    val translations: Map<TranslationEngine, List<Block>> = emptyMap(),
    val prevId: String? = null,
    val nextId: String? = null,
) {
    val hasTranslation: Boolean get() = translations.values.any { it.isNotEmpty() }

    val defaultEngine: TranslationEngine?
        get() = listOf(
            TranslationEngine.SAKURA,
            TranslationEngine.GPT,
            TranslationEngine.YOUDAO,
            TranslationEngine.BAIDU,
        ).firstOrNull { translations[it].orEmpty().isNotEmpty() }

    val originalTextLength: Int
        get() = original.filterIsInstance<Block.Text>().sumOf { it.text.length }

    val imageCount: Int
        get() = original.count { it is Block.Image }
}

val NOVELIA_ALL_PROVIDERS: List<String> = listOf(
    "kakuyomu",
    "syosetu",
    "novelup",
    "hameln",
    "pixiv",
    "alphapolis",
)

val NOVELIA_PROVIDER_LABELS: Map<String, String> = mapOf(
    "kakuyomu" to "Kakuyomu",
    "syosetu" to "成为小说家吧",
    "novelup" to "Novelup",
    "hameln" to "Hameln",
    "pixiv" to "Pixiv",
    "alphapolis" to "Alphapolis",
)

@Serializable
data class SourceFilters(
    val esjBrowsePath: String = "/list/1/",
    val noveliaProviders: Set<String> = NOVELIA_ALL_PROVIDERS.toSet(),
    val noveliaType: Int = 0,
    val noveliaSort: Int = 0,
    val noveliaTranslate: Int = 0,
)

@Serializable
data class SourcePage(
    val items: List<BookSummary>,
    val page: Int,
    val hasMore: Boolean,
    val totalPages: Int? = null,
)
