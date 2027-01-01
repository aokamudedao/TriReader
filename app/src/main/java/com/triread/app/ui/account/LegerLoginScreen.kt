package com.triread.app.ui.account

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.triread.app.TriReaderApp
import com.triread.app.data.source.novalpie.NovalpieCrypto
import com.triread.app.domain.model.SourceId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/** 韩轻站（Novalpie）登录：网页登录后自动从 localStorage / Cookie 提取 JWT，或手动粘贴 Token。 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun LegerLoginScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val app = context.applicationContext as TriReaderApp
    val scope = rememberCoroutineScope()
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var extracting by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf("请登录韩轻（Novalpie）账号，成功后本页会自动提取登录凭证。") }
    var manualToken by remember { mutableStateOf("") }
    var showManual by remember { mutableStateOf(false) }

    suspend fun verifyAndSave(token: String): Boolean = withContext(Dispatchers.IO) {
        val clean = token.trim().removePrefix("Bearer ").trim()
        if (!clean.startsWith("eyJ")) return@withContext false
        val client: OkHttpClient = OkHttpClient()
        val req = Request.Builder()
            .url("https://novalpie.cc/api/users/me")
            .header("User-Agent", NovalpieCrypto.USER_AGENT)
            .header("Accept", "application/json")
            .header("Authorization", "Bearer $clean")
            .build()
        runCatching {
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) return@withContext false
                val obj = JSONObject(body)
                val userObj = obj.optJSONObject("user")
                val name = obj.optString("username").ifBlank { obj.optString("name") }.ifBlank {
                    userObj?.optString("username").orEmpty()
                }.ifBlank { "韩轻用户" }
                app.container.accountStore.markLoggedIn(SourceId.LEGER, name, clean)
                true
            }
        }.getOrDefault(false)
    }

    fun tryExtractFromWeb(showFailure: Boolean) {
        val wv = webViewRef ?: return
        if (extracting) return
        extracting = true
        val js = """
            (function(){
                var found = '';
                try {
                    for (var i = 0; i < localStorage.length; i++) {
                        var k = localStorage.key(i);
                        var v = localStorage.getItem(k) || '';
                        if (v.indexOf('eyJ') === 0 && v.split('.').length >= 3) { found = v; break; }
                        if (v.length < 2000 && v.indexOf('"eyJ') >= 0) {
                            var m = v.match(/eyJ[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+/);
                            if (m) { found = m[0]; break; }
                        }
                    }
                    if (!found) {
                        var m2 = document.cookie.match(/(?:token|jwt|auth)[^=]*=(eyJ[A-Za-z0-9_.-]+)/i);
                        if (m2) found = m2[1];
                    }
                } catch(e) {}
                found;
            })();
        """.trimIndent()
        wv.evaluateJavascript(js) { raw ->
            val extracted = raw?.trim('"')?.takeIf { it.startsWith("eyJ") }
            scope.launch {
                val ok = if (extracted != null) verifyAndSave(extracted) else false
                if (ok) {
                    statusText = "登录成功"
                    onBack()
                } else {
                    extracting = false
                    if (showFailure) {
                        statusText = "暂未在页面读取到有效 Token，请确认已登录成功；也可以点「手动粘贴 Token」粘贴网页 Cookie/存储中的 JWT。"
                    }
                }
            }
        }
    }

    // 轮询自动检测登录完成
    LaunchedEffect(Unit) {
        while (isActive) {
            delay(2500)
            if (!extracting && webViewRef != null && statusText.startsWith("请登录")) {
                // 后台静默尝试（失败不打断提示文案）
                val wv = webViewRef ?: continue
                wv.evaluateJavascript(
                    "(function(){for(var i=0;i<localStorage.length;i++){var v=localStorage.getItem(localStorage.key(i))||'';var m=v.match(/eyJ[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+/);if(m)return m[0];}var c=(document.cookie.match(/eyJ[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+/));return c?c[0]:'';})()"
                ) { res ->
                    val t = res?.trim('"').orEmpty()
                    if (t.startsWith("eyJ") && !extracting) {
                        extracting = true
                        scope.launch {
                            if (verifyAndSave(t)) onBack() else extracting = false
                        }
                    }
                }
            }
        }
    }

    Column(modifier = modifier.fillMaxSize().imePadding()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回")
            }
            Text("韩轻（Novalpie）登录", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            TextButton(onClick = { showManual = !showManual }) { Text(if (showManual) "收起" else "手动粘贴 Token") }
        }
        Surface(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f), shape = RoundedCornerShape(10.dp), modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) {
            Text(statusText, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(10.dp))
        }
        if (showManual) {
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = manualToken,
                    onValueChange = { manualToken = it },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    placeholder = { Text("粘贴 JWT Token（eyJ 开头）", style = MaterialTheme.typography.bodySmall) },
                )
                Spacer(Modifier.width(8.dp))
                Button(onClick = {
                    scope.launch {
                        extracting = true
                        if (verifyAndSave(manualToken)) onBack() else {
                            extracting = false
                            statusText = "Token 无效或已过期，请重新复制。"
                        }
                    }
                }) { Text("验证") }
            }
        }
        OutlinedButton(
            onClick = { tryExtractFromWeb(true) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
            shape = RoundedCornerShape(12.dp),
        ) { Text(if (extracting) "正在验证凭证…" else "我已登录完成，提取凭证") }

        AndroidView(
            modifier = Modifier.fillMaxWidth().weight(1f).padding(top = 4.dp),
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    CookieManager.getInstance().setAcceptCookie(true)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    webViewClient = WebViewClient()
                    webChromeClient = WebChromeClient()
                    loadUrl("https://novalpie.cc/login")
                    webViewRef = this
                }
            },
        )
    }
}
