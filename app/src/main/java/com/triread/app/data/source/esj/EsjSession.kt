package com.triread.app.data.source.esj

import android.content.Context
import android.webkit.CookieManager
import com.triread.app.data.source.wenku8.Wenku8CookieJar
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Holds ESJ Zone cookies in an in-memory OkHttp jar, seeded from the system WebView
 * after the user completes login in the embedded account screen.
 */
class EsjSession(context: Context) {
    @Suppress("unused")
    private val appContext = context.applicationContext

    val cookieJar = Wenku8CookieJar()

    /** Copies esjzone cookies from WebView into the OkHttp jar and returns the merged header. */
    fun importFromWebView(pageUrl: String? = null): String {
        val manager = CookieManager.getInstance()
        val urls = buildList {
            add(EsjSource.DEFAULT_BASE_URL + "/")
            add("https://www.esjzone.cc/")
            add("https://www.esjzone.me/")
            pageUrl?.takeIf { it.startsWith("http://") || it.startsWith("https://") }?.let(::add)
        }.distinct()

        val headers = mutableListOf<String>()
        urls.forEach { urlString ->
            val url = urlString.toHttpUrlOrNull() ?: return@forEach
            if (url.host != "esjzone.one" && !url.host.endsWith(".esjzone.one") &&
                url.host != "esjzone.cc" && !url.host.endsWith(".esjzone.cc") &&
                url.host != "esjzone.me" && !url.host.endsWith(".esjzone.me")
            ) {
                return@forEach
            }
            val header = runCatching { manager.getCookie(urlString) }.getOrNull().orEmpty()
            if (header.isNotBlank()) {
                cookieJar.seedFromHeader(url, header)
                headers += header
            }
        }
        runCatching { manager.flush() }
        return headers.joinToString("; ")
    }

    /** esjzone sets e_key / e_token / last_uid only after a successful member login. */
    fun loginLabel(cookieHeader: String): String? = loginLabelFromCookie(cookieHeader)

    fun clear() {
        cookieJar.clear()
    }

    companion object {
        const val BASE_URL = "https://www.esjzone.one/"
        const val LOGIN_URL = "https://www.esjzone.one/my/login"

        fun loginLabelFromCookie(cookieHeader: String): String? {
            if (cookieHeader.isBlank()) return null
            val names = cookieHeader.split(';').mapNotNull { part ->
                val index = part.indexOf('=')
                if (index <= 0) null else part.substring(0, index).trim()
            }
            val loggedIn = names.any {
                it.equals("e_key", true) || it.equals("e_token", true) || it.equals("last_uid", true)
            }
            return if (loggedIn) "已登录" else null
        }
    }
}
