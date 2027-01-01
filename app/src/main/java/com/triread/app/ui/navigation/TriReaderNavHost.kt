package com.triread.app.ui.navigation

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.triread.app.TriReaderApp
import com.triread.app.domain.model.BookKey
import com.triread.app.ui.components.MilkyBackground
import com.triread.app.ui.detail.DetailScreen
import com.triread.app.ui.diagnostics.SourceDiagnosticsScreen
import com.triread.app.ui.discover.DiscoverScreen
import com.triread.app.ui.reader.ReaderScreen
import com.triread.app.ui.settings.ContentFilterScreen
import com.triread.app.ui.settings.ReadingSettingsScreen
import com.triread.app.ui.settings.SettingsScreen
import com.triread.app.ui.settings.StorageScreen
import com.triread.app.ui.settings.TroubleshootingScreen
import com.triread.app.ui.account.AccountWebScreen
import com.triread.app.ui.account.NoveliaLoginScreen
import com.triread.app.ui.shelf.ShelfScreen
import com.triread.app.ui.shelf.CloudImportScreen
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.navigation.NavBackStackEntry
import com.triread.app.domain.model.NavTransitionMode
import com.triread.app.ui.components.LocalPerfConfig
import com.triread.app.ui.components.glassCardBorder
import com.triread.app.ui.components.glassSurfaceColor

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
    const val MAIN = "main"
    const val DIAGNOSTICS = "diagnostics"
    const val CLOUD_IMPORT = "cloud_import"
    const val READING_SETTINGS = "reading_settings"
    const val CONTENT_FILTER = "content_filter"
    const val STORAGE = "storage"
    const val TROUBLESHOOTING = "troubleshooting"
    const val WENKU8_VERIFY = "wenku8_verify"
    const val ESJ_LOGIN = "esj_login"
    const val NOVELIA_LOGIN = "novelia_login"
    const val BOOK = "book?key={key}"
    const val READER = "reader?key={key}&chapter={chapter}"

    fun book(key: BookKey): String = "book?key=${Uri.encode(key.canonical)}"

    fun reader(key: BookKey, chapterId: String): String =
        "reader?key=${Uri.encode(key.canonical)}&chapter=${Uri.encode(chapterId)}"

    fun login(source: com.triread.app.domain.model.SourceId): String = when (source) {
        com.triread.app.domain.model.SourceId.ESJ -> ESJ_LOGIN
        com.triread.app.domain.model.SourceId.WENKU8 -> WENKU8_VERIFY
        com.triread.app.domain.model.SourceId.NOVELIA -> NOVELIA_LOGIN
    }
}

private val mainTabOrder = listOf("discover", "shelf", "local", "mine")

private fun AnimatedContentTransitionScope<NavBackStackEntry>.tabForward(fallback: Boolean): Boolean {
    val from = mainTabOrder.indexOf(initialState.destination.route)
    val to = mainTabOrder.indexOf(targetState.destination.route)
    return if (from >= 0 && to >= 0 && from != to) to > from else fallback
}

private fun AnimatedContentTransitionScope<NavBackStackEntry>.pageEnter(mode: NavTransitionMode, forwardFallback: Boolean): EnterTransition {
    val forward = tabForward(forwardFallback)
    val fraction = if (mainTabOrder.contains(initialState.destination.route) && mainTabOrder.contains(targetState.destination.route)) 0.20f else 0.32f
    return when (mode) {
        NavTransitionMode.NONE -> EnterTransition.None
        NavTransitionMode.SLIDE -> slideInHorizontally(
            animationSpec = tween(durationMillis = 210, easing = FastOutSlowInEasing),
            initialOffsetX = { width -> if (forward) (width * fraction).toInt() else -(width * fraction).toInt() },
        )
        NavTransitionMode.FADE -> fadeIn(animationSpec = tween(150), initialAlpha = 0.65f) + slideInHorizontally(
            animationSpec = tween(160, easing = FastOutSlowInEasing),
            initialOffsetX = { width -> (width * 0.04f).toInt() },
        )
    }
}

private fun AnimatedContentTransitionScope<NavBackStackEntry>.pageExit(mode: NavTransitionMode, forwardFallback: Boolean): ExitTransition {
    val forward = tabForward(forwardFallback)
    val fraction = if (mainTabOrder.contains(initialState.destination.route) && mainTabOrder.contains(targetState.destination.route)) 0.20f else 0.32f
    return when (mode) {
        NavTransitionMode.NONE -> ExitTransition.None
        NavTransitionMode.SLIDE -> slideOutHorizontally(
            animationSpec = tween(durationMillis = 210, easing = FastOutSlowInEasing),
            targetOffsetX = { width -> if (forward) -(width * fraction).toInt() else (width * fraction).toInt() },
        )
        NavTransitionMode.FADE -> fadeOut(animationSpec = tween(120), targetAlpha = 0.65f)
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun TriReaderNavHost(navTransition: NavTransitionMode = NavTransitionMode.SLIDE) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: Routes.MAIN
    val showBottomBar = currentRoute == Routes.MAIN
    val app = LocalContext.current.applicationContext as TriReaderApp
    val perfConfig = LocalPerfConfig.current

    // 底部四个主标签不再走 NavController 切栈：直接切换常驻容器内的选中页，
    // 避免每次切换都销毁 ViewModel、重发网络请求或重建 3D 书架。
    // 使用可保存枚举名的状态，进程重建后仍能恢复所在标签。
    var selectedTabName by rememberSaveable { mutableStateOf(MainTab.SHELF.name) }
    val activeTab = MainTab.entries.firstOrNull { it.name == selectedTabName } ?: MainTab.SHELF

    MilkyBackground {
        Scaffold(
            containerColor = Color.Transparent,
            bottomBar = {
                if (showBottomBar) {
                    GlassBottomBar(
                        currentRoute = activeTab.route,
                        onTabClick = { tab -> selectedTabName = tab.name },
                    )
                }
            },
        ) { innerPadding ->
            NavHost(
                navController = navController,
                startDestination = Routes.MAIN,
                enterTransition = { pageEnter(navTransition, forwardFallback = true) },
                exitTransition = { pageExit(navTransition, forwardFallback = true) },
                popEnterTransition = { pageEnter(navTransition, forwardFallback = false) },
                popExitTransition = { pageExit(navTransition, forwardFallback = false) },
            ) {
                composable(Routes.MAIN) {
                    // 在发现/本地/我的标签按系统返回先回到书架，再按一次才退出，避免误触直接退到桌面。
                    androidx.activity.compose.BackHandler(enabled = activeTab != MainTab.SHELF) {
                        selectedTabName = MainTab.SHELF.name
                    }
                    val pagerState = rememberPagerState(
                        initialPage = MainTab.SHELF.ordinal,
                        pageCount = { MainTab.entries.size },
                    )
                    LaunchedEffect(activeTab, perfConfig.keepAliveTabs) {
                        if (pagerState.currentPage != activeTab.ordinal) {
                            pagerState.scrollToPage(activeTab.ordinal)
                        }
                    }
                    // 仅对切入页做极短透明度渐入（无位移双页叠加），流畅模式下完全关闭离屏层。
                    val tabAlpha = remember { androidx.compose.animation.core.Animatable(1f) }
                    LaunchedEffect(activeTab, perfConfig.quickTabFade) {
                        if (perfConfig.quickTabFade) {
                            tabAlpha.snapTo(0.55f)
                            tabAlpha.animateTo(1f, tween(135, easing = androidx.compose.animation.core.LinearOutSlowInEasing))
                        } else {
                            tabAlpha.snapTo(1f)
                        }
                    }

                    HorizontalPager(
                        state = pagerState,
                        userScrollEnabled = false,
                        beyondViewportPageCount = if (perfConfig.keepAliveTabs) MainTab.entries.size - 1 else 0,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { alpha = tabAlpha.value },
                    ) { page ->
                        val tab = MainTab.entries[page]
                        // 非常驻模式下仅保留当前标签页的组合；常驻模式下四页全部保活。
                        val isCurrent = page == pagerState.currentPage
                        if (perfConfig.keepAliveTabs || isCurrent) {
                            when (tab) {
                                MainTab.DISCOVER -> DiscoverScreen(
                                    onBookClick = { key -> navController.navigate(Routes.book(key)) },
                                    onVerifyWenku8 = { navController.navigate(Routes.WENKU8_VERIFY) },
                                    modifier = Modifier.padding(innerPadding),
                                )
                                MainTab.SHELF -> ShelfScreen(
                                    onCloudImportClick = { navController.navigate(Routes.CLOUD_IMPORT) },
                                    onDiscoverClick = { selectedTabName = MainTab.DISCOVER.name },
                                    onBookClick = { key -> navController.navigate(Routes.book(key)) },
                                    onContinue = { book ->
                                        val chapterId = book.lastChapterId
                                        if (chapterId != null) {
                                            navController.navigate(Routes.reader(book.key, chapterId))
                                        } else {
                                            navController.navigate(Routes.book(book.key))
                                        }
                                    },
                                    modifier = Modifier.padding(innerPadding),
                                )
                                MainTab.LOCAL -> StorageScreen(
                                    onBack = {},
                                    showBack = false,
                                    modifier = Modifier.padding(innerPadding),
                                )
                                MainTab.MINE -> SettingsScreen(
                                    onOpenLogin = { source -> navController.navigate(Routes.login(source)) },
                                    onOpenCloudImport = { navController.navigate(Routes.CLOUD_IMPORT) },
                                    onOpenContentFilter = { navController.navigate(Routes.CONTENT_FILTER) },
                                    onOpenDiagnostics = { navController.navigate(Routes.DIAGNOSTICS) },
                                    onOpenReadingSettings = { navController.navigate(Routes.READING_SETTINGS) },
                                    onOpenStorage = { navController.navigate(Routes.STORAGE) },
                                    onOpenTroubleshooting = { navController.navigate(Routes.TROUBLESHOOTING) },
                                    modifier = Modifier.padding(innerPadding),
                                )
                            }
                        }
                    }
                }
                composable(Routes.CLOUD_IMPORT) {
                    CloudImportScreen(
                        onBack = { navController.popBackStack() },
                        modifier = Modifier.padding(innerPadding),
                    )
                }
                composable(Routes.DIAGNOSTICS) {
                    SourceDiagnosticsScreen(
                        onBack = { navController.popBackStack() },
                        onVerifyWenku8 = { navController.navigate(Routes.WENKU8_VERIFY) },
                        modifier = Modifier.padding(innerPadding),
                    )
                }
                composable(Routes.WENKU8_VERIFY) {
                    AccountWebScreen(
                        source = com.triread.app.domain.model.SourceId.WENKU8,
                        onBack = { navController.popBackStack() },
                        onDone = {
                            app.container.wenku8Verified.tryEmit(Unit)
                            navController.popBackStack()
                        },
                    )
                }
                composable(Routes.ESJ_LOGIN) {
                    AccountWebScreen(
                        source = com.triread.app.domain.model.SourceId.ESJ,
                        onBack = { navController.popBackStack() },
                        onDone = { navController.popBackStack() },
                    )
                }
                composable(Routes.NOVELIA_LOGIN) {
                    NoveliaLoginScreen(
                        onBack = { navController.popBackStack() },
                    )
                }
                composable(Routes.CONTENT_FILTER) {
                    ContentFilterScreen(
                        onBack = { navController.popBackStack() },
                        modifier = Modifier.padding(innerPadding),
                    )
                }
                composable(Routes.READING_SETTINGS) {
                    ReadingSettingsScreen(
                        onBack = { navController.popBackStack() },
                        modifier = Modifier.padding(innerPadding),
                    )
                }
                composable(Routes.STORAGE) {
                    StorageScreen(
                        onBack = { navController.popBackStack() },
                        modifier = Modifier.padding(innerPadding),
                    )
                }
                composable(Routes.TROUBLESHOOTING) {
                    TroubleshootingScreen(
                        onBack = { navController.popBackStack() },
                        modifier = Modifier.padding(innerPadding),
                    )
                }
                composable(
                    route = Routes.BOOK,
                    arguments = listOf(navArgument("key") { type = NavType.StringType }),
                ) { entry ->
                    val key = BookKey.parse(entry.arguments?.getString("key").orEmpty())
                    if (key == null) {
                        InvalidRoute(onBack = { navController.popBackStack() })
                    } else {
                        DetailScreen(
                            key = key,
                            onBack = { navController.popBackStack() },
                            onRead = { bookKey, chapterId ->
                                navController.navigate(Routes.reader(bookKey, chapterId))
                            },
                            onVerifyWenku8 = { navController.navigate(Routes.WENKU8_VERIFY) },
                            modifier = Modifier.padding(innerPadding),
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
                        InvalidRoute(onBack = { navController.popBackStack() })
                    } else {
                        ReaderScreen(
                            key = key,
                            chapterId = chapterId,
                            onBack = { navController.popBackStack() },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InvalidRoute(onBack: () -> Unit) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "链接无效或已失效",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = onBack) { Text("返回") }
        }
    }
}

/** 悬浮式乳白玻璃四栏底部导航（发现 / 书架 / 本地 / 我的）。 */
@Composable
private fun GlassBottomBar(
    currentRoute: String,
    onTabClick: (MainTab) -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 10.dp),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            color = glassSurfaceColor(0.86f),
            border = glassCardBorder(),
            shadowElevation = 0.dp,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MainTab.entries.forEach { tab ->
                    val selected = currentRoute == tab.route
                    val tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(18.dp))
                            .clickable { onTabClick(tab) }
                            .padding(vertical = 6.dp),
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
                        Spacer(Modifier.height(3.dp))
                        Box(
                            modifier = Modifier
                                .width(16.dp)
                                .height(2.dp)
                                .clip(CircleShape)
                                .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent),
                        )
                    }
                }
            }
        }
    }
}