package com.triread.app.util

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider

/** Writes the current log to cache/exports and opens the system share sheet. */
fun exportAndShareLog(context: Context): Boolean = runCatching {
    val file = AppLog.exportToFile(context)
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, "TriReader 诊断日志")
        putExtra(Intent.EXTRA_TEXT, "TriReader 诊断日志（${file.name}）")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, "导出日志").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}.isSuccess

/** Copies the full formatted log (including device/app header) to the clipboard. */
fun copyLogToClipboard(context: Context): Boolean = runCatching {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return false
    clipboard.setPrimaryClip(ClipData.newPlainText("TriReader 诊断日志", AppLog.formatAll(context)))
    true
}.getOrDefault(false)
