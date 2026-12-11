package mihon.desktop.webview

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import mihon.desktop.extension.DesktopCookieStore
import mihon.desktop.extension.DesktopNetworkHelper
import mihon.extension.ipc.WebViewRequest
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class CdpWebViewManagerTest {
    @TempDir lateinit var directory: Path

    private fun manager(cookies: DesktopCookieStore) = DesktopWebViewManager(
        cacheDirectory = directory.resolve("cache"),
        network = DesktopNetworkHelper(cookieStore = cookies),
        cookies = cookies,
        locateBrowser = { null },
        openExternalBrowser = { true },
    )

    @Test
    fun `without Edge or Chrome pages fail clearly and no process is started`() = runBlocking {
        val cookies = DesktopCookieStore(directory.resolve("cookies.json"))
        val manager = manager(cookies)
        try {
            val interactive = runCatching {
                manager.openInteractive(1, "ext", "https://example.org/")
            }.exceptionOrNull()
            assertTrue(interactive is BrowserUnavailableException, "got $interactive")
            val open = manager.handleExtensionRequest(
                WebViewRequest("open", "ext", 1, "s1", url = "https://example.org/login"),
            )
            assertFalse(open.success)
            assertTrue(open.error!!.contains("Edge") && open.error!!.contains("Chrome"))
            val evaluate = manager.handleExtensionRequest(WebViewRequest("evaluate", "ext", 1, "s1", script = "1"))
            assertFalse(evaluate.success)
            assertEquals("Browser session is not open", evaluate.error)
            assertEquals(0, manager.activeSessionCount)
        } finally {
            manager.close()
        }
    }

    @Test
    fun `stale browser profiles from a crash are removed at startup`() {
        val stale = Files.createDirectories(directory.resolve("cache/cdp-old/Default"))
        val keep = Files.createDirectories(directory.resolve("cache/other"))
        val cookies = DesktopCookieStore(directory.resolve("cookies.json"))
        val manager = manager(cookies)
        try {
            val deadline = System.currentTimeMillis() + 5_000
            while (Files.exists(stale) && System.currentTimeMillis() < deadline) Thread.sleep(20)
            assertFalse(Files.exists(directory.resolve("cache/cdp-old")))
            assertTrue(Files.exists(keep))
        } finally {
            manager.close()
        }
    }

    @Test
    fun `browser cookies are imported and a clearance rebinds the user agent`() {
        val cookies = DesktopCookieStore(directory.resolve("cookies.json"))
        cookies.setCookies("example.com", emptyMap(), customUserAgent = "Old/1.0")
        val sync = BrowserCookieSync(cookies, "ext", "www.example.com")
        sync.userAgent = "Mozilla/5.0 Chrome/131.0.0.0 Edg/131.0.0.0"
        val raw = listOf(
            """{"name":"cf_clearance","value":"ok","domain":".example.com","path":"/","expires":4102444800,
               "httpOnly":true,"secure":true,"session":false}""",
            """{"name":"sid","value":"7","domain":"www.example.com","path":"/","expires":-1,
               "httpOnly":true,"secure":true,"session":true}""",
        ).map { Json.parseToJsonElement(it).jsonObject }
        assertEquals(2, sync.import(raw))
        assertEquals(0, sync.import(raw))
        val sent = cookies.loadForRequest("ext", "https://www.example.com/a".toHttpUrl()).associate {
            it.name to
                it.value
        }
        assertEquals(mapOf("cf_clearance" to "ok", "sid" to "7"), sent)
        assertTrue(cookies.loadForRequest("ext", "https://www.example.com/".toHttpUrl()).all { it.httpOnly })
        assertEquals("Mozilla/5.0 Chrome/131.0.0.0 Edg/131.0.0.0", cookies.getUserAgent("www.example.com"))
        assertTrue(cookies.loadForRequest("other", "https://www.example.com/".toHttpUrl()).isEmpty())
    }
}
