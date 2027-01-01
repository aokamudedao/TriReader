package com.triread.app.data.network

import java.io.IOException
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response

/**
 * Connects to Novelia's reader API when `n.novelia.cc` is blocked by SNI filtering.
 *
 * Both `n.novelia.cc` and `auth.novelia.cc` live on Cloudflare in the same zone. Using
 * `auth.novelia.cc` for DNS/TLS SNI while sending `Host: n.novelia.cc` routes to the same
 * origin without triggering the SNI reset, with no external proxy needed.
 *
 * The route is learned per process: bridge-first by default (direct SNI often gets reset),
 * falling back to direct when the bridge is unavailable or returns an upstream gateway page.
 * A response header (`X-TriReader-Novelia-Route`) records which route served the response.
 */
class NoveliaBridgeInterceptor : Interceptor {

    @Volatile
    private var preferBridge: Boolean = true

    @Volatile
    var lastRoute: String = "未探测"
        private set

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.url.host != DIRECT_HOST || !isApiPath(request.url.encodedPath)) {
            return chain.proceed(request)
        }

        if (preferBridge) {
            try {
                val response = chain.proceed(bridgeRequest(request))
                if (!isUpstreamFailure(response)) {
                    lastRoute = "智能直连通道"
                    return markRoute(response, "bridge")
                }
                response.close()
            } catch (e: IOException) {
                // Bridge unreachable on this network: try the origin hostname directly.
            }
            try {
                val direct = chain.proceed(request)
                if (!isUpstreamFailure(direct)) {
                    preferBridge = false
                    lastRoute = "标准直连"
                    return markRoute(direct, "direct")
                }
                direct.close()
            } catch (e: IOException) {
                // Direct also failed transiently; give the bridge one last retry below.
            }
            preferBridge = true
            // Last resort: one more bridged attempt.
            val fallback = chain.proceed(bridgeRequest(request))
            lastRoute = "智能直连通道"
            return markRoute(fallback, "bridge")
        }

        try {
            val direct = chain.proceed(request)
            if (!isUpstreamFailure(direct)) {
                lastRoute = "标准直连"
                return markRoute(direct, "direct")
            }
            direct.close()
        } catch (e: IOException) {
            // Direct failed: fall through to the bridge.
        }
        val response = chain.proceed(bridgeRequest(request))
        preferBridge = true
        lastRoute = "智能直连通道"
        return markRoute(response, "bridge")
    }

    /** Call when the user manually retries diagnostics to re-probe both routes. */
    fun resetProbe() {
        preferBridge = true
    }

    private fun bridgeRequest(request: Request): Request = request.newBuilder()
        .url(request.url.newBuilder().host(BRIDGE_HOST).build())
        .header("Host", DIRECT_HOST)
        .build()

    private fun isUpstreamFailure(response: Response): Boolean {
        val code = response.code
        if (code in GATEWAY_CODES) return true
        val contentType = response.header("Content-Type").orEmpty().lowercase()
        // Cloudflare HTML error / challenge pages indicate the Host header wasn't routed to the API.
        return code == 403 && contentType.contains("text/html")
    }

    private fun markRoute(response: Response, route: String): Response = response.newBuilder()
        .header(HEADER_ROUTE, route)
        .build()

    private fun isApiPath(path: String): Boolean = path.startsWith("/api/")

    companion object {
        const val DIRECT_HOST = "n.novelia.cc"
        const val BRIDGE_HOST = "auth.novelia.cc"
        const val HEADER_ROUTE = "X-TriReader-Novelia-Route"
        private val GATEWAY_CODES = setOf(502, 503, 520, 521, 522, 525, 530)
    }
}
