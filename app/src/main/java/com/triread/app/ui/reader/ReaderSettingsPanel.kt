package com.triread.app.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.triread.app.domain.model.PageMode
import com.triread.app.domain.model.PageTurnAnimation
import com.triread.app.domain.model.ReaderSettings
import com.triread.app.domain.model.ReaderTheme
import com.triread.app.domain.model.TranslationEngine
import com.triread.app.domain.model.TranslationMode
import com.triread.app.ui.theme.readerPalette
import java.util.Locale

@Composable
fun ReaderSettingsPanel(
    settings: ReaderSettings,
    onChange: (ReaderSettings) -> Unit,
    modifier: Modifier = Modifier,
    availableEngines: List<TranslationEngine> = emptyList(),
    showTranslation: Boolean = false,
    showContentFilter: Boolean = false,
    onHideAdultChange: ((Boolean) -> Unit)? = null,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        SectionTitle("阅读主题")
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ReaderTheme.entries.forEach { theme ->
                val palette = readerPalette(theme)
                val selected = settings.theme == theme
                FilterChip(
                    selected = selected,
                    onClick = { onChange(settings.copy(theme = theme)) },
                    label = { Text(theme.label, style = MaterialTheme.typography.labelMedium) },
                    leadingIcon = {
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(palette.background)
                                .then(
                                    if (palette.isDark) Modifier else Modifier,
                                ),
                        )
                    },
                    shape = RoundedCornerShape(50),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        SectionTitle("翻页方式")
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PageMode.entries.forEach { mode ->
                FilterChip(
                    selected = settings.pageMode == mode,
                    onClick = { onChange(settings.copy(pageMode = mode)) },
                    label = { Text(mode.label, style = MaterialTheme.typography.labelMedium) },
                    shape = RoundedCornerShape(50),
                )
            }
        }

        if (settings.pageMode == PageMode.PAGED) {
            Spacer(Modifier.height(10.dp))
            SectionTitle("翻页动画")
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PageTurnAnimation.entries.forEach { anim ->
                    FilterChip(
                        selected = settings.pageTurnAnimation == anim,
                        onClick = { onChange(settings.copy(pageTurnAnimation = anim)) },
                        label = { Text(anim.label, style = MaterialTheme.typography.labelMedium) },
                        shape = RoundedCornerShape(50),
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        SliderRow(
            label = "字号",
            valueText = "${settings.fontSizeSp.toInt()} sp",
            value = settings.fontSizeSp,
            range = ReaderSettings.MIN_FONT_SP..ReaderSettings.MAX_FONT_SP,
            onChange = { onChange(settings.copy(fontSizeSp = it)) },
        )
        SliderRow(
            label = "行距",
            valueText = String.format(Locale.US, "%.2f", settings.lineHeight),
            value = settings.lineHeight,
            range = ReaderSettings.MIN_LINE_HEIGHT..ReaderSettings.MAX_LINE_HEIGHT,
            onChange = { onChange(settings.copy(lineHeight = it)) },
        )
        SliderRow(
            label = "段距",
            valueText = "${settings.paragraphSpacingDp.toInt()} dp",
            value = settings.paragraphSpacingDp,
            range = ReaderSettings.MIN_PARAGRAPH_SPACING..ReaderSettings.MAX_PARAGRAPH_SPACING,
            onChange = { onChange(settings.copy(paragraphSpacingDp = it)) },
        )
        SliderRow(
            label = "页边距",
            valueText = "${settings.pageMarginDp.toInt()} dp",
            value = settings.pageMarginDp,
            range = ReaderSettings.MIN_MARGIN..ReaderSettings.MAX_MARGIN,
            onChange = { onChange(settings.copy(pageMarginDp = it)) },
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "首行缩进",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "正文段落首行缩进两个字符",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = settings.firstLineIndent,
                onCheckedChange = { onChange(settings.copy(firstLineIndent = it)) },
            )
        }

        if (showTranslation) {
            Spacer(Modifier.height(10.dp))
            SectionTitle("绿站译文")
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TranslationMode.entries.forEach { mode ->
                    FilterChip(
                        selected = settings.translationMode == mode,
                        onClick = { onChange(settings.copy(translationMode = mode)) },
                        label = { Text(mode.label, style = MaterialTheme.typography.labelMedium) },
                        shape = RoundedCornerShape(50),
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            if (availableEngines.isEmpty()) {
                Text(
                    text = "本章暂无译文，当前显示原文。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    availableEngines.forEach { engine ->
                        val selected = effectiveEngine(settings, availableEngines) == engine
                        FilterChip(
                            selected = selected,
                            onClick = { onChange(settings.copy(translationEngine = engine)) },
                            label = { Text(engine.label, style = MaterialTheme.typography.labelMedium) },
                            shape = RoundedCornerShape(50),
                        )
                    }
                }
            }
        }

        if (showContentFilter) {
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "隐藏 R18 内容",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "默认过滤 ESJ 的 18+ 条目，绿站固定只取一般向",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = settings.hideAdult,
                    onCheckedChange = { checked ->
                        if (onHideAdultChange != null) onHideAdultChange(checked) else onChange(settings.copy(hideAdult = checked))
                    },
                )
            }
        }

        Spacer(Modifier.height(14.dp))
        SectionTitle("向后预缓存")
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "自动预缓存后续章节，翻章零等待",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Switch(
                checked = settings.prefetchNextChapter,
                onCheckedChange = { onChange(settings.copy(prefetchNextChapter = it)) },
            )
        }
        if (settings.prefetchNextChapter) {
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(1, 2, 3, 5, 8).forEach { n ->
                    FilterChip(
                        selected = settings.prefetchCount == n,
                        onClick = { onChange(settings.copy(prefetchCount = n)) },
                        label = { Text("预缓存 $n 章", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false) },
                        shape = RoundedCornerShape(50),
                    )
                }
            }
        }
        Spacer(Modifier.height(20.dp))
    }
}

fun effectiveEngine(settings: ReaderSettings, available: List<TranslationEngine>): TranslationEngine? {
    settings.translationEngine?.takeIf { it in available }?.let { return it }
    return available.firstOrNull()
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(bottom = 8.dp),
    )
}

@Composable
private fun SliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
