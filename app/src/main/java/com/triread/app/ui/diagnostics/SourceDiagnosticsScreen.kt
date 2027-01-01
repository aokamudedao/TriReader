package com.triread.app.ui.diagnostics

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.triread.app.TriReaderApp
import com.triread.app.domain.model.REMOTE_DIAGNOSTIC_SOURCES
import com.triread.app.domain.model.SourceId
import com.triread.app.ui.components.SourceBadge
import com.triread.app.ui.components.SourceVisual
import com.triread.app.ui.theme.ClayDeep
import com.triread.app.util.exportAndShareLog
import com.triread.app.ui.theme.ClayMist
import java.util.Locale

@Composable
fun SourceDiagnosticsScreen(
    onBack: () -> Unit,
    onVerifyWenku8: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val app = LocalContext.current.applicationContext as TriReaderApp
    val viewModel: SourceDiagnosticsViewModel = viewModel(
        factory = SourceDiagnosticsViewModel.factory(app.container),
    )
    val state by viewModel.state.collectAsStateWithLifecycle()

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp),
    ) {
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = "返回",
                    tint = MaterialTheme.colorScheme.onBackground,
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 4.dp),
            ) {
                Text(
                    text = "书源诊断",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = "真实请求 · 限速 · 不展示正文",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val context = LocalContext.current
            FilledTonalButton(
                onClick = viewModel::runAll,
                enabled = state.running.isEmpty(),
                shape = RoundedCornerShape(50),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text("测试全部", style = MaterialTheme.typography.labelMedium)
            }
            TextButton(
                onClick = {
                    val ok = exportAndShareLog(context)
                    Toast.makeText(context, if (ok) "正在打开分享面板…" else "导出日志失败", Toast.LENGTH_SHORT).show()
                },
                contentPadding = PaddingValues(horizontal = 6.dp),
            ) {
                Text("导出日志", style = MaterialTheme.typography.labelMedium)
            }
        }

        Spacer(Modifier.height(10.dp))
        LocalCacheCard(
            status = state.cacheStatus,
            ready = state.cacheReady,
        )

        Spacer(Modifier.height(12.dp))
        Text(
            text = "ESJ 与绿站直接请求；文库8 公开内容走 WAP 站点，无需人机验证。需要读取账号权限章节时，可在文库8 卡片进入验证 / 登录。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(Modifier.height(16.dp))
        REMOTE_DIAGNOSTIC_SOURCES.forEach { source ->
            SourceReportCard(
                source = source,
                report = state.reports[source],
                running = source in state.running,
                onRun = { viewModel.run(source) },
                onVerify = onVerifyWenku8,
            )
            Spacer(Modifier.height(14.dp))
        }

        Text(
            text = "诊断只展示耗时、条数与字数；ESJ 测试只选用一般向作品。",
            modifier = Modifier.fillMaxWidth(),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun LocalCacheCard(status: String, ready: Boolean?) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                modifier = Modifier.size(40.dp),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Outlined.Storage,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = "本地缓存 · Room",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = status,
                    style = MaterialTheme.typography.bodySmall,
                    color = when (ready) {
                        false -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
    }
}

@Composable
private fun SourceReportCard(
    source: SourceId,
    report: SourceDiagnosticReport?,
    running: Boolean,
    onRun: () -> Unit,
    onVerify: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SourceBadge(source.visual())
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = source.displayTitle(),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = source.endpointHint(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(8.dp))
                StatusPill(status = report?.status, running = running)
            }

            when {
                running -> {
                    Spacer(Modifier.height(14.dp))
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(50)),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "正在请求，按步骤验证…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                report != null -> {
                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    report.steps.forEachIndexed { index, step ->
                        DiagnosticStepRow(step)
                        if (index != report.steps.lastIndex) Spacer(Modifier.height(10.dp))
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "总耗时 ${formatDuration(report.totalMs)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                else -> {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "尚未测试",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (source == SourceId.WENKU8) {
                    OutlinedButton(
                        onClick = onVerify,
                        shape = RoundedCornerShape(50),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("验证 / 登录", style = MaterialTheme.typography.labelMedium)
                    }
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onRun, enabled = !running) {
                    Text(if (report == null) "测试" else "重新测试")
                }
            }
        }
    }
}

@Composable
private fun DiagnosticStepRow(step: DiagnosticStep) {
    val (icon, tint) = when (step.status) {
        StepStatus.OK -> Icons.Outlined.CheckCircle to MaterialTheme.colorScheme.primary
        StepStatus.NEEDS_VERIFICATION -> Icons.Outlined.Lock to MaterialTheme.colorScheme.secondary
        StepStatus.FAILED -> Icons.Outlined.ErrorOutline to MaterialTheme.colorScheme.error
    }
    Row(verticalAlignment = Alignment.Top) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier
                .padding(top = 1.dp)
                .size(18.dp),
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = step.name,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (step.elapsedMs > 0) {
                    Text(
                        text = formatDuration(step.elapsedMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = step.detail,
                style = MaterialTheme.typography.bodySmall,
                color = if (step.status == StepStatus.FAILED) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
    }
}

@Composable
private fun StatusPill(status: StepStatus?, running: Boolean) {
    val text: String
    val container: Color
    val content: Color
    when {
        running -> {
            text = "测试中"
            container = MaterialTheme.colorScheme.secondaryContainer
            content = MaterialTheme.colorScheme.onSecondaryContainer
        }

        status == null -> {
            text = "未测试"
            container = MaterialTheme.colorScheme.surfaceVariant
            content = MaterialTheme.colorScheme.onSurfaceVariant
        }

        status == StepStatus.OK -> {
            text = "正常"
            container = MaterialTheme.colorScheme.primaryContainer
            content = MaterialTheme.colorScheme.onPrimaryContainer
        }

        status == StepStatus.NEEDS_VERIFICATION -> {
            text = "需要验证"
            container = ClayMist
            content = ClayDeep
        }

        else -> {
            text = "失败"
            container = MaterialTheme.colorScheme.errorContainer
            content = MaterialTheme.colorScheme.onErrorContainer
        }
    }
    Surface(
        shape = RoundedCornerShape(50),
        color = container,
        contentColor = content,
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

private fun SourceId.visual(): SourceVisual = when (this) {
    SourceId.ESJ -> SourceVisual.ESJ
    SourceId.WENKU8 -> SourceVisual.WENKU8
    SourceId.NOVELIA -> SourceVisual.NOVELIA
    SourceId.LEGER -> SourceVisual.LEGER
    SourceId.LOCAL -> SourceVisual.LOCAL
    SourceId.PLUGIN -> SourceVisual.PLUGIN
}

private fun SourceId.displayTitle(): String = when (this) {
    SourceId.ESJ -> "ESJ Zone"
    SourceId.WENKU8 -> "轻小说文库 Wenku8"
    SourceId.NOVELIA -> "绿站 Novelia"
    SourceId.LEGER -> "韩轻站 Leger（Novalpie）"
    SourceId.LOCAL -> "本地文件"
    SourceId.PLUGIN -> "第三方插件书源"
}

private fun SourceId.endpointHint(): String = when (this) {
    SourceId.ESJ -> "www.esjzone.one · HTML"
    SourceId.WENKU8 -> "WAP 站点 · UTF-8 WML"
    SourceId.NOVELIA -> "n.novelia.cc/api · JSON"
    SourceId.LEGER -> "novalpie.cc/api · 签名+加密"
    SourceId.LOCAL -> "本地私有目录"
    SourceId.PLUGIN -> "第三方插件书源"
}

private fun formatDuration(ms: Long): String =
    if (ms < 1000) "$ms ms" else String.format(Locale.US, "%.1f s", ms / 1000.0)
