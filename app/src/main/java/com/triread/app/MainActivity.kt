package com.triread.app

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.triread.app.domain.model.PerfRuntimeConfig
import com.triread.app.domain.model.ReaderSettings
import com.triread.app.ui.components.LocalGlassEffect
import com.triread.app.ui.components.LocalPerfConfig
import com.triread.app.ui.navigation.TriReaderNavHost
import com.triread.app.ui.theme.TriReaderTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN,
        )
        enableEdgeToEdge()
        val container = (application as TriReaderApp).container
        setContent {
            val settings by container.settingsStore.settings
                .collectAsStateWithLifecycle(initialValue = ReaderSettings())
            TriReaderTheme(theme = settings.appTheme) {
                CompositionLocalProvider(
                    LocalGlassEffect provides settings.glassEffect,
                    LocalPerfConfig provides PerfRuntimeConfig.from(settings),
                ) {
                    TriReaderNavHost(navTransition = settings.navTransition)
                }
            }
        }
    }

}
