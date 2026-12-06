package mihon.desktop.ui.reader

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import io.kotest.matchers.shouldBe
import mihon.desktop.i18n.EnglishStrings
import mihon.desktop.reader.DesktopReaderSettings
import mihon.desktop.ui.MihonDesktopTheme
import org.junit.jupiter.api.Test

@OptIn(ExperimentalTestApi::class)
class ReaderPageJumpAndAmbientProgressTest {

    @Test
    fun `clicking current page opens quick page jump dialog and navigates via input or preset`() = runComposeUiTest {
        var selectedPageIndex: Int? = null
        setContent {
            MihonDesktopTheme {
                Box(Modifier.requiredSize(960.dp, 640.dp)) {
                    ReaderChapterNavigator(
                        currentPage = 1,
                        totalPages = 20,
                        isRtl = false,
                        onPageSelected = { selectedPageIndex = it },
                        onPreviousChapter = {},
                        onNextChapter = {},
                        hasPreviousChapter = false,
                        hasNextChapter = false,
                    )
                }
            }
        }

        onNodeWithTag("reader-page-jump-dialog").assertDoesNotExist()
        onNodeWithTag("reader-current-page", useUnmergedTree = true).performClick()
        waitForIdle()

        onNodeWithTag("reader-page-jump-dialog").assertIsDisplayed()
        onNodeWithTag("reader-page-jump-input").performTextReplacement("12")
        onNodeWithTag("reader-page-jump-confirm").performClick()
        waitForIdle()
        selectedPageIndex shouldBe 11
        onNodeWithTag("reader-page-jump-dialog").assertDoesNotExist()

        // Re-open and jump using preset pill
        onNodeWithTag("reader-current-page", useUnmergedTree = true).performClick()
        waitForIdle()
        onNodeWithTag("reader-page-jump-preset-20").performClick()
        waitForIdle()
        selectedPageIndex shouldBe 19
    }

    @Test
    fun `ambient progress bar is shown only when chrome is hidden and multiple pages exist`() = runComposeUiTest {
        val state = testReaderState(pageCount = 10, selectedIndex = 4)
        setContent {
            MihonDesktopTheme {
                Box(Modifier.requiredSize(800.dp, 600.dp)) {
                    ReaderHudLayer(
                        state = state,
                        settings = DesktopReaderSettings(),
                        strings = EnglishStrings,
                        chromeVisible = false,
                        ready = true,
                        showSettings = false,
                        onSettingsChange = {},
                        onDismissSettings = {},
                        pageActionMessage = null,
                        onDismissPageActionMessage = {},
                        pageIndicatorIndex = null,
                        pageIndicatorAlpha = { 0f },
                        zoomHudVisible = false,
                        autoScrolling = false,
                        autoScrollHudTick = 0,
                        isPageFlashing = false,
                    )
                }
            }
        }

        onNodeWithTag("reader-ambient-progress").assertIsDisplayed()
    }
}
