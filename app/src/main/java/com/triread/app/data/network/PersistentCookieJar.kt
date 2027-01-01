package com.triread.app.data.network

import android.content.Context
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl

/**
 * Lightweight persistent cookie jar backed by SharedPreferences, with an in-memory index so
 * per-request cookie lookups never touch disk. Used for the Novelia auth session so refresh
 * cookies survive process restarts and are shared between the auth and API clients.
 */
class PersistentCookieJar(
    context: Context,
    private val prefsName: String = PREFS_NAME,
) : CookieJar {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val store = ConcurrentHashMap<String, MutableMap<String, StoredCookie>>()

    init {
        loadAll()
    }

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        val now = System.currentTimeMillis()
        val domainMap = store.getOrPut(url.host) { ConcurrentHashMap() }
        var changed = false
        for (cookie in cookies) {
            val key = cookieKey(cookie)
            if (cookie.expiresAt <= now) {
                if (domainMap.remove(key) != null) changed = true
            } else {
                val stored = StoredCookie(
                    name = cookie.name,
                    value = cookie.value,
                    domain = cookie.domain,
                    path = cookie.path,
                    expiresAt = cookie.expiresAt,
                    secure = cookie.secure,
                    httpOnly = cookie.httpOnly,
                    hostOnly = cookie.hostOnly,
                    originHost = url.host,
                )
                domainMap[key] = stored
                changed = true
            }
        }
        if (changed) persist()
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val now = System.currentTimeMillis()
        val result = mutableListOf<Cookie>()
        val staleKeys = mutableListOf<Pair<String, String>>()
        for ((originHost, domainMap) in store) {
            for ((key, stored) in domainMap) {
                if (stored.expiresAt <= now) {
                    staleKeys += originHost to key
                    continue
                }
                val cookie = stored.toCookie()
                if (cookie.matches(url)) result += cookie
            }
        }
        if (staleKeys.isNotEmpty()) {
            for ((origin, key) in staleKeys) store[origin]?.remove(key)
            persist()
        }
        return result
    }

    /** Removes cookies whose origin host or domain matches the given suffix (e.g. "novelia.cc"). */
    fun clearForDomain(domainSuffix: String) {
        val suffix = domainSuffix.removePrefix(".").lowercase()
        val matching = store.keys.filter { host ->
            val lower = host.lowercase()
            lower == suffix || lower.endsWith(".$suffix") ||
                store[host].orEmpty().values.any { it.domain.trimStart('.').lowercase() == suffix }
        }
        if (matching.isNotEmpty()) {
            matching.forEach { store.remove(it) }
            persist()
        }
    }

    fun clearAll() {
        store.clear()
        prefs.edit().clear().apply()
    }

    private fun loadAll() {
        store.clear()
        val raw = prefs.getString(KEY_COOKIES, null) ?: return
        val now = System.currentTimeMillis()
        runCatching {
            val list = json.decodeFromString<List<StoredCookie>>(raw)
            for (item in list) {
                if (item.expiresAt > now) {
                    store.getOrPut(item.originHost) { ConcurrentHashMap() }[cookieKey(item)] = item
                }
            }
        }
    }

    private fun persist() {
        val flat = store.values.flatMap { it.values }
        val encoded = runCatching { json.encodeToString(flat) }.getOrNull() ?: return
        prefs.edit().putString(KEY_COOKIES, encoded).apply()
    }

    private fun cookieKey(cookie: Cookie): String = "${cookie.name}|${cookie.domain}|${cookie.path}"

    private fun cookieKey(c: StoredCookie): String = "${c.name}|${c.domain}|${c.path}"

    private fun StoredCookie.toCookie(): Cookie = Cookie.Builder()
        .name(name)
        .value(value)
        .domain(domain)
        .path(path)
        .expiresAt(expiresAt)
        .apply {
            if (secure) secure()
            if (httpOnly) httpOnly()
            if (hostOnly) hostOnlyDomain(domain.removePrefix("."))
        }
        .build()

    @Serializable
    private data class StoredCookie(
        val name: String,
        val value: String,
        val domain: String,
        val path: String,
        val expiresAt: Long,
        val secure: Boolean = false,
        val httpOnly: Boolean = false,
        val hostOnly: Boolean = true,
        val originHost: String,
    )

    private companion object {
        const val PREFS_NAME = "triread_novelia_cookies"
        const val KEY_COOKIES = "cookies_v1"
    }
}
