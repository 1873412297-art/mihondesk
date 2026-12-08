package mihon.desktop.ui.browse

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import mihon.desktop.DesktopRuntime
import mihon.desktop.extension.ExtensionStoreService
import mihon.desktop.extension.registerBuiltinSource
import mihon.desktop.ui.UI_TEST_TIMEOUT
import mihon.desktop.ui.library.LibraryPresenter
import mihon.extension.source.WindowsCatalogueSource
import mihon.extension.source.model.Filter
import mihon.extension.source.model.FilterList
import mihon.extension.source.model.MangasPage
import mihon.extension.source.model.Page
import mihon.extension.source.model.SChapter
import mihon.extension.source.model.SManga
import org.junit.jupiter.api.Test
import java.util.concurrent.CopyOnWriteArrayList

@OptIn(ExperimentalTestApi::class)
class BrowseSourceStateRestorationTest {

    @Test
    fun `returning from manga detail restores multi-page state, scroll position, and next-page pagination`() =
        runComposeUiTest(testTimeout = UI_TEST_TIMEOUT) {
            val runtime = DesktopRuntime.forTesting()
            val source = RestorableSource()
            try {
                runtime.preferences.update {
                    setProperty(ExtensionStoreService.PREF_KEY_REPOSITORIES, "http://127.0.0.1:9/repo")
                }
                runtime.sourceManager.registerBuiltinSource(source)
                setContent { Box(Modifier.requiredSize(1024.dp, 720.dp)) { BrowseContentView(runtime) } }

                openSourceWhenSettled(source.id)
                waitUntil(timeoutMillis = 30_000) {
                    onAllNodesWithText("Page 1 (20)").fetchSemanticsNodes().isNotEmpty()
                }
                onNodeWithTag("next-page-btn").performClick()
                waitUntil(timeoutMillis = 30_000) {
                    onAllNodesWithText("Page 2 (40)").fetchSemanticsNodes().isNotEmpty()
                }
                onNodeWithTag("next-page-btn").performClick()
                waitUntil(timeoutMillis = 30_000) {
                    onAllNodesWithText("Page 3 (60)").fetchSemanticsNodes().isNotEmpty()
                }

                val targetCardTag = "manga-card-/popular/2/5"
                onNodeWithTag("manga-grid").performScrollToNode(hasTestTag(targetCardTag))
                waitForIdle()
                val requestsBeforeOpen = source.requests.size
                onNodeWithTag(targetCardTag).assertIsDisplayed().performClick()

                waitUntil(timeoutMillis = 30_000) {
                    onAllNodesWithTag("manga-detail-back").fetchSemanticsNodes().isNotEmpty()
                }
                onNodeWithTag("manga-detail-back").performClick()

                waitUntil(timeoutMillis = 30_000) {
                    onAllNodesWithText("Page 3 (60)").fetchSemanticsNodes().isNotEmpty() &&
                        onAllNodesWithTag(targetCardTag).fetchSemanticsNodes().isNotEmpty()
                }
                onNodeWithTag(targetCardTag).assertIsDisplayed()
                source.requests.size shouldBe requestsBeforeOpen

                onNodeWithTag("next-page-btn").performClick()
                waitUntil(timeoutMillis = 30_000) {
                    onAllNodesWithText("Page 4 (80)").fetchSemanticsNodes().isNotEmpty()
                }
                source.requests.last() shouldBe RequestRecord("popular", 4, "", false)
            } finally {
                runBlocking { runtime.shutdown() }
            }
        }

    @Test
    fun `returning after search and filter preserves query, filters, and refreshes library status`() =
        runComposeUiTest(testTimeout = UI_TEST_TIMEOUT) {
            val runtime = DesktopRuntime.forTesting()
            val source = RestorableSource()
            val presenterScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val presenter = LibraryPresenter(
                repository = runtime.library,
                scope = presenterScope,
                preferences = runtime.preferences,
                downloader = runtime.downloader,
            )
            try {
                runtime.preferences.update {
                    setProperty(ExtensionStoreService.PREF_KEY_REPOSITORIES, "http://127.0.0.1:9/repo")
                }
                runtime.sourceManager.registerBuiltinSource(source)
                setContent {
                    val detailState by presenter.detailState.collectAsState()
                    Box(Modifier.requiredSize(1024.dp, 720.dp)) {
                        BrowseContentView(
                            runtime = runtime,
                            detailState = detailState,
                            onOpenMangaDetail = presenter::openMangaDetail,
                            onCloseMangaDetail = { presenter.selectManga(null) },
                            onRetryMangaDetail = presenter::retryDetail,
                        )
                    }
                }

                openSourceWhenSettled(source.id)
                waitUntil(timeoutMillis = 30_000) {
                    onAllNodesWithTag("source-filter-btn").fetchSemanticsNodes().isNotEmpty()
                }
                onNodeWithTag("source-search-input").performTextReplacement("hero")
                onNodeWithTag("source-filter-btn").performClick()
                onNodeWithTag("filter-checkbox-Completed").performClick()
                onNodeWithTag("filter-apply-btn").performClick()

                waitUntil(timeoutMillis = 30_000) {
                    onAllNodesWithTag("manga-card-/search-hero-true/1/0").fetchSemanticsNodes().isNotEmpty()
                }
                onNodeWithTag("next-page-btn").performClick()
                waitUntil(timeoutMillis = 30_000) {
                    onAllNodesWithText("Page 2 (40)").fetchSemanticsNodes().isNotEmpty()
                }

                val targetCardTag = "manga-card-/search-hero-true/2/0"
                onNodeWithTag("manga-grid").performScrollToNode(hasTestTag(targetCardTag))
                waitForIdle()
                val requestsBeforeOpen = source.requests.size
                onNodeWithTag(targetCardTag).performClick()

                waitUntil(timeoutMillis = 30_000) {
                    onAllNodesWithTag("manga-detail-library-button").fetchSemanticsNodes().isNotEmpty()
                }
                onNodeWithTag("manga-detail-library-button").performClick()
                waitUntil(timeoutMillis = 30_000) {
                    runtime.library.librarySnapshot(null).any { it.url == "/search-hero-true/2/0" }
                }

                onNodeWithTag("manga-detail-back").performClick()

                waitUntil(timeoutMillis = 30_000) {
                    onAllNodesWithText("Page 2 (40)").fetchSemanticsNodes().isNotEmpty() &&
                        onAllNodesWithText("IN LIBRARY").fetchSemanticsNodes().isNotEmpty()
                }
                onNodeWithTag(targetCardTag).assertIsDisplayed()
                onNodeWithTag("source-filter-btn").performClick()
                onNodeWithTag("filter-cancel-btn").performClick()
                onNodeWithText("hero").assertExists()
                source.requests.size shouldBe requestsBeforeOpen
            } finally {
                presenter.close()
                presenterScope.cancel()
                runBlocking { runtime.shutdown() }
            }
        }

    @Test
    fun `backing out to home, switching sources, and remounting preserve per-source state`() =
        runComposeUiTest(testTimeout = UI_TEST_TIMEOUT) {
            val runtime = DesktopRuntime.forTesting()
            val source = RestorableSource()
            val secondSource = RestorableSource(id = 9595L, name = "Second Source")
            val browseRequests = BrowseRequests()
            val visible = mutableStateOf(true)
            try {
                runtime.preferences.update {
                    setProperty(ExtensionStoreService.PREF_KEY_REPOSITORIES, "http://127.0.0.1:9/repo")
                }
                runtime.sourceManager.registerBuiltinSource(source)
                runtime.sourceManager.registerBuiltinSource(secondSource)
                setContent {
                    Box(Modifier.requiredSize(1024.dp, 720.dp)) {
                        if (visible.value) {
                            BrowseContentView(runtime = runtime, browseRequests = browseRequests)
                        }
                    }
                }

                openSourceWhenSettled(source.id)
                waitUntil(timeoutMillis = 30_000) {
                    onAllNodesWithTag("mode-latest-chip").fetchSemanticsNodes().isNotEmpty()
                }
                onNodeWithTag("mode-latest-chip").performClick()
                waitUntil(timeoutMillis = 30_000) {
                    onAllNodesWithTag("manga-card-/latest/1/0").fetchSemanticsNodes().isNotEmpty()
                }
                onNodeWithTag("next-page-btn").performClick()
                waitUntil(timeoutMillis = 30_000) {
                    onAllNodesWithText("Page 2 (40)").fetchSemanticsNodes().isNotEmpty()
                }
                val requestsBeforeUnmount = source.requests.size

                // Simulate switching away to Library/Reader and coming back to Browse.
                runOnIdle { visible.value = false }
                waitForIdle()
                runOnIdle { visible.value = true }

                waitUntil(timeoutMillis = 30_000) {
                    onAllNodesWithText("Page 2 (40)").fetchSemanticsNodes().isNotEmpty()
                }
                onNodeWithTag("mode-latest-chip").assertIsSelected()
                source.requests.size shouldBe requestsBeforeUnmount

                // Back out to Home, open another source, then return to the first source.
                onNodeWithTag("source-back-btn").performClick()
                waitUntil(timeoutMillis = 30_000) {
                    onAllNodesWithTag("source-item-${secondSource.id}").fetchSemanticsNodes().isNotEmpty()
                }
                onNodeWithTag("source-item-${secondSource.id}").performClick()
                waitUntil(timeoutMillis = 30_000) {
                    onAllNodesWithText("Page 1 (20)").fetchSemanticsNodes().isNotEmpty()
                }
                onNodeWithTag("source-back-btn").performClick()
                waitUntil(timeoutMillis = 30_000) {
                    onAllNodesWithTag("source-item-${source.id}").fetchSemanticsNodes().isNotEmpty()
                }
                onNodeWithTag("source-item-${source.id}").performClick()
                waitUntil(timeoutMillis = 30_000) {
                    onAllNodesWithText("Page 2 (40)").fetchSemanticsNodes().isNotEmpty()
                }
                onNodeWithTag("mode-latest-chip").assertIsSelected()
                source.requests.size shouldBe requestsBeforeUnmount

                // Explicitly switching to Popular inside the source resets to Popular Page 1.
                onNodeWithTag("mode-popular-chip").performClick()
                waitUntil(timeoutMillis = 30_000) {
                    onAllNodesWithTag("manga-card-/popular/1/0").fetchSemanticsNodes().isNotEmpty()
                }
                onNodeWithTag("source-back-btn").performClick()
                waitUntil(timeoutMillis = 30_000) {
                    onAllNodesWithTag("latest-btn-${source.id}").fetchSemanticsNodes().isNotEmpty()
                }
                // Clicking Latest shortcut when saved state was Popular starts Latest Page 1.
                onNodeWithTag("latest-btn-${source.id}").performClick()
                waitUntil(timeoutMillis = 30_000) {
                    onAllNodesWithTag("manga-card-/latest/1/0").fetchSemanticsNodes().isNotEmpty()
                }
                source.requests.last() shouldBe RequestRecord("latest", 1, "", false)
            } finally {
                runBlocking { runtime.shutdown() }
            }
        }

    @Test
    fun `persisted source session survives app restart and rehydrates custom filters`() =
        runComposeUiTest(testTimeout = UI_TEST_TIMEOUT) {
            val runtime1 = DesktopRuntime.forTesting()
            val sessionFile = runtime1.directories.cache.resolve("browse-source-sessions.json")
            val source1 = RestorableSource()
            try {
                runtime1.preferences.update {
                    setProperty(ExtensionStoreService.PREF_KEY_REPOSITORIES, "http://127.0.0.1:9/repo")
                }
                runtime1.sourceManager.registerBuiltinSource(source1)
                setContent { Box(Modifier.requiredSize(1024.dp, 720.dp)) { BrowseContentView(runtime1) } }

                openSourceWhenSettled(source1.id)
                waitUntil(timeoutMillis = 30_000) {
                    onAllNodesWithTag("source-filter-btn").fetchSemanticsNodes().isNotEmpty()
                }
                onNodeWithTag("source-search-input").performTextReplacement("restart")
                onNodeWithTag("source-filter-btn").performClick()
                onNodeWithTag("filter-checkbox-Completed").performClick()
                onNodeWithTag("filter-apply-btn").performClick()
                waitUntil(timeoutMillis = 30_000) {
                    onAllNodesWithTag("manga-card-/search-restart-true/1/0").fetchSemanticsNodes().isNotEmpty()
                }
                onNodeWithTag("next-page-btn").performClick()
                waitUntil(timeoutMillis = 30_000) {
                    onAllNodesWithText("Page 2 (40)").fetchSemanticsNodes().isNotEmpty()
                }
                val targetCardTag = "manga-card-/search-restart-true/2/0"
                onNodeWithTag("manga-grid").performScrollToNode(hasTestTag(targetCardTag))
                waitForIdle()
                onNodeWithTag("source-back-btn").performClick()
                waitUntil(timeoutMillis = 30_000) {
                    onAllNodesWithTag("source-item-${source1.id}").fetchSemanticsNodes().isNotEmpty()
                }
                runtime1.browseSourceSessionStore.flush()
            } finally {
                runBlocking { runtime1.shutdown() }
            }

            // Simulate fresh app launch reading from the same persisted session file.
            val runtime2 = DesktopRuntime.forTesting()
            val restartedStore = BrowseSourceSessionStore(sessionFile)
            val runtime2WithStore = DesktopRuntime(
                directories = runtime2.directories,
                preferences = runtime2.preferences,
                command = runtime2.command,
                library = runtime2.library,
                backupImporter = runtime2.backupImporter,
                localImporter = runtime2.localImporter,
                localLibraryRoot = runtime2.localLibraryRoot,
                browseSourceSessionStore = restartedStore,
                closeLibrary = {},
            )
            val source2 = RestorableSource()
            try {
                runtime2WithStore.preferences.update {
                    setProperty(ExtensionStoreService.PREF_KEY_REPOSITORIES, "http://127.0.0.1:9/repo")
                }
                runtime2WithStore.sourceManager.registerBuiltinSource(source2)
                setContent {
                    Box(Modifier.requiredSize(1024.dp, 720.dp)) {
                        BrowseContentView(runtime = runtime2WithStore, browseRequests = BrowseRequests())
                    }
                }

                openSourceWhenSettled(source2.id)
                waitUntil(timeoutMillis = 30_000) {
                    onAllNodesWithText("Page 2 (40)").fetchSemanticsNodes().isNotEmpty() &&
                        onAllNodesWithTag("manga-card-/search-restart-true/2/0").fetchSemanticsNodes().isNotEmpty()
                }
                onNodeWithTag("manga-card-/search-restart-true/2/0").assertIsDisplayed()
                onNodeWithText("restart").assertExists()
                source2.requests.size shouldBe 0

                // Wait for filter rehydration, then paginate to Page 3 using the source's custom CompletedFilter.
                waitUntil(timeoutMillis = 15_000) {
                    onAllNodesWithTag("source-filter-btn").fetchSemanticsNodes().isNotEmpty()
                }
                waitForIdle()
                onNodeWithTag("next-page-btn").performClick()
                waitUntil(timeoutMillis = 30_000) {
                    onAllNodesWithText("Page 3 (60)").fetchSemanticsNodes().isNotEmpty()
                }
                source2.requests.single() shouldBe RequestRecord("search", 3, "restart", true)
            } finally {
                runBlocking {
                    runtime2WithStore.shutdown()
                    runtime2.shutdown()
                }
            }
        }

    private data class RequestRecord(
        val mode: String,
        val page: Int,
        val query: String,
        val completedFilter: Boolean,
    )

    private class CompletedFilter : Filter.CheckBox("Completed")

    private class RestorableSource(
        override val id: Long = 9494L,
        override val name: String = "Restorable Source",
    ) : WindowsCatalogueSource {
        override val lang = "en"
        override val supportsLatest = true
        val requests = CopyOnWriteArrayList<RequestRecord>()

        override fun getFilterList() = FilterList(CompletedFilter())

        override suspend fun getPopularManga(page: Int): MangasPage {
            requests.add(RequestRecord("popular", page, "", false))
            return result("popular", page)
        }

        override suspend fun getLatestUpdates(page: Int): MangasPage {
            requests.add(RequestRecord("latest", page, "", false))
            return result("latest", page)
        }

        override suspend fun searchManga(page: Int, query: String, filters: FilterList): MangasPage {
            val completed = (filters.filters.firstOrNull() as? CompletedFilter)?.state ?: false
            requests.add(RequestRecord("search", page, query, completed))
            return result("search-$query-$completed", page)
        }

        private fun result(prefix: String, page: Int) = MangasPage(
            mangas = (0 until 20).map { index ->
                SManga(url = "/$prefix/$page/$index", title = "$prefix $page-$index")
            },
            hasNextPage = page < 5,
        )

        override suspend fun getMangaDetails(manga: SManga) = manga.copy(
            author = "Author",
            description = "Description",
            initialized = true,
        )

        override suspend fun getChapterList(manga: SManga): List<SChapter> =
            listOf(SChapter(url = "${manga.url}/ch1", name = "Chapter 1", chapterNumber = 1f))

        override suspend fun getPageList(chapter: SChapter): List<Page> = emptyList()
    }
}
