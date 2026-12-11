package mihon.desktop.webview.cdp

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CdpCookiesTest {
    @Test
    fun `domain cookies keep their dot and expiry while host only cookies use a url`() {
        val expires = System.currentTimeMillis() + 3_600_000
        val domain = Cookie.Builder().name("cf_clearance").value("abc").domain("example.com").path("/")
            .secure().httpOnly().expiresAt(expires).build()
        val param = CdpCookies.toParam(domain)
        assertEquals(".example.com", param["domain"]!!.jsonPrimitive.content)
        assertTrue(param["secure"]!!.jsonPrimitive.boolean && param["httpOnly"]!!.jsonPrimitive.boolean)
        assertEquals(expires / 1000.0, param["expires"]!!.jsonPrimitive.double, 1.0)
        val host = Cookie.Builder().name("sid").value("1").hostOnlyDomain("www.example.com").path("/a").build()
        val hostParam = CdpCookies.toParam(host)
        assertNull(hostParam["domain"])
        assertNull(hostParam["expires"])
        assertEquals("http://www.example.com/a", hostParam["url"]!!.jsonPrimitive.content)
    }

    @Test
    fun `browser cookies convert back with httpOnly secure session and host only flags`() {
        val json = Json.parseToJsonElement(
            """{"name":"cf_clearance","value":"v","domain":".example.com","path":"/","expires":4102444800,
               "size":1,"httpOnly":true,"secure":true,"session":false,"sameSite":"None"}""",
        ).jsonObject
        val (url, cookie) = CdpCookies.fromBrowser(json)!!
        assertEquals("https://example.com/".toHttpUrl(), url)
        assertFalse(cookie.hostOnly)
        assertTrue(cookie.httpOnly && cookie.secure && cookie.persistent)
        assertEquals(4102444800000, cookie.expiresAt)
        val session = Json.parseToJsonElement(
            """{"name":"s","value":"1","domain":"127.0.0.1","path":"/","expires":-1,"httpOnly":false,
               "secure":false,"session":true}""",
        ).jsonObject
        val (hostUrl, hostCookie) = CdpCookies.fromBrowser(session)!!
        assertEquals("http://127.0.0.1/".toHttpUrl(), hostUrl)
        assertTrue(hostCookie.hostOnly)
        assertFalse(hostCookie.persistent)
        assertNull(CdpCookies.fromBrowser(Json.parseToJsonElement("""{"name":"","domain":"x"}""").jsonObject))
    }

    @Test
    fun `headless user agent is reported as a normal browser`() {
        assertEquals(
            "Mozilla/5.0 (Windows NT 10.0) Chrome/131.0.0.0 Safari/537.36 Edg/131.0.0.0",
            browserUserAgent("Mozilla/5.0 (Windows NT 10.0) HeadlessChrome/131.0.0.0 Safari/537.36 Edg/131.0.0.0"),
        )
    }
}
