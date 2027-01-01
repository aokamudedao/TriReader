package com.triread.app.data.source.novelia

import kotlinx.serialization.Serializable

@Serializable
data class NoveliaPageDto<T>(
    val pageNumber: Int = 1,
    val items: List<T> = emptyList(),
)

@Serializable
data class NoveliaAuthorDto(
    val name: String = "",
    val link: String? = null,
)

@Serializable
data class NovelOutlineDto(
    val providerId: String = "",
    val novelId: String = "",
    val titleJp: String = "",
    val titleZh: String? = null,
    val type: String = "",
    val attentions: List<String> = emptyList(),
    val keywords: List<String> = emptyList(),
    val total: Int = 0,
    val jp: Int = 0,
    val baidu: Int = 0,
    val youdao: Int = 0,
    val gpt: Int = 0,
    val sakura: Int = 0,
    val updateAt: Long? = null,
)

@Serializable
data class TocItemDto(
    val titleJp: String = "",
    val titleZh: String? = null,
    val chapterId: String? = null,
    val createAt: Long? = null,
    val depth: Int = 0,
)

@Serializable
data class WebDetailDto(
    val wenkuId: String? = null,
    val titleJp: String = "",
    val titleZh: String? = null,
    val authors: List<NoveliaAuthorDto> = emptyList(),
    val type: String = "",
    val attentions: List<String> = emptyList(),
    val keywords: List<String> = emptyList(),
    val points: Long? = null,
    val totalCharacters: Long? = null,
    val introductionJp: String = "",
    val introductionZh: String? = null,
    val toc: List<TocItemDto> = emptyList(),
    val visited: Long = 0,
    val syncAt: Long = 0,
    val favored: String? = null,
    val lastReadChapterId: String? = null,
    val jp: Int = 0,
    val baidu: Int = 0,
    val youdao: Int = 0,
    val gpt: Int = 0,
    val sakura: Int = 0,
    val updateAt: Long? = null,
)

@Serializable
data class ChapterDto(
    val titleJp: String = "",
    val titleZh: String? = null,
    val novelTitleJp: String? = null,
    val novelTitleZh: String? = null,
    val prevId: String? = null,
    val nextId: String? = null,
    val paragraphs: List<String> = emptyList(),
    val baiduParagraphs: List<String>? = null,
    val youdaoParagraphs: List<String>? = null,
    val gptParagraphs: List<String>? = null,
    val sakuraParagraphs: List<String>? = null,
)
