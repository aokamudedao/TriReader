package com.triread.app.ui.account

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.triread.app.TriReaderApp
import com.triread.app.data.source.esj.EsjSession
import com.triread.app.data.source.wenku8.Wenku8Session
import com.triread.app.domain.model.SourceId
import com.triread.app.ui.components.MilestonePill

private data class WebLoginConfig(
    val title: String,
    val startUrl: String,
    val hint: String,
    val doneLabel: String,
)

private fun configFor(source: SourceId): WebLoginConfig = when (source) {
    SourceId.ESJ -> WebLoginConfig(
        title = "ESJ 账号登录",
        startUrl = EsjSession.LOGIN_URL,
        hint = "在页面内输入 ESJ Zone 的邮箱与密码完成登录。登录成功后点「完成并返回」，之后访问受限作品会带上登录状态。",
        doneLabel = "完成并返回",
    )

    else -> WebLoginConfig(
        title = "文库8 登录与验证",
        startUrl = Wenku8Session.BASE_URL,
        hint = "公开章节无需验证。这里用于完成人机验证或登录文库8 账号：出现验证页请手动完成；需要读取账号权限章节时可在页面内登录，看到正常页面后点底部「完成并返回」。",
        doneLabel = "完成并返回",
    )
}

/** Embedded WebView login/verification flow for sources that authenticate with site cookies. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun AccountWebScreen(
    source: SourceId,
    onBack: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val app = context.applicationContext as TriReaderApp
    val container = app.container
    val config = remember(source) { configFor(source) }
    val accounts by container.accountStore.accounts.collectAsStateWithLifecycle()
    val account = accounts[source]

    var webView by remember { mutableStateOf<WebView?>(null) }
    var verified by remember { mutableStateOf(false) }
    var pageLoggedIn by remember { mutableStateOf(account?.loggedIn == true) }
    var statusText by remember { mutableStateOf("正在打开页面 …") }
    var currentUrl by remember { mutableStateOf("") }

    DisposableEffect(Unit) {
        onDispose {
            webView?.stopLoading()
            webView?.destroy()
            webView = null
        }
    }

    fun readCookieHeader(url: String): String = when (source) {
        SourceId.ESJ -> container.esjSession.importFromWebView(url)
        else -> container.wenku8Session.importFromWebView(url)
    }

    fun detectLabel(header: String): String? = when (source) {
        SourceId.ESJ -> container.esjSession.loginLabel(header)
        else -> container.wenku8Session.loginLabel(header)
    }

    fun refreshLoginState(url: String) {
        val header = runCatching { readCookieHeader(url) }.getOrDefault("")
        val label = detectLabel(header)
        if (label != null) {
            pageLoggedIn = true
            runCatching { container.accountStore.markLoggedIn(source, label) }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = "返回",
                    tint = MaterialTheme.colorScheme.onBackground,
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 4.dp),
            ) {
                Text(
                    text = config.title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (account?.loggedIn == true || pageLoggedIn) {
                MilestonePill(
                    text = "已登录",
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Spacer(Modifier.size(4.dp))
            }
            TextButton(
                onClick = {
                    verified = false
                    statusText = "正在重新加载…"
                    webView?.reload()
                },
            ) {
                Text("刷新")
            }
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.86f),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.75f)),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Icon(
                    imageVector = Icons.Outlined.OpenInBrowser,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .padding(top = 1.dp)
                        .size(18.dp),
                )
                Spacer(Modifier.size(10.dp))
                Text(
                    text = config.hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        Surface(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.userAgentString = if (source == SourceId.WENKU8) {
                            container.wenku8Session.userAgent
                        } else {
                            settings.userAgentString
                        }
                        settings.loadWithOverviewMode = true
                        settings.useWideViewPort = true
                        settings.builtInZoomControls = false
                        settings.displayZoomControls = false

                        webViewClient = object : WebViewClient() {
                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                super.onPageStarted(view, url, favicon)
                                if (url != null && url != "about:blank") {
                                    currentUrl = url
                                    if (isChallengeUrl(url)) {
                                        verified = false
                                        statusText = "正在进行安全验证…"
                                    } else {
                                        statusText = "正在加载页面…"
                                    }
                                }
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                val pageUrl = url ?: return
                                if (pageUrl == "about:blank") return
                                currentUrl = pageUrl
                                val title = view?.title.orEmpty()
                                when {
                                    isChallenge(pageUrl, title) -> {
                                        verified = false
                                        statusText = "请完成页面中的人机验证"
                                    }

                                    isAllowedHost(source, pageUrl) -> {
                                        verified = true
                                        val header = runCatching {
                                            CookieManager.getInstance().getCookie(pageUrl).orEmpty()
                                        }.getOrDefault("")
                                        if (detectLabel(header) != null) {
                                            pageLoggedIn = true
                                            refreshLoginState(pageUrl)
                                        }
                                        statusText = when {
                                            pageLoggedIn -> "已检测到登录状态，可点「${config.doneLabel}」"
                                            else -> "页面已就绪；登录后点「${config.doneLabel}」"
                                        }
                                        view?.evaluateJavascript(
                                            "(function(){try{return document.body?document.body.innerText.slice(0,4000):''}catch(e){return ''}})()",
                                        ) { raw ->
                                            val text = raw.orEmpty()
                                            val logged = LOGGED_HINTS.any { text.contains(it) }
                                            if (logged) {
                                                pageLoggedIn = true
                                                refreshLoginState(pageUrl)
                                                if (!container.accountStore.isLoggedIn(source)) {
                                                    runCatching { container.accountStore.markLoggedIn(source, "已登录") }
                                                }
                                                statusText = "已检测到登录状态，可点「${config.doneLabel}」"
                                            }
                                        }
                                    }

                                    else -> {
                                        statusText = "页面已跳转到站外，请返回重试"
                                    }
                                }
                            }

                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?,
                            ): Boolean {
                                val target = request?.url?.toString() ?: return false
                                return !(isAllowedHost(source, target) ||
                                    target.startsWith("https://challenges.cloudflare.com"))
                            }
                        }
                        webChromeClient = WebChromeClient()

                        setOnLongClickListener { true }
                        loadUrl(config.startUrl)
                        webView = this
                    }
                },
            )
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.86f),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.6f)),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            ) {
                val canDone = verified && (source != SourceId.ESJ || pageLoggedIn)
                Button(
                    onClick = {
                        val url = currentUrl.takeIf { it.startsWith("http") }
                        val header = readCookieHeader(url.orEmpty())
                        val label = detectLabel(header)
                        if (label != null) {
                            container.accountStore.markLoggedIn(source, label)
                        } else if (pageLoggedIn) {
                            container.accountStore.markLoggedIn(source, "已登录")
                        }
                        if (source == SourceId.WENKU8) {
                            app.container.wenku8Verified.tryEmit(Unit)
                        }
                        onDone()
                    },
                    enabled = canDone,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text(
                        text = when {
                            !verified -> "等待页面就绪…"
                            source == SourceId.ESJ && !pageLoggedIn -> "请先在页面内完成登录"
                            pageLoggedIn -> config.doneLabel
                            else -> config.doneLabel
                        },
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                if (account?.loggedIn == true) {
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.size(6.dp))
                        Text(
                            text = "当前账号：${account.displayName ?: "已登录"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = {
                                when (source) {
                                    SourceId.ESJ -> container.esjSession.clear()
                                    else -> container.wenku8Session.clear()
                                }
                                container.accountStore.logout(source)
                                pageLoggedIn = false
                                verified = false
                                statusText = "已退出登录，正在重新加载…"
                                webView?.loadUrl(config.startUrl)
                            },
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
                        ) {
                            Text("退出登录", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                if (currentUrl.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = currentUrl.take(96),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

private val LOGGED_HINTS = listOf("退出登录", "登出", " logout", "Log out", "會員中心", "会员中心", "个人中心", "我的书架", "我的收藏")

private fun isChallengeUrl(url: String): Boolean =
    url.contains("__cf_chl") || url.contains("/cdn-cgi/challenge-platform") || url.contains("challenge-platform")

private fun isChallenge(url: String, title: String): Boolean {
    if (isChallengeUrl(url)) return true
    val lower = title.lowercase()
    return lower.contains("just a moment") ||
        title.contains("请稍候") ||
        title.contains("請稍候") ||
        title.contains("安全验证") ||
        title.contains("安全驗證") ||
        lower.contains("attention required")
}

private fun isAllowedHost(source: SourceId, url: String): Boolean {
    val host = runCatching { Uri.parse(url).host }.getOrNull() ?: return false
    return if (source == SourceId.ESJ) {
        host == "esjzone.one" || host.endsWith(".esjzone.one") ||
            host == "esjzone.cc" || host.endsWith(".esjzone.cc") ||
            host == "esjzone.me" || host.endsWith(".esjzone.me")
    } else {
        host == "wenku8.net" || host.endsWith(".wenku8.net") ||
            host == "wenku8.com" || host.endsWith(".wenku8.com")
    }
}
