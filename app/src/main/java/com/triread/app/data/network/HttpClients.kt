package com.triread.app.data.network

import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit
import okhttp3.CookieJar
import okhttp3.OkHttpClient

object UserAgents {
    const val DESKTOP =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    const val ACCEPT_LANGUAGE = "zh-CN,zh;q=0.9,zh-TW;q=0.8,ja;q=0.7,en;q=0.6"

    const val MOBILE =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
}

class HttpClientFactory(
    private val wenku8UserAgent: String,
    private val debugProxyPort: Int = 0,
    private val wenku8CookieJar: CookieJar? = null,
    private val esjCookieJar: CookieJar? = null,
    private val noveliaCookieJar: CookieJar? = null,
    private val noveliaToken: () -> String? = { null },
    private val legerToken: () -> String? = { null },
    private val noveliaTokenRefresher: (failedToken: String) -> String? = { null },
) {
    val noveliaBridge = NoveliaBridgeInterceptor()

    // Derived clients share one connection pool and one dispatcher thread pool via newBuilder().
    private val root: OkHttpClient by lazy { baseClient().build() }

    fun esj(): OkHttpClient = root.newBuilder()
        .apply { esjCookieJar?.let { cookieJar(it) } }
        .addInterceptor { chain ->
            val request = chain.request().newBuilder()
                .header("User-Agent", UserAgents.DESKTOP)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", UserAgents.ACCEPT_LANGUAGE)
                .build()
            chain.proceed(request)
        }
        .build()

    fun auth(): OkHttpClient = root.newBuilder()
        .apply { noveliaCookieJar?.let { cookieJar(it) } }
        .addInterceptor { chain ->
            val request = chain.request().newBuilder()
                .header("User-Agent", UserAgents.DESKTOP)
                .header("Accept", "application/json")
                .header("Accept-Language", UserAgents.ACCEPT_LANGUAGE)
                .build()
            chain.proceed(request)
        }
        .build()

    fun novelia(): OkHttpClient = root.newBuilder()
        .apply { noveliaCookieJar?.let { cookieJar(it) } }
        .addInterceptor { chain ->
            val original = chain.request()
            val isApi = original.url.pathSegments.firstOrNull() == "api" || original.url.encodedPath.startsWith("/api/")
            val token = noveliaToken()?.takeIf { it.isNotBlank() }
            val builder = original.newBuilder()
                .header("User-Agent", UserAgents.DESKTOP)
                .header("Accept", "application/json")
                .header("Accept-Language", UserAgents.ACCEPT_LANGUAGE)
            if (token != null) builder.header("Authorization", "Bearer $token")
            val response = chain.proceed(builder.build())

            if (response.code == 401 && token != null && isApi) {
                val refreshed = runCatching { noveliaTokenRefresher(token) }.getOrNull()
                if (!refreshed.isNullOrBlank() && refreshed != token) {
                    response.close()
                    val retry = original.newBuilder()
                        .header("User-Agent", UserAgents.DESKTOP)
                        .header("Accept", "application/json")
                        .header("Accept-Language", UserAgents.ACCEPT_LANGUAGE)
                        .header("Authorization", "Bearer $refreshed")
                        .build()
                    return@addInterceptor chain.proceed(retry)
                }
            }
            response
        }
        .addInterceptor(noveliaBridge)
        .build()


    /**
     * 韩轻站（Novalpie）专用客户端：固定 Chrome UA、注入 Bearer Token。
     * 注意：不注入 WebView 的 cf_clearance Cookie——它绑定浏览器 TLS 指纹，混用到 OkHttp 反而会触发 Cloudflare 403。
     */
    fun leger(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .callTimeout(45, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .cookieJar(CookieJar.NO_COOKIES)
        .addInterceptor { chain ->
            val original = chain.request()
            val builder = original.newBuilder()
                .header("User-Agent", com.triread.app.data.source.novalpie.NovalpieCrypto.USER_AGENT)
                .header("Accept", "application/json")
            val token = legerToken()?.takeIf { it.isNotBlank() }
            if (token != null) builder.header("Authorization", "Bearer $token")
            chain.proceed(builder.build())
        }
        .build()

    fun wenku8Wap(): OkHttpClient = root.newBuilder()
        .followRedirects(true)
        .followSslRedirects(true)
        .apply { wenku8CookieJar?.let { cookieJar(it) } }
        .addInterceptor { chain ->
            val request = chain.request().newBuilder()
                .header("User-Agent", UserAgents.MOBILE)
                .header("Accept", "text/vnd.wap.wml,text/html;q=0.9,*/*;q=0.8")
                .header("Accept-Language", UserAgents.ACCEPT_LANGUAGE)
                .build()
            chain.proceed(request)
        }
        .build()

    fun wenku8(cookieJar: CookieJar): OkHttpClient = root.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .cookieJar(cookieJar)
        .addInterceptor { chain ->
            val request = chain.request().newBuilder()
                .header("User-Agent", wenku8UserAgent)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", UserAgents.ACCEPT_LANGUAGE)
                .build()
            chain.proceed(request)
        }
        .build()

    private fun baseClient(): OkHttpClient.Builder = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .callTimeout(45, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .apply {
            if (debugProxyPort > 0) {
                proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", debugProxyPort)))
            }
        }
}
