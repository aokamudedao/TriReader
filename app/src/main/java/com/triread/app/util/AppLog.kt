package com.triread.app.util

import android.content.Context
import android.os.Build
import android.util.Log
import com.triread.app.BuildConfig
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedDeque
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class LogEntry(
    val timestamp: Long,
    val level: Char,
    val tag: String,
    val message: String,
)

/**
 * Lightweight in-app diagnostic log: keeps a ring buffer for the troubleshooting screen and
 * mirrors lines into `files/logs/triread.log` (rotated at 512 KB). Never throws.
 */
object AppLog {
    private const val MAX_ENTRIES = 600
    private const val MAX_MESSAGE_CHARS = 4_000
    private const val MAX_FILE_BYTES = 512L * 1024L

    private val entries = ConcurrentLinkedDeque<LogEntry>()
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    private val lineFormat = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)
    }
    private val fileStampFormat = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US)
    }

    @Volatile
    private var logFile: File? = null

    @Volatile
    private var initialized: Boolean = false

    fun init(context: Context) {
        if (initialized) return
        initialized = true
        runCatching {
            val dir = File(context.filesDir, "logs").apply { mkdirs() }
            logFile = File(dir, LOG_FILE_NAME)
        }
        i("App", "日志会话开始 · ${appVersion()}")
    }

    fun installCrashHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            e(
                "Crash",
                "未捕获异常（线程 ${thread.name}）\n${error.stackTraceToString()}",
            )
            if (previous != null) {
                runCatching { previous.uncaughtException(thread, error) }
            } else {
                runCatching { android.os.Process.killProcess(android.os.Process.myPid()) }
                runCatching { kotlin.system.exitProcess(10) }
            }
        }
    }

    fun i(tag: String, message: String) = write('I', tag, message)

    fun w(tag: String, message: String, error: Throwable? = null) = write('W', tag, combine(message, error))

    fun e(tag: String, message: String, error: Throwable? = null) = write('E', tag, combine(message, error))

    private fun combine(message: String, error: Throwable?): String {
        if (error == null) return message
        val detail = error.stackTraceToString().lineSequence().take(8).joinToString("\n")
        return "$message | ${error.javaClass.simpleName}: ${error.message ?: ""}\n$detail"
    }

    private fun write(level: Char, tag: String, rawMessage: String) {
        val safeTag = tag.take(32).ifBlank { "App" }
        val message = rawMessage.trim().take(MAX_MESSAGE_CHARS).ifEmpty { "-" }
        val entry = LogEntry(System.currentTimeMillis(), level, safeTag, message)
        runCatching {
            entries.addLast(entry)
            while (entries.size > MAX_ENTRIES) entries.pollFirst()
            val priority = when (level) {
                'E' -> Log.ERROR
                'W' -> Log.WARN
                else -> Log.INFO
            }
            Log.println(priority, "TriReader/$safeTag", message)
        }
        appendToFile(entry)
        runCatching { _version.value = _version.value + 1 }
    }

    private fun appendToFile(entry: LogEntry) {
        val file = logFile ?: return
        runCatching {
            synchronized(this) {
                if (file.exists() && file.length() > MAX_FILE_BYTES) {
                    val backup = File(file.parentFile, "$LOG_FILE_NAME.1")
                    if (backup.exists()) backup.delete()
                    file.renameTo(backup)
                }
                val line = "${lineFormat.get()?.format(Date(entry.timestamp)) ?: ""} ${entry.level}/${entry.tag}: ${entry.message}\n"
                FileOutputStream(file, true).use { out ->
                    out.write(line.toByteArray(Charsets.UTF_8))
                }
            }
        }
    }

    fun snapshot(): List<LogEntry> = entries.toList()

    fun clear() {
        runCatching {
            entries.clear()
            logFile?.let { file ->
                if (file.exists()) file.writeText("")
            }
        }
        runCatching { _version.value = _version.value + 1 }
    }

    fun formatAll(context: Context? = null): String = buildString {
        appendLine("TriReader 诊断日志")
        appendLine("应用：${appVersion()}")
        if (context != null) appendLine("设备：${deviceSummary(context)}")
        appendLine("导出时间：${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())}")
        appendLine("----")
        val list = entries.toList()
        if (list.isEmpty()) {
            appendLine("（暂无日志）")
        } else {
            val format = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
            list.forEach { entry ->
                append("${format.format(Date(entry.timestamp))} ${entry.level}/${entry.tag}: ")
                append(entry.message.replace("\n", "\n    "))
                appendLine()
            }
        }
    }

    fun exportToFile(context: Context): File {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val stamp = fileStampFormat.get()?.format(Date()) ?: System.currentTimeMillis().toString()
        val file = File(dir, "triread-log-$stamp.txt")
        file.writeText(formatAll(context), Charsets.UTF_8)
        return file
    }

    fun appVersion(): String = "TriReader ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"

    fun deviceSummary(context: Context): String = runCatching {
        val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
        val device = "${Build.MANUFACTURER} ${Build.MODEL}".trim()
        "$device · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${packageInfo.versionName} (${packageInfo.longVersionCode})"
    }.getOrDefault("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")

    private const val LOG_FILE_NAME = "triread.log"
}
