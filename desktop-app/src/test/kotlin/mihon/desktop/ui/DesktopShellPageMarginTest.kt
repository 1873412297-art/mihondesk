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
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import io.kotest.matchers.floats.shouldBeLessThan
import mihon.desktop.navigation.DesktopDestination
import mihon.desktop.ui.common.PAGE_HEADER_TITLE_TEST_TAG
import org.junit.jupiter.api.Test
import kotlin.math.abs

@OptIn(ExperimentalTestApi::class)
class DesktopShellPageMarginTest {
    @Test
    fun topLevelPageTitlesAlignOnTheSameLeftEdge() = runComposeUiTest {
        var selected by mutableStateOf(DesktopDestination.History)
        setContent {
            Box(modifier = Modifier.requiredSize(1200.dp, 800.dp)) {
                TestDesktopShell(selected = selected, onDestinationSelected = { selected = it })
            }
        }
        waitForIdle()

        fun titleLefts(): List<Float> =
            onAllNodesWithTag(PAGE_HEADER_TITLE_TEST_TAG, useUnmergedTree = true)
                .fetchSemanticsNodes()
                .map { it.boundsInRoot.left }

        val baseline = titleLefts().also { require(it.isNotEmpty()) }.first()
        titleLefts().forEach { abs(it - baseline).shouldBeLessThan(0.5f) }

        onNodeWithTag("rail-item-downloads").performClick()
        waitForIdle()
        titleLefts().forEach { abs(it - baseline).shouldBeLessThan(0.5f) }

        selected = DesktopDestination.Stats
        waitForIdle()
        titleLefts().forEach { abs(it - baseline).shouldBeLessThan(0.5f) }
    }
}
