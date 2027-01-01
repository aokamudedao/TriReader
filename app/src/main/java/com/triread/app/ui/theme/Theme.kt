package com.triread.app.ui.theme

import android.app.Activity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.triread.app.domain.model.AppTheme

/** 乳白玻璃 · Milky Glass 冷调底色 + 编辑蓝 */
private val WarmColors = lightColorScheme(
    primary = Color(0xFF3F63DD),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE3EAFE),
    onPrimaryContainer = Color(0xFF1B338F),
    secondary = Color(0xFF6B7CE6),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE8EBFF),
    onSecondaryContainer = Color(0xFF232B5C),
    tertiary = Color(0xFF4F6E8F),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFDCE7F5),
    onTertiaryContainer = Color(0xFF15263A),
    background = Color(0xFFF3F5F9),
    onBackground = Color(0xFF111418),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF111418),
    surfaceVariant = Color(0xFFE9EDF5),
    onSurfaceVariant = Color(0xFF6D7586),
    outline = Color(0xFFC9D0DD),
    outlineVariant = Color(0xFFE1E6F0),
    error = Color(0xFFBA1A1A),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
)

/** 夜间 · 碳墨深色 */
private val DarkColors = darkColorScheme(
    primary = JadeLight,
    onPrimary = Color(0xFF00382B),
    primaryContainer = Color(0xFF0F4E3E),
    onPrimaryContainer = Color(0xFFB5F0DC),
    secondary = ClayLight,
    onSecondary = Color(0xFF3F2D1C),
    secondaryContainer = Color(0xFF57432F),
    onSecondaryContainer = Color(0xFFF3E3D0),
    tertiary = Color(0xFFB7CCBF),
    onTertiary = Color(0xFF22352B),
    tertiaryContainer = Color(0xFF384C41),
    onTertiaryContainer = Color(0xFFD3E8DC),
    background = InkBackground,
    onBackground = InkForeground,
    surface = InkSurface,
    onSurface = InkForeground,
    surfaceVariant = InkSurfaceVariant,
    onSurfaceVariant = InkForegroundMuted,
    outline = InkOutline,
    outlineVariant = InkOutlineSoft,
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
)

/** 纯黑 OLED · 纯黑底 + 低亮表面 */
private val BlackColors = darkColorScheme(
    primary = JadeLight,
    onPrimary = Color(0xFF00382B),
    primaryContainer = Color(0xFF0F3028),
    onPrimaryContainer = Color(0xFFB5F0DC),
    secondary = ClayLight,
    onSecondary = Color(0xFF3F2D1C),
    secondaryContainer = Color(0xFF2A2118),
    onSecondaryContainer = Color(0xFFF3E3D0),
    tertiary = Color(0xFFB7CCBF),
    onTertiary = Color(0xFF22352B),
    tertiaryContainer = Color(0xFF263028),
    onTertiaryContainer = Color(0xFFD3E8DC),
    background = Color(0xFF000000),
    onBackground = Color(0xFFEDEDED),
    surface = Color(0xFF0A0A0A),
    onSurface = Color(0xFFEDEDED),
    surfaceVariant = Color(0xFF171717),
    onSurfaceVariant = Color(0xFFA8A8A4),
    outline = Color(0xFF3D3D3D),
    outlineVariant = Color(0xFF242424),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
)

/** 墨水屏 · 黑白高对比 */
private val EinkColors = lightColorScheme(
    primary = Color(0xFF111111),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE6E6E2),
    onPrimaryContainer = Color(0xFF111111),
    secondary = Color(0xFF333333),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFEAEAE6),
    onSecondaryContainer = Color(0xFF1A1A1A),
    tertiary = Color(0xFF444444),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFE8E8E4),
    onTertiaryContainer = Color(0xFF1A1A1A),
    background = Color(0xFFF4F4F1),
    onBackground = Color(0xFF111111),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF111111),
    surfaceVariant = Color(0xFFEAEAE6),
    onSurfaceVariant = Color(0xFF4A4A48),
    outline = Color(0xFF8C8C88),
    outlineVariant = Color(0xFFCFCFCB),
    error = Color(0xFFA3281F),
    onError = Color.White,
    errorContainer = Color(0xFFF6DAD6),
    onErrorContainer = Color(0xFF3B0905),
)

@Composable
fun TriReaderTheme(
    theme: AppTheme = AppTheme.WARM,
    content: @Composable () -> Unit,
) {
    val dark = theme == AppTheme.DARK || theme == AppTheme.BLACK
    val colors = when (theme) {
        AppTheme.WARM -> WarmColors
        AppTheme.DARK -> DarkColors
        AppTheme.BLACK -> BlackColors
        AppTheme.EINK -> EinkColors
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    MaterialTheme(
        colorScheme = colors,
        typography = TriReaderTypography,
        content = content,
    )
}
