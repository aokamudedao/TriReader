package com.triread.app.domain.model

import kotlinx.serialization.Serializable

enum class AppTheme(val label: String) {
    WARM("乳白"),
    DARK("夜间"),
    BLACK("纯黑"),
    EINK("墨水屏"),
}

enum class ReaderTheme(val label: String) {
    WARM("乳白"),
    EYE("护眼"),
    NIGHT("夜间"),
    BLACK("纯黑"),
    EINK("墨水屏"),
}

enum class TranslationMode(val label: String) {
    TRANSLATION("译文"),
    ORIGINAL("原文"),
    BILINGUAL("双语"),
}

enum class PageMode(val label: String) {
    PAGED("左右翻页"),
    SCROLL("上下滚动"),
}

/** 左右分页模式下的翻页过渡效果（上下滚动模式忽略）。 */
enum class PageTurnAnimation(val label: String) {
    SLIDE("平移滑动"),
    COVER("覆盖叠放"),
    DEPTH("景深缩放"),
    FADE("淡入淡出"),
    NONE("无动画"),
}

/** 性能预设：一键切换界面特效、纹理缓存与封面解码精度等组合。 */
enum class PerfPreset(val label: String, val description: String) {
    SMOOTH("流畅优先", "关闭玻璃特效与过渡动画，缩小封面解码尺寸，切换与滑动最跟手"),
    BALANCED("均衡推荐", "保留玻璃质感与标签常驻，兼顾顺滑观感与内存占用"),
    HD("画质优先", "高清封面解码与更大的 3D 书脊纹理缓存，适合高配置设备"),
}

/** 供界面组件直接读取的性能运行参数（由 ReaderSettings 推导并注入）。 */
data class PerfRuntimeConfig(
    val keepAliveTabs: Boolean = true,
    val coverSizePx: Int = 320,
    val shelfCacheMb: Int = 64,
    val quickTabFade: Boolean = true,
) {
    companion object {
        fun from(settings: ReaderSettings): PerfRuntimeConfig = PerfRuntimeConfig(
            keepAliveTabs = settings.keepAliveTabs,
            coverSizePx = settings.coverSizePx,
            shelfCacheMb = settings.shelfCacheMb,
            quickTabFade = settings.navTransition != NavTransitionMode.NONE,
        )
    }
}

/** 将性能预设映射为一组完整的 ReaderSettings 参数（纯函数，便于测试）。 */
fun applyPerfPreset(settings: ReaderSettings, preset: PerfPreset): ReaderSettings = when (preset) {
    PerfPreset.SMOOTH -> settings.copy(
        perfPreset = preset,
        glassEffect = false,
        navTransition = NavTransitionMode.NONE,
        keepAliveTabs = true,
        coverSizePx = 200,
        shelfCacheMb = 24,
    )
    PerfPreset.BALANCED -> settings.copy(
        perfPreset = preset,
        glassEffect = false,
        navTransition = NavTransitionMode.SLIDE,
        keepAliveTabs = true,
        coverSizePx = 320,
        shelfCacheMb = 64,
    )
    PerfPreset.HD -> settings.copy(
        perfPreset = preset,
        glassEffect = false,
        navTransition = NavTransitionMode.SLIDE,
        keepAliveTabs = true,
        coverSizePx = 480,
        shelfCacheMb = 96,
    )
}

/** App 页面切换动画；SLIDE 为无透明度闪烁的轻位移推入，切换干脆。 */
enum class NavTransitionMode(val label: String, val description: String) {
    SLIDE("轻推滑动", "页面短距横向推入，无白屏渐隐，干脆顺滑"),
    FADE("轻微淡入", "仅极短轻微淡入，不做全黑/全白闪屏"),
    NONE("无动画", "瞬时切换，最省电零延迟"),
}

/** Global reader + content preferences persisted in DataStore. */
data class ReaderSettings(
    val theme: ReaderTheme = ReaderTheme.WARM,
    val fontSizeSp: Float = 18f,
    val lineHeight: Float = 1.75f,
    val paragraphSpacingDp: Float = 10f,
    val pageMarginDp: Float = 20f,
    val firstLineIndent: Boolean = true,
    val translationMode: TranslationMode = TranslationMode.TRANSLATION,
    val translationEngine: TranslationEngine? = null,
    val hideAdult: Boolean = true,
    val pageMode: PageMode = PageMode.PAGED,
    val appTheme: AppTheme = AppTheme.WARM,
    val glassEffect: Boolean = true,
    val pageTurnAnimation: PageTurnAnimation = PageTurnAnimation.SLIDE,
    val navTransition: NavTransitionMode = NavTransitionMode.SLIDE,
    val perfPreset: PerfPreset = PerfPreset.BALANCED,
    val keepAliveTabs: Boolean = true,
    val coverSizePx: Int = 320,
    val shelfCacheMb: Int = 64,
    val prefetchNextChapter: Boolean = true,
    val prefetchCount: Int = 3,
) {
    companion object {
        val COVER_SIZE_OPTIONS = listOf(200, 320, 480)
        val SHELF_CACHE_MB_OPTIONS = listOf(24, 48, 96)
        const val MIN_FONT_SP = 12f
        const val MAX_FONT_SP = 32f
        const val MIN_LINE_HEIGHT = 1.2f
        const val MAX_LINE_HEIGHT = 2.4f
        const val MIN_PARAGRAPH_SPACING = 0f
        const val MAX_PARAGRAPH_SPACING = 28f
        const val MIN_MARGIN = 8f
        const val MAX_MARGIN = 44f
    }
}

data class ShelfBook(
    val key: BookKey,
    val title: String,
    val author: String,
    val coverUrl: String?,
    val chapterCount: Int?,
    val addedAt: Long,
    val lastReadAt: Long?,
    val lastChapterId: String?,
    val lastChapterTitle: String?,
    val lastChapterIndex: Int,
    val lastBlockIndex: Int,
) {
    val canonical: String get() = key.canonical
    val hasProgress: Boolean get() = lastChapterId != null

    val progress: Float?
        get() {
            if (lastChapterId == null) return null
            val total = chapterCount ?: 0
            if (total <= 0) return null
            return ((lastChapterIndex + 1).toFloat() / total).coerceIn(0f, 1f)
        }
}


data class Bookmark(
    val id: Long,
    val key: BookKey,
    val chapterId: String,
    val chapterTitle: String,
    val chapterIndex: Int,
    val blockIndex: Int,
    val preview: String,
    val createdAt: Long,
)

enum class DownloadStatus {
    RUNNING,
    DONE,
    PARTIAL,
    FAILED,
    CANCELLED,
}

data class DownloadState(
    val key: BookKey,
    val title: String,
    val total: Int,
    val done: Int,
    val failed: Int,
    val status: DownloadStatus,
    val updatedAt: Long,
) {
    val isRunning: Boolean get() = status == DownloadStatus.RUNNING
    val isComplete: Boolean get() = status == DownloadStatus.DONE
    val canResume: Boolean get() = status == DownloadStatus.PARTIAL || status == DownloadStatus.FAILED || status == DownloadStatus.CANCELLED || status == DownloadStatus.RUNNING
    val progress: Float get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
}
