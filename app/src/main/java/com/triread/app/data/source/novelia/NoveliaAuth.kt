package com.triread.app.data.source.novelia

import com.triread.app.data.network.PersistentCookieJar
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

data class NoveliaLoginResult(
    val token: String,
    val displayName: String,
)

class NoveliaAuthException(message: String) : Exception(message)

/**
 * Novelia account login against auth.novelia.cc.
 *
 * The server returns the JWT access token as plain text and keeps the refresh session in a
 * cookie. Requests with expired access tokens are renewed via POST /auth/refresh?app=n.
 */
class NoveliaAuth(
    private val client: OkHttpClient,
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val cookieJar: PersistentCookieJar? = null,
    private val currentToken: () -> String? = { null },
    private val onTokenRefreshed: (String) -> Unit = {},
) {
    private val refreshLock = Any()

    suspend fun login(username: String, password: String): NoveliaLoginResult = withContext(Dispatchers.IO) {
        val name = username.trim()
        if (name.isEmpty() || password.isEmpty()) {
            throw NoveliaAuthException("请输入账号和密码")
        }
        val payload = buildJsonObject {
            put("app", "n")
            put("username", name)
            put("password", password)
        }.toString()
        val request = Request.Builder()
            .url("$baseUrl/api/v1/auth/login")
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .header("Accept", "application/json")
            .build()
        try {
            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw NoveliaAuthException(describeError(response.code, body, action = "登录"))
                }
                val token = parseToken(body) ?: throw NoveliaAuthException("登录响应中未找到令牌")
                val label = displayNameFromToken(token) ?: name
                NoveliaLoginResult(token = token, displayName = label)
            }
        } catch (e: NoveliaAuthException) {
            throw e
        } catch (e: IOException) {
            throw NoveliaAuthException("无法连接绿站登录服务：${e.message ?: "网络错误"}")
        }
    }

    /** Synchronous refresh callable from OkHttp interceptors; serialized to avoid stampeding. */
    fun refreshSync(failedToken: String? = null): String? = synchronized(refreshLock) {
        val existing = currentToken()?.takeIf { it.isNotBlank() }
        if (failedToken != null && existing != null && existing != failedToken) {
            return existing
        }
        val url = "$baseUrl/api/v1/auth/refresh?app=n"
        val request = Request.Builder()
            .url(url)
            .post(EMPTY_JSON_BODY)
            .header("Accept", "application/json")
            .build()
        return try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val body = response.body?.string().orEmpty()
                val token = parseToken(body)
                if (!token.isNullOrBlank()) onTokenRefreshed(token)
                token
            }
        } catch (e: Exception) {
            null
        }
    }

    fun logoutSync() {
        runCatching {
            val request = Request.Builder()
                .url("$baseUrl/api/v1/auth/logout")
                .post(EMPTY_JSON_BODY)
                .build()
            client.newCall(request).execute().use { it.code }
        }
        cookieJar?.clearForDomain("novelia.cc")
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://auth.novelia.cc"
        private val EMPTY_JSON_BODY = ByteArray(0).toRequestBody("application/json; charset=utf-8".toMediaType())

        private val TOKEN_KEYS = listOf("token", "accessToken", "access_token", "jwt", "idToken", "id_token")

        /** Handles plain-text JWT responses as well as JSON token envelopes. */
        fun parseToken(body: String): String? {
            val trimmed = body.trim()
            if (looksLikeJwt(trimmed)) return trimmed
            val root = runCatching { Json.parseToJsonElement(body) }.getOrNull() ?: return null
            return findToken(root, depth = 0)
        }

        /** Reads the username (`sub` or `username`) out of a JWT payload. */
        fun displayNameFromToken(token: String): String? {
            val parts = token.split('.')
            if (parts.size < 2) return null
            val payload = decodeBase64Url(parts[1]) ?: return null
            val root = runCatching { Json.parseToJsonElement(payload) }.getOrNull() as? JsonObject ?: return null
            for (key in listOf("sub", "username", "name")) {
                val value = (root[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
                if (!value.isNullOrBlank()) return value
            }
            return null
        }

        private fun looksLikeJwt(value: String): Boolean =
            value.length > 20 &&
                value.startsWith("eyJ") &&
                value.count { it == '.' } == 2 &&
                value.none { it.isWhitespace() }

        private fun decodeBase64Url(part: String): String? = runCatching {
            val normalized = part.replace('-', '+').replace('_', '/')
            val padded = normalized + "=".repeat((4 - normalized.length % 4) % 4)
            String(java.util.Base64.getDecoder().decode(padded), Charsets.UTF_8)
        }.getOrNull()

        private fun findToken(element: JsonElement, depth: Int): String? {
            if (depth > 5) return null
            return when (element) {
                is JsonPrimitive -> element.takeIf { it.isString }?.content?.takeIf { it.length > 16 }
                is JsonArray -> element.firstNotNullOfOrNull { findToken(it, depth + 1) }
                is JsonObject -> {
                    TOKEN_KEYS.firstNotNullOfOrNull { key ->
                        (element[key] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }
                    } ?: element.firstNotNullOfOrNull { (key, value) ->
                        if (key in TOKEN_KEYS) null else findToken(value, depth + 1)
                    }
                }
            }
        }

        private fun describeError(code: Int, body: String, action: String): String {
            val detail = errorMessage(body)
            if (detail != null) return detail
            return when {
                code == 401 || code == 403 -> if (action == "登录") "账号或密码不正确" else "登录状态已失效，请重新登录"
                code == 404 -> "${action}接口不可用（404）"
                code in 500..599 -> "绿站服务暂时不可用（$code）"
                else -> "${action}失败（$code）"
            }
        }

        private fun errorMessage(body: String): String? {
            val trimmed = body.trim()
            if (trimmed.isEmpty()) return null
            val root = runCatching { Json.parseToJsonElement(trimmed) }.getOrNull()
            if (root is JsonObject) {
                val keys = listOf("message", "detail", "error", "msg", "error_description")
                for (key in keys) {
                    val value = (root[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
                    if (!value.isNullOrBlank()) return value
                }
            }
            // Plain-text server errors such as "用户不存在" or "密码不正确".
            if (!trimmed.startsWith("<") && !trimmed.startsWith("{") && trimmed.length <= 120 && '\n' !in trimmed) {
                return trimmed
            }
            return null
        }
    }
}
