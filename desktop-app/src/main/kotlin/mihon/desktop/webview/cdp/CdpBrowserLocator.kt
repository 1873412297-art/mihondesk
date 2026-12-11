package mihon.desktop.webview.cdp

import mihon.desktop.logging.DesktopLogger
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit

internal enum class CdpBrowserKind { OVERRIDE, EDGE, CHROME, CHROMIUM }

internal data class CdpBrowser(val kind: CdpBrowserKind, val executable: Path)

/**
 * Finds an installed Chromium-family browser that speaks the DevTools protocol.
 *
 * Priority: [OVERRIDE_ENV], then Microsoft Edge (preinstalled on Windows 10/11), then Google Chrome,
 * then Chromium. On Windows each browser is looked up in the registry App Paths, the Program Files
 * folders, the per-user LOCALAPPDATA install, and finally PATH.
 */
internal class CdpBrowserLocator(
    private val environment: Map<String, String> = System.getenv(),
    private val osName: String = System.getProperty("os.name").orEmpty(),
    private val userHome: String = System.getProperty("user.home").orEmpty(),
    private val isExecutable: (Path) -> Boolean = { Files.isRegularFile(it) && Files.isExecutable(it) },
    private val registryAppPath: (String) -> String? = ::windowsAppPath,
) {
    fun locate(): CdpBrowser? {
        environment[OVERRIDE_ENV]?.trim()?.trim('"')?.takeIf(String::isNotEmpty)?.let { raw ->
            val path = runCatching { Path.of(raw) }.getOrNull()
            if (path != null && isExecutable(path)) return CdpBrowser(CdpBrowserKind.OVERRIDE, path)
            DesktopLogger.warn("CdpBrowserLocator", "$OVERRIDE_ENV does not name an executable: $raw")
        }
        return candidates().firstOrNull { isExecutable(it.executable) }
    }

    internal fun candidates(): List<CdpBrowser> {
        val os = osName.lowercase()
        return when {
            os.startsWith("windows") -> windows()
            os.contains("mac") -> mac()
            else -> linux()
        }
    }

    private fun windows(): List<CdpBrowser> {
        val roots = listOf("ProgramFiles(x86)", "ProgramFiles", "LOCALAPPDATA").mapNotNull { env(it) }
        fun browser(kind: CdpBrowserKind, exe: String, relative: String) = buildList {
            registryAppPath(exe)?.trim()?.trim('"')?.takeIf(String::isNotEmpty)?.let { add(Path.of(it)) }
            roots.forEach { add(Path.of(it, *relative.split('/').toTypedArray(), exe)) }
            addAll(onPath(exe, ';'))
        }.map { CdpBrowser(kind, it) }
        return browser(CdpBrowserKind.EDGE, "msedge.exe", "Microsoft/Edge/Application") +
            browser(CdpBrowserKind.CHROME, "chrome.exe", "Google/Chrome/Application") +
            browser(CdpBrowserKind.CHROMIUM, "chrome.exe", "Chromium/Application")
    }

    private fun mac(): List<CdpBrowser> {
        val apps = listOf(
            CdpBrowserKind.EDGE to "Microsoft Edge.app/Contents/MacOS/Microsoft Edge",
            CdpBrowserKind.CHROME to "Google Chrome.app/Contents/MacOS/Google Chrome",
            CdpBrowserKind.CHROMIUM to "Chromium.app/Contents/MacOS/Chromium",
        )
        return apps.flatMap { (kind, app) ->
            listOf(
                CdpBrowser(kind, Path.of("/Applications/$app")),
                CdpBrowser(kind, Path.of(userHome, "Applications", app)),
            )
        }
    }

    private fun linux(): List<CdpBrowser> = listOf(
        CdpBrowserKind.EDGE to listOf("microsoft-edge", "microsoft-edge-stable"),
        CdpBrowserKind.CHROME to listOf("google-chrome", "google-chrome-stable"),
        CdpBrowserKind.CHROMIUM to listOf("chromium", "chromium-browser"),
    ).flatMap { (kind, names) -> names.flatMap { onPath(it, ':') }.map { CdpBrowser(kind, it) } }

    private fun onPath(exe: String, separator: Char): List<Path> =
        env("PATH").orEmpty().split(separator)
            .map { it.trim().trim('"') }
            .filter(String::isNotEmpty)
            .mapNotNull { runCatching { Path.of(it, exe) }.getOrNull() }

    private fun env(name: String): String? = environment[name]?.takeIf(String::isNotBlank)
        ?: environment.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
            ?.takeIf(String::isNotBlank)

    companion object {
        const val OVERRIDE_ENV = "MIHON_CDP_BROWSER_BIN"
    }
}

/** Reads the default value of the HKCU/HKLM App Paths entry for [exe] through reg.exe; null when absent. */
internal fun windowsAppPath(exe: String): String? {
    if (!System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true)) return null
    for (hive in listOf("HKCU", "HKLM")) {
        val key = "$hive\\Software\\Microsoft\\Windows\\CurrentVersion\\App Paths\\$exe"
        val value = runCatching {
            val process = ProcessBuilder("reg", "query", key, "/ve").redirectErrorStream(true).start()
            val output = process.inputStream.bufferedReader().readText()
            if (!process.waitFor(REG_TIMEOUT_SECONDS, TimeUnit.SECONDS)) process.destroyForcibly()
            output.lineSequence().firstOrNull { "REG_SZ" in it }?.substringAfter("REG_SZ")?.trim()
        }.getOrNull()
        if (!value.isNullOrBlank()) return value
    }
    return null
}

private const val REG_TIMEOUT_SECONDS = 5L
