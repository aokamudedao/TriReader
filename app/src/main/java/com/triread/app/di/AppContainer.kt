package com.triread.app.di

import android.app.Application
import androidx.room.Room
import com.triread.app.BuildConfig
import com.triread.app.data.local.AccountStore
import com.triread.app.data.local.ReaderSettingsStore
import com.triread.app.data.local.TriReaderDatabase
import com.triread.app.data.network.HttpClientFactory
import com.triread.app.data.network.PersistentCookieJar
import com.triread.app.data.source.esj.EsjSession
import com.triread.app.data.source.esj.EsjSource
import com.triread.app.data.source.novelia.NoveliaAuth
import com.triread.app.data.source.novelia.NoveliaSource
import com.triread.app.data.source.wenku8.Wenku8Session
import com.triread.app.data.source.wenku8.Wenku8Source
import com.triread.app.domain.model.SourceId
import com.triread.app.domain.repository.BookmarkRepository
import com.triread.app.domain.repository.BookRepository
import com.triread.app.domain.repository.CatalogRepository
import com.triread.app.domain.repository.ChapterRepository
import com.triread.app.domain.repository.DownloadManager
import com.triread.app.domain.repository.ShelfRepository
import com.triread.app.domain.repository.SourceRegistry
import com.triread.app.domain.repository.StorageRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.serialization.json.Json

/**
 * Manual dependency container. Constructed on the main thread from Application.onCreate:
 * Wenku8Session reads the WebView default User-Agent lazily during HttpClientFactory creation.
 */
class AppContainer(val application: Application) {
    val applicationScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val json: Json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        explicitNulls = false
        encodeDefaults = true
        isLenient = true
    }

    val accountStore: AccountStore = AccountStore(application)

    val wenku8Session: Wenku8Session = Wenku8Session(application)

    val esjSession: EsjSession = EsjSession(application)

    /** Emitted from the WebView verification screen so listeners can retry Wenku8 requests. */
    val wenku8Verified: MutableSharedFlow<Unit> = MutableSharedFlow(extraBufferCapacity = 4)

    val noveliaCookieJar: PersistentCookieJar = PersistentCookieJar(application)

    private val httpClients: HttpClientFactory =
        HttpClientFactory(
            wenku8UserAgent = wenku8Session.userAgent,
            debugProxyPort = BuildConfig.DEBUG_PROXY_PORT,
            wenku8CookieJar = wenku8Session.cookieJar,
            esjCookieJar = esjSession.cookieJar,
            noveliaCookieJar = noveliaCookieJar,
            noveliaToken = { accountStore.token(SourceId.NOVELIA) },
            legerToken = { accountStore.token(SourceId.LEGER) },
            noveliaTokenRefresher = { failed -> noveliaAuth.refreshSync(failed) },
        )

    val noveliaAuth: NoveliaAuth = NoveliaAuth(
        client = httpClients.auth(),
        cookieJar = noveliaCookieJar,
        currentToken = { accountStore.token(SourceId.NOVELIA) },
        onTokenRefreshed = { token -> accountStore.updateToken(SourceId.NOVELIA, token) },
    )

    suspend fun logoutNovelia() {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            noveliaAuth.logoutSync()
        }
        accountStore.logout(SourceId.NOVELIA)
        noveliaBridgeReset()
    }

    fun noveliaBridgeReset() = httpClients.noveliaBridge.resetProbe()

    fun noveliaRouteLabel(): String = httpClients.noveliaBridge.lastRoute

    val database: TriReaderDatabase by lazy {
        Room.databaseBuilder(application, TriReaderDatabase::class.java, "trireader.db")
            .addMigrations(*TriReaderDatabase.ALL_MIGRATIONS)
            .build()
    }

    val settingsStore: ReaderSettingsStore by lazy { ReaderSettingsStore(application, json) }

    val localBookStore: com.triread.app.data.local.LocalBookStore by lazy {
        com.triread.app.data.local.LocalBookStore(application, json)
    }

    val localBookSource: com.triread.app.data.source.local.LocalBookSource by lazy {
        com.triread.app.data.source.local.LocalBookSource(localBookStore)
    }

    val localBookImporter: com.triread.app.data.local.LocalBookImporter by lazy {
        com.triread.app.data.local.LocalBookImporter(application, localBookStore)
    }

    val legerSource: com.triread.app.data.source.novalpie.NovalpieSource by lazy {
        com.triread.app.data.source.novalpie.NovalpieSource(
            client = httpClients.leger(),
            tokenProvider = { accountStore.token(SourceId.LEGER) },
        )
    }

    val pluginBridge: com.triread.app.data.plugin.PluginBridge by lazy { com.triread.app.data.plugin.DefaultPluginBridge() }
    val pluginManager: com.triread.app.data.plugin.PluginManager by lazy {
        com.triread.app.data.plugin.PluginManager(application, pluginBridge)
    }
    val pluginBookSource: com.triread.app.data.source.plugin.PluginBookSource by lazy {
        com.triread.app.data.source.plugin.PluginBookSource(pluginManager)
    }

    val sources: SourceRegistry by lazy {
        SourceRegistry(
            linkedMapOf(
                SourceId.ESJ to EsjSource(httpClients.esj()),
                SourceId.WENKU8 to Wenku8Source(httpClients.wenku8Wap()),
                SourceId.NOVELIA to NoveliaSource(httpClients.novelia()),
                SourceId.LEGER to legerSource,
                SourceId.LOCAL to localBookSource,
                SourceId.PLUGIN to pluginBookSource,
            ),
        )
    }

    val bookRepository: BookRepository by lazy {
        BookRepository(sources, database.cacheDao(), json)
    }

    val chapterRepository: ChapterRepository by lazy {
        ChapterRepository(sources, database.cacheDao(), json)
    }

    val cloudShelfRepository: com.triread.app.domain.repository.CloudShelfRepository by lazy {
        com.triread.app.domain.repository.CloudShelfRepository(
            noveliaClient = httpClients.novelia(),
            wenku8Client = httpClients.wenku8(wenku8Session.cookieJar),
            prepareWenku8Cookies = {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                    wenku8Session.importFromWebView()
                }
            },
            hasNoveliaToken = { !accountStore.token(SourceId.NOVELIA).isNullOrBlank() },
        )
    }

    val shelfRepository: ShelfRepository by lazy {
        ShelfRepository(database.shelfDao())
    }

    val bookmarkRepository: BookmarkRepository by lazy {
        BookmarkRepository(database.bookmarkDao())
    }

    val downloadManager: DownloadManager by lazy {
        DownloadManager(chapterRepository, database.downloadDao(), applicationScope)
    }

    val storageRepository: StorageRepository by lazy {
        StorageRepository(database.cacheDao(), database.bookmarkDao(), downloadManager)
    }

    val catalogRepository: CatalogRepository by lazy {
        CatalogRepository(sources)
    }
}
