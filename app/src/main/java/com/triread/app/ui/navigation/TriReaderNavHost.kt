package com.triread.app.ui.navigation

import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.triread.app.TriReaderApp
import com.triread.app.domain.model.BookKey
import com.triread.app.domain.model.NavTransitionMode
import com.triread.app.ui.account.AccountWebScreen
import com.triread.app.ui.account.LegerLoginScreen
import com.triread.app.ui.account.NoveliaLoginScreen
import com.triread.app.ui.components.MilkyBackground
import com.triread.app.ui.detail.DetailScreen
import com.triread.app.ui.diagnostics.SourceDiagnosticsScreen
import com.triread.app.ui.discover.DiscoverScreen
import com.triread.app.ui.reader.ReaderScreen
import com.triread.app.ui.plugin.PluginBrowserScreen
import com.triread.app.ui.plugin.PluginSettingsScreen
import com.triread.app.ui.settings.ContentFilterScreen
import com.triread.app.ui.settings.ReadingSettingsScreen
import com.triread.app.ui.settings.SettingsScreen
import com.triread.app.ui.settings.StorageScreen
import com.triread.app.ui.settings.TroubleshootingScreen
import com.triread.app.ui.shelf.CloudImportScreen
import com.triread.app.ui.shelf.ShelfScreen

enum class MainTab(
    val route: String,
    val label: String,
    val icon: ImageVector,
) {
    DISCOVER("discover", "发现", Icons.Outlined.Explore),
    SHELF("shelf", "书架", Icons.AutoMirrored.Outlined.MenuBook),
    LOCAL("local", "本地", Icons.Outlined.Download),
    MINE("mine", "我的", Icons.Outlined.Person),
}

object Routes {
    const val OVERLAY_START = "overlay_start"
    const val DIAGNOSTICS = "diagnostics"
    const val CLOUD_IMPORT = "cloud_import"
    const val READING_SETTINGS = "reading_settings"
    const val CONTENT_FILTER = "content_filter"
    const val PLUGINS = "plugins"
    const val PLUGIN_BROWSER = "plugin_browser/{pluginId}"
    const val STORAGE = "storage"
    const val TROUBLESHOOTING = "troubleshooting"
    const val WENKU8_VERIFY = "wenku8_verify"
    const val ESJ_LOGIN = "esj_login"
    const val NOVELIA_LOGIN = "novelia_login"
    const val LEGER_LOGIN = "leger_login"
    const val LOCAL_IMPORT_HINT = "local_import_hint"
    const val BOOK = "book?key={key}"
    const val READER = "reader?key={key}&chapter={chapter}"

    fun book(key: BookKey): String = "book?key=${Uri.encode(key.canonical)}"

    fun reader(key: BookKey, chapterId: String): String =
        "reader?key=${Uri.encode(key.canonical)}&chapter=${Uri.encode(chapterId)}"

    fun login(source: com.triread.app.domain.model.SourceId): String = when (source) {
        com.triread.app.domain.model.SourceId.ESJ -> ESJ_LOGIN
        com.triread.app.domain.model.SourceId.WENKU8 -> WENKU8_VERIFY
        com.triread.app.domain.model.SourceId.NOVELIA -> NOVELIA_LOGIN
        com.triread.app.domain.model.SourceId.LEGER -> LEGER_LOGIN
        com.triread.app.domain.model.SourceId.LOCAL, com.triread.app.domain.model.SourceId.PLUGIN -> LOCAL_IMPORT_HINT
    }
}

/**
 * 主界面常驻 + 二级页覆盖栈架构：
 * 底层四个主标签从不因进入详情/阅读器而销毁；返回时底层无需重新组合，只滑出上层覆盖页。
 */
@Composable
fun TriReaderNavHost(navTransition: NavTransitionMode = NavTransitionMode.SLIDE) {
    val app = LocalContext.current.applicationContext as TriReaderApp
    val overlayNavController = rememberNavController()
    val overlayEntry by overlayNavController.currentBackStackEntryAsState()
    val overlayRoute = overlayEntry?.destination?.route
    val isOverlayOpen = overlayRoute != null && overlayRoute != Routes.OVERLAY_START

    var selectedTabName by rememberSaveable { mutableStateOf(MainTab.SHELF.name) }
    val activeTab = MainTab.entries.firstOrNull { it.name == selectedTabName } ?: MainTab.SHELF
    val tabStateHolder = rememberSaveableStateHolder()

    fun selectMainTab(tab: MainTab) {
        selectedTabName = tab.name
    }

    // NavHost 在 LaunchedEffect 中才挂载 graph，首帧极快点击可能抛 Navigation graph has not been set；
    // 统一走安全跳转：失败时延迟重试一次，仍失败则忽略，绝不崩溃。
    val mainHandler = remember { android.os.Handler(android.os.Looper.getMainLooper()) }
    fun navigateOverlay(route: String) {
        val controller = overlayNavController
        try {
            controller.navigate(route)
        } catch (e: Exception) {
            android.util.Log.e("TriNav", "navigate failed first try: $route", e)
            mainHandler.postDelayed({
                try {
                    controller.navigate(route)
                } catch (e2: Exception) {
                    android.util.Log.e("TriNav", "navigate failed retry: $route", e2)
                }
            }, 150L)
        }
    }

    fun popOverlayBack() {
        val controller = overlayNavController
        try {
            controller.popBackStack()
        } catch (_: Exception) {
        }
    }

    MilkyBackground {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding(),
            ) {
                androidx.activity.compose.BackHandler(enabled = !isOverlayOpen && activeTab != MainTab.SHELF) {
                    selectMainTab(MainTab.SHELF)
                }
                Box(modifier = Modifier.weight(1f)) {
                    AnimatedContent(
                        targetState = activeTab,
                        transitionSpec = {
                            (fadeIn(tween(180)) + slideInHorizontally(tween(durationMillis = 200, easing = FastOutSlowInEasing)) { width ->
                                if (targetState.ordinal > initialState.ordinal) width / 16 else -width / 16
                            }).togetherWith(fadeOut(tween(130)))
                        },
                        label = "mainTabSwitch",
                    ) { targetTab ->
                        Box(modifier = Modifier.fillMaxSize()) {
                            tabStateHolder.SaveableStateProvider(key = targetTab.name) {
                                when (targetTab) {
                                    MainTab.DISCOVER -> DiscoverScreen(
                                        onBookClick = { key -> navigateOverlay(Routes.book(key)) },
                                        onVerifyWenku8 = { navigateOverlay(Routes.WENKU8_VERIFY) },
                                        modifier = Modifier,
                                    )
                                    MainTab.SHELF -> ShelfScreen(
                                        onCloudImportClick = { navigateOverlay(Routes.CLOUD_IMPORT) },
                                        onDiscoverClick = { selectMainTab(MainTab.DISCOVER) },
                                        onBookClick = { key -> navigateOverlay(Routes.book(key)) },
                                        onContinue = { book ->
                                            val chapterId = book.lastChapterId
                                            if (chapterId != null) {
                                                navigateOverlay(Routes.reader(book.key, chapterId))
                                            } else {
                                                navigateOverlay(Routes.book(book.key))
                                            }
                                        },
                                        modifier = Modifier,
                                    )
                                    MainTab.LOCAL -> StorageScreen(
                                        onBack = {},
                                        showBack = false,
                                        modifier = Modifier,
                                    )
                                    MainTab.MINE -> SettingsScreen(
                                        onOpenLogin = { source -> navigateOverlay(Routes.login(source)) },
                                        onOpenCloudImport = { navigateOverlay(Routes.CLOUD_IMPORT) },
                                        onOpenContentFilter = { navigateOverlay(Routes.CONTENT_FILTER) },
                        onOpenPlugins = { navigateOverlay(Routes.PLUGINS) },
                                        onOpenDiagnostics = { navigateOverlay(Routes.DIAGNOSTICS) },
                                        onOpenReadingSettings = { navigateOverlay(Routes.READING_SETTINGS) },
                                        onOpenStorage = { navigateOverlay(Routes.STORAGE) },
                                        onOpenTroubleshooting = { navigateOverlay(Routes.TROUBLESHOOTING) },
                                        modifier = Modifier,
                                    )
                                }
                            }
                        }
                    }
                }
                GlassBottomBar(
                    currentRoute = activeTab.route,
                    onTabClick = { tab -> selectMainTab(tab) },
                )
            }

            // 覆盖层 NavHost 首帧常驻组合，确保 overlayNavController.graph 在任何点击前均已设置；
            // 关闭时通过 graphicsLayer translationX 整体移到屏幕右侧外（屏幕外坐标不接收触摸），滑入滑出全程动画。
            val overlayProgress = remember { androidx.compose.animation.core.Animatable(0f) }
            LaunchedEffect(isOverlayOpen) {
                overlayProgress.animateTo(
                    targetValue = if (isOverlayOpen) 1f else 0f,
                    animationSpec = tween(durationMillis = if (isOverlayOpen) 230 else 200, easing = FastOutSlowInEasing),
                )
            }
            Surface(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val p = overlayProgress.value
                        translationX = size.width * (1f - p)
                        alpha = if (p <= 0.001f) 0f else 1f
                    },
                color = MaterialTheme.colorScheme.background,
            ) {
                    NavHost(
                        navController = overlayNavController,
                        startDestination = Routes.OVERLAY_START,
                        enterTransition = { fadeIn(tween(150)) },
                        exitTransition = { fadeOut(tween(120)) },
                        popEnterTransition = { fadeIn(tween(140)) },
                        popExitTransition = { fadeOut(tween(110)) },
                    ) {
                        composable(Routes.OVERLAY_START) {
                            Box(modifier = Modifier.fillMaxSize())
                        }
                        composable(Routes.CLOUD_IMPORT) {
                            CloudImportScreen(
                                onBack = { overlayNavController.popBackStack() },
                                modifier = Modifier.statusBarsPadding(),
                            )
                        }
                        composable(Routes.DIAGNOSTICS) {
                            SourceDiagnosticsScreen(
                                onBack = { overlayNavController.popBackStack() },
                                onVerifyWenku8 = { navigateOverlay(Routes.WENKU8_VERIFY) },
                                modifier = Modifier.statusBarsPadding(),
                            )
                        }
                        composable(Routes.WENKU8_VERIFY) {
                            AccountWebScreen(
                                source = com.triread.app.domain.model.SourceId.WENKU8,
                                onBack = { overlayNavController.popBackStack() },
                                onDone = {
                                    app.container.wenku8Verified.tryEmit(Unit)
                                    overlayNavController.popBackStack()
                                },
                                modifier = Modifier.statusBarsPadding(),
                            )
                        }
                        composable(Routes.ESJ_LOGIN) {
                            AccountWebScreen(
                                source = com.triread.app.domain.model.SourceId.ESJ,
                                onBack = { overlayNavController.popBackStack() },
                                onDone = { overlayNavController.popBackStack() },
                                modifier = Modifier.statusBarsPadding(),
                            )
                        }
                        composable(Routes.LEGER_LOGIN) {
                            LegerLoginScreen(
                                onBack = { overlayNavController.popBackStack() },
                                modifier = Modifier.statusBarsPadding(),
                            )
                        }
                        composable(Routes.LOCAL_IMPORT_HINT) {
                            LaunchedEffect(Unit) { overlayNavController.popBackStack() }
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("请在书架页点击「导入文件」", style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        composable(Routes.NOVELIA_LOGIN) {
                            NoveliaLoginScreen(
                                onBack = { overlayNavController.popBackStack() },
                                modifier = Modifier.statusBarsPadding(),
                            )
                        }
                        composable(Routes.PLUGINS) {
                            PluginSettingsScreen(
                                onBack = { overlayNavController.popBackStack() },
                                onOpenPluginBrowser = { id -> navigateOverlay("plugin_browser/" + android.net.Uri.encode(id)) },
                                modifier = Modifier.statusBarsPadding(),
                            )
                        }
                        composable(
                            route = Routes.PLUGIN_BROWSER,
                            arguments = listOf(navArgument("pluginId") { type = NavType.StringType }),
                        ) { entry ->
                            val pid = entry.arguments?.getString("pluginId").orEmpty()
                            PluginBrowserScreen(
                                pluginId = pid,
                                onBack = { overlayNavController.popBackStack() },
                                onBookClick = { key -> navigateOverlay(Routes.book(key)) },
                                modifier = Modifier.statusBarsPadding(),
                            )
                        }
                        composable(Routes.CONTENT_FILTER) {
                            ContentFilterScreen(
                                onBack = { overlayNavController.popBackStack() },
                                modifier = Modifier.statusBarsPadding(),
                            )
                        }
                        composable(Routes.READING_SETTINGS) {
                            ReadingSettingsScreen(
                                onBack = { overlayNavController.popBackStack() },
                                modifier = Modifier.statusBarsPadding(),
                            )
                        }
                        composable(Routes.STORAGE) {
                            StorageScreen(
                                onBack = { overlayNavController.popBackStack() },
                                modifier = Modifier.statusBarsPadding(),
                            )
                        }
                        composable(Routes.TROUBLESHOOTING) {
                            TroubleshootingScreen(
                                onBack = { overlayNavController.popBackStack() },
                                modifier = Modifier.statusBarsPadding(),
                            )
                        }
                        composable(
                            route = Routes.BOOK,
                            arguments = listOf(navArgument("key") { type = NavType.StringType }),
                        ) { entry ->
                            val key = BookKey.parse(entry.arguments?.getString("key").orEmpty())
                            if (key == null) {
                                InvalidRoute(onBack = { overlayNavController.popBackStack() })
                            } else {
                                DetailScreen(
                                    key = key,
                                    onBack = { overlayNavController.popBackStack() },
                                    onRead = { bookKey, chapterId ->
                                        navigateOverlay(Routes.reader(bookKey, chapterId))
                                    },
                                    onVerifyWenku8 = { navigateOverlay(Routes.WENKU8_VERIFY) },
                                    modifier = Modifier.statusBarsPadding(),
                                )
                            }
                        }
                        composable(
                            route = Routes.READER,
                            arguments = listOf(
                                navArgument("key") { type = NavType.StringType },
                                navArgument("chapter") { type = NavType.StringType },
                            ),
                        ) { entry ->
                            val key = BookKey.parse(entry.arguments?.getString("key").orEmpty())
                            val chapterId = entry.arguments?.getString("chapter").orEmpty()
                            if (key == null || chapterId.isBlank()) {
                                InvalidRoute(onBack = { overlayNavController.popBackStack() })
                            } else {
                                ReaderScreen(
                                    key = key,
                                    chapterId = chapterId,
                                    onBack = { overlayNavController.popBackStack() },
                                    modifier = Modifier,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

@Composable
private fun InvalidRoute(onBack: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "页面不存在",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = onBack) { Text("返回") }
        }
    }
}

@Composable
private fun GlassBottomBar(
    currentRoute: String,
    onTabClick: (MainTab) -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            shadowElevation = 0.dp,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(58.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MainTab.entries.forEach { tab ->
                    val selected = currentRoute == tab.route
                    val targetTint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    val tint by animateColorAsState(
                        targetValue = targetTint,
                        animationSpec = tween(durationMillis = 180),
                        label = "tabTint",
                    )
                    val barColor by animateColorAsState(
                        targetValue = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                        animationSpec = tween(durationMillis = 180),
                        label = "tabIndicator",
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { onTabClick(tab) }
                            .padding(vertical = 5.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = tab.label,
                            tint = tint,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = tint,
                        )
                        Spacer(Modifier.height(2.dp))
                        Box(
                            modifier = Modifier
                                .width(16.dp)
                                .height(2.dp)
                                .clip(CircleShape)
                                .background(barColor),
                        )
                    }
                }
            }
        }
    }
}
