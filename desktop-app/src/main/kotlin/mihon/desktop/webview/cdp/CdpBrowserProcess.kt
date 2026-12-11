package mihon.desktop.webview.cdp

import mihon.desktop.extension.WindowsJobObject
import mihon.desktop.logging.DesktopLogger
import mihon.desktop.platform.ChildProcessReaper
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit

internal data class DevToolsEndpoint(val port: Int, val path: String) {
    /** Always loopback: the browser binds its DevTools server to 127.0.0.1 only. */
    val webSocketUrl: String get() = "ws://127.0.0.1:$port$path"
}

/**
 * Chromium flags for a DevTools-controlled browser that never touches the user's own profile.
 * Port 0 lets the browser pick a free port, so there is no race with another program; the chosen
 * port is read back from DevToolsActivePort. No --remote-allow-origins: the client sends no Origin.
 */
internal fun cdpLaunchCommand(
    executable: Path,
    profile: Path,
    headless: Boolean,
    networkArguments: List<String>,
): List<String> = buildList {
    add(executable.toString())
    add("--user-data-dir=${profile.toAbsolutePath()}")
    add("--remote-debugging-port=0")
    add("--remote-debugging-address=127.0.0.1")
    add("--no-first-run")
    add("--no-default-browser-check")
    add("--disable-sync")
    add("--disable-component-update")
    add("--disable-background-networking")
    add("--disable-features=Translate")
    if (headless) {
        add("--headless=new")
        add("--mute-audio")
    }
    addAll(networkArguments)
    add("about:blank")
}

internal fun readDevToolsActivePort(profile: Path): DevToolsEndpoint? {
    val file = profile.resolve("DevToolsActivePort")
    val lines = runCatching { Files.readAllLines(file) }.getOrNull() ?: return null
    val port = lines.getOrNull(0)?.trim()?.toIntOrNull()?.takeIf { it in 1..MAX_PORT } ?: return null
    val path = lines.getOrNull(1)?.trim()?.takeIf { it.startsWith("/devtools/browser/") } ?: return null
    return DevToolsEndpoint(port, path)
}

/** One browser process with its own throwaway profile; closing kills the tree and deletes the profile. */
internal class CdpBrowserProcess private constructor(
    private val process: Process,
    val profile: Path,
    val endpoint: DevToolsEndpoint,
    private val job: WindowsJobObject?,
) : AutoCloseable {
    val pid: Long get() = process.pid()
    val isAlive: Boolean get() = process.isAlive
    fun onExit(action: () -> Unit) {
        process.onExit().thenRun(action)
    }

    override fun close() = terminate(process, job, profile)

    companion object {
        /** Blocking: call from an IO thread. */
        fun launch(
            command: List<String>,
            profile: Path,
            timeoutMillis: Long = 20_000,
            useJobObject: Boolean = true,
        ): CdpBrowserProcess {
            Files.createDirectories(profile)
            Files.deleteIfExists(profile.resolve("DevToolsActivePort"))
            val process = ChildProcessReaper.track(
                ProcessBuilder(command)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start(),
            )
            // Kill-on-close job: if this JVM dies, Windows ends the browser tree with it.
            val job = if (useJobObject) {
                runCatching { WindowsJobObject(JOB_MEMORY_BYTES, activeProcessLimit = JOB_PROCESS_LIMIT) }
                    .getOrNull()?.takeIf { it.jobHandle != null && it.assignProcess(process) }
            } else {
                null
            }
            val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis)
            while (System.nanoTime() < deadline) {
                readDevToolsActivePort(profile)?.let { return CdpBrowserProcess(process, profile, it, job) }
                if (!process.isAlive) break
                Thread.sleep(POLL_MILLIS)
            }
            val exited = !process.isAlive
            terminate(process, job, profile)
            error(
                if (exited) {
                    "Browser exited before its DevTools endpoint was ready"
                } else {
                    "Browser DevTools endpoint was not ready within $timeoutMillis ms"
                },
            )
        }

        private fun terminate(process: Process, job: WindowsJobObject?, profile: Path) {
            runCatching {
                val descendants = process.descendants().toList()
                descendants.forEach { it.destroy() }
                process.destroy()
                if (!process.waitFor(STOP_SECONDS, TimeUnit.SECONDS)) process.destroyForcibly()
                descendants.filter { it.isAlive }.forEach { it.destroyForcibly() }
            }.onFailure { DesktopLogger.warn("CdpBrowserProcess", "Failed to stop browser", it) }
            runCatching { job?.close() }
            deleteProfile(profile)
        }

        private fun deleteProfile(profile: Path) {
            // Chromium children may hold files for a moment after the parent exits.
            repeat(DELETE_ATTEMPTS) {
                val done = runCatching {
                    if (Files.exists(profile)) {
                        Files.walk(profile).use { paths ->
                            paths.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
                        }
                    }
                }.isSuccess
                if (done) return
                Thread.sleep(POLL_MILLIS)
            }
            DesktopLogger.warn("CdpBrowserProcess", "Browser profile left behind at $profile")
        }

        private const val POLL_MILLIS = 100L
        private const val STOP_SECONDS = 3L
        private const val DELETE_ATTEMPTS = 20
        private const val JOB_PROCESS_LIMIT = 64
        private const val JOB_MEMORY_BYTES = 4L * 1024 * 1024 * 1024
    }
}

private const val MAX_PORT = 65535
