package mihon.desktop.ui.library

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.kotest.matchers.shouldBe
import mihon.desktop.library.model.LibraryManga
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@OptIn(ExperimentalTestApi::class)
class LibraryScreenTest {
    @Test
    fun `Chinese library cards localize chapter counts and source fallback`() = runComposeUiTest {
        setContent {
            mihon.desktop.i18n.ProvideDesktopStrings(mihon.desktop.i18n.AppLanguage.SimplifiedChinese) {
                MaterialTheme {
                    LibraryScreen(
                        state = LibraryUiState(loading = false, items = listOf(manga(42, "Test", chapters = 18))),
                        onQueryChange = {},
                        onMangaSelected = {},
                        onImportBackup = {},
                        onImportLocal = {},
                    )
                }
            }
        }
        onNodeWithText("图源 142 · 18 章").assertExists()
    }

    @Test
    fun `filtered empty library explains filters and clears query category and filters together`() = runComposeUiTest {
        var query: String? = null
        var category: Long? = null
        var filter: LibraryFilterState? = null
        setContent {
            MaterialTheme {
                LibraryScreen(
                    state = LibraryUiState(
                        loading = false,
                        filterState = LibraryFilterState(unread = TriStateFilter.Include),
                    ),
                    onQueryChange = { query = it },
                    onMangaSelected = {},
                    onImportBackup = {},
                    onImportLocal = {},
                    onFilterChange = { filter = it },
                    onCategorySelected = { category = it },
                )
            }
        }
        onNodeWithText("No manga match these filters").assertExists()
        onNodeWithTag("library-clear-filters").performClick()
        query shouldBe ""
        filter shouldBe LibraryFilterState()
        category shouldBe mihon.desktop.category.SYSTEM_ALL_CATEGORY.id
    }

    @Test
    fun `renders persisted manga metadata unread marker and stable tags`() = runComposeUiTest {
        setLibraryContent(
            LibraryUiState(
                loading = false,
                items = listOf(manga(42, "Witch Hat Atelier", chapters = 18, unread = 4)),
            ),
        )

        onNodeWithTag("library-screen").assertExists()
        onNodeWithTag("library-search").assertExists()
        onNodeWithTag("library-item-42").assertExists()
        onNodeWithText("Witch Hat Atelier").assertExists()
        onNodeWithText("Source 142 · 18 chapters").assertExists()
        onNodeWithText("4 unread").assertExists()
    }

    @Test
    fun `clicking manga reports its exact database id`() = runComposeUiTest {
        var selected: Long? = null
        setLibraryContent(
            state = LibraryUiState(loading = false, items = listOf(manga(73, "Selected"))),
            onMangaSelected = { selected = it },
        )

        onNodeWithTag("library-item-73").performClick()

        selected shouldBe 73L
    }

    @Test
    fun `comfortable card uses readable cover led desktop geometry`() = runComposeUiTest {
        val title = "A deliberately long desktop manga title"
        setLibraryContent(
            state = LibraryUiState(loading = false, items = listOf(manga(42, title, chapters = 18, unread = 4))),
            rootWidth = 520.dp,
        )

        val cardBounds = onNodeWithTag("library-item-42").fetchSemanticsNode().boundsInRoot
        val titleBounds = onNodeWithText(title).fetchSemanticsNode().boundsInRoot
        check(cardBounds.height > cardBounds.width) { "Expected portrait card, got $cardBounds" }
        check(titleBounds.width > 120f) { "Expected readable title width, got $titleBounds" }
    }

    @Test
    fun `library controls stay inside a narrow desktop window`() = runComposeUiTest {
        setLibraryContent(
            state = LibraryUiState(loading = false, items = listOf(manga(42, "Narrow window"))),
            rootWidth = 480.dp,
        )

        val rootBounds = onNodeWithTag("library-screen").fetchSemanticsNode().boundsInRoot
        listOf(
            "library-overflow",
            "library-display-options",
            "library-filter-sort-button",
            "library-manage-categories-button",
            "library-search",
        ).forEach { tag ->
            val bounds = onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
            assertTrue(bounds.left >= rootBounds.left, "$tag starts outside $rootBounds: $bounds")
            assertTrue(bounds.right <= rootBounds.right, "$tag ends outside $rootBounds: $bounds")
        }
        onNodeWithTag("library-overflow").performClick()
        listOf(
            "display-mode-ComfortableGrid",
            "display-mode-CompactGrid",
            "display-mode-CoverOnly",
            "display-mode-List",
        ).forEach { tag ->
            onNodeWithTag(tag).assertExists()
        }
    }

    @Test
    fun `display modes live inside overflow menu and invoke callback`() = runComposeUiTest {
        var mode: LibraryDisplayMode? = null
        setContent {
            MaterialTheme {
                Box(modifier = Modifier.requiredSize(1000.dp, 800.dp)) {
                    LibraryScreen(
                        state = LibraryUiState(loading = false, items = listOf(manga(42, "Overflow Modes"))),
                        onQueryChange = {},
                        onMangaSelected = {},
                        onImportBackup = {},
                        onImportLocal = {},
                        onDisplayModeChange = { mode = it },
                    )
                }
            }
        }

        onNodeWithTag("display-mode-List").assertDoesNotExist()
        onNodeWithTag("library-overflow").performClick()
        onNodeWithTag("display-mode-List").performClick()
        mode shouldBe LibraryDisplayMode.List
    }

    @Test
    fun `empty database offers both import actions`() = runComposeUiTest {
        var backupClicks = 0
        var localClicks = 0
        setLibraryContent(
            state = LibraryUiState(loading = false),
            onImportBackup = { backupClicks++ },
            onImportLocal = { localClicks++ },
        )

        onNodeWithText("Your library is empty").assertExists()
        onNodeWithTag("library-import-backup").performClick()
        onNodeWithTag("library-import-local").performClick()
        backupClicks shouldBe 1
        localClicks shouldBe 1
    }

    @Test
    fun `empty database shows start action cards wired to import restore and pairing`() = runComposeUiTest {
        var backupClicks = 0
        var localClicks = 0
        var pairClicks = 0
        setContent {
            MaterialTheme {
                Box(modifier = Modifier.requiredSize(1000.dp, 900.dp)) {
                    LibraryScreen(
                        state = LibraryUiState(loading = false),
                        onQueryChange = {},
                        onMangaSelected = {},
                        onImportBackup = { backupClicks++ },
                        onImportLocal = { localClicks++ },
                        onPairPhoneSync = { pairClicks++ },
                    )
                }
            }
        }

        onNodeWithTag("library-empty-start-actions").assertExists()
        onNodeWithTag("library-empty-start-import-local").performClick()
        onNodeWithTag("library-empty-start-restore-backup").performClick()
        onNodeWithTag("library-empty-start-pair-phone").performClick()
        localClicks shouldBe 1
        backupClicks shouldBe 1
        pairClicks shouldBe 1
    }

    @Test
    fun `empty database hides pairing card when the host cannot open sync settings`() = runComposeUiTest {
        setLibraryContent(LibraryUiState(loading = false))

        onNodeWithTag("library-empty-start-import-local").assertExists()
        onNodeWithTag("library-empty-start-pair-phone").assertDoesNotExist()
    }

    @Test
    fun `filtered empty library does not show first-run start actions`() = runComposeUiTest {
        setLibraryContent(LibraryUiState(loading = false, query = "missing"))

        onNodeWithTag("library-empty-start-actions").assertDoesNotExist()
    }

    @Test
    fun `empty search result is distinct from an empty database`() = runComposeUiTest {
        setLibraryContent(LibraryUiState(loading = false, query = "missing"))

        onNodeWithText("No manga match “missing”").assertExists()
    }

    @Test
    fun `error message and retry action are visible`() = runComposeUiTest {
        var retries = 0
        setLibraryContent(
            state = LibraryUiState(loading = false, errorMessage = "database unavailable"),
            onRetry = { retries++ },
        )

        onNodeWithTag("library-error").assertTextContains("database unavailable")
        onNodeWithTag("library-retry").performClick()
        retries shouldBe 1
    }

    @Test
    fun `display options dialog hosts grid slider and badge toggles`() = runComposeUiTest {
        var gridSize: Float? = null
        var unreadBadge: Boolean? = null
        var downloadedBadge: Boolean? = null
        setContent {
            MaterialTheme {
                Box(modifier = Modifier.requiredSize(1000.dp, 800.dp)) {
                    LibraryScreen(
                        state = LibraryUiState(loading = false, items = listOf(manga(42, "Options"))),
                        onQueryChange = {},
                        onMangaSelected = {},
                        onImportBackup = {},
                        onImportLocal = {},
                        onGridSizeChange = { gridSize = it },
                        onUnreadBadgeChange = { unreadBadge = it },
                        onDownloadedBadgeChange = { downloadedBadge = it },
                    )
                }
            }
        }

        onNodeWithTag("library-grid-slider").assertDoesNotExist()
        onNodeWithTag("library-display-options").performClick()
        onNodeWithTag("library-display-options-dialog").assertExists()
        onNodeWithTag("library-grid-slider").assertExists()
        onNodeWithTag("library-badge-unread").assertIsOn()
        onNodeWithTag("library-badge-downloaded").assertIsOn()

        onNodeWithTag("library-badge-unread").performClick()
        unreadBadge shouldBe false
        onNodeWithTag("library-badge-downloaded").performClick()
        downloadedBadge shouldBe false
        onNodeWithTag("library-display-options-close").performClick()
        onNodeWithTag("library-display-options-dialog").assertDoesNotExist()
    }

    @Test
    fun `downloaded badge follows display options and repository counts`() = runComposeUiTest {
        val state = mutableStateOf(
            LibraryUiState(
                loading = false,
                items = listOf(manga(42, "Downloaded title", downloaded = 3)),
                showDownloadedBadge = true,
            ),
        )
        setContent {
            MaterialTheme {
                Box(modifier = Modifier.requiredSize(1000.dp, 800.dp)) {
                    LibraryScreen(
                        state = state.value,
                        onQueryChange = {},
                        onMangaSelected = {},
                        onImportBackup = {},
                        onImportLocal = {},
                    )
                }
            }
        }

        onNodeWithTag("library-item-downloaded-42", true).assertExists()

        state.value = state.value.copy(showDownloadedBadge = false)

        onNodeWithTag("library-item-downloaded-42", true).assertDoesNotExist()
    }

    @Test
    fun `unread badge follows display option`() = runComposeUiTest {
        val state = mutableStateOf(
            LibraryUiState(
                loading = false,
                items = listOf(manga(42, "Unread title", unread = 4)),
                showUnreadBadge = false,
            ),
        )
        setContent {
            MaterialTheme {
                Box(modifier = Modifier.requiredSize(1000.dp, 800.dp)) {
                    LibraryScreen(
                        state = state.value,
                        onQueryChange = {},
                        onMangaSelected = {},
                        onImportBackup = {},
                        onImportLocal = {},
                    )
                }
            }
        }

        onNodeWithText("4 unread").assertDoesNotExist()

        state.value = state.value.copy(showUnreadBadge = true)

        onNodeWithText("4 unread").assertExists()
    }

    private fun androidx.compose.ui.test.ComposeUiTest.setLibraryContent(
        state: LibraryUiState,
        onMangaSelected: (Long) -> Unit = {},
        onImportBackup: () -> Unit = {},
        onImportLocal: () -> Unit = {},
        onRetry: () -> Unit = {},
        rootWidth: Dp = 1000.dp,
    ) {
        setContent {
            MaterialTheme {
                Box(modifier = Modifier.requiredSize(rootWidth, 800.dp)) {
                    LibraryScreen(
                        state = state,
                        onQueryChange = {},
                        onMangaSelected = onMangaSelected,
                        onImportBackup = onImportBackup,
                        onImportLocal = onImportLocal,
                        onRetry = onRetry,
                    )
                }
            }
        }
    }

    private fun manga(
        id: Long,
        title: String,
        chapters: Long = 1,
        unread: Long = 0,
        downloaded: Long = 0,
    ) = LibraryManga(
        id = id,
        sourceId = id + 100,
        url = "/$id",
        title = title,
        thumbnailUrl = null,
        chapterCount = chapters,
        unreadCount = unread,
        downloadedCount = downloaded,
    )
}
