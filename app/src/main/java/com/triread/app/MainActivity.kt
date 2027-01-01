package com.triread.app

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.triread.app.domain.model.NavTransitionMode
import com.triread.app.domain.model.AppTheme
import com.triread.app.domain.model.PerfRuntimeConfig
import com.triread.app.ui.components.LocalGlassEffect
import com.triread.app.ui.components.LocalPerfConfig
import com.triread.app.ui.navigation.TriReaderNavHost
import com.triread.app.ui.theme.TriReaderTheme
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** 仅影响全局外壳的设置项：只有这些字段变化才重组根 Composable，其他阅读设置变更不打扰全局导航树。 */
private data class AppShellConfig(
    val appTheme: AppTheme,
    val glassEffect: Boolean,
    val navTransition: NavTransitionMode,
    val perfConfig: PerfRuntimeConfig,
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN,
        )
        enableEdgeToEdge()
        val container = (application as TriReaderApp).container
        val shellFlow = container.settingsStore.settings
            .map {
                AppShellConfig(
                    appTheme = it.appTheme,
                    glassEffect = it.glassEffect,
                    navTransition = it.navTransition,
                    perfConfig = PerfRuntimeConfig.from(it),
                )
            }
            .distinctUntilChanged()
        setContent {
            val shell by shellFlow.collectAsStateWithLifecycle(
                initialValue = AppShellConfig(
                    appTheme = AppTheme.WARM,
                    glassEffect = true,
                    navTransition = NavTransitionMode.SLIDE,
                    perfConfig = PerfRuntimeConfig(),
                ),
            )
            TriReaderTheme(theme = shell.appTheme) {
                CompositionLocalProvider(
                    LocalGlassEffect provides shell.glassEffect,
                    LocalPerfConfig provides shell.perfConfig,
                ) {
                    TriReaderNavHost(navTransition = shell.navTransition)
                }
            }
        }
    }
}
