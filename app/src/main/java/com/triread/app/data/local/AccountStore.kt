package com.triread.app.data.local

import android.content.Context
import com.triread.app.domain.model.SourceId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Persisted sign-in status for one source. The auth token (if any) lives separately. */
data class SourceAccount(
    val source: SourceId,
    val loggedIn: Boolean = false,
    val displayName: String? = null,
    val updatedAt: Long? = null,
)

/**
 * Local-only account status store backed by private SharedPreferences.
 * ESJ/Wenku8 cookies stay in WebView/session cookie jars; Novelia auth cookies are stored
 * by PersistentCookieJar and its current bearer token is persisted here.
 */
class AccountStore(context: Context) {
    private val prefs =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val _accounts = MutableStateFlow(load())
    val accounts: StateFlow<Map<SourceId, SourceAccount>> = _accounts.asStateFlow()

    private val _tokens = MutableStateFlow(loadTokens())
    private val tokens: StateFlow<Map<SourceId, String>> = _tokens.asStateFlow()

    fun account(source: SourceId): SourceAccount =
        _accounts.value[source] ?: SourceAccount(source)

    fun isLoggedIn(source: SourceId): Boolean = account(source).loggedIn

    fun displayName(source: SourceId): String? = account(source).displayName

    fun token(source: SourceId): String? = _tokens.value[source]

    fun markLoggedIn(source: SourceId, displayName: String?, token: String? = null) {
        val name = displayName?.trim()?.takeIf { it.isNotEmpty() }
        val now = System.currentTimeMillis()
        val editor = prefs.edit()
            .putBoolean(keyLogged(source), true)
            .putLong(keyAt(source), now)
        if (name != null) editor.putString(keyName(source), name) else editor.remove(keyName(source))
        if (token != null) editor.putString(keyToken(source), token)
        editor.apply()
        if (token != null) _tokens.value = _tokens.value + (source to token)
        _accounts.value = _accounts.value + (source to SourceAccount(source, true, name, now))
    }

    /** Replaces only the bearer token after a silent refresh, preserving profile metadata. */
    fun updateToken(source: SourceId, token: String) {
        if (token.isBlank()) return
        prefs.edit().putString(keyToken(source), token).apply()
        _tokens.value = _tokens.value + (source to token)
    }

    fun logout(source: SourceId) {
        prefs.edit()
            .remove(keyLogged(source))
            .remove(keyName(source))
            .remove(keyAt(source))
            .remove(keyToken(source))
            .apply()
        _accounts.value = _accounts.value + (source to SourceAccount(source))
        _tokens.value = _tokens.value - source
    }

    private fun load(): Map<SourceId, SourceAccount> = SourceId.entries.associateWith { source ->
        val logged = prefs.getBoolean(keyLogged(source), false)
        SourceAccount(
            source = source,
            loggedIn = logged,
            displayName = prefs.getString(keyName(source), null),
            updatedAt = prefs.getLong(keyAt(source), 0L).takeIf { it > 0L && logged },
        )
    }

    private fun loadTokens(): Map<SourceId, String> = buildMap {
        SourceId.entries.forEach { source ->
            prefs.getString(keyToken(source), null)?.takeIf { it.isNotBlank() }?.let { put(source, it) }
        }
    }

    private fun keyLogged(source: SourceId) = "logged_${source.key}"

    private fun keyName(source: SourceId) = "name_${source.key}"

    private fun keyAt(source: SourceId) = "at_${source.key}"

    private fun keyToken(source: SourceId) = "token_${source.key}"

    private val SourceId.key: String
        get() = when (this) {
            SourceId.ESJ -> "esj"
            SourceId.WENKU8 -> "wenku8"
            SourceId.NOVELIA -> "novelia"
            SourceId.LEGER -> "leger"
            SourceId.LOCAL -> "local"
            SourceId.PLUGIN -> "plugin"
        }

    private companion object {
        const val PREFS = "triread_accounts"
    }
}
