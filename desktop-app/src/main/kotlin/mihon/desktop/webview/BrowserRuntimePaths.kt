package mihon.desktop.webview

import java.nio.file.Files
import java.nio.file.Path

/** Layout checks and asset names for the on-demand JBR+JCEF browser helper runtime. */
internal object BrowserRuntimePaths {
    const val ASSET_NAME = "mihondesk-browser-runtime-jbr21-win-x64.zip"

    /** False once the app opens pages in the system browser and no longer ships JCEF. */
    const val REQUIRED_IN_RELEASE = false
    const val MARKER_FILE = "release"

    fun isValid(runtime: Path): Boolean {
        val release = runtime.resolve(MARKER_FILE)
        if (!Files.isRegularFile(release)) return false
        val text = runCatching { Files.readString(release) }.getOrNull() ?: return false
        if (!text.contains("JAVA_VERSION=\"21.")) return false
        return Files.isRegularFile(runtime.resolve("bin/java.exe")) &&
            Files.isRegularFile(runtime.resolve("bin/libcef.dll"))
    }

    /**
     * Picks an already-present runtime without downloading.
     * Order: explicit override, packaged resources, previously downloaded cache, then the
     * local Gradle stage used by developers.
     */
    fun resolveExisting(
        explicit: Path?,
        packagedRuntime: Path?,
        downloadedRuntime: Path,
        developmentRuntime: Path?,
    ): Path? {
        explicit?.takeIf(::isValid)?.let { return it }
        packagedRuntime?.takeIf(::isValid)?.let { return it }
        downloadedRuntime.takeIf(::isValid)?.let { return it }
        return developmentRuntime?.takeIf(::isValid)
    }

    fun needsDownload(
        explicit: Path?,
        packagedRuntime: Path?,
        downloadedRuntime: Path,
        developmentRuntime: Path?,
    ): Boolean = resolveExisting(explicit, packagedRuntime, downloadedRuntime, developmentRuntime) == null
}
