package com.triread.app.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PerfPresetTest {
    @Test
    fun smoothPresetDisablesGlassAndTransitionAndShrinksCaches() {
        val result = applyPerfPreset(ReaderSettings(), PerfPreset.SMOOTH)
        assertEquals(PerfPreset.SMOOTH, result.perfPreset)
        assertFalse(result.glassEffect)
        assertEquals(NavTransitionMode.NONE, result.navTransition)
        assertEquals(200, result.coverSizePx)
        assertEquals(24, result.shelfCacheMb)
        assertTrue(result.keepAliveTabs)
        assertTrue(applyPerfPreset(result, PerfPreset.SMOOTH).let { PerfRuntimeConfig.from(it) }.quickTabFade.not())
    }

    @Test
    fun balancedAndHdPresetsDisableGlassWithExpectedBudgets() {
        val balanced = applyPerfPreset(ReaderSettings(), PerfPreset.BALANCED)
        assertFalse(balanced.glassEffect)
        assertEquals(320, balanced.coverSizePx)
        assertEquals(64, balanced.shelfCacheMb)
        assertTrue(PerfRuntimeConfig.from(balanced).quickTabFade)

        val hd = applyPerfPreset(ReaderSettings(), PerfPreset.HD)
        assertFalse(hd.glassEffect)
        assertEquals(480, hd.coverSizePx)
        assertEquals(96, hd.shelfCacheMb)
    }

    @Test
    fun defaultsEnableTabKeepAliveAndChapterPrefetch() {
        val defaults = ReaderSettings()
        assertTrue(defaults.keepAliveTabs)
        assertTrue(defaults.prefetchNextChapter)
        assertEquals(320, defaults.coverSizePx)
        assertEquals(64, defaults.shelfCacheMb)
    }
}
