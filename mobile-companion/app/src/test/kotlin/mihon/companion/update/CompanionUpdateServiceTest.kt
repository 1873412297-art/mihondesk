package mihon.companion.update

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayInputStream
import java.io.File
import java.security.MessageDigest

class CompanionUpdateServiceTest {
    @Test
    fun `compareVersions compares semantic versions numerically`() {
        (CompanionUpdateService.compareVersions("0.2.22", "0.2.21") > 0) shouldBe true
        (CompanionUpdateService.compareVersions("0.10.0", "0.2.21") > 0) shouldBe true
        (CompanionUpdateService.compareVersions("v0.2.21", "0.2.21") == 0) shouldBe true
        (CompanionUpdateService.compareVersions("0.2.20", "0.2.21") < 0) shouldBe true
    }

    @Test
    fun `checkForUpdates skips drafts and desktop-only releases and picks matching companion APK`(): Unit =
        runBlocking {
            val sha = "a".repeat(64)
            val repo = "https://github.com/1873412297-art/mihondesk/releases"
            val notesBody = "Desktop notes\\n\\n<!-- companion-notes:begin -->\\n" +
                "### Android Companion\\n- Faster cover loading\\n\\n" +
                "**SHA-256**\\n```\\n$sha  mihondesk-companion-0.2.22.apk\\n```\\n<!-- companion-notes:end -->"
            val json = """
            [
              {
                "tag_name": "v0.5.5",
                "draft": true,
                "prerelease": false,
                "html_url": "$repo/tag/v0.5.5",
                "body": "draft release",
                "assets": [
                  {
                    "name": "mihondesk-companion-0.9.9.apk",
                    "browser_download_url": "$repo/download/v0.5.5/mihondesk-companion-0.9.9.apk",
                    "size": 1024
                  }
                ]
              },
              {
                "tag_name": "v0.5.4",
                "draft": false,
                "prerelease": false,
                "html_url": "$repo/tag/v0.5.4",
                "body": "desktop only",
                "assets": [
                  {
                    "name": "mihondesk-0.5.4.exe",
                    "browser_download_url": "$repo/download/v0.5.4/mihondesk-0.5.4.exe",
                    "size": 5000
                  }
                ]
              },
              {
                "tag_name": "v0.5.3",
                "draft": false,
                "prerelease": false,
                "html_url": "$repo/tag/v0.5.3",
                "published_at": "2026-12-08T00:00:00Z",
                "body": "$notesBody",
                "assets": [
                  {
                    "name": "mihondesk-companion-0.2.22-unsigned.apk",
                    "browser_download_url": "$repo/download/v0.5.3/mihondesk-companion-0.2.22-unsigned.apk",
                    "size": 2000
                  },
                  {
                    "name": "mihondesk-companion-0.2.22-debug.apk",
                    "browser_download_url": "$repo/download/v0.5.3/mihondesk-companion-0.2.22-debug.apk",
                    "size": 20000
                  },
                  {
                    "name": "mihondesk-companion-0.2.22.apk",
                    "browser_download_url": "$repo/download/v0.5.3/mihondesk-companion-0.2.22.apk",
                    "size": 2200,
                    "digest": "sha256:$sha"
                  }
                ]
              }
            ]
            """.trimIndent()

            val releaseService = CompanionUpdateService(
                currentVersion = "0.2.21",
                preferDebugAsset = false,
                fetchText = { json },
                openStream = { error("unused") },
            )
            val releaseResult = releaseService.checkForUpdates()
                .shouldBeInstanceOf<CompanionUpdateCheckResult.UpdateAvailable>()
            releaseResult.release.version shouldBe "0.2.22"
            releaseResult.release.asset.name shouldBe "mihondesk-companion-0.2.22.apk"
            releaseResult.release.asset.sha256 shouldBe sha
            releaseResult.release.releaseNotes shouldBe "### Android Companion\n- Faster cover loading"

            val debugService = CompanionUpdateService(
                currentVersion = "0.2.21",
                preferDebugAsset = true,
                fetchText = { json },
                openStream = { error("unused") },
            )
            val debugResult = debugService.checkForUpdates()
                .shouldBeInstanceOf<CompanionUpdateCheckResult.UpdateAvailable>()
            debugResult.release.asset.name shouldBe "mihondesk-companion-0.2.22-debug.apk"
        }

    @Test
    fun `checkForUpdates falls back to SHA-256 block in release body and returns UpToDate when current`(): Unit =
        runBlocking {
            val sha = "b".repeat(64)
            val repo = "https://github.com/1873412297-art/mihondesk/releases"
            val json = """
            [
              {
                "tag_name": "v0.5.4",
                "draft": false,
                "prerelease": false,
                "html_url": "$repo/tag/v0.5.4",
                "body": "**SHA-256**\n```\n$sha  mihondesk-companion-0.2.22.apk\n```",
                "assets": [
                  {
                    "name": "mihondesk-companion-0.2.22.apk",
                    "browser_download_url": "$repo/download/v0.5.4/mihondesk-companion-0.2.22.apk",
                    "size": 2200
                  }
                ]
              }
            ]
            """.trimIndent()

            val older = CompanionUpdateService("0.2.21", false, fetchText = { json }, openStream = { error("unused") })
            val available = older.checkForUpdates().shouldBeInstanceOf<CompanionUpdateCheckResult.UpdateAvailable>()
            available.release.asset.sha256 shouldBe sha

            val same = CompanionUpdateService("0.2.22", false, fetchText = { json }, openStream = { error("unused") })
            same.checkForUpdates().shouldBeInstanceOf<CompanionUpdateCheckResult.UpToDate>()
        }

    @Test
    fun `downloadApk verifies ZIP magic and SHA-256 and reuses cached verified file`(@TempDir tempDir: File): Unit =
        runBlocking {
            val apkBytes = byteArrayOf(0x50, 0x4B, 0x03, 0x04) + "mock-apk-payload".encodeToByteArray()
            val sha = sha256(apkBytes)
            var downloads = 0
            val service = CompanionUpdateService(
                currentVersion = "0.2.21",
                preferDebugAsset = false,
                fetchText = { error("unused") },
                openStream = {
                    downloads++
                    ByteArrayInputStream(apkBytes)
                },
            )
            val dlBase = "https://github.com/1873412297-art/mihondesk/releases/download"
            val asset = CompanionApkAsset(
                name = "mihondesk-companion-0.2.22.apk",
                version = "0.2.22",
                downloadUrl = "$dlBase/v0.5.4/mihondesk-companion-0.2.22.apk",
                size = apkBytes.size.toLong(),
                sha256 = sha,
            )
            val destination = File(tempDir, asset.name)
            val stale = File(tempDir, "mihondesk-companion-0.2.20.apk").apply { writeText("old") }

            val first = service.downloadApk(asset, destination)
            first.readBytes().contentEquals(apkBytes) shouldBe true
            stale.exists() shouldBe false
            downloads shouldBe 1

            val second = service.downloadApk(asset, destination)
            second shouldBe destination
            downloads shouldBe 1
        }

    @Test
    fun `downloadApk rejects mismatched SHA-256 and untrusted URLs`(@TempDir tempDir: File): Unit =
        runBlocking {
            val apkBytes = byteArrayOf(0x50, 0x4B, 0x03, 0x04) + "tampered".encodeToByteArray()
            val service = CompanionUpdateService(
                currentVersion = "0.2.21",
                preferDebugAsset = false,
                fetchText = { error("unused") },
                openStream = { ByteArrayInputStream(apkBytes) },
            )
            val dlBase = "https://github.com/1873412297-art/mihondesk/releases/download"
            val badHashAsset = CompanionApkAsset(
                name = "mihondesk-companion-0.2.22.apk",
                version = "0.2.22",
                downloadUrl = "$dlBase/v0.5.4/mihondesk-companion-0.2.22.apk",
                size = apkBytes.size.toLong(),
                sha256 = "0".repeat(64),
            )
            val destination = File(tempDir, badHashAsset.name)
            shouldThrow<IllegalArgumentException> {
                service.downloadApk(badHashAsset, destination)
            }
            destination.exists() shouldBe false
            File(tempDir, "${badHashAsset.name}.part").exists() shouldBe false

            val untrusted = badHashAsset.copy(downloadUrl = "https://evil.example.com/app.apk")
            shouldThrow<IllegalArgumentException> {
                service.downloadApk(untrusted, destination)
            }
        }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
