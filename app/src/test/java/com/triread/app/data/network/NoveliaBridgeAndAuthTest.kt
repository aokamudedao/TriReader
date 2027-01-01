package com.triread.app.data.network

import com.triread.app.data.source.novelia.NoveliaAuth
import java.io.IOException
import java.util.Base64
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NoveliaBridgeAndAuthTest {

    private class FakeChain(
        private val handler: (Request, Int) -> Response,
        private val request: Request,
    ) : Interceptor.Chain {
        val seen = mutableListOf<Request>()
        private var count = 0

        override fun request(): Request = request

        override fun proceed(request: Request): Response {
            val index = count++
            seen += request
            return handler(request, index)
        }

        override fun connection() = null
        override fun call(): okhttp3.Call = throw UnsupportedOperationException()
        override fun connectTimeoutMillis(): Int = 0
        override fun withConnectTimeout(timeout: Int, unit: java.util.concurrent.TimeUnit) = this
        override fun readTimeoutMillis(): Int = 0
        override fun withReadTimeout(timeout: Int, unit: java.util.concurrent.TimeUnit) = this
        override fun writeTimeoutMillis(): Int = 0
        override fun withWriteTimeout(timeout: Int, unit: java.util.concurrent.TimeUnit) = this
    }

    private fun response(request: Request, code: Int, body: String = "{}", contentType: String = "application/json"): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_2)
            .code(code)
            .message("test")
            .header("Content-Type", contentType)
            .body(body.toResponseBody(contentType.toMediaType()))
            .build()

    private val apiRequest = Request.Builder().url("https://n.novelia.cc/api/novel?page=0").build()

    @Test
    fun bridgePreferredUsesAuthSniAndNoveliaHostHeader() {
        val interceptor = NoveliaBridgeInterceptor()
        val chain = FakeChain({ req, _ -> response(req, 200) }, apiRequest)
        val result = interceptor.intercept(chain)
        assertEquals(200, result.code)
        assertEquals("auth.novelia.cc", chain.seen[0].url.host)
        assertEquals("n.novelia.cc", chain.seen[0].header("Host"))
        assertEquals("bridge", result.header("X-TriReader-Novelia-Route"))
        result.close()
    }

    @Test
    fun bridgeGatewayFailureFallsBackToDirectAndRemembersRoute() {
        val interceptor = NoveliaBridgeInterceptor()
        var firstCalls = 0
        val chain = FakeChain({ req, _ ->
            if (req.url.host == "auth.novelia.cc") {
                firstCalls++
                response(req, 503, "bad gateway", "text/html")
            } else {
                response(req, 200)
            }
        }, apiRequest)

        val r1 = interceptor.intercept(chain)
        assertEquals(200, r1.code)
        assertEquals("direct", r1.header("X-TriReader-Novelia-Route"))
        r1.close()
        assertEquals(1, firstCalls)
        assertEquals(2, chain.seen.size)
        assertEquals("n.novelia.cc", chain.seen[1].url.host)

        // Next request starts on the remembered direct route without hitting the bridge again.
        val r2 = interceptor.intercept(chain)
        assertEquals(200, r2.code)
        r2.close()
        assertEquals(1, firstCalls)
        assertEquals(3, chain.seen.size)
        assertEquals("n.novelia.cc", chain.seen[2].url.host)
    }

    @Test
    fun directIOExceptionFallsBackToBridge() {
        val interceptor = NoveliaBridgeInterceptor()
        val chain = FakeChain({ req, index ->
            when (index) {
                0 -> response(req, 503, "err", "text/html")
                1 -> throw IOException("Connection reset")
                else -> response(req, 200)
            }
        }, apiRequest)

        val r = interceptor.intercept(chain)
        assertEquals(200, r.code)
        r.close()
    }

    @Test
    fun plainJwtTokenAndDisplayNameAreParsed() {
        val header = b64("""{"alg":"HS256","typ":"JWT"}""")
        val payload = b64("""{"sub":"reader_wen","uid":42,"exp":1900000000}""")
        val jwt = "$header.$payload.signature1234567890"
        assertEquals(jwt, NoveliaAuth.parseToken("  $jwt\n"))
        assertEquals("reader_wen", NoveliaAuth.displayNameFromToken(jwt))
        assertNull(NoveliaAuth.parseToken("not json"))
        assertNull(NoveliaAuth.parseToken("用户不存在"))
        assertNotNull(NoveliaAuth.parseToken("""{"token":"$jwt"}"""))
        assertTrue(jwt.startsWith("eyJ"))
    }

    private fun b64(raw: String): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(raw.toByteArray(Charsets.UTF_8))
}
