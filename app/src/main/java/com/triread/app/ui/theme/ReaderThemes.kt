package com.triread.app.ui.theme

import androidx.compose.ui.graphics.Color
import com.triread.app.domain.model.ReaderTheme

data class ReaderPalette(
    val background: Color,
    val surface: Color,
    val text: Color,
    val secondaryText: Color,
    val accent: Color,
    val divider: Color,
    val isDark: Boolean,
)

fun readerPalette(theme: ReaderTheme): ReaderPalette = when (theme) {
    ReaderTheme.WARM -> ReaderPalette(
        background = Color(0xFFF8F1E3),
        surface = Color(0xFFFFFBF3),
        text = Color(0xFF2B2118),
        secondaryText = Color(0xFF7A6A57),
        accent = Color(0xFF8A5A2B),
        divider = Color(0xFFE4D9C5),
        isDark = false,
    )

    ReaderTheme.EYE -> ReaderPalette(
        background = Color(0xFFDCE7D3),
        surface = Color(0xFFE8F1E0),
        text = Color(0xFF1F2A1C),
        secondaryText = Color(0xFF556650),
        accent = Color(0xFF3E6B4A),
        divider = Color(0xFFC3D3B8),
        isDark = false,
    )

    ReaderTheme.NIGHT -> ReaderPalette(
        background = Color(0xFF15191B),
        surface = Color(0xFF1F2528),
        text = Color(0xFFD8D4CC),
        secondaryText = Color(0xFF8E948F),
        accent = Color(0xFF7FBFA8),
        divider = Color(0xFF2E3639),
        isDark = true,
    )

    ReaderTheme.BLACK -> ReaderPalette(
        background = Color(0xFF000000),
        surface = Color(0xFF101010),
        text = Color(0xFFE8E6E1),
        secondaryText = Color(0xFF8A8A86),
        accent = Color(0xFF9CCFB9),
        divider = Color(0xFF1E1E1E),
        isDark = true,
    )

    ReaderTheme.EINK -> ReaderPalette(
        background = Color(0xFFF2F2EE),
        surface = Color(0xFFFFFFFF),
        text = Color(0xFF111111),
        secondaryText = Color(0xFF555555),
        accent = Color(0xFF222222),
        divider = Color(0xFFBBBBBB),
        isDark = false,
    )
}
