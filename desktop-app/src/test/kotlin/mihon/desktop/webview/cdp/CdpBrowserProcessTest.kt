package mihon.desktop.webview.cdp

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class CdpBrowserProcessTest {
    @TempDir lateinit var directory: Path

    @Test
    fun `launch command isolates the profile and uses an ephemeral loopback debugging port`() {
        val profile = directory.resolve("profile")
        val exe = Path.of("C:/edge/msedge.exe")
        val headless = cdpLaunchCommand(exe, profile, headless = true, networkArguments = listOf("--no-proxy-server"))
        assertEquals(exe.toString(), headless.first())
        assertTrue("--user-data-dir=${profile.toAbsolutePath()}" in headless)
        assertTrue("--remote-debugging-port=0" in headless)
        assertTrue("--remote-debugging-address=127.0.0.1" in headless)
        assertTrue("--headless=new" in headless)
        assertTrue("--no-first-run" in headless && "--no-default-browser-check" in headless)
        assertTrue("--no-proxy-server" in headless)
        assertFalse(headless.any { it.startsWith("--remote-allow-origins") })
        assertFalse(headless.any { "0.0.0.0" in it })
        assertEquals("about:blank", headless.last())
        val visible = cdpLaunchCommand(Path.of("chrome"), profile, headless = false, networkArguments = emptyList())
        assertFalse("--headless=new" in visible)
    }

    @Test
    fun `DevToolsActivePort is parsed and rejected when incomplete`() {
        assertNull(readDevToolsActivePort(directory))
        val file = directory.resolve("DevToolsActivePort")
        Files.writeString(file, "51234\n")
        assertNull(readDevToolsActivePort(directory))
        Files.writeString(file, "51234\n/devtools/browser/abc-123\n")
        assertEquals(DevToolsEndpoint(51234, "/devtools/browser/abc-123"), readDevToolsActivePort(directory))
        assertEquals("ws://127.0.0.1:51234/devtools/browser/abc-123", readDevToolsActivePort(directory)!!.webSocketUrl)
        Files.writeString(file, "notaport\n/devtools/browser/x\n")
        assertNull(readDevToolsActivePort(directory))
    }

    @Test
    fun `a process that never publishes a port fails and its profile is removed`() {
        val profile = directory.resolve("p")
        val java = Path.of(System.getProperty("java.home"), "bin", "java").toString()
        val failure = runCatching {
            CdpBrowserProcess.launch(listOf(java, "-version"), profile, timeoutMillis = 3_000, useJobObject = false)
        }.exceptionOrNull()
        assertTrue(failure is IllegalStateException, "got $failure")
        assertFalse(Files.exists(profile))
    }
}
