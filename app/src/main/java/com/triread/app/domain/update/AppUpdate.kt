package com.triread.app.domain.update

import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request

data class ReleaseInfo(
    val tagName: String,
    val versionName: String,
    val title: String,
    val notes: String,
    val apkUrl: String?,
    val apkSizeBytes: Long,
    val htmlUrl: String,
)

@Serializable
private data class GithubAsset(
    val name: String = "",
    val size: Long = 0,
    val browser_download_url: String = "",
)

@Serializable
private data class GithubRelease(
    val tag_name: String = "",
    val name: String = "",
    val body: String = "",
    val html_url: String = "",
    val assets: List<GithubAsset> = emptyList(),
)

private val updateJson = Json { ignoreUnknownKeys = true; isLenient = true }

/** 比较语义版本号：a > b 返回 1，相等 0，小于 -1；忽略 v 前缀与预发布后缀。 */
fun compareVersions(a: String, b: String): Int {
    val pa = a.trim().removePrefix("v").removePrefix("V").substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
    val pb = b.trim().removePrefix("v").removePrefix("V").substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
    val n = maxOf(pa.size, pb.size)
    for (i in 0 until n) {
        val va = pa.getOrElse(i) { 0 }
        val vb = pb.getOrElse(i) { 0 }
        if (va != vb) return if (va > vb) 1 else -1
    }
    return 0
}

fun parseLatestRelease(jsonText: String): ReleaseInfo {
    val r = updateJson.decodeFromString(GithubRelease.serializer(), jsonText)
    val tag = r.tag_name.ifBlank { "0.0.0" }
    val apk = r.assets.firstOrNull { it.name.endsWith(".apk") && it.name.contains("release", ignoreCase = true) }
        ?: r.assets.firstOrNull { it.name.endsWith(".apk") }
    return ReleaseInfo(
        tagName = tag,
        versionName = tag.removePrefix("v").removePrefix("V"),
        title = r.name.ifBlank { tag },
        notes = r.body.trim(),
        apkUrl = apk?.browser_download_url?.takeIf { it.isNotBlank() },
        apkSizeBytes = apk?.size ?: 0L,
        htmlUrl = r.html_url.ifBlank { "https://github.com/aokamudedao/TriReader/releases" },
    )
}

object AppUpdateManager {
    const val REPO = "aokamudedao/TriReader"
    const val RELEASES_PAGE = "https://github.com/$REPO/releases"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(60, java.util.concurrent.TimeUnit.SECONDS)
            .build()
    }

    suspend fun checkLatest(): ReleaseInfo = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("https://api.github.com/repos/$REPO/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "TriReader-Android-Updater")
            .build()
        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (resp.code == 404) throw IllegalStateException("暂未发布正式版本")
            if (!resp.isSuccessful) throw IllegalStateException("检查失败（HTTP ${resp.code}）")
            parseLatestRelease(body)
        }
    }

    /** 下载 APK 到本地缓存，带进度回调（0f~1f），完成后返回成品文件。 */
    suspend fun downloadApk(
        url: String,
        destFile: File,
        onProgress: (Float) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        destFile.parentFile?.mkdirs()
        val tmp = File(destFile.parentFile, destFile.name + ".download")
        if (tmp.exists()) tmp.delete()
        val req = Request.Builder().url(url).header("User-Agent", "TriReader-Android-Updater").build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("下载失败（HTTP ${resp.code}）")
            val body = resp.body ?: throw IllegalStateException("下载响应为空")
            val total = body.contentLength()
            body.byteStream().use { input ->
                tmp.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    var readTotal = 0L
                    var lastEmit = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        readTotal += n
                        val now = System.currentTimeMillis()
                        if (now - lastEmit >= 100) {
                            lastEmit = now
                            val p = if (total > 0) (readTotal.toFloat() / total).coerceIn(0f, 1f) else 0f
                            onProgress(p)
                        }
                    }
                }
            }
        }
        if (destFile.exists()) destFile.delete()
        if (!tmp.renameTo(destFile)) throw IllegalStateException("文件保存失败")
        onProgress(1f)
        destFile
    }
}
