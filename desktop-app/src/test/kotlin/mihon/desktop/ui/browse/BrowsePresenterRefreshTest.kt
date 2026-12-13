package mihon.desktop.ui.browse

import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import mihon.desktop.extension.DesktopExtensionInstaller
import mihon.desktop.extension.DesktopSourceManager
import mihon.desktop.extension.ExtensionStoreService
import mihon.desktop.extension.InstalledExtension
import mihon.desktop.extension.builtin.BundledMangaDexSource
import mihon.desktop.extension.registerBuiltinSource
import mihon.desktop.library.db.DesktopLibraryDatabaseFactory
import mihon.desktop.preferences.DesktopPreferenceStore
import mihon.extension.model.ExtensionManifest
import mihon.extension.model.SourceDescriptor
import mihon.extension.source.WindowsCatalogueSource
import okhttp3.OkHttpClient
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class BrowsePresenterRefreshTest {
    private val mainExecutor = Executors.newSingleThreadExecutor { Thread(it, "browse-ui-test") }
    private val computeExecutor = Executors.newSingleThreadExecutor { Thread(it, "browse-compute-test") }
    private val scope = CoroutineScope(SupervisorJob() + mainExecutor.asCoroutineDispatcher())

    @AfterEach
    fun tearDown() {
        scope.cancel()
        mainExecutor.shutdownNow()
        computeExecutor.shutdownNow()
    }

    private suspend fun waitUntil(condition: () -> Boolean) {
        var tries = 0
        while (!condition() && tries++ < 100) delay(50)
        condition() shouldBe true
    }

    @Test
    fun `automatic refresh within the TTL does not refetch repositories but an explicit refresh does`(
        @TempDir tempDir: Path,
    ) = runBlocking {
        val db = DesktopLibraryDatabaseFactory.open(tempDir.resolve("test.db"))
        val prefStore = DesktopPreferenceStore(tempDir.resolve("prefs.properties"))
        val installer = DesktopExtensionInstaller(tempDir.resolve("exts").toFile(), prefStore)
        val sourceManager =
            DesktopSourceManager(installer = installer, processManager = null, preferenceStore = prefStore)
        val fetches = AtomicInteger()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            fetches.incrementAndGet()
            okhttp3.Response.Builder()
                .request(chain.request())
                .protocol(okhttp3.Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body("""[{"pkg":"ext.good","name":"Good","version":"1.0.0","code":1}]""".toResponseBody())
                .build()
        }.build()
        val storeService = ExtensionStoreService(preferenceStore = prefStore, httpClient = client)
        storeService.addRepository("https://example.com/good-repo")
        var now = 1_000_000L
        val presenter = BrowsePresenter(
            sourceManager = sourceManager,
            installer = installer,
            storeService = storeService,
            libraryRepository = db,
            preferenceStore = prefStore,
            scope = scope,
            computeDispatcher = computeExecutor.asCoroutineDispatcher(),
            clock = { now },
        )
        waitUntil { presenter.state.value.availableExtensions.isNotEmpty() }
        delay(300)
        val initial = fetches.get()
        (initial > 0) shouldBe true

        now += BROWSE_AUTO_REFRESH_TTL_MILLIS - 1
        presenter.refreshIfStale() shouldBe false
        delay(300)
        fetches.get() shouldBe initial

        now += 2
        presenter.refreshIfStale() shouldBe true
        waitUntil { fetches.get() > initial }
        delay(300)
        val afterStale = fetches.get()

        presenter.refresh()
        waitUntil { fetches.get() > afterStale }
        db.close()
    }

    @Test
    fun `refresh builds the source snapshot on the compute dispatcher, not the UI thread`(
        @TempDir tempDir: Path,
    ) = runBlocking {
        val db = DesktopLibraryDatabaseFactory.open(tempDir.resolve("test.db"))
        val prefStore = DesktopPreferenceStore(tempDir.resolve("prefs.properties"))
        val installer = DesktopExtensionInstaller(tempDir.resolve("exts").toFile(), prefStore)
        val sourceManager =
            DesktopSourceManager(installer = installer, processManager = null, preferenceStore = prefStore)
        val threads = Collections.synchronizedList(mutableListOf<String>())
        val delegate = BundledMangaDexSource()
        sourceManager.registerBuiltinSource(
            object : WindowsCatalogueSource by delegate {
                override val name: String
                    get() {
                        threads += Thread.currentThread().name
                        return delegate.name
                    }
            },
        )
        val presenter = BrowsePresenter(
            sourceManager = sourceManager,
            installer = installer,
            storeService = ExtensionStoreService(preferenceStore = prefStore),
            libraryRepository = db,
            preferenceStore = prefStore,
            scope = scope,
            computeDispatcher = computeExecutor.asCoroutineDispatcher(),
        )
        waitUntil { presenter.state.value.sources.isNotEmpty() && !presenter.state.value.isLoading }
        threads.shouldNotBeEmpty()
        threads.all { it.startsWith("browse-compute-test") } shouldBe true
        db.close()
    }

    @Test
    fun `snapshot reads persisted source flags and values exactly like the per-key APIs`(
        @TempDir tempDir: Path,
    ) = runBlocking {
        val db = DesktopLibraryDatabaseFactory.open(tempDir.resolve("test.db"))
        val prefStore = DesktopPreferenceStore(tempDir.resolve("prefs.properties"))
        val installer = DesktopExtensionInstaller(tempDir.resolve("exts").toFile(), prefStore)
        val sourceManager =
            DesktopSourceManager(installer = installer, processManager = null, preferenceStore = prefStore)
        sourceManager.registerBuiltinSource(BundledMangaDexSource())
        val sourceId = BundledMangaDexSource.MANGADEX_SOURCE_ID
        prefStore.update {
            setProperty("extension.source.enabled.$sourceId", "false")
            setProperty("extension.source.incognito.$sourceId", "true")
        }
        val presenter = BrowsePresenter(
            sourceManager = sourceManager,
            installer = installer,
            storeService = ExtensionStoreService(preferenceStore = prefStore),
            libraryRepository = db,
            preferenceStore = prefStore,
            scope = scope,
            computeDispatcher = computeExecutor.asCoroutineDispatcher(),
        )
        val snapshot = presenter.buildSourceStateSnapshot(emptyList())
        val state = snapshot.sourceStates.first { it.source.id == sourceId }
        state.isEnabled shouldBe false
        state.isIncognito shouldBe true
        snapshot.sources.none { it.id == sourceId } shouldBe true
        db.close()
    }

    @Test
    fun `nsfw source id set matches isSourceNsfw`() {
        val sfw = SourceDescriptor(1L, "Safe", "en", "a.Safe")
        val nsfw = SourceDescriptor(2L, "Adult", "en", "a.Adult")
        val installed = listOf(
            InstalledExtension(
                pkg = "ext.safe",
                manifest = ExtensionManifest("ext.safe", "Safe", "1.0", 1L, 1.4, "en", sources = listOf(sfw)),
                installDir = "safe",
                packageFile = "safe.jar",
                installedAt = 0L,
            ),
            InstalledExtension(
                pkg = "ext.adult",
                manifest = ExtensionManifest(
                    "ext.adult",
                    "Adult",
                    "1.0",
                    1L,
                    1.4,
                    "en",
                    isNsfw = true,
                    sources = listOf(nsfw),
                ),
                installDir = "adult",
                packageFile = "adult.jar",
                installedAt = 0L,
            ),
        )
        val ids = nsfwSourceIdSet(installed)
        ids shouldBe setOf(2L)
        listOf(1L, 2L).forEach { id -> (id in ids) shouldBe isSourceNsfw(id, installed) }
    }
}
