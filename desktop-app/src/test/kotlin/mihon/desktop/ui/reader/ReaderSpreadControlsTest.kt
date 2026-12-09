package mihon.desktop.ui.reader

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import io.kotest.matchers.shouldBe
import mihon.desktop.i18n.EnglishStrings
import mihon.desktop.reader.DesktopReaderSettings
import mihon.desktop.ui.settings.ReaderSettingsPane
import mihon.desktop.ui.settings.SettingsPresenter
import mihon.reader.model.PageDescriptor
import mihon.reader.model.PageId
import mihon.reader.model.ReadingMode
import mihon.reader.model.TemporarySpread
import mihon.reader.session.ReaderState
import org.junit.jupiter.api.Test

@OptIn(ExperimentalTestApi::class)
class ReaderSpreadControlsTest {

    @Test
    fun `dual mode chrome exposes spread shift button and invokes callback`() = runComposeUiTest {
        var shifts = 0
        val state = sampleState(ReadingMode.DUAL_LTR)
        setContent {
            ReaderChrome(
                state = state,
                title = "Manga",
                chapterTitle = "Ch. 1",
                settings = DesktopReaderSettings(mode = ReadingMode.DUAL_LTR),
                visible = true,
                canRetry = false,
                debugEnabled = false,
                onBack = {},
                onMode = {},
                onScale = {},
                onCoverOffset = {},
                onZoom = {},
                onRetry = {},
                onFullscreen = {},
                onOpenSettings = {},
                onToggleSpreadShift = { shifts++ },
            )
        }

        onNodeWithTag("reader-spread-shift-toggle").assertIsDisplayed().performClick()
        onNodeWithTag("reader-temp-spread-toggle").assertDoesNotExist()
        shifts shouldBe 1
    }

    @Test
    fun `single mode chrome exposes temporary spread toggle and swap button when active`() = runComposeUiTest {
        var toggles = 0
        var swaps = 0
        val activeState = sampleState(ReadingMode.SINGLE_RTL, selected = 2)
            .copy(temporarySpread = TemporarySpread(2, 3))
        setContent {
            ReaderChrome(
                state = activeState,
                title = "Manga",
                chapterTitle = "Ch. 1",
                settings = DesktopReaderSettings(mode = ReadingMode.SINGLE_RTL),
                visible = true,
                canRetry = false,
                debugEnabled = false,
                onBack = {},
                onMode = {},
                onScale = {},
                onCoverOffset = {},
                onZoom = {},
                onRetry = {},
                onFullscreen = {},
                onOpenSettings = {},
                onToggleSpreadShift = { swaps++ },
                onToggleTemporarySpread = { toggles++ },
            )
        }

        onNodeWithTag("reader-temp-spread-toggle").assertIsDisplayed().performClick()
        onNodeWithTag("reader-temp-spread-swap").assertIsDisplayed().performClick()
        toggles shouldBe 1
        swaps shouldBe 1
    }

    @Test
    fun `page actions dialog renders contextual spread entries when provided`() = runComposeUiTest {
        var toggled = 0
        var shifted = 0
        setContent {
            ReaderPageActionsDialog(
                onDismissRequest = {},
                onSave = {},
                onCopy = {},
                onShare = {},
                onSetAsCover = {},
                onOpenInBrowser = {},
                spreadToggleLabel = "Combine spread",
                onSpreadToggle = { toggled++ },
                spreadShiftLabel = "Swap paired page",
                onSpreadShift = { shifted++ },
            )
        }

        onNodeWithTag("reader-page-action-temp-spread").assertIsDisplayed().performClick()
        onNodeWithTag("reader-page-action-spread-shift").assertIsDisplayed().performClick()
        toggled shouldBe 1
        shifted shouldBe 1
    }

    @Test
    fun `global reader settings pane includes dual modes and accurate cover offset label`() = runComposeUiTest {
        val tempDir = java.nio.file.Files.createTempDirectory("reader-settings-pane-test")
        try {
            val prefs = mihon.desktop.preferences.DesktopPreferenceStore(tempDir.resolve("prefs.properties"))
            val readerStore = mihon.desktop.reader.DesktopReaderSettingsStore(prefs)
            val presenter = SettingsPresenter(prefs, readerStore)
            setContent {
                ReaderSettingsPane(presenter)
            }

            onNodeWithTag("settings-reading-mode-DUAL_LTR").assertIsDisplayed().performClick()
            onNodeWithTag("settings-reading-mode-DUAL_RTL").assertIsDisplayed()
            onNodeWithText(EnglishStrings.readerReserveCover).assertIsDisplayed()
            onNodeWithTag("reader-reserve-cover").assertIsDisplayed().performClick()

            presenter.readerSettings.value.mode shouldBe ReadingMode.DUAL_LTR
            presenter.readerSettings.value.coverOffset shouldBe true
        } finally {
            tempDir.toFile().deleteRecursively()
        }
    }

    private fun sampleState(mode: ReadingMode, selected: Int = 0): ReaderState = ReaderState.ready(
        chapterId = 1L,
        pages = List(6) { PageDescriptor(PageId("1", "page-$it.png"), 600, 900) },
        selectedIndex = selected,
    ).copy(mode = mode)
}
