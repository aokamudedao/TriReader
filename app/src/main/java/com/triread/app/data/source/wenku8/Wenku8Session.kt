package com.triread.app.data.source.wenku8

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

data class Wenku8VerificationState(
    val verified: Boolean = false,
    val verifiedAt: Long? = null,
)

/**
 * Holds the Wenku8 Cookie jar in memory only. Cookies are harvested from the user's
 * completed WebView verification (and optional login), then reused by OkHttp with the
 * exact same User-Agent that the WebView used.
 */
class Wenku8Session(context: Context) {
    private val appContext = context.applicationContext

    @Volatile
    private var cachedUserAgent: String? = null

    val userAgent: String
        get() = cachedUserAgent ?: synchronized(this) {
            cachedUserAgent ?: WebSettings.getDefaultUserAgent(appContext).also { cachedUserAgent = it }
        }

    val cookieJar = Wenku8CookieJar()

    private val _verificationState = MutableStateFlow(Wenku8VerificationState())
    val verificationState: StateFlow<Wenku8VerificationState> = _verificationState.asStateFlow()

    /**
     * Copies cookies from the system WebView store into our in-memory OkHttp jar.
     * Must be called on the main thread (WebView/CookieManager requirement).
     */
    fun importFromWebView(pageUrl: String? = null): String {
        val manager = CookieManager.getInstance()
        val urls = buildList {
            add(BASE_URL)
            add("http://www.wenku8.net/")
            pageUrl?.takeIf { it.startsWith("http://") || it.startsWith("https://") }?.let(::add)
        }.distinct()

        var imported = false
        val headers = mutableListOf<String>()
        urls.forEach { urlString ->
            val url = urlString.toHttpUrlOrNull() ?: return@forEach
            if (url.host != "wenku8.net" && !url.host.endsWith(".wenku8.net")) return@forEach
            val header = runCatching { manager.getCookie(urlString) }.getOrNull().orEmpty()
            if (header.isNotBlank()) {
                cookieJar.seedFromHeader(url, header)
                headers += header
                imported = true
            }
        }
        runCatching { manager.flush() }
        if (imported || cookieJar.hasCookies()) {
            _verificationState.value = Wenku8VerificationState(
                verified = true,
                verifiedAt = System.currentTimeMillis(),
            )
        }
        return headers.joinToString("; ")
    }

    /** Returns a display label when the imported cookies include a logged-in Wenku8 account. */
    fun loginLabel(cookieHeader: String): String? = loginLabelFromCookie(cookieHeader)

    fun clear() {
        cookieJar.clear()
        _verificationState.value = Wenku8VerificationState()
    }

    companion object {
        const val BASE_URL = "https://www.wenku8.net/"
        const val HOST = "www.wenku8.net"

        fun loginLabelFromCookie(cookieHeader: String): String? {
            if (cookieHeader.isBlank()) return null
            val pairs = cookieHeader.split(';').mapNotNull { part ->
                val index = part.indexOf('=')
                if (index <= 0) null else part.substring(0, index).trim() to part.substring(index + 1).trim()
            }.toMap()
            val hasLogin = pairs.keys.any {
                it.equals("jieqiUserInfo", true) || it.equals("jieqiUserKey", true) || it.equals("jieqiUserName", true)
            }
            if (!hasLogin) return null
            val rawName = pairs.entries.firstOrNull { it.key.equals("jieqiUserName", true) }?.value
                ?: pairs.entries.firstOrNull { it.key.equals("jieqiUserInfo", true) }?.value
                    ?.split(',')?.firstOrNull { it.contains("jieqiUserName") }
                    ?.substringAfter("jieqiUserName")?.substringAfter("|")?.trim()
            return rawName?.let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrNull() }
                ?.trim()?.takeIf { it.isNotEmpty() }
                ?: "已登录"
        }
    }
}

class Wenku8CookieJar : CookieJar {
    private val cookies = mutableListOf<Cookie>()

    @Synchronized
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        cookies.forEach(::put)
    }

    @Synchronized
    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val now = System.currentTimeMillis()
        cookies.removeAll { it.expiresAt < now }
        return cookies.filter { it.matches(url) }
    }

    @Synchronized
    fun seedFromHeader(url: HttpUrl, cookieHeader: String) {
        cookieHeader.split(';').forEach { part ->
            val separator = part.indexOf('=')
            if (separator <= 0) return@forEach
            val name = part.substring(0, separator).trim()
            val value = part.substring(separator + 1).trim()
            if (name.isEmpty() || value.isEmpty()) return@forEach
            val cookie = runCatching {
                Cookie.Builder()
                    .domain(url.host)
                    .path("/")
                    .name(name)
                    .value(value)
                    .build()
            }.getOrNull() ?: return@forEach
            put(cookie)
        }
    }

    @Synchronized
    fun hasCookies(): Boolean = cookies.isNotEmpty()

    @Synchronized
    fun clear() {
        cookies.clear()
    }

    private fun put(cookie: Cookie) {
        cookies.removeAll {
            it.name == cookie.name &&
                it.domain == cookie.domain &&
                it.path == cookie.path
        }
        cookies.add(cookie)
    }
}
