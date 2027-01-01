package com.triread.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Switch
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.triread.app.TriReaderApp
import com.triread.app.domain.model.AppTheme
import com.triread.app.domain.model.ReaderSettings
import com.triread.app.ui.reader.ReaderSettingsPanel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@Composable
fun ReadingSettingsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val container = (LocalContext.current.applicationContext as TriReaderApp).container
    val scope = rememberCoroutineScope()
    var draft by remember { mutableStateOf(ReaderSettings()) }
    var loaded by remember { mutableStateOf(false) }
    var confirmShowAdult by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        draft = container.settingsStore.settings.first()
        loaded = true
    }

    fun apply(next: ReaderSettings) {
        draft = next
        scope.launch { container.settingsStore.update { next } }
    }

    Column(
        modifier = modifier
            .fillMaxSize(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = "返回",
                    tint = MaterialTheme.colorScheme.onBackground,
                )
            }
            Text(
                text = "阅读偏好",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
        }

        if (!loaded) {
            Box(Modifier.fillMaxSize())
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp),
            ) {
                Spacer(Modifier.height(6.dp))
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = androidx.compose.foundation.BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.outlineVariant,
                    ),
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            text = "应用外观",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "全局主题：暖白 / 夜间 / 纯黑 OLED / 墨水屏高对比",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            AppTheme.entries.forEach { mode ->
                                FilterChip(
                                    selected = draft.appTheme == mode,
                                    onClick = { apply(draft.copy(appTheme = mode)) },
                                    label = { Text(mode.label, style = MaterialTheme.typography.labelMedium) },
                                    shape = androidx.compose.foundation.shape.RoundedCornerShape(50),
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = "玻璃拟态效果",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "关闭后使用不透明实色卡片与纯色背景",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = draft.glassEffect,
                                onCheckedChange = { checked -> apply(draft.copy(glassEffect = checked)) },
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = androidx.compose.foundation.BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.outlineVariant,
                    ),
                ) {
                    Box(Modifier.padding(16.dp)) {
                        ReaderSettingsPanel(
                            settings = draft,
                            onChange = ::apply,
                            showContentFilter = true,
                            onHideAdultChange = { checked ->
                                if (checked) {
                                    apply(draft.copy(hideAdult = true))
                                } else {
                                    confirmShowAdult = true
                                }
                            },
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "绿站的译文 / 原文 / 双语切换与译文引擎选择，在阅读器底部「排版」面板里设置。",
                    modifier = Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    if (confirmShowAdult) {
        AlertDialog(
            onDismissRequest = { confirmShowAdult = false },
            title = { Text("显示 R18 内容？") },
            text = { Text("关闭隐藏后，ESJ 搜索与列表中会显示 18+ 条目（封面与标题仍照常显示）。绿站接口仍固定只取一般向内容。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmShowAdult = false
                        apply(draft.copy(hideAdult = false))
                    },
                ) { Text("仍然显示") }
            },
            dismissButton = {
                TextButton(onClick = { confirmShowAdult = false }) { Text("保持隐藏") }
            },
        )
    }
}
