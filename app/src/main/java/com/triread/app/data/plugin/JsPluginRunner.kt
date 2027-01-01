package com.triread.app.data.plugin

import java.io.IOException
import java.security.MessageDigest
import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.mozilla.javascript.Context
import org.mozilla.javascript.ContextFactory
import org.mozilla.javascript.Function
import org.mozilla.javascript.Scriptable
import org.mozilla.javascript.ScriptableObject
import org.mozilla.javascript.NativeObject
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** 插件脚本元数据（对应插件文件顶部的全局 `plugin` 对象）。 */
data class PluginManifest(
    val id: String,
    val name: String,
    val version: String,
    val author: String = "",
    val description: String = "",
    val baseUrl: String = "",
    val canBrowse: Boolean = true,
    val canComments: Boolean = false,
    val canPostComment: Boolean = false,
    val canLogin: Boolean = false,
)

/** 插件桥接接口：由 Android 生产实现或 JVM 单测 Fake 实现提供 HTTP / HTML / Cookie / 日志能力。 */
interface PluginBridge {
    fun httpGet(url: String, headers: String?): NativeObject
    fun httpPost(url: String, body: String, headers: String?): NativeObject
    fun cookieHeader(url: String): String = ""
    fun writeLog(message: String)
}

class BridgeHttpFacade(private val bridge: PluginBridge) {
    @JvmOverloads
    fun get(url: String, headers: String? = null): NativeObject = bridge.httpGet(url, headers)

    @JvmOverloads
    fun post(url: String, body: String = "", headers: String? = null): NativeObject = bridge.httpPost(url, body, headers)

    fun cookie(url: String): String = bridge.cookieHeader(url)
}

class BridgeHtmlFacade {
    fun text(html: String, selector: String): String =
        org.jsoup.Jsoup.parse(html).selectFirst(selector)?.text()?.trim().orEmpty()

    fun attr(html: String, selector: String, attr: String): String =
        org.jsoup.Jsoup.parse(html).selectFirst(selector)?.attr(attr).orEmpty()

    fun allText(html: String, selector: String): Array<String> =
        org.jsoup.Jsoup.parse(html).select(selector).map { it.text().trim() }.toTypedArray()

    fun allAttr(html: String, selector: String, attr: String): Array<String> =
        org.jsoup.Jsoup.parse(html).select(selector).map { it.attr(attr) }.toTypedArray()

    fun clean(html: String): String = org.jsoup.Jsoup.parse(html).text().trim()
}

class BridgeUtilFacade {
    fun urlEncode(s: String): String = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")
    fun urlDecode(s: String): String = java.net.URLDecoder.decode(s, "UTF-8")

    fun md5(s: String): String = digestHex("MD5", s)
    fun sha256(s: String): String = digestHex("SHA-256", s)

    private fun digestHex(alg: String, s: String): String =
        MessageDigest.getInstance(alg).digest(s.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    fun base64Encode(s: String): String = Base64.getEncoder().encodeToString(s.toByteArray(Charsets.UTF_8))
    fun base64Decode(s: String): String = String(Base64.getDecoder().decode(s), Charsets.UTF_8)

    fun aesGcmDecrypt(keyB64: String, contentB64: String, ivB64: String, tagB64: String): String {
        val aesKey = MessageDigest.getInstance("SHA-256").digest(Base64.getDecoder().decode(keyB64))
        val content = Base64.getDecoder().decode(contentB64)
        val iv = Base64.getDecoder().decode(ivB64)
        val tag = Base64.getDecoder().decode(tagB64)
        val merged = ByteArray(content.size + tag.size)
        System.arraycopy(content, 0, merged, 0, content.size)
        System.arraycopy(tag, 0, merged, content.size, tag.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(aesKey, "AES"), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(merged), Charsets.UTF_8)
    }
}

class BridgeConsole(private val bridge: PluginBridge) {
    fun log(msg: Any?) = bridge.writeLog(msg?.toString() ?: "null")
    fun info(msg: Any?) = bridge.writeLog(msg?.toString() ?: "null")
    fun warn(msg: Any?) = bridge.writeLog("[WARN] " + (msg?.toString() ?: "null"))
    fun error(msg: Any?) = bridge.writeLog("[ERROR] " + (msg?.toString() ?: "null"))
}

private class PluginTimeoutException(message: String) : RuntimeException(message)

/** 限制单次 JS 执行最长时长，防止死循环脚本卡死 App。 */
private class GuardedContextFactory : ContextFactory() {
    @Volatile var deadlineMs: Long = Long.MAX_VALUE

    override fun makeContext(): Context {
        val cx = super.makeContext()
        cx.optimizationLevel = -1 // Android 下必须使用解释模式，禁止生成字节码类
        cx.languageVersion = Context.VERSION_ES6
        cx.instructionObserverThreshold = 20_000
        return cx
    }

    override fun observeInstructionCount(cx: Context?, instructionCount: Int) {
        if (System.currentTimeMillis() > deadlineMs) {
            throw PluginTimeoutException("插件脚本执行超时（超过 20 秒限制）")
        }
    }
}

/**
 * 基于 Rhino 的 JS 插件执行器（纯 JVM 实现，支持离线单元测试）。
 * 每次调用在独立 Context 中加载脚本，避免全局变量跨调用污染；同一 Runner 内通过锁串行执行。
 */
class JsPluginRunner(
    private val script: String,
    private val bridge: PluginBridge,
    private val json: Json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true },
    private val timeoutMs: Long = 20_000L,
) {
    private val lock = Any()
    private val contextFactory = GuardedContextFactory()

    companion object {
        private const val TIMEOUT_MS = 20_000L
        private val VALID_ID = Regex("^[a-z0-9][a-z0-9_]{1,31}$")

        /** 仅解析脚本顶部声明的 `plugin` 元数据（不执行业务接口）。 */
        fun parseManifest(script: String, bridge: PluginBridge): PluginManifest {
            val runner = JsPluginRunner(script, bridge)
            return runner.readManifest()
        }
    }

    fun readManifest(): PluginManifest = withContext {
        val value = scope.get("plugin", scope)
        if (value !is Scriptable) throw IllegalArgumentException("插件缺少全局 `plugin` 元数据对象")
        val id = strProp(value, "id")
        val name = strProp(value, "name")
        if (!VALID_ID.matches(id)) throw IllegalArgumentException("插件 id 不合法：'$id'（需 2~32 位小写字母/数字/下划线）")
        if (name.isBlank()) throw IllegalArgumentException("插件 name 不能为空")
        val caps = ScriptableObject.getProperty(value, "capabilities") as? Scriptable
        PluginManifest(
            id = id,
            name = name,
            version = strProp(value, "version").ifBlank { "1.0.0" },
            author = strProp(value, "author"),
            description = strProp(value, "description"),
            baseUrl = strProp(value, "baseUrl"),
            canBrowse = boolProp(caps, "browse", default = true),
            canComments = boolProp(caps, "comments", default = false),
            canPostComment = boolProp(caps, "postComment", default = false),
            canLogin = boolProp(caps, "login", default = false),
        )
    }

    private inner class Ctx(
        val cx: Context,
        val scope: Scriptable,
    )

    private fun <T> withContext(block: Ctx.() -> T): T = synchronized(lock) {
        contextFactory.deadlineMs = System.currentTimeMillis() + timeoutMs
        contextFactory.call(object : org.mozilla.javascript.ContextAction<T> {
            override fun run(cx: Context): T {
                val scope = cx.initStandardObjects(null, false)
                scope.put("http", scope, BridgeHttpFacade(bridge))
                scope.put("html", scope, BridgeHtmlFacade())
                scope.put("util", scope, BridgeUtilFacade())
                scope.put("console", scope, BridgeConsole(bridge))
                try {
                    cx.evaluateString(scope, script, "plugin.js", 1, null)
                } catch (e: PluginTimeoutException) {
                    throw e
                } catch (e: Exception) {
                    throw IllegalStateException("插件脚本加载失败：${e.message?.take(200)}", e)
                }
                return Ctx(cx, scope).block()
            }
        })
    }

    private fun callJs(funcName: String, args: Array<Any?>): JsonElement = withContext {
        val fn = scope.get(funcName, scope)
        if (fn !is Function) throw IllegalStateException("插件未实现接口函数 `$funcName`")
        val result = try {
            fn.call(cx, scope, scope, args)
        } catch (e: PluginTimeoutException) {
            throw e
        } catch (e: Exception) {
            throw IllegalStateException("插件 $funcName 执行异常：${e.message?.take(200)}", e)
        }
        val text = if (result is String) {
            val t = result.trim()
            if (t.startsWith("{") || t.startsWith("[")) t else kotlinx.serialization.json.JsonPrimitive(result).toString()
        } else {
            val jsonObj = scope.get("JSON", scope) as Scriptable
            val stringify = ScriptableObject.getProperty(jsonObj, "stringify") as Function
            (stringify.call(cx, scope, jsonObj, arrayOf(result)) as? String) ?: "null"
        }
        try {
            json.parseToJsonElement(text)
        } catch (e: Exception) {
            throw IllegalStateException("插件 $funcName 返回值不是合法 JSON")
        }
    }

    private fun strProp(obj: Scriptable, key: String): String {
        val v = ScriptableObject.getProperty(obj, key)
        return if (v == null || v is org.mozilla.javascript.Undefined) "" else v.toString()
    }

    private fun boolProp(obj: Scriptable?, key: String, default: Boolean): Boolean {
        if (obj == null) return default
        val v = ScriptableObject.getProperty(obj, key)
        if (v == null || v is org.mozilla.javascript.Undefined) return default
        return when (v) {
            is Boolean -> v
            is Number -> v.toDouble() != 0.0
            is String -> v.equals("true", ignoreCase = true) || v == "1"
            else -> default
        }
    }

    fun hasFunction(funcName: String): Boolean = withContext {
        scope.get(funcName, scope) is Function
    }

    fun rawSearch(query: String, page: Int, filtersJson: String = "{}"): JsonObject =
        objOrEmpty(callJs("search", arrayOf(query, page, filtersJson)))

    fun rawBrowse(page: Int, filtersJson: String = "{}"): JsonObject =
        objOrEmpty(callJs("browse", arrayOf(page, filtersJson)))

    fun rawDetail(bookId: String, filtersJson: String = "{}"): JsonObject =
        objOrEmpty(callJs("detail", arrayOf(bookId, filtersJson)))

    fun rawChapter(bookId: String, chapterId: String): JsonObject =
        objOrEmpty(callJs("chapter", arrayOf(bookId, chapterId)))

    fun rawComments(bookId: String, chapterId: String, page: Int): JsonObject =
        objOrEmpty(callJs("comments", arrayOf(bookId, chapterId, page)))

    fun rawCommentBody(bookId: String, commentId: String): String {
        val el = callJs("commentBody", arrayOf(bookId, commentId))
        return when (el) {
            is JsonObject -> el["content"]?.jsonPrimitive?.contentOrNull ?: el["body"]?.jsonPrimitive?.contentOrNull.orEmpty()
            else -> el.jsonPrimitive.contentOrNull.orEmpty()
        }
    }

    fun rawPostComment(bookId: String, chapterId: String, content: String, rootId: String): Boolean {
        val el = callJs("postComment", arrayOf(bookId, chapterId, content, rootId))
        return when (el) {
            is JsonObject -> el["success"]?.jsonPrimitive?.contentOrNull?.let { it == "true" || it == "1" } ?: true
            else -> runCatching { el.jsonPrimitive.contentOrNull.toBoolean() }.getOrDefault(true)
        }
    }

    fun rawLogin(username: String, password: String): JsonObject =
        objOrEmpty(callJs("login", arrayOf(username, password)))

    fun rawCheckConnection(): JsonObject =
        objOrEmpty(callJs("checkConnection", arrayOf<Any?>()))

    private fun objOrEmpty(el: JsonElement): JsonObject {
        return when (el) {
            is JsonObject -> el
            is JsonArray -> JsonObject(mapOf("items" to el))
            else -> throw IllegalStateException("插件接口返回值应为 JSON 对象")
        }
    }
}
