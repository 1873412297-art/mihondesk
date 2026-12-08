package mihon.desktop.extension

import com.sun.net.httpserver.HttpServer
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import mihon.desktop.preferences.DesktopPreferenceStore
import mihon.extension.ipc.SelectPreferenceValueDto
import mihon.extension.ipc.SourcePreferenceDefinitionDto
import mihon.extension.ipc.SourcePreferenceOptionDto
import mihon.extension.ipc.SourcePreferenceTypeDto
import mihon.extension.ipc.SourcePreferenceValueDto
import mihon.extension.ipc.SourcePreferencesDto
import mihon.extension.model.ExtensionManifest
import mihon.extension.model.SourceDescriptor
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.FileOutputStream
import java.net.InetSocketAddress
import java.nio.file.Path
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class SourceMirrorProbeServiceTest {

    private lateinit var server: HttpServer
    private lateinit var serverExecutor: ExecutorService
    private lateinit var networkHelper: DesktopNetworkHelper
    private var port: Int = 0

    @BeforeEach
    fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        serverExecutor = Executors.newCachedThreadPool { runnable ->
            Thread(runnable, "mirror-probe-test-http").apply { isDaemon = true }
        }
        server.executor = serverExecutor
        server.start()
        port = server.address.port
        networkHelper = DesktopNetworkHelper()
        networkHelper.registerExtensionDomains("test.mirror", listOf("127.0.0.1"))
    }

    @AfterEach
    fun tearDown() {
        networkHelper.close()
        server.stop(0)
        serverExecutor.shutdownNow()
    }

    @Test
    fun `extractProbeTargetUrl handles urls bare hostnames numeric values with domain labels and ignores noise`() {
        extractProbeTargetUrl(SourcePreferenceOption("Line 1", "https://18comic.vip")) shouldBe
            "https://18comic.vip/"
        extractProbeTargetUrl(SourcePreferenceOption("Line 2", "www.cdnutc.cc")) shouldBe
            "https://www.cdnutc.cc/"
        extractProbeTargetUrl(SourcePreferenceOption("18comic.vip", "0")) shouldBe
            "https://18comic.vip/"
        extractProbeTargetUrl(SourcePreferenceOption("分流1 (https://mirror.example.com/api)", "1")) shouldBe
            "https://mirror.example.com/api"
        extractProbeTargetUrl(SourcePreferenceOption("线路2: www.cdnblack.cc", "2")) shouldBe
            "https://www.cdnblack.cc/"
        val preferValueOption = SourcePreferenceOption(
            label = "https://from-label.example.com",
            value = "https://from-value.example.com",
        )
        extractProbeTargetUrl(preferValueOption) shouldBe "https://from-value.example.com/"
        extractProbeTargetUrl(SourcePreferenceOption("   ", "   ")) shouldBe null
        extractProbeTargetUrl(SourcePreferenceOption("12345", "0")) shouldBe null
        extractProbeTargetUrl(SourcePreferenceOption("Auto", "auto")) shouldBe null
        extractProbeTargetUrl(SourcePreferenceOption("cover.png", "image.jpg")) shouldBe null
    }

    @Test
    fun `isMirrorPreference detects domain select options and rejects non-mirror selects`() {
        val jmComicDef = SourcePreferenceDefinition(
            key = "domain",
            title = "Domain",
            type = SourcePreferenceType.Select,
            options = listOf(
                SourcePreferenceOption("默认", "0"),
                SourcePreferenceOption("18comic.vip", "1"),
                SourcePreferenceOption("www.cdnutc.cc", "2"),
            ),
        )
        isMirrorPreference(jmComicDef) shouldBe true

        val qualityDef = SourcePreferenceDefinition(
            key = "quality",
            title = "Quality",
            type = SourcePreferenceType.Select,
            options = listOf(
                SourcePreferenceOption("Low", "low"),
                SourcePreferenceOption("High", "high"),
            ),
        )
        isMirrorPreference(qualityDef) shouldBe false

        val textDef = jmComicDef.copy(type = SourcePreferenceType.String)
        isMirrorPreference(textDef) shouldBe false
    }

    @Test
    fun `fastestReachableOptionValue picks lowest latency reachable option`() {
        val results = mapOf(
            "slow" to SourceMirrorProbeResult("slow", "https://a.example.com/", MirrorProbeStatus.REACHABLE, 200, 320L),
            "err" to SourceMirrorProbeResult("err", "https://b.example.com/", MirrorProbeStatus.SERVER_ERROR, 500, 10L),
            "fast" to SourceMirrorProbeResult("fast", "https://c.example.com/", MirrorProbeStatus.REACHABLE, 200, 45L),
            "blk" to SourceMirrorProbeResult("blk", "https://d.example.com/", MirrorProbeStatus.BLOCKED, 403, 5L),
        )
        fastestReachableOptionValue(results) shouldBe "fast"

        val noneReachable = mapOf(
            "err" to SourceMirrorProbeResult("err", "https://b.example.com/", MirrorProbeStatus.SERVER_ERROR, 500, 10L),
            "to" to SourceMirrorProbeResult("to", "https://e.example.com/", MirrorProbeStatus.TIMEOUT, null, 6000L),
        )
        fastestReachableOptionValue(noneReachable) shouldBe null
    }

    @Test
    fun `probeDefinition classifies 200 405-fallback 500 403 429 timeout and selects fastest`(): Unit = runBlocking {
        val fallbackGetHits = AtomicInteger(0)
        registerEndpoint("/fast", status = 200, delayMs = 0L)
        registerEndpoint("/slow", status = 200, delayMs = 120L)
        registerHead405Fallback("/head-405", fallbackGetHits)
        registerEndpoint("/err-500", status = 500, delayMs = 0L)
        registerEndpoint("/blocked-403", status = 403, delayMs = 0L)
        registerEndpoint("/rate-429", status = 429, delayMs = 0L)
        registerEndpoint("/hang", status = 200, delayMs = 900L)

        val base = "http://127.0.0.1:$port"
        val service = SourceMirrorProbeService(networkHelper = networkHelper, timeoutMs = 350L, maxConcurrency = 4)
        val results = service.probeDefinition(buildProbeDefinition(base), extensionId = "test.mirror")

        results.containsKey("default") shouldBe false
        results["0"].shouldNotBeNull().let {
            it.status shouldBe MirrorProbeStatus.REACHABLE
            it.statusCode shouldBe 200
        }
        results["$base/fast"].shouldNotBeNull().let {
            it.status shouldBe MirrorProbeStatus.REACHABLE
            it.statusCode shouldBe 200
        }
        results["$base/head-405"].shouldNotBeNull().let {
            it.status shouldBe MirrorProbeStatus.REACHABLE
            it.statusCode shouldBe 200
        }
        fallbackGetHits.get() shouldBe 1
        results["$base/err-500"].shouldNotBeNull().let {
            it.status shouldBe MirrorProbeStatus.SERVER_ERROR
            it.statusCode shouldBe 500
        }
        results["$base/blocked-403"].shouldNotBeNull().let {
            it.status shouldBe MirrorProbeStatus.BLOCKED
            it.statusCode shouldBe 403
        }
        results["$base/rate-429"].shouldNotBeNull().let {
            it.status shouldBe MirrorProbeStatus.BLOCKED
            it.statusCode shouldBe 429
        }
        results["$base/hang"].shouldNotBeNull().status shouldBe MirrorProbeStatus.TIMEOUT

        val fastest = fastestReachableOptionValue(results)
        (fastest == "$base/fast" || fastest == "$base/head-405") shouldBe true
    }

    private fun registerHead405Fallback(path: String, getHits: AtomicInteger) {
        server.createContext(path) { exchange ->
            if (exchange.requestMethod == "HEAD") {
                exchange.sendResponseHeaders(405, -1)
            } else {
                getHits.incrementAndGet()
                val body = "ok".toByteArray()
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
            exchange.close()
        }
    }

    private fun buildProbeDefinition(base: String): SourcePreferenceDefinition = SourcePreferenceDefinition(
        key = "mirror",
        title = "Mirror",
        type = SourcePreferenceType.Select,
        options = listOf(
            SourcePreferenceOption("Default", "default"),
            SourcePreferenceOption("$base/slow", "0"),
            SourcePreferenceOption("Fast", "$base/fast"),
            SourcePreferenceOption("Fallback", "$base/head-405"),
            SourcePreferenceOption("Error", "$base/err-500"),
            SourcePreferenceOption("Forbidden", "$base/blocked-403"),
            SourcePreferenceOption("RateLimit", "$base/rate-429"),
            SourcePreferenceOption("Timeout", "$base/hang"),
        ),
    )

    @Test
    fun `setSourcePreference increments revision and reloads package on mirror switch`(
        @TempDir tempDir: Path,
    ): Unit = runBlocking {
        val sourceId = 8101L
        val prefStore = DesktopPreferenceStore(tempDir.resolve("prefs.properties"))
        val installer = DesktopExtensionInstaller(tempDir.resolve("extensions").toFile(), prefStore)
        installMirrorExtension(installer, tempDir, sourceId)
        val proc = FakeMirrorProcessManager(tempDir.resolve("work").toFile(), mirrorPreferencesDto(sourceId))
        val manager = DesktopSourceManager(installer, proc, prefStore)
        try {
            manager.sourcePreferenceRevisions.value[sourceId] shouldBe null
            manager.getSourcePreferences(sourceId)
            val loadsBeforeSwitch = proc.loadCount
            val unloadsBeforeSwitch = proc.unloadCount

            manager.setSourcePreference(sourceId, "domain", "1")

            manager.sourcePreferenceRevisions.value[sourceId] shouldBe 1L
            proc.unloadCount shouldBe unloadsBeforeSwitch + 1
            proc.loadCount shouldBe loadsBeforeSwitch + 1
            prefStore.property("extension.source.preference.$sourceId.domain") shouldBe "1"

            proc.failNextLoad = true
            manager.setSourcePreference(sourceId, "domain", "2")
            manager.sourcePreferenceRevisions.value[sourceId] shouldBe 2L
            prefStore.property("extension.source.preference.$sourceId.domain") shouldBe "2"
        } finally {
            manager.close()
        }
    }

    private fun registerEndpoint(path: String, status: Int, delayMs: Long) {
        server.createContext(path) { exchange ->
            if (delayMs > 0L) {
                try {
                    Thread.sleep(delayMs)
                } catch (interrupted: InterruptedException) {
                    Thread.currentThread().interrupt()
                    exchange.close()
                    return@createContext
                }
            }
            if (exchange.requestMethod == "HEAD") {
                exchange.sendResponseHeaders(status, -1)
            } else {
                val payload = "status-$status".toByteArray()
                exchange.sendResponseHeaders(status, payload.size.toLong())
                exchange.responseBody.use { it.write(payload) }
            }
            exchange.close()
        }
    }

    private class FakeMirrorProcessManager(
        workingDirectory: File,
        private val response: SourcePreferencesDto,
    ) : WindowsExtensionProcessManager(workingDirectory) {
        var loadCount = 0
        var unloadCount = 0
        var failNextLoad = false
        private val setCalls = mutableListOf<Triple<Long, String, SourcePreferenceValueDto>>()

        override suspend fun start() {}

        private fun descriptor() = SourceDescriptor(
            id = response.sourceId,
            name = "Mirror Source ${response.sourceId}",
            lang = "zh",
            className = "ext.MirrorSource${response.sourceId}",
        )

        override suspend fun loadExtension(packageFile: File): List<SourceDescriptor> {
            if (failNextLoad) {
                failNextLoad = false
                throw IllegalStateException("Simulated reload failure")
            }
            loadCount++
            return listOf(descriptor())
        }

        override suspend fun unloadExtension(pkg: String) {
            unloadCount++
        }

        override suspend fun getSources(): List<SourceDescriptor> = listOf(descriptor())

        override suspend fun getSourcePreferencesResult(sourceId: Long): SourcePreferencesDto = response

        override suspend fun setSourcePreference(
            sourceId: Long,
            key: String,
            value: SourcePreferenceValueDto,
        ): SourcePreferenceValueDto {
            setCalls += Triple(sourceId, key, value)
            return value
        }
    }

    private fun mirrorPreferencesDto(sourceId: Long): SourcePreferencesDto = SourcePreferencesDto(
        sourceId = sourceId,
        supported = true,
        definitions = listOf(
            SourcePreferenceDefinitionDto(
                key = "domain",
                title = "Domain",
                type = SourcePreferenceTypeDto.SELECT,
                defaultValue = SelectPreferenceValueDto("0"),
                currentValue = SelectPreferenceValueDto("0"),
                options = listOf(
                    SourcePreferenceOptionDto("18comic.vip", "0"),
                    SourcePreferenceOptionDto("www.cdnutc.cc", "1"),
                    SourcePreferenceOptionDto("18comic.org", "2"),
                ),
            ),
        ),
    )

    private suspend fun installMirrorExtension(
        installer: DesktopExtensionInstaller,
        tempDir: Path,
        sourceId: Long,
    ) {
        val manifest = ExtensionManifest(
            id = "ext.mirror.$sourceId",
            name = "Mirror Extension $sourceId",
            version = "1.0.0",
            versionCode = 1,
            libVersion = 1.4,
            lang = "zh",
            sources = listOf(
                SourceDescriptor(
                    id = sourceId,
                    name = "Mirror Source $sourceId",
                    lang = "zh",
                    className = "ext.MirrorSource$sourceId",
                ),
            ),
        )
        val mextFile = tempDir.resolve("mirror-$sourceId.mext").toFile()
        ZipOutputStream(FileOutputStream(mextFile)).use { zip ->
            zip.putNextEntry(ZipEntry("manifest.json"))
            zip.write(Json.encodeToString(manifest).toByteArray())
            zip.closeEntry()
        }
        installer.installFromLocalFile(mextFile, trustOnInstall = true)
    }
}
