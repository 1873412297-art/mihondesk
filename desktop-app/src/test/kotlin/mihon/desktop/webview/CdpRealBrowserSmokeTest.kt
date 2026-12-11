package mihon.desktop.webview

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import mihon.desktop.extension.DesktopCookieStore
import mihon.desktop.extension.DesktopNetworkHelper
import mihon.desktop.webview.cdp.CdpBrowserLocator
import mihon.extension.ipc.WebViewRequest
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.Path

/**
 * Drives the installed Edge/Chrome against a loopback page. Opt-in (MIHON_CDP_SMOKE=1) so CI
 * machines without a usable browser, or with one that behaves differently, never flake.
 */
class CdpRealBrowserSmokeTest {
    @TempDir lateinit var directory: Path

    @Test
    fun `real browser seeds cookies evaluates script returns page cookies and exits cleanly`() = runBlocking {
        assumeTrue(System.getenv("MIHON_CDP_SMOKE") == "1")
        val browser = CdpBrowserLocator().locate()
        assumeTrue(browser != null)
        var sawSeeded = false
        var sawHeader = false
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val cookieHeader = exchange.requestHeaders.getFirst("Cookie").orEmpty()
            sawSeeded = sawSeeded || "seeded=yes" in cookieHeader
            sawHeader = sawHeader || exchange.requestHeaders.getFirst("X-Test") == "shared"
            exchange.responseHeaders.add("Set-Cookie", "server_http=only; Path=/; HttpOnly")
            val body = "<html><script>window.answer=42;document.cookie='js_cookie=returned;path=/';</script></html>"
                .toByteArray()
            exchange.responseHeaders.set("Content-Type", "text/html")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        val url = "http://127.0.0.1:${server.address.port}/"
        val cookies = DesktopCookieStore(directory.resolve("cookies.json"))
        val network = DesktopNetworkHelper(cookieStore = cookies)
        network.registerExtensionDomains("test", listOf("127.0.0.1"))
        cookies.saveFromResponse(
            "test",
            url.toHttpUrl(),
            listOf(okhttp3.Cookie.parse(url.toHttpUrl(), "seeded=yes; Path=/")!!),
        )
        val baseline = ProcessHandle.current().descendants().map { it.pid() }.toList().toSet()
        val manager = DesktopWebViewManager(directory.resolve("cache"), network, cookies)
        try {
            val open = manager.handleExtensionRequest(
                WebViewRequest("open", "test", 7, "s", url = url, headers = mapOf("X-Test" to "shared")),
            )
            assertTrue(open.success, open.error)
            assertTrue(sawSeeded, "seeded cookie reached the page")
            assertTrue(sawHeader, "extra header reached the page")
            val answer = manager.handleExtensionRequest(
                WebViewRequest("evaluate", "test", 7, "s", script = "window.answer"),
            )
            assertEquals("42", answer.value)
            val agent = manager.handleExtensionRequest(
                WebViewRequest("evaluate", "test", 7, "s", script = "navigator.userAgent"),
            ).value
            assertFalse(agent.contains("HeadlessChrome"), agent)
            val promise = manager.handleExtensionRequest(
                WebViewRequest("evaluate", "test", 7, "s", script = "Promise.resolve({a: 1})"),
            )
            assertEquals("{\"a\":1}", promise.value)
            val thrown = manager.handleExtensionRequest(
                WebViewRequest("evaluate", "test", 7, "s", script = "throw new Error('boom')"),
            )
            assertFalse(thrown.success)
            assertTrue(thrown.error!!.contains("boom"))
            val header = manager.handleExtensionRequest(WebViewRequest("getCookie", "test", 7, "s", url = url)).value
            assertTrue("js_cookie=returned" in header, header)
            assertTrue("server_http=only" in header, header)
            val pids = ProcessHandle.current().descendants().filter {
                it.info().command().orElse("").let { c ->
                    "msedge" in
                        c ||
                        "chrome" in c
                }
            }.map { it.pid() }.toList().filter { it !in baseline }
            assertTrue(pids.isNotEmpty())
            val profiles = Files.list(directory.resolve("cache")).use { it.toList() }
            assertEquals(1, profiles.size)
            manager.handleExtensionRequest(WebViewRequest("destroy", "test", 7, "s"))
            assertEquals(0, manager.activeSessionCount)
            val deadline = System.currentTimeMillis() + 10_000
            while (pids.any { pid -> ProcessHandle.of(pid).map { it.isAlive }.orElse(false) } &&
                System.currentTimeMillis() < deadline
            ) {
                Thread.sleep(50)
            }
            val alive = pids.mapNotNull { pid -> ProcessHandle.of(pid).filter { it.isAlive }.orElse(null) }
            assertTrue(
                alive.isEmpty(),
                alive.joinToString {
                    it.info().command().orElse("?") + " " +
                        it.info().arguments().map { a -> a.take(3).joinToString(" ") }.orElse("")
                },
            )
            assertFalse(Files.exists(profiles.single()))
        } finally {
            manager.close()
            server.stop(0)
        }
    }
}
