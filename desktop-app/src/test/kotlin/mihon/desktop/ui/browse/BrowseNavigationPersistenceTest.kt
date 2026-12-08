package mihon.desktop.ui.browse

import io.kotest.matchers.shouldBe
import mihon.extension.model.SourceDescriptor
import mihon.extension.source.model.FilterList
import mihon.extension.source.model.SManga
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class BrowseNavigationPersistenceTest {
    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `BrowseRequests defaults to Home and preserves MangaDetail across reads`() {
        val requests = BrowseRequests()
        requests.navigationState shouldBe BrowseNavigationState.Home

        val source = SourceDescriptor(
            id = 42L,
            name = "Test Source",
            lang = "en",
            className = "ext.TestSource",
        )
        val manga = SManga(url = "/manga/1", title = "Test Manga")
        val detail = BrowseNavigationState.MangaDetail(source, manga)

        requests.navigationState = detail
        requests.navigationState shouldBe detail
    }

    @Test
    fun `BrowseRequests keeps per-source sessions independently and ignores stale token updates`() {
        val requests = BrowseRequests()
        val sourceA = SourceDescriptor(id = 101L, name = "Source A", lang = "en", className = "ext.A")
        val sourceB = SourceDescriptor(id = 202L, name = "Source B", lang = "en", className = "ext.B")

        val sessionA = requests.openOrResumeSourceSession(sourceA)
        val snapshotA = BrowseSourceSnapshot(
            uiState = BrowseSourceUiState(source = sourceA, page = 3),
            lastRequest = SourcePageRequest(SourceListingMode.Popular, 3, "", FilterList(), true),
            needsReload = false,
        )
        requests.updateSourceSession(sessionA.token, snapshotA, scrollIndex = 18, scrollOffset = 42)

        val resumedA = requests.openOrResumeSourceSession(sourceA)
        resumedA.token shouldBe sessionA.token
        resumedA.scrollIndex shouldBe 18
        resumedA.scrollOffset shouldBe 42
        resumedA.snapshot?.uiState?.page shouldBe 3

        val sessionB = requests.openOrResumeSourceSession(sourceB)
        (sessionB.token != sessionA.token) shouldBe true
        // Opening source B preserves source A's session in the per-source cache.
        requests.peekSourceSession(sourceA.id)?.snapshot?.uiState?.page shouldBe 3

        requests.clearSourceSession(sourceA.id)
        requests.peekSourceSession(sourceA.id) shouldBe null

        // Late onDispose from the exiting screen must not resurrect the cleared session.
        requests.updateSourceSession(sessionA.token, snapshotA, scrollIndex = 18, scrollOffset = 42)
        requests.peekSourceSession(sourceA.id) shouldBe null
    }

    @Test
    fun `explicit mode selection overrides saved mode only when requested mode differs`() {
        val requests = BrowseRequests()
        val source = SourceDescriptor(id = 303L, name = "Source C", lang = "en", className = "ext.C")

        val initial = requests.openOrResumeSourceSession(source)
        val popularSnapshot = BrowseSourceSnapshot(
            uiState = BrowseSourceUiState(source = source, mode = SourceListingMode.Popular, page = 4),
            lastRequest = SourcePageRequest(SourceListingMode.Popular, 4, "", FilterList(), true),
            needsReload = false,
        )
        requests.updateSourceSession(initial.token, popularSnapshot, scrollIndex = 12, scrollOffset = 8)

        // Normal reopen from Home (explicitModeSelection = false) resumes Popular page 4.
        val resumed = requests.openOrResumeSourceSession(
            source = source,
            requestedMode = SourceListingMode.Popular,
            explicitModeSelection = false,
        )
        resumed.snapshot?.uiState?.page shouldBe 4

        // Clicking Latest shortcut (explicitModeSelection = true) replaces Popular with a fresh Latest session.
        val latest = requests.openOrResumeSourceSession(
            source = source,
            requestedMode = SourceListingMode.Latest,
            explicitModeSelection = true,
        )
        (latest.token != initial.token) shouldBe true
        latest.snapshot shouldBe null
        latest.scrollIndex shouldBe 0
    }

    @Test
    fun `BrowseSourceSessionStore persists across instances, recovers from corrupt file, and evicts LRU`() {
        val sessionFile = tempDir.resolve("browse-source-sessions.json")
        val source1 = SourceDescriptor(id = 1L, name = "One", lang = "en", className = "ext.One")
        val source2 = SourceDescriptor(id = 2L, name = "Two", lang = "en", className = "ext.Two")
        val source3 = SourceDescriptor(id = 3L, name = "Three", lang = "en", className = "ext.Three")

        BrowseSourceSessionStore(file = sessionFile, maxSources = 2, debounceMillis = 5_000L).use { store ->
            store.stage(sampleSnapshot(source1, page = 2), scrollIndex = 5, scrollOffset = 10)
            store.stage(sampleSnapshot(source2, page = 3), scrollIndex = 8, scrollOffset = 20)
            // Touch source1 so source2 becomes least-recently-used before adding source3.
            store.load(source1.id)?.page shouldBe 2
            store.stage(sampleSnapshot(source3, page = 4), scrollIndex = 11, scrollOffset = 30)
            store.flush()
        }

        BrowseSourceSessionStore(file = sessionFile, maxSources = 2).use { reopened ->
            reopened.load(source1.id)?.page shouldBe 2
            reopened.load(source1.id)?.scrollIndex shouldBe 5
            reopened.load(source2.id) shouldBe null
            reopened.load(source3.id)?.page shouldBe 4
        }

        val corruptFile = tempDir.resolve("corrupt.json")
        Files.writeString(corruptFile, "{not-valid-json")
        BrowseSourceSessionStore(file = corruptFile).use { corruptStore ->
            corruptStore.load(source1.id) shouldBe null
        }
    }

    private fun sampleSnapshot(source: SourceDescriptor, page: Int): BrowseSourceSnapshot = BrowseSourceSnapshot(
        uiState = BrowseSourceUiState(
            source = source,
            mode = SourceListingMode.Popular,
            page = page,
            hasNextPage = true,
            mangas = (0 until 20).map { idx -> SManga(url = "/m/$page/$idx", title = "Manga $page-$idx") },
        ),
        lastRequest = SourcePageRequest(SourceListingMode.Popular, page, "", FilterList(), true),
        needsReload = false,
    )
}
