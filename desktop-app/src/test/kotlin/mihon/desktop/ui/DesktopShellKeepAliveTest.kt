package mihon.desktop.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import io.kotest.matchers.shouldBe
import mihon.desktop.navigation.DesktopDestination
import mihon.desktop.ui.common.placed
import org.junit.jupiter.api.Test

@OptIn(ExperimentalTestApi::class)
class DesktopShellKeepAliveTest {
    @Test
    fun `returning to the library from the rail reuses the same library tree`() = runComposeUiTest {
        var selected by mutableStateOf(DesktopDestination.Library)
        setContent {
            Box(Modifier.requiredSize(1400.dp, 800.dp)) { TestDesktopShell(selected = selected) }
        }
        val libraryNode = onNodeWithTag("library-screen").fetchSemanticsNode().id
        selected = DesktopDestination.History
        waitForIdle()
        placed("library-screen") shouldBe false
        selected = DesktopDestination.Library
        waitForIdle()
        placed("library-screen") shouldBe true
        onNodeWithTag("library-screen").fetchSemanticsNode().id shouldBe libraryNode
    }

    @Test
    fun `only the active page is placed and settings and about share one page`() = runComposeUiTest {
        var selected by mutableStateOf(DesktopDestination.Browse)
        setContent {
            Box(Modifier.requiredSize(1400.dp, 800.dp)) { TestDesktopShell(selected = selected) }
        }
        fun placedHeadlines() = onAllNodesWithTag(DESKTOP_MAIN_HEADLINE_TEST_TAG, useUnmergedTree = true)
            .fetchSemanticsNodes().filter { it.layoutInfo.isPlaced }
        placedHeadlines().size shouldBe 1
        selected = DesktopDestination.Settings
        waitForIdle()
        placedHeadlines().size shouldBe 1
        selected = DesktopDestination.About
        waitForIdle()
        placedHeadlines().size shouldBe 1
        selected = DesktopDestination.Library
        waitForIdle()
        placedHeadlines().size shouldBe 0
        shellPageKey(DesktopDestination.About) shouldBe DesktopDestination.Settings
    }

    @Test
    fun `closing a full page detail shows the same library grid`() = runComposeUiTest {
        var standalone by mutableStateOf(false)
        setContent {
            Box(Modifier.requiredSize(1400.dp, 800.dp)) { TestDesktopShell(standaloneMangaDetails = standalone) }
        }
        val gridNode = onNodeWithTag("library-grid-pane").fetchSemanticsNode().id
        standalone = true
        waitForIdle()
        placed("library-grid-pane") shouldBe false
        standalone = false
        waitForIdle()
        placed("library-grid-pane") shouldBe true
        onNodeWithTag("library-grid-pane").fetchSemanticsNode().id shouldBe gridNode
    }
}
