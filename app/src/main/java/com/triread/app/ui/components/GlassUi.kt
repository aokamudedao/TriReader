package com.triread.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.triread.app.domain.model.PerfRuntimeConfig

/** 全局玻璃拟态开关：开启时半透明玻璃卡 + 渐变柔光背景；关闭时不透明实色卡 + 纯色背景。 */
val LocalGlassEffect = staticCompositionLocalOf { true }

/** 性能运行参数（标签保活、封面解码尺寸、3D 纹理缓存上限等）。 */
val LocalPerfConfig = staticCompositionLocalOf { PerfRuntimeConfig() }

/** Milky Glass 冷调乳白底色渐变。 */
val MilkyGradientBrush: Brush
    get() = Brush.linearGradient(
        listOf(
            Color(0xFFEAF0FB),
            Color(0xFFF5F6FA),
            Color(0xFFF3EEFB),
        ),
    )

val MilkyGridLine = Color(0xFF2B3558).copy(alpha = 0.045f)

/** 玻璃卡片背景色：开关关闭时强制不透明。 */
@Composable
fun glassSurfaceColor(alphaWhenGlass: Float = 0.80f): Color =
    if (LocalGlassEffect.current) MaterialTheme.colorScheme.surface.copy(alpha = alphaWhenGlass)
    else MaterialTheme.colorScheme.surface

/** 玻璃卡片描边：开启时白色高光描边，关闭时主题 outlineVariant 细线。 */
@Composable
fun glassCardBorder(): BorderStroke =
    if (LocalGlassEffect.current) BorderStroke(1.dp, Color.White.copy(alpha = 0.78f))
    else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)

@Composable
fun MilkyBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val glass = LocalGlassEffect.current
    val scheme = MaterialTheme.colorScheme
    val brightness = 0.299f * scheme.background.red + 0.587f * scheme.background.green + 0.114f * scheme.background.blue
    val backgroundBrush = androidx.compose.runtime.remember(glass, brightness, scheme.background, scheme.surfaceVariant) {
        when {
            !glass -> null
            brightness < 0.5f -> Brush.linearGradient(listOf(scheme.background, scheme.surfaceVariant, scheme.background))
            else -> MilkyGradientBrush
        }
    }
    val bgModifier: Modifier = if (backgroundBrush != null) {
        Modifier.fillMaxSize().background(backgroundBrush)
    } else {
        Modifier.fillMaxSize().background(color = scheme.background)
    }
    Box(
        modifier = modifier
            .then(bgModifier)
            .then(
                if (glass) {
                    Modifier.drawWithCache {
                        // 预构建 Brush 与合并网格 Path：每帧仅 3 次 draw 调用、零对象分配
                        val glow1 = Brush.radialGradient(
                            colors = listOf(Color(0xFFB6C8FF).copy(alpha = 0.38f), Color.Transparent),
                            center = Offset(size.width * 0.08f, size.height * 0.12f),
                            radius = size.width * 0.8f,
                        )
                        val glow2 = Brush.radialGradient(
                            colors = listOf(Color(0xFFDCC4FF).copy(alpha = 0.32f), Color.Transparent),
                            center = Offset(size.width * 0.95f, size.height * 0.65f),
                            radius = size.width * 0.75f,
                        )
                        val gridPath = Path().apply {
                            val step = 34.dp.toPx()
                            var x = 0f
                            while (x < size.width) {
                                moveTo(x, 0f)
                                lineTo(x, size.height)
                                x += step
                            }
                            var y = 0f
                            while (y < size.height) {
                                moveTo(0f, y)
                                lineTo(size.width, y)
                                y += step
                            }
                        }
                        val stroke = Stroke(width = 1f)
                        onDrawBehind {
                            drawCircle(
                                brush = glow1,
                                radius = size.width * 0.8f,
                                center = Offset(size.width * 0.08f, size.height * 0.12f),
                            )
                            drawCircle(
                                brush = glow2,
                                radius = size.width * 0.75f,
                                center = Offset(size.width * 0.95f, size.height * 0.65f),
                            )
                            drawPath(path = gridPath, color = MilkyGridLine, style = stroke)
                        }
                    }
                } else {
                    Modifier
                },
            ),
    ) {
        content()
    }
}

/** 玻璃卡片：大圆角 + 半透明高光描边（玻璃开启）或纯色描边卡（玻璃关闭）；始终保持 0 阴影避免半透明灰块。 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = RoundedCornerShape(22.dp),
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val base = modifier.fillMaxWidth()
    val clickable = if (onClick != null) base.clickable(onClick = onClick) else base
    Surface(
        modifier = clickable,
        shape = shape,
        color = glassSurfaceColor(0.80f),
        border = glassCardBorder(),
        shadowElevation = 0.dp,
    ) {
        Column(modifier = Modifier.padding(contentPadding), content = content)
    }
}

/** 编辑式页头：英文微标签 + 粗体大标题 + 可选副标题与右侧操作。 */
@Composable
fun EditorialHeader(
    overline: String,
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = overline.uppercase(),
            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.6.sp),
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f),
            )
            trailing()
        }
        if (subtitle != null) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 细线分段标题：`01 / CATALOG` + 分区标题 + 右侧自定义操作。 */
@Composable
fun EditorialSectionHeader(
    index: String,
    title: String,
    modifier: Modifier = Modifier,
    overline: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = overline ?: "$index / ${title.lowercase()}",
            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.5.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
        )
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f),
            )
            if (trailing != null) trailing()
        }
        Spacer(Modifier.height(8.dp))
        androidx.compose.material3.HorizontalDivider(
            thickness = 0.7.dp,
            color = MaterialTheme.colorScheme.outlineVariant,
        )
    }
}
