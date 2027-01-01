package com.triread.app.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Switch
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import com.triread.app.BuildConfig
import com.triread.app.domain.model.NavTransitionMode
import com.triread.app.domain.model.ReaderSettings
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.triread.app.TriReaderApp
import com.triread.app.data.local.SourceAccount
import com.triread.app.domain.model.ACCOUNT_SOURCES
import com.triread.app.domain.model.SourceId
import com.triread.app.ui.components.EditorialHeader
import com.triread.app.ui.components.EditorialSectionHeader
import com.triread.app.ui.components.GlassCard
import com.triread.app.ui.components.MilestonePill
import com.triread.app.ui.components.visual

private data class MineItem(
    val icon: ImageVector,
    val title: String,
    val subtitle: String,
    val trailingText: String? = null,
    val onClick: (() -> Unit)? = null,
)

private fun sourceTitle(source: SourceId): String = when (source) {
    SourceId.ESJ -> "ESJ Zone"
    SourceId.WENKU8 -> "轻小说文库 Wenku8"
    SourceId.NOVELIA -> "绿站 Novelia"
    SourceId.LEGER -> "韩轻站 Leger（Novalpie）"
    SourceId.LOCAL -> "本地文件"
    SourceId.PLUGIN -> "第三方插件"
}

private fun sourceHint(source: SourceId, loggedIn: Boolean): String = when (source) {
    SourceId.ESJ -> if (loggedIn) "已登录 · 受限作品可带账号访问" else "未登录 · 网页登录后自动复用 Cookie"
    SourceId.WENKU8 -> if (loggedIn) "已登录 · 可读取账号权限章节" else "未登录 · 也可完成人机验证后阅读公开章节"
    SourceId.NOVELIA -> if (loggedIn) "已登录 · 接口请求携带 Bearer 令牌" else "未登录 · 账号密码登录后保存令牌"
    SourceId.LEGER -> if (loggedIn) "已登录 · 韩轻正文解密与权限访问" else "未登录 · 网页登录自动提取凭证（或手动粘贴 Token）"
    SourceId.LOCAL -> "无需登录"
    SourceId.PLUGIN -> "由插件自身处理鉴权"
}

@Composable
fun SettingsScreen(
    onOpenLogin: (SourceId) -> Unit = {},
    onOpenCloudImport: () -> Unit = {},
    onOpenContentFilter: () -> Unit = {},
    onOpenPlugins: () -> Unit = {},
    onOpenDiagnostics: () -> Unit = {},
    onOpenReadingSettings: () -> Unit = {},
    onOpenStorage: () -> Unit = {},
    onOpenTroubleshooting: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val app = LocalContext.current.applicationContext as TriReaderApp
    val accounts by app.container.accountStore.accounts.collectAsStateWithLifecycle()
    val loginCount = ACCOUNT_SOURCES.count { accounts[it]?.loggedIn == true }
    val settings by app.container.settingsStore.settings.collectAsStateWithLifecycle(initialValue = ReaderSettings())
    val scope = rememberCoroutineScope()

    val readingItems = listOf(
        MineItem(
            icon = Icons.Outlined.Tune,
            title = "阅读偏好",
            subtitle = "阅读主题、字号、行距、页边距与首行缩进",
            onClick = onOpenReadingSettings,
        ),
        MineItem(
            icon = Icons.Outlined.Lock,
            title = "内容与过滤",
            subtitle = if (settings.hideAdult) "已隐藏 R18 / 成人向作品 · 点此管理过滤规则" else "未开启 R18 隐藏 · 点此管理过滤规则",
            onClick = onOpenContentFilter,
        ),
    )
    val dataItems = listOf(
        MineItem(
            icon = Icons.Outlined.Build,
            title = "插件",
            subtitle = "导入与管理书源插件，开放全部书源接口",
            onClick = onOpenPlugins,
        ),
        MineItem(
            icon = Icons.Outlined.CloudDownload,
            title = "云端收藏导入",
            subtitle = "绿站 / 文库8 书架导入",
            onClick = onOpenCloudImport,
        ),
        MineItem(
            icon = Icons.Outlined.Cloud,
            title = "书源诊断",
            subtitle = "接口连通与诊断",
            onClick = onOpenDiagnostics,
        ),
        MineItem(
            icon = Icons.Outlined.Storage,
            title = "缓存与存储",
            subtitle = "章节缓存、离线下载与占用空间",
            trailingText = "管理",
            onClick = onOpenStorage,
        ),
        MineItem(
            icon = Icons.Outlined.BugReport,
            title = "错误排查与日志",
            subtitle = "查看运行日志，导出或分享日志文件",
            onClick = onOpenTroubleshooting,
        ),
    )
    var updateDialogOpen by remember { mutableStateOf(false) }
    var updateChecking by remember { mutableStateOf(false) }
    var updateDownloading by remember { mutableStateOf(false) }
    var updateProgress by remember { mutableStateOf(0f) }
    var updateRelease by remember { mutableStateOf<com.triread.app.domain.update.ReleaseInfo?>(null) }
    var updateMessage by remember { mutableStateOf("") }
    var downloadedApk by remember { mutableStateOf<java.io.File?>(null) }
    val context = androidx.compose.ui.platform.LocalContext.current

    fun installApk(file: java.io.File) {
        runCatching {
            val pm = context.packageManager
            if (android.os.Build.VERSION.SDK_INT >= 26 && !pm.canRequestPackageInstalls()) {
                updateMessage = "请先允许「安装未知应用」，然后回来重新安装"
                val intent = android.content.Intent(
                    android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    android.net.Uri.parse("package:${context.packageName}"),
                )
                context.startActivity(intent)
                return
            }
            val uri = androidx.core.content.FileProvider.getUriForFile(
                context, "${context.packageName}.fileprovider", file,
            )
            val intent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.onFailure {
            updateMessage = "无法打开安装器：${it.message}"
        }
    }

    fun openReleasePage(url: String) {
        runCatching {
            context.startActivity(
                android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    fun startCheckUpdate() {
        if (updateChecking || updateDownloading) return
        updateDialogOpen = true
        updateChecking = true
        updateMessage = "正在检查新版本…"
        updateRelease = null
        downloadedApk = null
        updateProgress = 0f
        scope.launch {
            runCatching { com.triread.app.domain.update.AppUpdateManager.checkLatest() }
                .onSuccess { rel ->
                    updateChecking = false
                    updateRelease = rel
                    val cmp = com.triread.app.domain.update.compareVersions(rel.versionName, BuildConfig.VERSION_NAME)
                    updateMessage = if (cmp > 0) "发现新版本 v${rel.versionName}" else "当前已是最新版本"
                }
                .onFailure { e ->
                    updateChecking = false
                    updateMessage = e.message ?: "检查失败，请检查网络后重试"
                }
        }
    }

    val aboutItems = listOf(
        MineItem(
            icon = Icons.Outlined.Info,
            title = "检查更新",
            subtitle = "当前版本 v${BuildConfig.VERSION_NAME}",
            trailingText = if (updateChecking) "检查中" else "检查",
            onClick = { startCheckUpdate() },
        ),
        MineItem(
            icon = Icons.Outlined.Info,
            title = "关于 TriReader",
            subtitle = "多源轻小说阅读器",
            trailingText = BuildConfig.VERSION_NAME,
        ),
    )

    var mineTab by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableIntStateOf(0) }

    Column(modifier = modifier.fillMaxSize()) {
        Spacer(Modifier.height(20.dp))
        EditorialHeader(
            overline = "TriReader / Profile",
            title = "我的",
            subtitle = null,
            modifier = Modifier.padding(horizontal = 20.dp),
            trailing = {
                Surface(
                    modifier = Modifier.size(44.dp),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.Person,
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            },
        )

        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp),
        ) {
            FilterChip(
                selected = mineTab == 0,
                onClick = { mineTab = 0 },
                label = { Text("常规设置", modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center) },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(50),
            )
            FilterChip(
                selected = mineTab == 1,
                onClick = { mineTab = 1 },
                label = { Text("性能", modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center) },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(50),
            )
        }
        Spacer(Modifier.height(8.dp))

        if (mineTab == 1) {
            PerformancePanel(modifier = Modifier.weight(1f).padding(horizontal = 20.dp))
        } else {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
        ProfileCard(loginCount = loginCount)

        Spacer(Modifier.height(22.dp))
        EditorialSectionHeader(index = "01", title = "界面与动效", overline = "01 / INTERFACE & MOTION")
        Spacer(Modifier.height(10.dp))
        GlassCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
            Text("页面切换动画", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            Text(
                NavTransitionMode.entries.first { it == settings.navTransition }.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
            ) {
                NavTransitionMode.entries.forEach { mode ->
                    FilterChip(
                        selected = settings.navTransition == mode,
                        onClick = {
                            scope.launch { app.container.settingsStore.update { it.copy(navTransition = mode) } }
                        },
                        label = { Text(mode.label, style = MaterialTheme.typography.labelMedium) },
                        shape = RoundedCornerShape(50),
                    )
                }
            }
        }

        Spacer(Modifier.height(22.dp))
        EditorialSectionHeader(index = "02", title = "书源账号", overline = "02 / SOURCE ACCOUNTS")
        Spacer(Modifier.height(10.dp))
        GlassCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 4.dp)) {
            ACCOUNT_SOURCES.forEachIndexed { index, source ->
                AccountRow(
                    source = source,
                    account = accounts[source] ?: SourceAccount(source),
                    onClick = { onOpenLogin(source) },
                )
                if (index != ACCOUNT_SOURCES.lastIndex) {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = "登录为可选项：公开内容三源都可直接阅读，登录后可读取账号权限内容。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp),
        )

        Spacer(Modifier.height(20.dp))
        EditorialSectionHeader(index = "03", title = "阅读", overline = "03 / READING")
        Spacer(Modifier.height(10.dp))
        GlassCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 4.dp)) {
            readingItems.forEachIndexed { index, item ->
                MineRow(item)
                if (index != readingItems.lastIndex) RowDivider()
            }
        }

        Spacer(Modifier.height(20.dp))
        EditorialSectionHeader(index = "04", title = "数据与排查", overline = "04 / DATA & DIAGNOSTICS")
        Spacer(Modifier.height(10.dp))
        GlassCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 4.dp)) {
            dataItems.forEachIndexed { index, item ->
                MineRow(item)
                if (index != dataItems.lastIndex) RowDivider()
            }
        }

        Spacer(Modifier.height(20.dp))
        EditorialSectionHeader(index = "05", title = "关于", overline = "05 / ABOUT")
        Spacer(Modifier.height(10.dp))
        GlassCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 4.dp)) {
            aboutItems.forEach { item -> MineRow(item) }
        }

        Spacer(Modifier.height(22.dp))
        Text(
            text = "内容来自第三方站点，本应用仅提供本地阅读工具，不存储或分发作品。",
            modifier = Modifier.fillMaxWidth(),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "TriReader ${BuildConfig.VERSION_NAME}",
            modifier = Modifier.fillMaxWidth(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.outline,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        }
        }

        if (updateDialogOpen) {
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { if (!updateDownloading) updateDialogOpen = false },
                title = {
                    Text(
                        when {
                            updateDownloading -> "正在下载更新"
                            updateRelease != null && com.triread.app.domain.update.compareVersions(updateRelease!!.versionName, BuildConfig.VERSION_NAME) > 0 -> "发现新版本"
                            else -> "检查更新"
                        },
                    )
                },
                text = {
                    Column {
                        Text(updateMessage, style = MaterialTheme.typography.bodyMedium)
                        if (updateDownloading) {
                            Spacer(Modifier.height(12.dp))
                            androidx.compose.material3.LinearProgressIndicator(
                                progress = { updateProgress },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(6.dp))
                            Text("${(updateProgress * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                        } else if (updateRelease != null) {
                            val rel = updateRelease!!
                            if (com.triread.app.domain.update.compareVersions(rel.versionName, BuildConfig.VERSION_NAME) > 0) {
                                if (rel.notes.isNotBlank()) {
                                    Spacer(Modifier.height(10.dp))
                                    Text(rel.notes.take(500), style = MaterialTheme.typography.bodySmall)
                                }
                                if (rel.apkUrl == null) {
                                    Spacer(Modifier.height(10.dp))
                                    Text("暂未附带安装包，可前往发布页下载", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    when {
                        updateDownloading -> {}
                        downloadedApk != null && downloadedApk!!.exists() -> {
                            TextButton(onClick = { installApk(downloadedApk!!) }) { Text("立即安装") }
                        }
                        updateRelease != null && updateRelease!!.apkUrl != null &&
                            com.triread.app.domain.update.compareVersions(updateRelease!!.versionName, BuildConfig.VERSION_NAME) > 0 -> {
                            TextButton(onClick = {
                                val url = updateRelease!!.apkUrl!!
                                updateDownloading = true
                                updateProgress = 0f
                                updateMessage = "正在下载 v${updateRelease!!.versionName}…"
                                scope.launch {
                                    val dest = java.io.File(context.cacheDir, "updates/TriReader-${updateRelease!!.versionName}.apk")
                                    runCatching {
                                        com.triread.app.domain.update.AppUpdateManager.downloadApk(url, dest) { p ->
                                            updateProgress = p
                                        }
                                    }.onSuccess { file ->
                                        downloadedApk = file
                                        updateDownloading = false
                                        updateMessage = "下载完成，即将调起安装"
                                        installApk(file)
                                    }.onFailure { e ->
                                        updateDownloading = false
                                        updateMessage = e.message ?: "下载失败"
                                    }
                                }
                            }) { Text("下载更新") }
                        }
                        updateRelease != null && com.triread.app.domain.update.compareVersions(updateRelease!!.versionName, BuildConfig.VERSION_NAME) > 0 -> {
                            TextButton(onClick = { openReleasePage(updateRelease!!.htmlUrl.ifBlank { com.triread.app.domain.update.AppUpdateManager.RELEASES_PAGE }) }) {
                                Text("前往下载页")
                            }
                        }
                        else -> {
                            TextButton(onClick = { if (!updateChecking) updateDialogOpen = false }) { Text("确定") }
                        }
                    }
                },
                dismissButton = {
                    if (!updateDownloading) {
                        TextButton(onClick = { updateDialogOpen = false }) { Text("关闭") }
                    }
                },
            )
        }
    }
}

@Composable
private fun ProfileCard(loginCount: Int) {
    GlassCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(
                modifier = Modifier.size(48.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "T",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = "本地读者",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "阅读数据只保存在这台设备",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(8.dp))
            MilestonePill(
                text = if (loginCount > 0) "已登录 $loginCount / ${ACCOUNT_SOURCES.size}" else "本地模式",
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }
}

@Composable
private fun AccountRow(
    source: SourceId,
    account: SourceAccount,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .background(
                    color = source.visual().container.copy(alpha = 0.72f),
                    shape = RoundedCornerShape(12.dp),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = source.visual().label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = source.visual().content,
                maxLines = 1,
            )
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = sourceTitle(source),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = sourceHint(source, account.loggedIn),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        MilestonePill(
            text = if (account.loggedIn) (account.displayName?.take(10) ?: "已登录") else "未登录",
            containerColor = if (account.loggedIn) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            },
            contentColor = if (account.loggedIn) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
        Spacer(Modifier.width(2.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = "打开",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun RowDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outlineVariant,
    )
}

@Composable
private fun MineRow(item: MineItem) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (item.onClick != null) Modifier.clickable(onClick = item.onClick) else Modifier,
            )
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            modifier = Modifier.size(40.dp),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.6f)),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = item.icon,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = item.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        if (item.trailingText != null) {
            Text(
                text = item.trailingText,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (item.onClick != null) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
