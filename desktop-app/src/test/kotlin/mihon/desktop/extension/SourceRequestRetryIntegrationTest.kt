package mihon.desktop.extension

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import mihon.desktop.download.DesktopDownload
import mihon.desktop.download.DownloadDiskProvider
import mihon.desktop.download.DownloadEngine
import mihon.desktop.download.DownloadQueuePersistence
import mihon.desktop.download.DownloadStatus
import mihon.desktop.download.DownloadStore
import mihon.desktop.download.validDownloadImage
import mihon.desktop.preferences.DesktopPreferenceStore
import mihon.extension.ipc.BrokerHttpRequest
import mihon.extension.ipc.IpcException
import mihon.extension.ipc.NetworkFailure
import mihon.extension.ipc.NetworkFailureKind
import mihon.extension.model.ExtensionManifest
import mihon.extension.model.SourceDescriptor
import mihon.extension.source.model.FilterList
import mihon.extension.source.model.MangasPage
import mihon.extension.source.model.Page
import mihon.extension.source.model.SChapter
import mihon.extension.source.model.SManga
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class SourceRequestRetryIntegrationTest {

    @Test
    fun `DesktopSourceManager retries transient 500 on metadata and list endpoints and fails fast on 403`(
        @TempDir tempDir: Path,
    ): Unit = runBlocking {
        val source = SourceDescriptor(9501L, "Flaky", "en", "fixture.Flaky")
        val (prefs, installer) = installFlakySource(tempDir, source)
        val counters = FlakyAttemptCounters()
        val delays = mutableListOf<Long>()
        val process = flakyExtensionProcess(tempDir.resolve("host").toFile(), source, counters)

        DesktopSourceManager(
            installer = installer,
            processManager = process,
            preferenceStore = prefs,
            requestRetryPolicy = SourceRetryPolicy(delayFn = { delays += it }),
        ).use { manager ->
            manager.getMangaDetails(source.id, SManga(url = "/m/1", title = "Init")).title shouldBe "Recovered Details"
            counters.details.get() shouldBe 2

            manager.getChapterList(source.id, SManga(url = "/m/1", title = "Init")).size shouldBe 1
            counters.chapters.get() shouldBe 3

            counters.chapters.set(0)
            delays.clear()
            shouldThrow<IpcException> {
                manager.getChapterList(source.id, SManga(url = "/forbidden", title = "Blocked"))
            }
            counters.chapters.get() shouldBe 1
            delays shouldBe emptyList()

            shouldThrow<IpcException> {
                manager.getPageList(source.id, SChapter(url = "/ch/1", name = "Ch 1"))
            }
            counters.pages.get() shouldBe 3
            delays shouldBe listOf(600L, 1_500L)

            manager.getPopular(source.id, 1).mangas.single().title shouldBe "Popular"
            counters.popular.get() shouldBe 2
            manager.getLatest(source.id, 1).mangas.single().title shouldBe "Latest"
            counters.latest.get() shouldBe 2
            manager.searchManga(source.id, 1, "q").mangas.single().title shouldBe "Search"
            counters.search.get() shouldBe 2
        }
    }

    @Test
    fun `DesktopNetworkHelper honors Retry-After on 500 502 504 and never retries POST or GET`(): Unit = runBlocking {
        val hits = AtomicInteger(0)
        val fakeNow = AtomicLong(10_000L)
        val scheduler = NetworkRequestScheduler(clock = fakeNow::get)
        val client = statusCodeStubClient(hits)

        DesktopNetworkHelper(
            client = client,
            scheduler = scheduler,
            policyProvider = { DesktopNetworkPolicy(domainPolicy = ExtensionDomainPolicy.STRICT) },
        ).use { network ->
            network.registerExtensionDomains("retry.ext", listOf("*.example.com"))

            val postResp = network.executeBrokeredRequest(
                BrokerHttpRequest(
                    "POST",
                    "https://post.example.com/api?code=500&ra=1",
                    body = "{}",
                    extensionId = "retry.ext",
                ),
            )
            postResp.statusCode shouldBe 500
            hits.get() shouldBe 1
            assertHostDeferred(scheduler, fakeNow, "post.example.com", "other.example.com", advanceMillis = 1_500L)

            hits.set(0)
            val get502 = network.executeBrokeredRequest(
                BrokerHttpRequest("GET", "https://burst.example.com/a?code=502", extensionId = "retry.ext"),
            )
            get502.statusCode shouldBe 502
            hits.get() shouldBe 1
            assertHostDeferred(scheduler, fakeNow, "burst.example.com", "healthy.example.com", advanceMillis = 500L)
        }
    }

    @Test
    fun `DownloadEngine retries transient HTTP 500 on direct processManager page list fetch`(
        @TempDir tempDir: Path,
    ): Unit = runBlocking {
        val pageListAttempts = AtomicInteger(0)
        val process = flakyPageListProcess(tempDir.resolve("host").toFile(), pageListAttempts)
        val delays = mutableListOf<Long>()
        val download = DesktopDownload(
            sourceId = 10L,
            mangaId = 20L,
            mangaTitle = "Test Manga",
            chapterId = 30L,
            chapterName = "Ch 1",
            chapterUrl = "/ch/1",
            status = DownloadStatus.DOWNLOADING,
        )
        val queueState = MutableStateFlow(listOf(download))
        val completed = CompletableDeferred<DesktopDownload>()
        val persistence = DownloadQueuePersistence(
            store = DownloadStore(tempDir.resolve("queue.json")),
            scope = this,
            queue = { queueState.value },
            onSaved = {},
            onFailure = {},
        )
        DesktopNetworkHelper().use { network ->
            try {
                val engine = DownloadEngine(
                    diskProvider = DownloadDiskProvider(tempDir.resolve("downloads")),
                    networkHelper = network,
                    sourceManager = null,
                    processManager = process,
                    mutationPort = null,
                    pageListFetcher = null,
                    pageParallelism = { 1 },
                    tallImageSplitter = null,
                    queueState = queueState,
                    persistence = persistence,
                    sessionBytes = AtomicLong(0L),
                    sessionStartedAt = { System.currentTimeMillis() },
                    onSpeed = {},
                    onCompleted = { completed.complete(it) },
                    onProgress = null,
                    requestRetryPolicy = SourceRetryPolicy(delayFn = { delays += it }),
                )
                engine.processDownload(download)
                withTimeout(5_000L) { completed.await() }.status shouldBe DownloadStatus.COMPLETED
                pageListAttempts.get() shouldBe 2
                delays shouldBe listOf(600L)
            } finally {
                process.close()
            }
        }
    }

    private suspend fun assertHostDeferred(
        scheduler: NetworkRequestScheduler,
        fakeNow: AtomicLong,
        deferredHost: String,
        unrelatedHost: String,
        advanceMillis: Long,
    ) = kotlinx.coroutines.coroutineScope {
        var ran = false
        val gated = async(start = CoroutineStart.UNDISPATCHED) {
            scheduler.withPermit(deferredHost, "test", 0) { ran = true }
        }
        scheduler.withPermit(unrelatedHost, "test", 0) { ran shouldBe false }
        fakeNow.addAndGet(advanceMillis)
        scheduler.withPermit(unrelatedHost, "test", 0) {}
        withTimeout(2_000L) { gated.await() }
        ran shouldBe true
    }

    private fun statusCodeStubClient(hits: AtomicInteger): OkHttpClient =
        OkHttpClient.Builder().addInterceptor { chain ->
            hits.incrementAndGet()
            val req = chain.request()
            val code = req.url.queryParameter("code")?.toInt() ?: 500
            val retryAfter = req.url.queryParameter("ra")
            Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message("Error $code")
                .apply { retryAfter?.let { header("Retry-After", it) } }
                .body("err".toResponseBody())
                .build()
        }.build()

    private suspend fun installFlakySource(
        tempDir: Path,
        source: SourceDescriptor,
    ): Pair<DesktopPreferenceStore, DesktopExtensionInstaller> {
        val manifest = ExtensionManifest("ext.flaky", "Flaky", "1.0", 1, 1.4, "en", sources = listOf(source))
        val prefs = DesktopPreferenceStore(tempDir.resolve("prefs.properties"))
        val installer = DesktopExtensionInstaller(tempDir.resolve("extensions").toFile(), prefs)
        val pkg = tempDir.resolve("flaky.mext").toFile()
        ZipOutputStream(FileOutputStream(pkg)).use { zip ->
            zip.putNextEntry(ZipEntry("manifest.json"))
            zip.write(Json.encodeToString(manifest).toByteArray())
            zip.closeEntry()
        }
        installer.installFromLocalFile(pkg, trustOnInstall = true)
        return prefs to installer
    }

    private fun flakyPageListProcess(hostDir: File, attempts: AtomicInteger): WindowsExtensionProcessManager {
        val pageBytes = validDownloadImage()
        return object : WindowsExtensionProcessManager(hostDir) {
            override suspend fun getPageList(sourceId: Long, chapter: SChapter): List<Page> {
                if (attempts.incrementAndGet() == 1) {
                    throw IpcException("HttpException: HTTP error 500 at keiyoushi.a.v.a")
                }
                return listOf(Page(index = 0, url = "/p/0", imageUrl = "https://img.example.com/0.png"))
            }

            override suspend fun getImage(sourceId: Long, page: Page): ByteArray = pageBytes
        }
    }

    private fun flakyExtensionProcess(
        hostDir: File,
        source: SourceDescriptor,
        counters: FlakyAttemptCounters,
    ): WindowsExtensionProcessManager = object : WindowsExtensionProcessManager(hostDir) {
        override suspend fun start() {}
        override suspend fun loadExtension(packageFile: File): List<SourceDescriptor> = listOf(source)
        override suspend fun getSources(): List<SourceDescriptor> = listOf(source)

        override suspend fun getMangaDetails(sourceId: Long, manga: SManga): SManga {
            if (counters.details.incrementAndGet() == 1) {
                throw IpcException("HttpException: HTTP error 500 at keiyoushi.a.v.a")
            }
            return manga.copy(title = "Recovered Details", initialized = true)
        }

        override suspend fun getChapterList(sourceId: Long, manga: SManga): List<SChapter> {
            if (manga.url == "/forbidden") {
                counters.chapters.incrementAndGet()
                throw IpcException(
                    "Challenge",
                    networkFailure = NetworkFailure(NetworkFailureKind.WEB_VERIFICATION, 403, "flaky.example"),
                )
            }
            if (counters.chapters.incrementAndGet() <= 2) {
                throw IpcException(
                    "HttpException: HTTP error 500 at keiyoushi.a.v.a",
                    networkFailure = NetworkFailure(NetworkFailureKind.HTTP_ERROR, 500, "flaky.example"),
                )
            }
            return listOf(SChapter(url = "/ch/1", name = "Chapter 1"))
        }

        override suspend fun getPageList(sourceId: Long, chapter: SChapter): List<Page> {
            counters.pages.incrementAndGet()
            throw IpcException("HttpException: HTTP error 500 at keiyoushi.a.v.a")
        }

        override suspend fun getPopular(sourceId: Long, page: Int): MangasPage {
            if (counters.popular.incrementAndGet() == 1) {
                throw IpcException(
                    "Gateway error",
                    networkFailure = NetworkFailure(NetworkFailureKind.HTTP_ERROR, 502, "flaky.example"),
                )
            }
            return MangasPage(listOf(SManga(url = "/m/1", title = "Popular")), false)
        }

        override suspend fun getLatest(sourceId: Long, page: Int): MangasPage {
            if (counters.latest.incrementAndGet() == 1) {
                throw IpcException("IPC request timed out", isTimeout = true)
            }
            return MangasPage(listOf(SManga(url = "/m/2", title = "Latest")), false)
        }

        override suspend fun searchManga(
            sourceId: Long,
            page: Int,
            query: String,
            filters: FilterList,
        ): MangasPage {
            if (counters.search.incrementAndGet() == 1) {
                throw IpcException(
                    "Rate limited",
                    networkFailure = NetworkFailure(NetworkFailureKind.RATE_LIMITED, 429, "flaky.example"),
                )
            }
            return MangasPage(listOf(SManga(url = "/m/3", title = "Search")), false)
        }
    }

    private class FlakyAttemptCounters {
        val details = AtomicInteger(0)
        val chapters = AtomicInteger(0)
        val pages = AtomicInteger(0)
        val popular = AtomicInteger(0)
        val latest = AtomicInteger(0)
        val search = AtomicInteger(0)
    }
}
