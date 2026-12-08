package mihon.companion.ui.components

import io.kotest.matchers.shouldBe
import okhttp3.Call
import okhttp3.Connection
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

class CoverImageLoaderTest {
    @Test
    fun `normalizeCoverUrl trims whitespace and upgrades protocol-relative URLs`() {
        normalizeCoverUrl(null) shouldBe null
        normalizeCoverUrl("   ") shouldBe null
        normalizeCoverUrl("/relative/cover.jpg") shouldBe null
        normalizeCoverUrl("  //cdn.example.com/cover.jpg  ") shouldBe "https://cdn.example.com/cover.jpg"
        normalizeCoverUrl(" http://img.example.com/1.png ") shouldBe "http://img.example.com/1.png"
        normalizeCoverUrl("https://img.example.com/2.webp") shouldBe "https://img.example.com/2.webp"
        normalizeCoverUrl("content://media/external/images/1") shouldBe "content://media/external/images/1"
    }

    @Test
    fun `coverOriginReferer omits default ports and keeps custom ports`() {
        coverOriginReferer("https://cdn.example.com/a/b.jpg".toHttpUrl()) shouldBe "https://cdn.example.com/"
        coverOriginReferer("http://cdn.example.com:80/a.jpg".toHttpUrl()) shouldBe "http://cdn.example.com/"
        coverOriginReferer("https://cdn.example.com:8443/a.jpg".toHttpUrl()) shouldBe "https://cdn.example.com:8443/"
    }

    @Test
    fun `interceptor adds browser headers and origin Referer`() {
        val seen = mutableListOf<Request>()
        val chain = FakeChain(Request.Builder().url("https://cdn.example.com/cover.jpg").build()) { request ->
            seen += request
            responseFor(request, code = 200)
        }

        val response = CoverHeaderInterceptor().intercept(chain)

        response.code shouldBe 200
        seen.size shouldBe 1
        seen.single().header("User-Agent") shouldBe COVER_USER_AGENT
        seen.single().header("Accept") shouldBe COVER_ACCEPT_HEADER
        seen.single().header("Referer") shouldBe "https://cdn.example.com/"
    }

    @Test
    fun `interceptor retries once without Referer when synthetic Referer gets 403`() {
        val seen = mutableListOf<Request>()
        val chain = FakeChain(Request.Builder().url("https://s3.example.com/cover.jpg").build()) { request ->
            seen += request
            if (request.header("Referer") != null) {
                responseFor(request, code = 403)
            } else {
                responseFor(request, code = 200)
            }
        }

        val response = CoverHeaderInterceptor().intercept(chain)

        response.code shouldBe 200
        seen.size shouldBe 2
        seen[0].header("Referer") shouldBe "https://s3.example.com/"
        seen[1].header("Referer") shouldBe null
        seen[1].header("User-Agent") shouldBe COVER_USER_AGENT
    }

    @Test
    fun `interceptor preserves explicit Referer and does not retry on 404`() {
        val seen = mutableListOf<Request>()
        val requestWithReferer = Request.Builder()
            .url("https://cdn.example.com/missing.jpg")
            .header("Referer", "https://site.example.com/")
            .build()
        val chain = FakeChain(requestWithReferer) { request ->
            seen += request
            responseFor(request, code = 403)
        }

        val response = CoverHeaderInterceptor().intercept(chain)

        response.code shouldBe 403
        seen.size shouldBe 1
        seen.single().header("Referer") shouldBe "https://site.example.com/"
    }

    private fun responseFor(request: Request, code: Int): Response = Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message(if (code == 200) "OK" else "Error")
        .body("ok".toResponseBody("image/jpeg".toMediaType()))
        .build()

    private class FakeChain(
        private val initial: Request,
        private val handler: (Request) -> Response,
    ) : Interceptor.Chain {
        override fun request(): Request = initial
        override fun proceed(request: Request): Response = handler(request)
        override fun connection(): Connection? = null
        override fun call(): Call = error("unused")
        override fun connectTimeoutMillis(): Int = 0
        override fun withConnectTimeout(timeout: Int, unit: TimeUnit): Interceptor.Chain = this
        override fun readTimeoutMillis(): Int = 0
        override fun withReadTimeout(timeout: Int, unit: TimeUnit): Interceptor.Chain = this
        override fun writeTimeoutMillis(): Int = 0
        override fun withWriteTimeout(timeout: Int, unit: TimeUnit): Interceptor.Chain = this
    }
}
