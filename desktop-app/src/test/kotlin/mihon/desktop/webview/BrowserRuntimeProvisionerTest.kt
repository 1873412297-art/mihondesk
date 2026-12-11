package mihon.desktop.webview

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BrowserRuntimeProvisionerTest {
    @TempDir lateinit var directory: Path

    @Test
    fun `missing runtime needs download while present runtime is reused`() {
        val missing = directory.resolve("absent")
        val downloaded = directory.resolve("downloaded")
        assertTrue(
            BrowserRuntimePaths.needsDownload(
                explicit = null,
                packagedRuntime = null,
                downloadedRuntime = downloaded,
                developmentRuntime = missing,
            ),
        )
        val ready = writeValidRuntime(directory.resolve("ready"))
        assertEquals(
            ready,
            BrowserRuntimePaths.resolveExisting(
                explicit = null,
                packagedRuntime = null,
                downloadedRuntime = ready,
                developmentRuntime = null,
            ),
        )
        assertFalse(
            BrowserRuntimePaths.needsDownload(
                explicit = null,
                packagedRuntime = ready,
                downloadedRuntime = downloaded,
                developmentRuntime = null,
            ),
        )
    }

    @Test
    fun `checksum mismatch is rejected and install directory stays empty`() = runBlocking {
        val install = directory.resolve("install")
        val payload = "not-the-runtime".toByteArray()
        val wrongSha = "0".repeat(64)
        val failing = BrowserRuntimeProvisioner(
            installDirectory = install,
            version = "0.0.0",
            fetchText = { "$wrongSha  ${BrowserRuntimePaths.ASSET_NAME}\n" },
            openDownload = { ByteArrayInputStream(payload) },
        )
        val error = assertThrows<BrowserRuntimeException> { failing.ensureReady(preferred = null) }
        assertTrue(error.message!!.contains("checksum", ignoreCase = true))
        assertFalse(Files.exists(install))
    }

    @Test
    fun `valid archive is extracted into the install directory`() = runBlocking {
        val install = directory.resolve("install")
        val runtime = writeValidRuntime(directory.resolve("runtime-src"))
        val zip = directory.resolve(BrowserRuntimePaths.ASSET_NAME)
        zipDirectory(runtime, zip)
        val bytes = Files.readAllBytes(zip)
        val digest = sha256(bytes)
        val provisioner = BrowserRuntimeProvisioner(
            installDirectory = install,
            version = "0.0.0",
            fetchText = { "$digest  ${BrowserRuntimePaths.ASSET_NAME}\n" },
            openDownload = { ByteArrayInputStream(bytes) },
        )
        val ready = provisioner.ensureReady(preferred = null)
        assertEquals(install, ready)
        assertTrue(BrowserRuntimePaths.isValid(install))
        var downloads = 0
        val reuse = BrowserRuntimeProvisioner(
            installDirectory = install,
            version = "0.0.0",
            fetchText = {
                downloads++
                error("should not fetch")
            },
            openDownload = {
                downloads++
                error("should not download")
            },
        )
        assertEquals(install, reuse.ensureReady(preferred = null))
        assertEquals(0, downloads)
    }

    @Test
    fun `manifest helper rejects missing or ambiguous checksum lines`() {
        assertThrows<BrowserRuntimeException> {
            BrowserRuntimeProvisioner.checksumFromManifest("deadbeef  other.zip\n", BrowserRuntimePaths.ASSET_NAME)
        }
        val sha = "a".repeat(64)
        assertThrows<BrowserRuntimeException> {
            BrowserRuntimeProvisioner.checksumFromManifest(
                "$sha  ${BrowserRuntimePaths.ASSET_NAME}\n$sha  ${BrowserRuntimePaths.ASSET_NAME}\n",
                BrowserRuntimePaths.ASSET_NAME,
            )
        }
    }

    private fun writeValidRuntime(root: Path): Path {
        Files.createDirectories(root.resolve("bin"))
        Files.writeString(
            root.resolve("release"),
            "JAVA_VERSION=\"21.0.10\"\nIMPLEMENTOR=\"JetBrains s.r.o.\"\n",
        )
        Files.write(root.resolve("bin/java.exe"), byteArrayOf(0x4D, 0x5A))
        Files.write(root.resolve("bin/libcef.dll"), byteArrayOf(0x4D, 0x5A))
        return root
    }

    private fun zipDirectory(source: Path, zipFile: Path) {
        ZipOutputStream(Files.newOutputStream(zipFile)).use { zip ->
            Files.walk(source).use { stream ->
                stream.filter { Files.isRegularFile(it) }.forEach { file ->
                    val name = source.relativize(file).toString().replace("\\", "/")
                    zip.putNextEntry(ZipEntry(name))
                    Files.copy(file, zip)
                    zip.closeEntry()
                }
            }
        }
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
