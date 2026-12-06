package mihon.desktop.extension

import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import mihon.desktop.preferences.DesktopPreferenceStore
import mihon.extension.ipc.IpcException
import mihon.extension.ipc.IpcSession
import mihon.extension.model.ExtensionManifest
import mihon.extension.model.SourceDescriptor
import mihon.extension.source.model.MangasPage
import mihon.extension.source.model.Page
import mihon.extension.source.model.SManga
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ExtensionHostRecoveryTest {

    @Test
    fun `isHostTerminated matches IPC and host death errors only`() {
        IpcException("IPC connection terminated").isHostTerminated() shouldBe true
        IpcException("Extension host process is dead (exitCode=0)").isHostTerminated() shouldBe true
        IpcException("Extension host is not running (state=CRASHED)").isHostTerminated() shouldBe true
        IpcException("HTTP GET failed with status code 404").isHostTerminated() shouldBe false
        IpcException("Source with ID 42 not found").isHostTerminated() shouldBe false
    }

    @Test
    fun `IpcSession isClosed transitions to true on close`() {
        val session = IpcSession(
            input = ByteArrayInputStream(ByteArray(0)),
            output = ByteArrayOutputStream(),
        )
        session.close()
        session.isClosed shouldBe true
    }

    @Test
    fun `withLoadedExtensionSource reloads and retries once when host terminates`(
        @TempDir tempDir: Path,
    ): Unit = runBlocking {
        val sourceId = 8301L
        val store = DesktopPreferenceStore(tempDir.resolve("prefs.properties"))
        val installer = DesktopExtensionInstaller(tempDir.resolve("extensions").toFile(), store)
        installFakeExtension(installer, tempDir, sourceId)
        val proc = RecoveringProcessManager(tempDir.resolve("work").toFile(), sourceId)
        val manager = DesktopSourceManager(installer, proc, store)
        try {
            val bytes = manager.getImage(sourceId, Page(0, "/page/1", "https://example.com/1.png"))
            bytes?.decodeToString() shouldBe "ok-image"
            proc.loadCount shouldBe 2
            proc.imageAttempts shouldBe 2

            proc.failNextPopular = IpcException("Extension host process is dead (exitCode=0)")
            val page = manager.getPopular(sourceId, 1)
            page.mangas.map { it.title } shouldBe listOf("Recovered Manga")
            proc.loadCount shouldBe 3
            proc.popularAttempts shouldBe 2
        } finally {
            manager.close()
        }
    }

    private class RecoveringProcessManager(
        workingDirectory: File,
        private val sourceId: Long,
    ) : WindowsExtensionProcessManager(workingDirectory) {
        var loadCount = 0
        var imageAttempts = 0
        var popularAttempts = 0
        var failNextPopular: IpcException? = null
        private var failNextImage = true
        private var needsStart = true

        override suspend fun start() {
            if (needsStart) {
                needsStart = false
                epoch++
            }
        }

        private fun descriptor() = SourceDescriptor(
            id = sourceId,
            name = "Recoverable Source",
            lang = "en",
            className = "ext.RecoverableSource",
        )

        override suspend fun loadExtension(packageFile: File): List<SourceDescriptor> {
            loadCount++
            return listOf(descriptor())
        }

        override suspend fun getSources(): List<SourceDescriptor> = listOf(descriptor())

        override suspend fun getImage(sourceId: Long, page: Page): ByteArray? {
            imageAttempts++
            if (failNextImage) {
                failNextImage = false
                needsStart = true
                throw IpcException("IPC connection terminated")
            }
            return "ok-image".encodeToByteArray()
        }

        override suspend fun getPopular(sourceId: Long, page: Int): MangasPage {
            popularAttempts++
            failNextPopular?.let { err ->
                failNextPopular = null
                needsStart = true
                throw err
            }
            return MangasPage(listOf(SManga(url = "/m/1", title = "Recovered Manga")), hasNextPage = false)
        }
    }

    private suspend fun installFakeExtension(
        installer: DesktopExtensionInstaller,
        tempDir: Path,
        sourceId: Long,
    ) {
        val pkg = "ext.recovery.$sourceId"
        val manifest = ExtensionManifest(
            id = pkg,
            name = "Recovery Test",
            version = "1.0.0",
            versionCode = 1,
            libVersion = 1.4,
            lang = "en",
            sources = listOf(
                SourceDescriptor(
                    id = sourceId,
                    name = "Recoverable Source",
                    lang = "en",
                    className = "ext.RecoverableSource",
                ),
            ),
        )
        val mextFile = tempDir.resolve("$pkg.mext").toFile()
        ZipOutputStream(FileOutputStream(mextFile)).use { zos ->
            zos.putNextEntry(ZipEntry("manifest.json"))
            zos.write(Json.encodeToString(manifest).toByteArray())
            zos.closeEntry()
        }
        installer.installFromLocalFile(mextFile, trustOnInstall = true)
    }
}
