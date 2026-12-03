package mihon.desktop.extension

import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import mihon.desktop.preferences.DesktopPreferenceStore
import mihon.extension.ipc.SourcePreferenceDefinitionDto
import mihon.extension.ipc.SourcePreferenceOptionDto
import mihon.extension.ipc.SourcePreferenceTypeDto
import mihon.extension.ipc.SourcePreferenceValueDto
import mihon.extension.ipc.SourcePreferencesDto
import mihon.extension.ipc.StringPreferenceValueDto
import mihon.extension.model.ExtensionManifest
import mihon.extension.model.SourceDescriptor
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DesktopSourcePreferenceDomainsTest {
    private fun writeMext(target: File, manifest: ExtensionManifest) {
        ZipOutputStream(target.outputStream()).use { zos ->
            zos.putNextEntry(ZipEntry("manifest.json"))
            zos.write(Json.encodeToString(manifest).toByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("classes.jar"))
            zos.write(byteArrayOf(0x50, 0x4b, 0x05, 0x06) + ByteArray(18))
            zos.closeEntry()
        }
    }

    @Test
    fun `persisted and updated source preferences and refreshed baseUrl allow custom domains`(
        @TempDir tempDir: Path,
    ): Unit = runBlocking {
        val prefStore = DesktopPreferenceStore(tempDir.resolve("prefs.properties"))
        val installer = DesktopExtensionInstaller(tempDir.resolve("extensions").toFile(), prefStore)
        val sourceId = 7100L
        val manifest = ExtensionManifest(
            id = "eu.kanade.tachiyomi.extension.zh.copymanga",
            name = "CopyManga",
            version = "1.6.88",
            versionCode = 88,
            libVersion = 1.6,
            lang = "zh",
            sources = listOf(SourceDescriptor(sourceId, "CopyManga", "zh", "ext.CopyManga")),
        )
        val mext = tempDir.resolve("copymanga.mext").toFile()
        writeMext(mext, manifest)
        val installed = installer.installFromLocalFile(mext, trustOnInstall = true)

        val network = DesktopNetworkHelper()
        var currentBaseUrl = "https://www.copy3000.com"
        val process = object : WindowsExtensionProcessManager(
            workingDirectory = tempDir.resolve("host").toFile(),
            networkHelper = network,
        ) {
            override suspend fun start() = Unit
            override suspend fun loadExtension(packageFile: File): List<SourceDescriptor> = manifest.sources
            override suspend fun getSources(): List<SourceDescriptor> =
                listOf(SourceDescriptor(sourceId, "CopyManga", "zh", "ext.CopyManga", baseUrl = currentBaseUrl))

            override suspend fun getSourcePreferencesResult(sourceId: Long): SourcePreferencesDto =
                SourcePreferencesDto(
                    sourceId = sourceId,
                    supported = true,
                    definitions = listOf(
                        SourcePreferenceDefinitionDto(
                            key = "api_domain",
                            title = "API Domain",
                            type = SourcePreferenceTypeDto.SELECT,
                            defaultValue = StringPreferenceValueDto("api.copy4000.com"),
                            options = listOf(
                                SourcePreferenceOptionDto("copy4000", "api.copy4000.com"),
                                SourcePreferenceOptionDto("copy5000", "api.copy5000.com"),
                            ),
                        ),
                    ),
                )

            override suspend fun setSourcePreference(
                sourceId: Long,
                key: String,
                value: SourcePreferenceValueDto,
            ): SourcePreferenceValueDto {
                currentBaseUrl = "https://api.custom9999.com"
                return value
            }
        }
        val manager = DesktopSourceManager(installer = installer, processManager = process)
        try {
            prefStore.update {
                setProperty(
                    "${DesktopSourceManager.PREF_PREFIX_SOURCE_PREFERENCE}$sourceId.saved_api",
                    "api.saved8888.com",
                )
            }
            registerInstalledExtensionDomains(network, prefStore, installed)
            network.isDomainAllowed("api.saved8888.com", installed.pkg) shouldBe true

            manager.getSourcePreferencesSnapshot(sourceId)
            network.isDomainAllowed("api.copy4000.com", installed.pkg) shouldBe true
            network.isDomainAllowed("api.copy5000.com", installed.pkg) shouldBe true

            manager.setSourcePreference(sourceId, "api_domain", "api.copy5000.com")
            network.isDomainAllowed("api.custom9999.com", installed.pkg) shouldBe true
        } finally {
            manager.close()
            network.close()
        }
    }
}
