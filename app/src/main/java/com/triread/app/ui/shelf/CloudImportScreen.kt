package com.triread.app.ui.shelf

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.triread.app.TriReaderApp
import com.triread.app.domain.model.SourceId
import com.triread.app.domain.repository.CloudShelfFetchResult
import com.triread.app.ui.components.EditorialSectionHeader
import com.triread.app.ui.components.GlassCard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private class SourceImportState(
    val source: SourceId,
    val title: String,
    val hint: String,
)

@Composable
fun CloudImportScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current.applicationContext as android.app.Application
    val app = context as TriReaderApp
    val container = app.container
    val scope = rememberCoroutineScope()

    val accounts by container.accountStore.accounts.collectAsStateWithLifecycle()
    val shelfBooks by container.shelfRepository.books.collectAsStateWithLifecycle(initialValue = emptyList())
    val shelfKeys = remember(shelfBooks) { shelfBooks.map { it.key.canonical }.toSet() }

    val importSources = remember {
        listOf(
            SourceImportState(
                SourceId.NOVELIA,
                "绿站 Novelia",
                "读取绿站「我的收藏」中的全部收藏夹与网文收藏，保留原标题与章节数。",
            ),
            SourceImportState(
                SourceId.WENKU8,
                "轻小说文库 Wenku8",
                "读取文库8 WAP 云端书架（bookcase）中的全部藏书，自动同步登录 Cookie。",
            ),
        )
    }

    // Per-source state kept in remember maps keyed by SourceId.name
    val results = remember { mutableStateMapOf<String, CloudShelfFetchResult>() }
    val selected = remember { mutableStateMapOf<String, Boolean>() }
    val busy = remember { mutableStateMapOf<String, Boolean>() }
    val importing = remember { mutableStateMapOf<String, Boolean>() }
    val messages = remember { mutableStateMapOf<String, String?>() }
    val errors = remember { mutableStateMapOf<String, Boolean>() }
    val progress = remember { mutableStateMapOf<String, Pair<Int, Int>>() }

    suspend fun runFetch(state: SourceImportState) {
        val key = state.source.name
        if (busy[key] == true) return
        busy[key] = true
        errors[key] = false
        messages[key] = null
        try {
            val result = when (state.source) {
                SourceId.NOVELIA -> container.cloudShelfRepository.fetchNovelia()
                SourceId.WENKU8 -> container.cloudShelfRepository.fetchWenku8()
                SourceId.ESJ, SourceId.LEGER, SourceId.LOCAL, SourceId.PLUGIN -> null
            }
            if (result != null) {
                results[key] = result
                result.entries.forEach { entry ->
                    selected["$key|${entry.summary.key.canonical}"] = entry.summary.key.canonical !in shelfKeys
                }
                errors[key] = false
                messages[key] = "拉取成功：共 ${result.entries.size} 部作品（已默认勾选尚未加入本地书架的条目）"
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errors[key] = true
            messages[key] = e.message ?: "拉取失败，请稍后重试"
        } finally {
            busy[key] = false
        }
    }

    suspend fun runImport(state: SourceImportState, onlySelected: Boolean) {
        val key = state.source.name
        if (importing[key] == true) return
        val entries = results[key]?.entries.orEmpty().filter { entry ->
            !onlySelected || selected["$key|${entry.summary.key.canonical}"] == true
        }
        if (entries.isEmpty()) {
            errors[key] = false
            messages[key] = "没有需要导入的条目，请先勾选作品。"
            return
        }
        importing[key] = true
        errors[key] = false
        var added = 0
        var updated = 0
        var failed = 0
        progress[key] = 0 to entries.size
        entries.forEachIndexed { index, entry ->
            progress[key] = index to entries.size
            try {
                val isNew = container.shelfRepository.addSummary(entry.summary)
                if (isNew) added++ else updated++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed++
            }
            // 让 UI 有机会刷新进度
            if (index % 5 == 0) kotlinx.coroutines.yield()
        }
        progress[key] = entries.size to entries.size
        importing[key] = false
        errors[key] = failed > 0 && added == 0 && updated == 0
        messages[key] = buildString {
            append("导入完成：新加入 $added 本")
            if (updated > 0) append("，已存在并更新信息 $updated 本")
            if (failed > 0) append("，失败 $failed 本")
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp),
    ) {
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回", tint = MaterialTheme.colorScheme.onBackground)
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = "云端收藏导入",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = "将绿站与文库8账号的云端书架同步到本地书架",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                imageVector = Icons.Outlined.CloudDownload,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(26.dp),
            )
        }

        Spacer(Modifier.height(16.dp))

        importSources.forEach { state ->
            val key = state.source.name
            val isLogged = accounts[state.source]?.loggedIn == true
            EditorialSectionHeader(
                index = if (state.source == SourceId.NOVELIA) "01" else "02",
                title = state.title,
                overline = if (state.source == SourceId.NOVELIA) "01 / NOVELIA CLOUD" else "02 / WENKU8 CLOUD",
                trailing = {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (isLogged) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                    ) {
                        Text(
                            text = if (isLogged) "已登录" else "未登录",
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isLogged) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
            )
            Spacer(Modifier.height(10.dp))
            GlassCard(contentPadding = PaddingValues(16.dp)) {
                Text(
                    text = state.hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = { scope.launch { runFetch(state) } },
                        enabled = busy[key] != true && importing[key] != true,
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        if (busy[key] == true) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(if (results.containsKey(key)) "重新拉取" else "获取云端收藏")
                    }
                    val entries = results[key]?.entries.orEmpty()
                    if (entries.isNotEmpty()) {
                        TextButton(
                            onClick = { scope.launch { runImport(state, onlySelected = false) } },
                            enabled = importing[key] != true,
                        ) {
                            Text("全部导入 (${entries.size})")
                        }
                    }
                }

                messages[key]?.takeIf { it.isNotBlank() }?.let { msg ->
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (errors[key] == true) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    )
                }

                progress[key]?.let { (done, total) ->
                    if (importing[key] == true) {
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { if (total > 0) done.toFloat() / total else 0f },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                val entries = results[key]?.entries.orEmpty()
                if (entries.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "云端作品（${entries.size}）",
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = {
                                entries.forEach { e -> selected["$key|${e.summary.key.canonical}"] = true }
                            },
                        ) { Text("全选", style = MaterialTheme.typography.labelSmall) }
                        TextButton(
                            onClick = {
                                entries.forEach { e -> selected["$key|${e.summary.key.canonical}"] = false }
                            },
                        ) { Text("清空", style = MaterialTheme.typography.labelSmall) }
                    }
                    var expanded by remember(key) { mutableStateOf(false) }
                    val shown = if (expanded) entries else entries.take(8)
                    shown.forEach { entry ->
                        val canonical = entry.summary.key.canonical
                        val selKey = "$key|$canonical"
                        val inShelf = canonical in shelfKeys
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = selected[selKey] == true,
                                onCheckedChange = { checked -> selected[selKey] = checked },
                            )
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = entry.summary.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val meta = buildList {
                                    if (entry.summary.chapterCount != null) add("${entry.summary.chapterCount} 章")
                                    if (entry.folders.isNotEmpty()) add(entry.folders.joinToString("/"))
                                    if (inShelf) add("已在书架")
                                }.joinToString(" · ")
                                if (meta.isNotBlank()) {
                                    Text(
                                        text = meta,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (inShelf) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                    if (entries.size > 8) {
                        TextButton(
                            onClick = { expanded = !expanded },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(if (expanded) "收起预览" else "展开查看全部 ${entries.size} 部", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    val selectedCount = entries.count { selected["$key|${it.summary.key.canonical}"] == true }
                    Button(
                        onClick = { scope.launch { runImport(state, onlySelected = true) } },
                        enabled = importing[key] != true && selectedCount > 0,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        if (importing[key] == true) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Text("导入选中作品（$selectedCount）")
                    }
                }
            }
            Spacer(Modifier.height(22.dp))
        }

        Text(
            text = "提示：导入只添加书籍信息到本地书架，不会自动下载整本章节，也不会改动你已有的阅读进度。若拉取提示未登录，请先在「我的 → 书源账号」完成对应站点登录。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Spacer(Modifier.height(32.dp))
    }
}
