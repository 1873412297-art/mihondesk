package mihon.desktop.ui.library

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import io.kotest.matchers.shouldBe
import mihon.desktop.library.model.LibraryManga
import mihon.desktop.ui.MihonDesktopTheme
import org.junit.jupiter.api.Test

@OptIn(ExperimentalTestApi::class)
class LibraryContinueReadingStripTest {

    private fun manga(id: Long, title: String, lastRead: Long) = LibraryManga(
        id = id,
        sourceId = 1L,
        url = "/$id",
        title = title,
        thumbnailUrl = null,
        chapterCount = 10L,
        unreadCount = 3L,
        lastRead = lastRead,
    )

    @Test
    fun `shows recently read manga and triggers quick resume or details`() = runComposeUiTest {
        var resumedId: Long? = null
        var openedId: Long? = null
        val items = listOf(
            manga(1L, "Older Read", lastRead = 100L),
            manga(2L, "Latest Read", lastRead = 500L),
            manga(3L, "Never Read", lastRead = 0L),
        )

        setContent {
            MihonDesktopTheme {
                Box(Modifier.requiredSize(960.dp, 640.dp)) {
                    LibraryScreen(
                        state = LibraryUiState(loading = false, items = items),
                        onQueryChange = {},
                        onMangaSelected = { openedId = it },
                        onImportBackup = {},
                        onImportLocal = {},
                        onContinueReading = { resumedId = it },
                    )
                }
            }
        }

        onNodeWithTag("library-resume-strip").assertExists()
        onNodeWithTag("library-resume-card-2").assertExists()
        onNodeWithTag("library-resume-card-1").assertExists()
        onNodeWithTag("library-resume-card-3").assertDoesNotExist()

        onNodeWithTag("library-quick-resume-2").performClick()
        resumedId shouldBe 2L

        onNodeWithTag("library-resume-card-1").performClick()
        openedId shouldBe 1L

        onNodeWithTag("library-resume-strip-toggle").performClick()
        waitForIdle()
        onNodeWithTag("library-resume-card-2").assertDoesNotExist()
    }

    @Test
    fun `collapsed continue reading stays collapsed after the library screen is recreated`() = runComposeUiTest {
        val collapse = ContinueReadingCollapse()
        val items = listOf(manga(2L, "Latest Read", lastRead = 500L))

        setContent {
            CompositionLocalProvider(LocalContinueReadingCollapse provides collapse) {
                MihonDesktopTheme {
                    Box(Modifier.requiredSize(960.dp, 640.dp)) {
                        LibraryScreen(
                            state = LibraryUiState(loading = false, items = items),
                            onQueryChange = {},
                            onMangaSelected = {},
                            onImportBackup = {},
                            onImportLocal = {},
                            onContinueReading = {},
                        )
                    }
                }
            }
        }

        onNodeWithTag("library-resume-card-2").assertExists()
        onNodeWithTag("library-resume-strip-toggle").performClick()
        waitForIdle()
        onNodeWithTag("library-resume-card-2").assertDoesNotExist()
        collapse.collapsed.value shouldBe true

        setContent {
            CompositionLocalProvider(LocalContinueReadingCollapse provides collapse) {
                MihonDesktopTheme {
                    Box(Modifier.requiredSize(960.dp, 640.dp)) {
                        LibraryScreen(
                            state = LibraryUiState(loading = false, items = items),
                            onQueryChange = {},
                            onMangaSelected = {},
                            onImportBackup = {},
                            onImportLocal = {},
                            onContinueReading = {},
                        )
                    }
                }
            }
        }

        waitForIdle()
        onNodeWithTag("library-resume-strip").assertExists()
        onNodeWithTag("library-resume-card-2").assertDoesNotExist()
        collapse.collapsed.value shouldBe true
    }

    @Test
    fun `hides quick resume strip when searching`() = runComposeUiTest {
        val items = listOf(manga(2L, "Latest Read", lastRead = 500L))

        setContent {
            MihonDesktopTheme {
                Box(Modifier.requiredSize(960.dp, 640.dp)) {
                    LibraryScreen(
                        state = LibraryUiState(loading = false, items = items, query = "Latest"),
                        onQueryChange = {},
                        onMangaSelected = {},
                        onImportBackup = {},
                        onImportLocal = {},
                        onContinueReading = {},
                    )
                }
            }
        }

        onNodeWithTag("library-resume-strip").assertDoesNotExist()
        onNodeWithText("Latest Read").assertExists()
    }

    @Test
    fun `wide desktop expands quick resume cards and shows carousel scroll controls`() = runDesktopComposeUiTest(
        width = 1600,
        height = 900,
    ) {
        val items = (1L..6L).map { id ->
            manga(id = id, title = "Recent Manga With A Longer Title $id", lastRead = id * 100L)
        }

        setContent {
            MihonDesktopTheme {
                Box(Modifier.fillMaxSize()) {
                    LibraryScreen(
                        state = LibraryUiState(loading = false, items = items),
                        onQueryChange = {},
                        onMangaSelected = {},
                        onImportBackup = {},
                        onImportLocal = {},
                        onContinueReading = {},
                    )
                }
            }
        }

        val cardBounds = onNodeWithTag("library-resume-card-6").getBoundsInRoot()
        ((cardBounds.right - cardBounds.left) >= 320.dp) shouldBe true
        ((cardBounds.bottom - cardBounds.top) >= 128.dp) shouldBe true

        onNodeWithTag("library-resume-scroll-next").assertExists()
        onNodeWithTag("library-resume-scroll-next").performClick()
        waitForIdle()
        onNodeWithTag("library-resume-scroll-prev").assertExists()
    }
}
