package mihon.desktop.webview

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import mihon.desktop.logging.DesktopLogger
import mihon.desktop.updates.DesktopAppUpdateService
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.util.zip.ZipFile
import kotlin.coroutines.coroutineContext

/**
 * Downloads the independent JBR+JCEF browser runtime into a per-user directory the first time
 * a WebView session needs it. Packaged and developer runtimes that are already present are reused.
 */
class BrowserRuntimeProvisioner(
    private val installDirectory: Path,
    private val repository: String = DesktopAppUpdateService.DEFAULT_REPO,
    private val version: String = DesktopAppUpdateService.CURRENT_VERSION,
    private val openConnection: (String) -> HttpURLConnection = ::defaultConnection,
    private val fetchText: suspend (String) -> String = { url -> defaultFetchText(url, openConnection) },
    private val openDownload: suspend (String) -> InputStream = { url -> defaultOpenDownload(url, openConnection) },
) {
    /**
     * Returns a usable runtime path. [preferred] is tried first when already valid; otherwise the
     * release asset is downloaded into [installDirectory].
     */
    suspend fun ensureReady(
        preferred: Path?,
        onProgress: suspend (received: Long, total: Long) -> Unit = { _, _ -> },
    ): Path = withContext(Dispatchers.IO) {
        preferred?.takeIf(BrowserRuntimePaths::isValid)?.let { return@withContext it }
        installDirectory.takeIf(BrowserRuntimePaths::isValid)?.let { return@withContext it }

        val tag = "v${version.trim().removePrefix("v")}"
        val base = "https://github.com/$repository/releases/download/$tag"
        val assetUrl = "$base/${BrowserRuntimePaths.ASSET_NAME}"
        val manifestUrl = "$base/SHA256SUMS.txt"
        DesktopLogger.info(TAG, "Browser runtime missing; downloading ${BrowserRuntimePaths.ASSET_NAME} from $tag")

        val expectedSha = try {
            checksumFromManifest(fetchText(manifestUrl), BrowserRuntimePaths.ASSET_NAME)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: BrowserRuntimeException) {
            throw error
        } catch (error: Exception) {
            throw BrowserRuntimeException(
                "Could not read the browser runtime checksum for $tag. " +
                    "Check your network connection and try again.",
                error,
            )
        }

        Files.createDirectories(installDirectory.parent)
        val stagingRoot = installDirectory.resolveSibling("${installDirectory.fileName}.download-${System.nanoTime()}")
        val zipFile = stagingRoot.resolve(BrowserRuntimePaths.ASSET_NAME)
        val extractDir = stagingRoot.resolve("extracted")
        try {
            Files.createDirectories(stagingRoot)
            downloadVerified(assetUrl, zipFile, expectedSha, onProgress)
            Files.createDirectories(extractDir)
            extractZip(zipFile, extractDir)
            val runtimeRoot = locateRuntimeRoot(extractDir)
                ?: throw BrowserRuntimeException(
                    "The browser runtime archive did not contain a Java 21 JCEF runtime.",
                )
            replaceDirectory(installDirectory, runtimeRoot)
            if (!BrowserRuntimePaths.isValid(installDirectory)) {
                throw BrowserRuntimeException("Downloaded browser runtime failed validation.")
            }
            DesktopLogger.info(TAG, "Browser runtime installed at $installDirectory")
            installDirectory
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: BrowserRuntimeException) {
            throw error
        } catch (error: Exception) {
            throw BrowserRuntimeException(
                "Failed to download or install the browser runtime. Check your network and try again.",
                error,
            )
        } finally {
            deleteRecursively(stagingRoot)
        }
    }

    private suspend fun downloadVerified(
        url: String,
        destination: Path,
        expectedSha256: String,
        onProgress: suspend (Long, Long) -> Unit,
    ) {
        val digest = MessageDigest.getInstance("SHA-256")
        var received = 0L
        openDownload(url).use { input ->
            Files.newOutputStream(destination).use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    coroutineContext.ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    received += count
                    digest.update(buffer, 0, count)
                    output.write(buffer, 0, count)
                    onProgress(received, -1L)
                }
            }
        }
        // Size is enforced through the checksum; a zero-byte file is never accepted.
        if (received <= 0L) {
            throw BrowserRuntimeException("Browser runtime download was empty.")
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        if (!actual.equals(expectedSha256, ignoreCase = true)) {
            throw BrowserRuntimeException(
                "Browser runtime checksum mismatch (expected $expectedSha256, got $actual).",
            )
        }
    }

    companion object {
        private const val TAG = "BrowserRuntime"

        internal fun checksumFromManifest(manifest: String, assetName: String): String {
            val matches = manifest.lineSequence().mapNotNull { line ->
                val match = Regex("^([a-fA-F0-9]{64}) [ *](.+)$").matchEntire(line.trimEnd()) ?: return@mapNotNull null
                if (match.groupValues[2] == assetName) match.groupValues[1].lowercase() else null
            }.toList()
            if (matches.size != 1) {
                throw BrowserRuntimeException(
                    "Release manifest is missing a unique SHA-256 entry for $assetName.",
                )
            }
            return matches.single()
        }

        internal fun locateRuntimeRoot(extracted: Path): Path? {
            if (BrowserRuntimePaths.isValid(extracted)) return extracted
            // Zip may wrap the runtime in a single top-level directory.
            return Files.list(extracted).use { stream ->
                stream.filter { Files.isDirectory(it) }.filter { BrowserRuntimePaths.isValid(it) }.findFirst()
                    .orElse(null)
            }
        }

        internal fun extractZip(zipFile: Path, destination: Path) {
            val root = destination.toAbsolutePath().normalize()
            ZipFile(zipFile.toFile()).use { zip ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    val target = root.resolve(entry.name).normalize()
                    if (!target.startsWith(root)) {
                        throw BrowserRuntimeException("Browser runtime archive contained an unsafe path: ${entry.name}")
                    }
                    if (entry.isDirectory) {
                        Files.createDirectories(target)
                    } else {
                        Files.createDirectories(target.parent)
                        zip.getInputStream(entry).use { input ->
                            Files.copy(input, target, StandardCopyOption.REPLACE_EXISTING)
                        }
                    }
                }
            }
        }

        internal fun replaceDirectory(target: Path, source: Path) {
            val backup = target.resolveSibling("${target.fileName}.bak-${System.nanoTime()}")
            if (Files.exists(target)) {
                moveReplacing(target, backup)
            }
            try {
                moveReplacing(source, target)
                deleteRecursively(backup)
            } catch (error: Exception) {
                if (Files.exists(backup) && !Files.exists(target)) {
                    runCatching { moveReplacing(backup, target) }
                }
                throw error
            }
        }

        private fun moveReplacing(source: Path, target: Path) {
            try {
                Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                Files.move(source, target, StandardCopyOption.REPLACE_EXISTING)
            }
        }

        internal fun deleteRecursively(path: Path) {
            if (!Files.exists(path)) return
            Files.walkFileTree(
                path,
                object : SimpleFileVisitor<Path>() {
                    override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                        Files.deleteIfExists(file)
                        return FileVisitResult.CONTINUE
                    }

                    override fun postVisitDirectory(dir: Path, exc: java.io.IOException?): FileVisitResult {
                        Files.deleteIfExists(dir)
                        return FileVisitResult.CONTINUE
                    }
                },
            )
        }

        private fun defaultConnection(url: String): HttpURLConnection {
            val connection = URI.create(url).toURL().openConnection() as HttpURLConnection
            connection.instanceFollowRedirects = true
            connection.connectTimeout = 30_000
            connection.readTimeout = 120_000
            connection.setRequestProperty("User-Agent", "Mihondesk/${DesktopAppUpdateService.CURRENT_VERSION}")
            connection.setRequestProperty("Accept", "*/*")
            return connection
        }

        private fun defaultFetchText(url: String, open: (String) -> HttpURLConnection): String {
            val connection = open(url)
            try {
                val code = connection.responseCode
                if (code == HttpURLConnection.HTTP_NOT_FOUND) {
                    throw BrowserRuntimeException(
                        "Browser runtime is not published for this version yet " +
                            "(missing ${BrowserRuntimePaths.ASSET_NAME}).",
                    )
                }
                if (code !in 200..299) {
                    throw BrowserRuntimeException("Browser runtime checksum download failed (HTTP $code).")
                }
                return connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } finally {
                connection.disconnect()
            }
        }

        private fun defaultOpenDownload(url: String, open: (String) -> HttpURLConnection): InputStream {
            val connection = open(url)
            val code = connection.responseCode
            if (code == HttpURLConnection.HTTP_NOT_FOUND) {
                connection.disconnect()
                throw BrowserRuntimeException(
                    "Browser runtime is not published for this version yet " +
                        "(missing ${BrowserRuntimePaths.ASSET_NAME}).",
                )
            }
            if (code !in 200..299) {
                connection.disconnect()
                throw BrowserRuntimeException("Browser runtime download failed (HTTP $code).")
            }
            return object : InputStream() {
                private val delegate = connection.inputStream
                override fun read(): Int = delegate.read()
                override fun read(b: ByteArray, off: Int, len: Int): Int = delegate.read(b, off, len)
                override fun close() {
                    try {
                        delegate.close()
                    } finally {
                        connection.disconnect()
                    }
                }
            }
        }
    }
}

class BrowserRuntimeException(message: String, cause: Throwable? = null) :
    IllegalStateException(message, cause)
