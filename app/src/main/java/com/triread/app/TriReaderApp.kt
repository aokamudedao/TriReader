package com.triread.app

import android.app.Application
import com.triread.app.di.AppContainer
import com.triread.app.util.AppLog

class TriReaderApp : Application() {
    val container: AppContainer by lazy(LazyThreadSafetyMode.NONE) { AppContainer(this) }

    override fun onCreate() {
        super.onCreate()
        AppLog.init(this)
        AppLog.installCrashHandler()
        AppLog.i("App", "Application.onCreate 完成")
        // Restore WebView cookies for sources the user already signed in to.
        runCatching {
            if (container.accountStore.isLoggedIn(com.triread.app.domain.model.SourceId.WENKU8)) {
                container.wenku8Session.importFromWebView()
            }
            if (container.accountStore.isLoggedIn(com.triread.app.domain.model.SourceId.ESJ)) {
                container.esjSession.importFromWebView()
            }
        }
    }
}
