package com.triread.app.ui.settings

import android.os.Debug
import android.view.Choreographer
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.SingletonImageLoader
import com.triread.app.TriReaderApp
import com.triread.app.domain.model.NavTransitionMode
import com.triread.app.domain.model.PerfPreset
import com.triread.app.domain.model.ReaderSettings
import com.triread.app.domain.model.applyPerfPreset
import com.triread.app.ui.components.GlassCard
import com.triread.app.ui.shelf.ShelfTexturePool
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private fun readProcessThreadCount(): Int = runCatching {
    java.io.File("/proc/self/status").bufferedReader().useLines { lines ->
        lines.firstOrNull { it.startsWith("Threads:") }
            ?.substringAfter("Threads:")?.trim()?.toIntOrNull()
    }
}.getOrNull() ?: -1


private data class RuntimeStats(
    val fps: Int = 0,
    val jankFrames: Int = 0,
    val maxFrameMs: Float = 0f,
    val javaHeapMb: Int = 0,
    val javaMaxMb: Int = 0,
    val nativeHeapMb: Int = 0,
    val threads: Int = 0,
    val shelfCacheMbUsed: Int = 0,
    val shelfCacheItems: Int = 0,
)

/** 仅在性能面板可见时采样帧回调与内存指标，关闭即注销 FrameCallback，不增加日常开销。 */
@Composable
private fun rememberRuntimeStats(): RuntimeStats {
    var stats by remember { mutableStateOf(RuntimeStats()) }
    LaunchedEffect(Unit) {
        val choreographer = Choreographer.getInstance()
        val frameTimesMs = ArrayList<Long>()
        var lastFrameMs = 0L
        var jankInWindow = 0
        var maxMsInWindow = 0f

        val callback = object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                val nowMs = frameTimeNanos / 1_000_000L
                if (lastFrameMs != 0L) {
                    val delta = nowMs - lastFrameMs
                    if (delta > maxMsInWindow) maxMsInWindow = delta.toFloat()
                    // 超过 32ms（低于 30fps）记为一次可感知慢帧。
                    if (delta > 32L) jankInWindow++
                }
                lastFrameMs = nowMs
                frameTimesMs.add(nowMs)
                choreographer.postFrameCallback(this)
            }
        }
        choreographer.postFrameCallback(callback)
        try {
            while (isActive) {
                delay(1_000)
                val runtime = Runtime.getRuntime()
                val javaUsedMb = (runtime.totalMemory() - runtime.freeMemory()) / (1024 * 1024)
                val javaMaxMb = runtime.maxMemory() / (1024 * 1024)
                val nativeUsedMb = Debug.getNativeHeapAllocatedSize() / (1024 * 1024)
                // 只统计最近 1 秒内的帧数作为实时 FPS。
                val cutoff = lastFrameMs - 1_000L
                while (frameTimesMs.isNotEmpty() && frameTimesMs.first() < cutoff) frameTimesMs.removeAt(0)
                stats = RuntimeStats(
                    fps = frameTimesMs.size.coerceAtMost(240),
                    jankFrames = jankInWindow,
                    maxFrameMs = maxMsInWindow,
                    javaHeapMb = javaUsedMb.toInt(),
                    javaMaxMb = javaMaxMb.toInt(),
                    nativeHeapMb = nativeUsedMb.toInt(),
                    threads = readProcessThreadCount(),
                    shelfCacheMbUsed = (ShelfTexturePool.usedBytes / (1024 * 1024)).toInt(),
                    shelfCacheItems = ShelfTexturePool.cachedCount,
                )
                jankInWindow = 0
                maxMsInWindow = 0f
            }
        } finally {
            choreographer.removeFrameCallback(callback)
        }
    }
    return stats
}

@Composable
fun PerformancePanel(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val app = context.applicationContext as TriReaderApp
    val settings by app.container.settingsStore.settings.collectAsStateWithLifecycle(initialValue = ReaderSettings())
    val scope = rememberCoroutineScope()
    val stats = rememberRuntimeStats()
    var releaseMessage by remember { mutableStateOf<String?>(null) }

    fun update(transform: (ReaderSettings) -> ReaderSettings) {
        scope.launch { app.container.settingsStore.update(transform) }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
    ) {
        // 1. 实时运行状态
        GlassCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Outlined.Memory,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(8.dp))
                Text("实时运行状态", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                StatTile(
                    title = "实时帧率",
                    value = "${stats.fps} FPS",
                    caption = if (stats.jankFrames > 0) "${stats.jankFrames} 个慢帧" else "帧间隔平稳",
                    modifier = Modifier.weight(1f),
                )
                StatTile(
                    title = "Java 堆内存",
                    value = "${stats.javaHeapMb} / ${stats.javaMaxMb} MB",
                    caption = "最大帧间隔 ${stats.maxFrameMs.toInt()} ms",
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(
                progress = { (stats.javaHeapMb.toFloat() / stats.javaMaxMb.coerceAtLeast(1)).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = "Native 图形内存 ${stats.nativeHeapMb} MB · 线程 ${stats.threads} 个 · 3D 纹理缓存 ${stats.shelfCacheMbUsed} MB（${stats.shelfCacheItems} 张）",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (stats.jankFrames >= 3) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "检测到近 1 秒内出现多次慢帧，可切换下方「流畅优先」预设或开启无动画切换。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }

        // 2. 性能预设
        Spacer(Modifier.height(18.dp))
        Text("性能模式", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Text("一键套用整套参数，也可在下方单独微调", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            PerfPreset.entries.forEach { preset ->
                val selected = settings.perfPreset == preset
                Surface(
                    onClick = {
                        val next = applyPerfPreset(settings, preset)
                        ShelfTexturePool.updateBudgetMb(next.shelfCacheMb)
                        update { current -> applyPerfPreset(current, preset) }
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(16.dp),
                    color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                    contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (preset == PerfPreset.SMOOTH) {
                                Icon(Icons.Outlined.Bolt, contentDescription = null, modifier = Modifier.width(14.dp))
                                Spacer(Modifier.width(2.dp))
                            }
                            Text(preset.label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = preset.description,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // 3. 切换与保活
        Spacer(Modifier.height(18.dp))
        GlassCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
            Text("主界面切换", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            SwitchRow(
                title = "标签页常驻保活（推荐）",
                subtitle = "四个底部标签共享内存常驻，切换不重载列表、不重发请求；关闭可省内存但切回需重新加载",
                checked = settings.keepAliveTabs,
                onChange = { v -> update { it.copy(keepAliveTabs = v) } },
            )
            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp), color = MaterialTheme.colorScheme.outlineVariant)
            SwitchRow(
                title = "玻璃拟态效果",
                subtitle = "关闭后半透明卡片与柔光背景替换为纯色实底，减少混合开销",
                checked = settings.glassEffect,
                onChange = { v -> update { it.copy(glassEffect = v) } },
            )
            Spacer(Modifier.height(10.dp))
            Text("页面与标签过渡动画", style = MaterialTheme.typography.titleSmall)
            Text(
                NavTransitionMode.entries.first { it == settings.navTransition }.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                NavTransitionMode.entries.forEach { mode ->
                    FilterChip(
                        selected = settings.navTransition == mode,
                        onClick = { update { it.copy(navTransition = mode) } },
                        label = { Text(mode.label, style = MaterialTheme.typography.labelMedium) },
                        shape = RoundedCornerShape(50),
                    )
                }
            }
        }

        // 4. 封面与 3D 纹理
        Spacer(Modifier.height(16.dp))
        GlassCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
            Text("封面与 3D 渲染", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            Text("封面解码尺寸（缩小可显著降低解码耗时与内存）", style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(6.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            ) {
                val coverLabels = mapOf(200 to "200px 省流", 320 to "320px 标准", 480 to "480px 高清")
                ReaderSettings.COVER_SIZE_OPTIONS.forEach { px ->
                    FilterChip(
                        selected = settings.coverSizePx == px,
                        onClick = { update { it.copy(coverSizePx = px) } },
                        label = { Text(coverLabels[px] ?: "${px}px", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false) },
                        shape = RoundedCornerShape(50),
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Text("3D 书脊纹理内存预算（切换标签后直接复用）", style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(6.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            ) {
                val budgetLabels = mapOf(24 to "24 MB 紧凑", 48 to "48 MB 标准", 96 to "96 MB 充裕")
                ReaderSettings.SHELF_CACHE_MB_OPTIONS.forEach { mb ->
                    FilterChip(
                        selected = settings.shelfCacheMb == mb,
                        onClick = {
                            ShelfTexturePool.updateBudgetMb(mb)
                            update { it.copy(shelfCacheMb = mb) }
                        },
                        label = { Text(budgetLabels[mb] ?: "${mb} MB", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false) },
                        shape = RoundedCornerShape(50),
                    )
                }
            }
        }

        // 5. 后台与预缓存
        Spacer(Modifier.height(16.dp))
        GlassCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
            SwitchRow(
                title = "阅读时向后预缓存章节",
                subtitle = "打开章节后后台自动串行预下载后续章节，翻章即开无需等待；已缓存章节自动跳过",
                checked = settings.prefetchNextChapter,
                onChange = { v -> update { it.copy(prefetchNextChapter = v) } },
            )
            if (settings.prefetchNextChapter) {
                Spacer(Modifier.height(4.dp))
                Text("向后预缓存章数（当前 ${settings.prefetchCount} 章）", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(6.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                ) {
                    listOf(1, 2, 3, 5, 8).forEach { n ->
                        FilterChip(
                            selected = settings.prefetchCount == n,
                            onClick = { update { it.copy(prefetchCount = n) } },
                            label = { Text("$n 章", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false) },
                            shape = RoundedCornerShape(50),
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        Button(
            onClick = {
                val before = Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() }
                ShelfTexturePool.clear()
                runCatching { SingletonImageLoader.get(context).memoryCache?.clear() }
                scope.launch {
                    delay(150)
                    System.gc()
                    val after = Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() }
                    val freedMb = ((before - after).coerceAtLeast(0L)) / (1024.0 * 1024.0)
                    releaseMessage = String.format(Locale.US, "已清空图片与 3D 纹理内存缓存，Java 堆释放约 %.1f MB", freedMb)
                }
            },
            modifier = Modifier.fillMaxWidth().height(48.dp),
            shape = RoundedCornerShape(14.dp),
        ) {
            Icon(Icons.Outlined.CleaningServices, contentDescription = null, modifier = Modifier.width(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("释放内存缓存（图片与 3D 纹理）", style = MaterialTheme.typography.labelLarge)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = releaseMessage ?: "仅清理临时内存缓存，不会删除书架、阅读进度或已下载章节。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun StatTile(title: String, value: String, caption: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
    ) {
        Column(Modifier.padding(10.dp)) {
            Text(title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(2.dp))
            Text(caption, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }

}
