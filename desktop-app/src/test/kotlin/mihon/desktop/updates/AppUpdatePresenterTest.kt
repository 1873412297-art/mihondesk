package mihon.desktop.updates

import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger

class AppUpdatePresenterTest {
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(
        strings = ["success", "cancel", "prepare-failure", "commit-failure", "exit-failure"],
    )
    fun `application exit requires prepared committed update`(scenario: String): Unit = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val events = mutableListOf<String>()
        val installer = object : AppUpdateInstaller {
            override val available = true
            override fun lastOutcome(): AppUpdateOutcome? = null
            override suspend fun prepare(archive: Path, expectedSha256: String): PreparedAppUpdate {
                expectedSha256 shouldBe hash
                events.add("prepare")
                gate.await()
                if (scenario == "prepare-failure") error("invalid package")
                return object : PreparedAppUpdate {
                    override fun commit() {
                        events.add("commit")
                        if (scenario == "commit-failure") error("helper stopped")
                    }
                    override fun abort() {
                        events.add("abort")
                    }
                }
            }
        }
        val service =
            DesktopAppUpdateService(fetchText = {
                if (it.endsWith("latest")) json else "$hash  $name"
            }, downloadStream = { ByteArrayInputStream(data) })
        val presenter = AppUpdatePresenter(service, this, installer) {
            events.add("exit")
            if (scenario == "exit-failure") error("cannot save settings")
        }
        presenter.install()
        events shouldBe emptyList()
        presenter.check()
        presenter.await(AppUpdatePhase.Available)
        presenter.download(root.resolve(name))
        presenter.await(AppUpdatePhase.Ready)
        presenter.install()
        presenter.install()
        events shouldBe listOf("prepare")
        if (scenario == "cancel") {
            presenter.cancel()
            presenter.await(AppUpdatePhase.Cancelled)
            events shouldBe listOf("prepare")
        } else {
            gate.complete(Unit)
            if (scenario == "success") {
                presenter.await(AppUpdatePhase.Exiting)
                events shouldBe listOf("prepare", "commit", "exit")
            } else {
                presenter.await(AppUpdatePhase.Ready)
                presenter.state.value.installFailed shouldBe true
                presenter.state.value.verifiedSha256 shouldBe hash
                events shouldBe when (scenario) {
                    "prepare-failure" -> listOf("prepare")
                    "commit-failure" -> listOf("prepare", "commit", "abort")
                    else -> listOf("prepare", "commit", "exit", "abort")
                }
            }
        }
        presenter.shutdown()
    }

    @Test
    fun `cancel waits for blocked read cleanup and rejects a second operation`(): Unit = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val releaseRead = java.util.concurrent.CountDownLatch(1)
        val closed = CompletableDeferred<Unit>()
        val calls = AtomicInteger()
        val service = DesktopAppUpdateService(
            fetchText = {
                // Releases without latest.json answer 404 and the API is used; only API/checksum reads count.
                if (it.endsWith("latest.json")) throw java.io.FileNotFoundException(it)
                calls.incrementAndGet()
                if (it.endsWith("latest")) json else "$hash  $name"
            },
            downloadStream = {
                object : ByteArrayInputStream(data) {
                    override fun read(buffer: ByteArray, off: Int, len: Int): Int {
                        entered.complete(Unit)
                        check(releaseRead.await(5, java.util.concurrent.TimeUnit.SECONDS))
                        return super.read(buffer, off, len)
                    }
                    override fun close() {
                        closed.complete(Unit)
                        super.close()
                    }
                }
            },
        )
        val presenter = AppUpdatePresenter(service, this)
        try {
            presenter.check()
            presenter.await(AppUpdatePhase.Available)
            val destination = root.resolve(name)
            Files.writeString(destination, "old")
            presenter.download(destination)
            withTimeout(5000) { entered.await() }
            presenter.cancel()
            presenter.state.value.phase shouldBe AppUpdatePhase.Cancelling
            presenter.check()
            presenter.download(destination)
            calls.get() shouldBe 2
            releaseRead.countDown()
            presenter.await(AppUpdatePhase.Cancelled)
            closed.isCompleted shouldBe true
            Files.readString(destination) shouldBe "old"
            Files.list(root).use { it.count() } shouldBe 1L
        } finally {
            releaseRead.countDown()
            presenter.shutdown()
        }
    }

    @TempDir lateinit var root: Path
    private val data = "package bytes".toByteArray()
    private val hash = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
    private val name = "mihondesk-9.9.0.exe"
    private val base = "https://github.com/${DesktopAppUpdateService.DEFAULT_REPO}/releases/download/v9.9.0/"
    private val json = """{"tag_name":"v9.9.0","assets":[
        {"name":"$name","browser_download_url":"$base$name","size":${data.size}},
        {"name":"SHA256SUMS.txt","browser_download_url":"${base}SHA256SUMS.txt"}]}"""

    private suspend fun AppUpdatePresenter.await(phase: AppUpdatePhase) = withTimeout(5000) {
        state.first {
            it.phase ==
                phase
        }
    }

    @Test
    fun `rapid checks stay single flight and immediate cancel allows retry`(): Unit = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val calls = AtomicInteger()
        val presenter = AppUpdatePresenter(
            DesktopAppUpdateService(fetchText = {
                calls.incrementAndGet()
                entered.complete(Unit)
                delay(60_000)
                json
            }),
            this,
        )
        presenter.check()
        presenter.check()
        entered.await()
        calls.get() shouldBe 1
        presenter.cancel()
        presenter.await(AppUpdatePhase.Cancelled)
        presenter.check()
        presenter.cancel()
        presenter.await(AppUpdatePhase.Cancelled)
        presenter.shutdown()
    }

    @Test
    fun `bad manifest blocks download then retry publishes verified bytes`(): Unit = runBlocking {
        var manifest = "missing"
        val downloads = AtomicInteger()
        val service =
            DesktopAppUpdateService(fetchText = { if (it.endsWith("latest")) json else manifest }, downloadStream = {
                downloads.incrementAndGet()
                ByteArrayInputStream(data)
            })
        val presenter = AppUpdatePresenter(service, this)
        presenter.check()
        presenter.await(AppUpdatePhase.Available)
        val destination = root.resolve(name)
        Files.writeString(destination, "old package")
        presenter.download(destination)
        presenter.await(AppUpdatePhase.Failed)
        downloads.get() shouldBe 0
        Files.readString(destination) shouldBe "old package"
        manifest = "$hash  $name"
        presenter.download(destination)
        val ready = presenter.await(AppUpdatePhase.Ready)
        ready.savedFile shouldBe destination
        ready.received shouldBe data.size.toLong()
        Files.readAllBytes(destination) shouldBe data
        Files.list(root).use { it.count() } shouldBe 1L
        presenter.shutdown()
    }

    @Test
    fun `check reuses verified cached package in managed directory and skips download`(): Unit = runBlocking {
        val staging = root.resolve("staging")
        Files.createDirectories(staging)
        Files.write(staging.resolve(name), data)
        val downloads = AtomicInteger()
        val service = DesktopAppUpdateService(
            fetchText = { if (it.endsWith("latest")) json else "$hash  $name" },
            downloadStream = {
                downloads.incrementAndGet()
                ByteArrayInputStream(data)
            },
        )
        val presenter = AppUpdatePresenter(service, this, downloadDirectory = { staging })
        presenter.check()
        val ready = presenter.await(AppUpdatePhase.Ready)
        ready.savedFile shouldBe staging.resolve(name)
        ready.verifiedSha256 shouldBe hash
        downloads.get() shouldBe 0
        presenter.shutdown()
    }

    @Test
    fun `download without destination uses managed directory and prunes stale packages`(): Unit = runBlocking {
        val staging = root.resolve("staging")
        Files.createDirectories(staging)
        val stale = Files.writeString(staging.resolve("mihondesk-9.8.0.exe"), "old")
        val service = DesktopAppUpdateService(
            fetchText = { if (it.endsWith("latest")) json else "$hash  $name" },
            downloadStream = { ByteArrayInputStream(data) },
        )
        val presenter = AppUpdatePresenter(service, this, downloadDirectory = { staging })
        presenter.check()
        presenter.await(AppUpdatePhase.Available)
        presenter.download()
        val ready = presenter.await(AppUpdatePhase.Ready)
        ready.savedFile shouldBe staging.resolve(name)
        Files.exists(stale) shouldBe false
        Files.readAllBytes(staging.resolve(name)) shouldBe data
        presenter.shutdown()
    }

    @Test
    fun `downloadAndInstall completes in one step and preserves release on failure for retry`(): Unit = runBlocking {
        val staging = root.resolve("staging")
        var failDownload = true
        val events = mutableListOf<String>()
        val installer = object : AppUpdateInstaller {
            override val available = true
            override fun lastOutcome() = AppUpdateOutcome(true, root.resolve("update.log"))
            override suspend fun prepare(archive: Path, expectedSha256: String): PreparedAppUpdate {
                archive shouldBe staging.resolve(name)
                expectedSha256 shouldBe hash
                events.add("prepare")
                return object : PreparedAppUpdate {
                    override fun commit() {
                        events.add("commit")
                    }
                    override fun abort() {
                        events.add("abort")
                    }
                }
            }
        }
        val service = DesktopAppUpdateService(
            fetchText = { if (it.endsWith("latest")) json else "$hash  $name" },
            downloadStream = {
                if (failDownload) throw java.io.IOException("network dropped")
                ByteArrayInputStream(data)
            },
        )
        val presenter = AppUpdatePresenter(
            service = service,
            scope = this,
            installer = installer,
            onExit = { events.add("exit") },
            downloadDirectory = { staging },
        )
        presenter.check()
        presenter.await(AppUpdatePhase.Available)
        presenter.downloadAndInstall()
        val failed = presenter.await(AppUpdatePhase.Failed)
        failed.release?.release?.tagName shouldBe "v9.9.0"
        failed.showBanner shouldBe true

        failDownload = false
        presenter.downloadAndInstall()
        presenter.await(AppUpdatePhase.Exiting)
        events shouldBe listOf("prepare", "commit", "exit")
        presenter.dismissOutcome()
        presenter.state.value.previousOutcome shouldBe null
        presenter.shutdown()
    }

    @Test
    fun `dismissing banner hides current version until a newer version arrives`(): Unit = runBlocking {
        val service = DesktopAppUpdateService()
        val presenter = AppUpdatePresenter(service, this)
        val asset99 = AppReleaseAsset(name, "${base}$name", data.size.toLong())
        val release99 = UpdateCheckResult.UpdateAvailable(
            AppReleaseInfo("9.9.0", "v9.9.0", assets = listOf(asset99)),
            "0.2.0",
            asset99,
        )
        presenter.offer(AppUpdateDiscovery(release99))
        presenter.state.value.showBanner shouldBe true
        presenter.dismissBanner()
        presenter.state.value.showBanner shouldBe false

        val asset100 = AppReleaseAsset("mihondesk-10.0.0.exe", "${base}mihondesk-10.0.0.exe", data.size.toLong())
        val release100 = UpdateCheckResult.UpdateAvailable(
            AppReleaseInfo("10.0.0", "v10.0.0", assets = listOf(asset100)),
            "0.2.0",
            asset100,
        )
        presenter.offer(AppUpdateDiscovery(release100))
        presenter.state.value.showBanner shouldBe true
        presenter.shutdown()
    }

    @Test
    fun `installsWithWizard is false for msi releases and true for exe fallback`(): Unit = runBlocking {
        val installer = object : AppUpdateInstaller {
            override val available = true
            override fun lastOutcome(): AppUpdateOutcome? = null
            override suspend fun prepare(archive: Path, expectedSha256: String) = object : PreparedAppUpdate {
                override fun commit() = Unit
                override fun abort() = Unit
            }
        }
        val msiPresenter = AppUpdatePresenter(DesktopAppUpdateService(), this, installer)
        val msiAsset = AppReleaseAsset("mihondesk-9.9.0.msi", "${base}mihondesk-9.9.0.msi", data.size.toLong())
        msiPresenter.offer(
            AppUpdateDiscovery(
                UpdateCheckResult.UpdateAvailable(
                    AppReleaseInfo("9.9.0", "v9.9.0", assets = listOf(msiAsset)),
                    "0.2.0",
                    msiAsset,
                ),
            ),
        )
        msiPresenter.installsWithWizard shouldBe false
        msiPresenter.shutdown()

        val exePresenter = AppUpdatePresenter(DesktopAppUpdateService(), this, installer)
        val exeAsset = AppReleaseAsset("mihondesk-10.0.0.exe", "${base}mihondesk-10.0.0.exe", data.size.toLong())
        exePresenter.offer(
            AppUpdateDiscovery(
                UpdateCheckResult.UpdateAvailable(
                    AppReleaseInfo("10.0.0", "v10.0.0", assets = listOf(exeAsset)),
                    "0.2.0",
                    exeAsset,
                ),
            ),
        )
        exePresenter.installsWithWizard shouldBe true
        exePresenter.shutdown()
    }
}
