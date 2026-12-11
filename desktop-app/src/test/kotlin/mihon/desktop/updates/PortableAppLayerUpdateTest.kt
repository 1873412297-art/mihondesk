package mihon.desktop.updates

import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.runBlocking
import mihon.desktop.platform.DistributionMode
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest

class PortableAppLayerUpdateTest {
    @TempDir
    lateinit var temp: Path

    private val repo = "1873412297-art/mihondesk"
    private val runtimeHash = "c".repeat(64)
    private val full = asset("mihondesk-9.9.0-windows-x64-portable.zip")
    private val layer = asset("mihondesk-9.9.0-windows-x64-portable-app.zip", runtimeHash)

    private fun asset(name: String, runtime: String = "") = AppReleaseAsset(
        name = name,
        downloadUrl = "https://github.com/$repo/releases/download/v9.9.0/$name",
        size = 10,
        sha256 = "a".repeat(64),
        runtimeSha256 = runtime,
    )

    private fun hex(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") {
        "%02x".format(it)
    }

    private fun runtime(): Path = temp.resolve("runtime").also { root ->
        Files.createDirectories(root.resolve("lib/server"))
        Files.writeString(root.resolve("release"), "JAVA_VERSION=\"21\"")
        Files.writeString(root.resolve("lib/modules"), "modules")
        Files.writeString(root.resolve("lib/server/jvm.dll"), "jvm")
    }

    @Test
    fun `fingerprint hashes sorted relative paths and file digests`() {
        val root = runtime()
        val expected = listOf(
            "lib/modules" to "modules",
            "lib/server/jvm.dll" to "jvm",
            "release" to "JAVA_VERSION=\"21\"",
        )
            .joinToString("") { (name, content) -> hex(content.toByteArray()) + "  " + name + "\n" }
        RuntimeFingerprint.compute(root) shouldBe hex(expected.toByteArray())
    }

    @Test
    fun `fingerprint changes with any runtime byte and is null without a runtime`() {
        val root = runtime()
        val before = RuntimeFingerprint.compute(root)
        Files.writeString(root.resolve("lib/modules"), "modules2")
        RuntimeFingerprint.compute(root) shouldNotBe before
        RuntimeFingerprint.compute(temp.resolve("missing")) shouldBe null
        RuntimeFingerprint.compute(Files.createDirectories(temp.resolve("empty"))) shouldBe null
    }

    @Test
    fun `declared fingerprint is read from the image info`() {
        Files.createDirectories(temp.resolve("app"))
        Files.writeString(
            temp.resolve(RuntimeFingerprint.IMAGE_INFO),
            "version=1.0.0\nruntimeSha256=${"D".repeat(64)}\n",
        )
        RuntimeFingerprint.declared(temp) shouldBe "d".repeat(64)
        RuntimeFingerprint.declared(temp.resolve("nothing")) shouldBe null
    }

    @Test
    fun `app layer is chosen only when the runtime fingerprint matches exactly`() {
        selectPortableAsset(listOf(full, layer), runtimeHash) shouldBe layer
        selectPortableAsset(listOf(full, layer), runtimeHash.uppercase()) shouldBe layer
        selectPortableAsset(listOf(full, layer), "d".repeat(64)) shouldBe full
        selectPortableAsset(listOf(full, layer), null) shouldBe full
        selectPortableAsset(listOf(full, layer), "not-a-hash") shouldBe full
        selectPortableAsset(listOf(full), runtimeHash) shouldBe full
        selectPortableAsset(listOf(full, layer.copy(runtimeSha256 = "")), runtimeHash) shouldBe full
        selectPortableAsset(
            listOf(full, layer, layer.copy(name = "Mihondesk-9.9.0-windows-x64-portable-app.zip")),
            runtimeHash,
        ) shouldBe
            full
        DesktopAppUpdateService.findBestAsset(listOf(full, layer), DistributionMode.Portable) shouldBe full
        DesktopAppUpdateService.findBestAsset(listOf(full, layer), DistributionMode.Installed) shouldBe null
    }

    private fun feed(runtimeField: String) = """
        {"schemaVersion":1,"version":"9.9.0","tag":"v9.9.0","notes":"n","assets":[
         {"name":"mihondesk-9.9.0.msi","size":5,"sha256":"${"a".repeat(64)}"},
         {"name":"mihondesk-9.9.0-windows-x64-portable.zip","size":500,"sha256":"${"b".repeat(64)}"},
         {"name":"mihondesk-9.9.0-windows-x64-portable-app.zip","size":50,"sha256":"${"e".repeat(64)}"$runtimeField}]}
    """.trimIndent()

    @Test
    fun `latest json runtime field is optional and validated`() {
        val parsed = LatestReleaseFeed.parse(feed(""","runtimeSha256":"${runtimeHash.uppercase()}""""), repo)
        parsed.assets.single { it.name.endsWith("-app.zip") }.runtimeSha256 shouldBe runtimeHash
        parsed.assets.single { it.name.endsWith("-portable.zip") }.runtimeSha256 shouldBe ""
        LatestReleaseFeed.parse(feed(""","runtimeSha256":"bogus""""), repo)
            .assets.single { it.name.endsWith("-app.zip") }.runtimeSha256 shouldBe ""
    }

    private fun check(local: String?, mode: DistributionMode = DistributionMode.Portable): Pair<String?, Int> {
        var hashed = 0
        val service = DesktopAppUpdateService(
            currentVersion = "9.8.0",
            distributionMode = mode,
            repository = repo,
            fetchText = { feed(""","runtimeSha256":"$runtimeHash"""") },
            localRuntimeSha256 = {
                hashed++
                local
            },
        )
        val result = runBlocking { service.checkForUpdates() }
        result.shouldBeInstanceOf<UpdateCheckResult.UpdateAvailable>()
        return result.matchedAsset?.name to hashed
    }

    @Test
    fun `portable check prefers the app layer and falls back to the full zip`() {
        check(runtimeHash) shouldBe ("mihondesk-9.9.0-windows-x64-portable-app.zip" to 1)
        check("d".repeat(64)) shouldBe ("mihondesk-9.9.0-windows-x64-portable.zip" to 1)
        check(null) shouldBe ("mihondesk-9.9.0-windows-x64-portable.zip" to 1)
        check(runtimeHash, DistributionMode.Installed) shouldBe ("mihondesk-9.9.0.msi" to 0)
    }

    @Test
    fun `a failing runtime hash falls back to the full zip`() {
        val service = DesktopAppUpdateService(
            currentVersion = "9.8.0",
            distributionMode = DistributionMode.Portable,
            repository = repo,
            fetchText = { feed(""","runtimeSha256":"$runtimeHash"""") },
            localRuntimeSha256 = { error("unreadable runtime") },
        )
        val result = runBlocking { service.checkForUpdates() }
        result.shouldBeInstanceOf<UpdateCheckResult.UpdateAvailable>()
        result.matchedAsset?.name shouldBe "mihondesk-9.9.0-windows-x64-portable.zip"
    }

    @Test
    fun `installed handoffs refuse app-layer archives`() {
        val installer = object : AppUpdateInstaller {
            override val available = true
            override fun lastOutcome(): AppUpdateOutcome? = null
            override suspend fun prepare(archive: Path, expectedSha256: String): PreparedAppUpdate = error("unused")
        }
        val failure = runCatching { runBlocking { installer.prepareAppLayer(temp, "a".repeat(64), runtimeHash) } }
        failure.exceptionOrNull().shouldBeInstanceOf<UnsupportedOperationException>()
    }
}
