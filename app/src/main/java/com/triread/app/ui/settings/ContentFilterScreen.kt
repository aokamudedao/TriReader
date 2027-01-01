package com.triread.app.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.triread.app.TriReaderApp
import com.triread.app.domain.model.ReaderSettings
import com.triread.app.ui.components.EditorialSectionHeader
import com.triread.app.ui.components.GlassCard
import kotlinx.coroutines.launch

/** 「我的 → 内容与过滤」独立页面：集中管理内容过滤与搜索历史，不再跳阅读偏好。 */
@Composable
fun ContentFilterScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val app = LocalContext.current.applicationContext as TriReaderApp
    val settings by app.container.settingsStore.settings.collectAsStateWithLifecycle(initialValue = ReaderSettings())
    val history by app.container.settingsStore.searchHistory.collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()
    var clearedNotice by remember { mutableStateOf<String?>(null) }

    Column(modifier = modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回")
            }
            Spacer(Modifier.width(4.dp))
            Column {
                Text("内容与过滤", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text("管理搜索结果与榜单的展示规则", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(16.dp))

        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
            EditorialSectionHeader(index = "01", title = "成人内容过滤", overline = "01 / CONTENT FILTER")
            Spacer(Modifier.height(10.dp))
            GlassCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.FilterList, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("隐藏 R18 / 成人向作品", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            "开启后自动过滤搜索结果与榜单中被标记为成人向的条目，对绿站、ESJ 等来源同时生效",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = settings.hideAdult,
                        onCheckedChange = { v -> scope.launch { app.container.settingsStore.update { it.copy(hideAdult = v) } } },
                    )
                }
                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(Modifier.height(10.dp))
                Text(
                    text = if (settings.hideAdult) "当前状态：已开启过滤。修改后返回「发现」标签会自动重新加载榜单与搜索结果。"
                    else "当前状态：已关闭过滤。搜索与榜单将展示全部可见分级结果。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            Spacer(Modifier.height(20.dp))
            EditorialSectionHeader(index = "02", title = "搜索过滤辅助", overline = "02 / SEARCH HISTORY")
            Spacer(Modifier.height(10.dp))
            GlassCard {
                Text("搜索历史记录", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text(
                    "共 ${history.size} 条${if (history.isNotEmpty()) "，如：${history.take(3).joinToString("、")}" else ""}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = {
                        scope.launch {
                            app.container.settingsStore.clearSearchHistory()
                            clearedNotice = "搜索历史已清空"
                        }
                    },
                    enabled = history.isNotEmpty(),
                    shape = RoundedCornerShape(12.dp),
                ) { Text("清空搜索历史") }
                clearedNotice?.let { msg ->
                    Spacer(Modifier.height(8.dp))
                    Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
