package com.triread.app.data.plugin

import com.triread.app.util.AppLog
import java.util.concurrent.TimeUnit
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.mozilla.javascript.NativeObject

/** Android 生产环境插件网络与系统桥接实现（插件在后台 IO 协程内同步调用）。 */
/** 线程安全内存 CookieJar：插件脚本在一次 App 会话内自动维持登录 Cookie。 */
class MemoryCookieJar : okhttp3.CookieJar {
    private val lock = Any()
    private val store = HashMap<String, MutableList<okhttp3.Cookie>>()

    override fun saveFromResponse(url: okhttp3.HttpUrl, cookies: List<okhttp3.Cookie>) {
        if (cookies.isEmpty()) return
        synchronized(lock) {
            val host = url.host
            val list = store.getOrPut(host) { mutableListOf() }
            for (c in cookies) {
                list.removeAll { it.name == c.name }
                if (c.expiresAt > System.currentTimeMillis()) list.add(c)
            }
        }
    }

    override fun loadForRequest(url: okhttp3.HttpUrl): List<okhttp3.Cookie> = synchronized(lock) {
        val list = store[url.host].orEmpty()
        val now = System.currentTimeMillis()
        list.filter { it.expiresAt > now }
    }
}

class DefaultPluginBridge(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .cookieJar(MemoryCookieJar())
        .build(),
) : PluginBridge {

    override fun httpGet(url: String, headers: String?): NativeObject = execute("GET", url, null, headers)

    override fun httpPost(url: String, body: String, headers: String?): NativeObject = execute("POST", url, body, headers)

    private fun execute(method: String, url: String, body: String?, headersJson: String?): NativeObject {
        val result = NativeObject()
        val start = System.currentTimeMillis()
        try {
            val builder = Request.Builder().url(url)
            builder.header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/124.0 Mobile Safari/537.36")
            val headerMap = parseHeaderMap(headersJson)
            headerMap.forEach { (k, v) -> builder.header(k, v) }
            if (method == "POST") {
                val contentType = headerMap.entries.firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }?.value
                    ?: "application/x-www-form-urlencoded; charset=utf-8"
                builder.post((body ?: "").toRequestBody(contentType.toMediaType()))
            } else {
                builder.get()
            }
            client.newCall(builder.build()).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                result.put("code", result, resp.code)
                result.put("body", result, text)
                result.put("ok", result, resp.isSuccessful)
                result.put("url", result, resp.request.url.toString())
                val hObj = NativeObject()
                resp.headers.forEach { (k, v) -> hObj.put(k, hObj, v) }
                result.put("headers", result, hObj)
                if (!resp.isSuccessful) {
                    writeLog("HTTP ${resp.code} GET $url")
                }
            }
        } catch (e: Exception) {
            writeLog("HTTP error $url: ${e.message}")
            result.put("code", result, -1)
            result.put("body", result, "")
            result.put("ok", result, false)
            result.put("error", result, e.message ?: "network error")
        }
        return result
    }

    override fun cookieHeader(url: String): String =
        runCatching { android.webkit.CookieManager.getInstance().getCookie(url).orEmpty() }.getOrDefault("")

    override fun writeLog(message: String) {
        AppLog.i("Plugin", message.take(300))
    }

    private fun parseHeaderMap(json: String?): Map<String, String> {
        if (json.isNullOrBlank() || json == "{}") return emptyMap()
        return runCatching {
            val obj = org.json.JSONObject(json)
            val map = mutableMapOf<String, String>()
            obj.keys().forEach { k -> map[k] = obj.optString(k, "") }
            map
        }.getOrDefault(emptyMap())
    }
}
