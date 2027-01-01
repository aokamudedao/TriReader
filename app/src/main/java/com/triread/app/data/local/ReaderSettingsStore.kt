package com.triread.app.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.triread.app.domain.model.AppTheme
import com.triread.app.domain.model.NavTransitionMode
import com.triread.app.domain.model.PageMode
import com.triread.app.domain.model.PerfPreset
import com.triread.app.domain.model.PageTurnAnimation
import com.triread.app.domain.model.ReaderSettings
import com.triread.app.domain.model.ReaderTheme
import com.triread.app.domain.model.TranslationEngine
import com.triread.app.domain.model.TranslationMode
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.preferences: DataStore<Preferences> by preferencesDataStore(name = "trireader_prefs")

class ReaderSettingsStore(
    private val context: Context,
    private val json: Json,
) {
    private object Keys {
        val THEME = stringPreferencesKey("reader_theme")
        val FONT = floatPreferencesKey("font_size")
        val LINE = floatPreferencesKey("line_height")
        val PARA = floatPreferencesKey("para_spacing")
        val MARGIN = floatPreferencesKey("page_margin")
        val INDENT = booleanPreferencesKey("indent")
        val TRANS_MODE = stringPreferencesKey("translation_mode")
        val TRANS_ENGINE = stringPreferencesKey("translation_engine")
        val HIDE_ADULT = booleanPreferencesKey("hide_adult")
        val PAGE_MODE = stringPreferencesKey("page_mode")
        val APP_THEME = stringPreferencesKey("app_theme")
        val GLASS_EFFECT = booleanPreferencesKey("glass_effect")
        val PAGE_TURN_ANIM = stringPreferencesKey("page_turn_anim")
        val NAV_TRANSITION = stringPreferencesKey("nav_transition")
        val PERF_PRESET = stringPreferencesKey("perf_preset")
        val KEEP_ALIVE_TABS = booleanPreferencesKey("keep_alive_tabs")
        val COVER_SIZE_PX = intPreferencesKey("cover_size_px")
        val SHELF_CACHE_MB = intPreferencesKey("shelf_cache_mb")
        val PREFETCH_NEXT = booleanPreferencesKey("prefetch_next_chapter")
        val PREFETCH_COUNT = intPreferencesKey("prefetch_count")
        val HISTORY = stringPreferencesKey("search_history")
    }

    private val safePreferences: Flow<Preferences> = context.preferences.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }

    val settings: Flow<ReaderSettings> = safePreferences.map { it.toSettings() }

    val searchHistory: Flow<List<String>> = safePreferences.map { decodeHistory(it[Keys.HISTORY]) }

    suspend fun update(transform: (ReaderSettings) -> ReaderSettings) {
        context.preferences.edit { prefs ->
            val next = transform(prefs.toSettings())
            prefs.write(next)
        }
    }

    suspend fun addSearchHistory(query: String) {
        val cleaned = query.trim()
        if (cleaned.isEmpty()) return
        context.preferences.edit { prefs ->
            val current = decodeHistory(prefs[Keys.HISTORY])
            val next = (listOf(cleaned) + current.filterNot { it.equals(cleaned, ignoreCase = true) }).take(MAX_HISTORY)
            prefs[Keys.HISTORY] = json.encodeToString(next)
        }
    }

    suspend fun clearSearchHistory() {
        context.preferences.edit { it.remove(Keys.HISTORY) }
    }

    private fun decodeHistory(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())
    }

    private fun Preferences.toSettings(): ReaderSettings {
        val defaults = ReaderSettings()
        return ReaderSettings(
            theme = enumOrNull<ReaderTheme>(this[Keys.THEME]) ?: defaults.theme,
            fontSizeSp = (this[Keys.FONT] ?: defaults.fontSizeSp)
                .coerceIn(ReaderSettings.MIN_FONT_SP, ReaderSettings.MAX_FONT_SP),
            lineHeight = (this[Keys.LINE] ?: defaults.lineHeight)
                .coerceIn(ReaderSettings.MIN_LINE_HEIGHT, ReaderSettings.MAX_LINE_HEIGHT),
            paragraphSpacingDp = (this[Keys.PARA] ?: defaults.paragraphSpacingDp)
                .coerceIn(ReaderSettings.MIN_PARAGRAPH_SPACING, ReaderSettings.MAX_PARAGRAPH_SPACING),
            pageMarginDp = (this[Keys.MARGIN] ?: defaults.pageMarginDp)
                .coerceIn(ReaderSettings.MIN_MARGIN, ReaderSettings.MAX_MARGIN),
            firstLineIndent = this[Keys.INDENT] ?: defaults.firstLineIndent,
            translationMode = enumOrNull<TranslationMode>(this[Keys.TRANS_MODE]) ?: defaults.translationMode,
            translationEngine = enumOrNull<TranslationEngine>(this[Keys.TRANS_ENGINE]),
            hideAdult = this[Keys.HIDE_ADULT] ?: defaults.hideAdult,
            pageMode = enumOrNull<PageMode>(this[Keys.PAGE_MODE]) ?: defaults.pageMode,
            appTheme = enumOrNull<AppTheme>(this[Keys.APP_THEME]) ?: defaults.appTheme,
            glassEffect = this[Keys.GLASS_EFFECT] ?: defaults.glassEffect,
            pageTurnAnimation = enumOrNull<PageTurnAnimation>(this[Keys.PAGE_TURN_ANIM]) ?: defaults.pageTurnAnimation,
            navTransition = enumOrNull<NavTransitionMode>(this[Keys.NAV_TRANSITION]) ?: defaults.navTransition,
            perfPreset = enumOrNull<PerfPreset>(this[Keys.PERF_PRESET]) ?: defaults.perfPreset,
            keepAliveTabs = this[Keys.KEEP_ALIVE_TABS] ?: defaults.keepAliveTabs,
            coverSizePx = (this[Keys.COVER_SIZE_PX] ?: defaults.coverSizePx).coerceIn(120, 1024),
            shelfCacheMb = (this[Keys.SHELF_CACHE_MB] ?: defaults.shelfCacheMb).coerceIn(8, 256),
            prefetchNextChapter = this[Keys.PREFETCH_NEXT] ?: defaults.prefetchNextChapter,
            prefetchCount = (this[Keys.PREFETCH_COUNT] ?: defaults.prefetchCount).coerceIn(1, 10),
        )
    }

    private fun androidx.datastore.preferences.core.MutablePreferences.write(settings: ReaderSettings) {
        this[Keys.THEME] = settings.theme.name
        this[Keys.FONT] = settings.fontSizeSp
        this[Keys.LINE] = settings.lineHeight
        this[Keys.PARA] = settings.paragraphSpacingDp
        this[Keys.MARGIN] = settings.pageMarginDp
        this[Keys.INDENT] = settings.firstLineIndent
        this[Keys.TRANS_MODE] = settings.translationMode.name
        settings.translationEngine?.let { this[Keys.TRANS_ENGINE] = it.name } ?: remove(Keys.TRANS_ENGINE)
        this[Keys.HIDE_ADULT] = settings.hideAdult
        this[Keys.PAGE_MODE] = settings.pageMode.name
        this[Keys.APP_THEME] = settings.appTheme.name
        this[Keys.GLASS_EFFECT] = settings.glassEffect
        this[Keys.PAGE_TURN_ANIM] = settings.pageTurnAnimation.name
        this[Keys.NAV_TRANSITION] = settings.navTransition.name
        this[Keys.PERF_PRESET] = settings.perfPreset.name
        this[Keys.KEEP_ALIVE_TABS] = settings.keepAliveTabs
        this[Keys.COVER_SIZE_PX] = settings.coverSizePx
        this[Keys.SHELF_CACHE_MB] = settings.shelfCacheMb
        this[Keys.PREFETCH_NEXT] = settings.prefetchNextChapter
        this[Keys.PREFETCH_COUNT] = settings.prefetchCount
    }

    private inline fun <reified T : Enum<T>> enumOrNull(name: String?): T? =
        name?.let { enumValueOfOrNull<T>(it) }

    private inline fun <reified T : Enum<T>> enumValueOfOrNull(name: String): T? =
        enumValues<T>().firstOrNull { it.name == name }

    companion object {
        const val MAX_HISTORY = 10
    }
}
