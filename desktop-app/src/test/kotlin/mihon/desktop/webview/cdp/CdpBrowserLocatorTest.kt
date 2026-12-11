package mihon.desktop.webview.cdp

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.nio.file.Path

class CdpBrowserLocatorTest {
    private fun locator(
        env: Map<String, String>,
        existing: Set<String>,
        os: String = "Windows 11",
        registry: (String) -> String? = { null },
    ) = CdpBrowserLocator(
        environment = env,
        osName = os,
        userHome = "/home/u",
        isExecutable = { it.toString().replace('\\', '/') in existing },
        registryAppPath = registry,
    )

    @Test
    fun `explicit override wins over installed browsers`() {
        val found = locator(
            mapOf(CdpBrowserLocator.OVERRIDE_ENV to "C:/tools/chrome.exe", "ProgramFiles(x86)" to "C:/PF86"),
            setOf("C:/tools/chrome.exe", "C:/PF86/Microsoft/Edge/Application/msedge.exe"),
        ).locate()
        assertEquals(CdpBrowserKind.OVERRIDE, found?.kind)
        assertEquals(Path.of("C:/tools/chrome.exe"), found?.executable)
    }

    @Test
    fun `windows prefers Edge then Chrome and checks registry App Paths first`() {
        val env = mapOf("ProgramFiles" to "C:/PF", "ProgramFiles(x86)" to "C:/PF86", "LOCALAPPDATA" to "C:/L")
        val chromeOnly = locator(env, setOf("C:/PF/Google/Chrome/Application/chrome.exe")).locate()
        assertEquals(CdpBrowserKind.CHROME, chromeOnly?.kind)
        val both = locator(
            env,
            setOf("C:/PF/Google/Chrome/Application/chrome.exe", "C:/L/Microsoft/Edge/Application/msedge.exe"),
        ).locate()
        assertEquals(CdpBrowserKind.EDGE, both?.kind)
        val registry = locator(env, setOf("D:/Edge/msedge.exe")) { exe ->
            if (exe == "msedge.exe") "D:/Edge/msedge.exe" else null
        }.locate()
        assertEquals(Path.of("D:/Edge/msedge.exe"), registry?.executable)
    }

    @Test
    fun `invalid override falls back to discovery and PATH is searched last`() {
        val found = locator(
            mapOf(CdpBrowserLocator.OVERRIDE_ENV to "C:/missing.exe", "PATH" to "C:/bin;C:/other"),
            setOf("C:/other/chrome.exe"),
        ).locate()
        assertEquals(CdpBrowserKind.CHROME, found?.kind)
        assertEquals(Path.of("C:/other", "chrome.exe"), found?.executable)
    }

    @Test
    fun `macOS and Linux locations are known and nothing found returns null`() {
        val mac = locator(
            emptyMap(),
            setOf("/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"),
            os = "Mac OS X",
        ).locate()
        assertEquals(CdpBrowserKind.CHROME, mac?.kind)
        val linux = locator(mapOf("PATH" to "/usr/bin"), setOf("/usr/bin/microsoft-edge"), os = "Linux").locate()
        assertEquals(CdpBrowserKind.EDGE, linux?.kind)
        assertNull(locator(mapOf("PATH" to "/usr/bin"), emptySet(), os = "Linux").locate())
    }
}
