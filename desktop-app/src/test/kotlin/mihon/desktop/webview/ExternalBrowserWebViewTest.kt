package mihon.desktop.webview

import kotlinx.coroutines.runBlocking
import mihon.desktop.extension.DesktopCookieStore
import mihon.desktop.extension.DesktopNetworkHelper
import mihon.extension.ipc.WebViewRequest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicReference

class ExternalBrowserWebViewTest {
    @TempDir lateinit var directory: Path

    @Test
    fun `open action launches the system browser and does not require a JCEF runtime`() = runBlocking {
        val opened = AtomicReference<String?>(null)
        val cookies = DesktopCookieStore(directory.resolve("cookies"))
        val manager = DesktopWebViewManager(
            browserRuntime = directory.resolve("absent"),
            hostDistribution = directory,
            cacheDirectory = directory.resolve("cache"),
            network = DesktopNetworkHelper(cookieStore = cookies),
            cookies = cookies,
            openExternalBrowser = { url ->
                opened.set(url)
                true
            },
        )
        try {
            val response = manager.handleExtensionRequest(
                WebViewRequest(
                    action = "open",
                    extensionId = "ext",
                    sourceId = 1,
                    sessionId = "s1",
                    url = "https://example.org/login",
                ),
            )
            assertTrue(response.success)
            assertEquals("https://example.org/login", opened.get())
            assertEquals(0, manager.activeSessionCount)
        } finally {
            manager.close()
        }
    }

    @Test
    fun `evaluate action fails clearly without an embedded browser`() = runBlocking {
        val cookies = DesktopCookieStore(directory.resolve("cookies"))
        val manager = DesktopWebViewManager(
            browserRuntime = directory.resolve("absent"),
            hostDistribution = directory,
            cacheDirectory = directory.resolve("cache"),
            network = DesktopNetworkHelper(cookieStore = cookies),
            cookies = cookies,
            openExternalBrowser = { true },
        )
        try {
            val response = manager.handleExtensionRequest(
                WebViewRequest(
                    action = "evaluate",
                    extensionId = "ext",
                    sourceId = 1,
                    sessionId = "s1",
                    script = "1+1",
                ),
            )
            assertFalse(response.success)
            assertTrue(
                response.error!!.contains("system browser", ignoreCase = true) ||
                    response.error!!.contains("embedded", ignoreCase = true),
            )
        } finally {
            manager.close()
        }
    }

    @Test
    fun `browser runtime asset is no longer part of the release set`() {
        assertEquals("mihondesk-browser-runtime-jbr21-win-x64.zip", BrowserRuntimePaths.ASSET_NAME)
        // Packaging must not require this asset once the app uses the system browser only.
        assertFalse(BrowserRuntimePaths.REQUIRED_IN_RELEASE)
    }
}
