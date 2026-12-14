
package mihon.desktop.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import io.kotest.matchers.shouldBe
import mihon.desktop.history.DesktopHistoryGroup
import mihon.desktop.library.model.HistoryWithDetails
import mihon.desktop.navigation.DesktopDestination
import org.junit.jupiter.api.Test
import kotlin.math.abs

@OptIn(ExperimentalTestApi::class)
class DesktopShellPageOverlapTest {
    private val groups = listOf(
        DesktopHistoryGroup(
            title = "Today",
            items = (1..6).map {
                HistoryWithDetails(
                    chapterId = it.toLong(), mangaId = it.toLong(), mangaTitle = "Manga " + it,
                    mangaThumbnailUrl = null, mangaSourceId = 1L, chapterName = "Chapter " + it,
                    chapterNumber = it.toDouble(), lastPageRead = 5L, read = false,
                    lastRead = System.currentTimeMillis(), readDuration = 120000L,
                )
            },
        ),
    )

    @Test
    fun `switching History to Updates does not leave History showing through mid transition`() = runComposeUiTest {
        var selected by mutableStateOf(DesktopDestination.History)
        setContent {
            Box(Modifier.requiredSize(1200.dp, 800.dp)) {
                DesktopShell(
                    DesktopShellState(selected = selected, railSection = selected, historyGroups = groups),
                    DesktopShellActions(onDestinationSelected = { selected = it }),
                )
            }
        }
        waitForIdle()
        val row = onNodeWithTag("history-item-1").fetchSemanticsNode().boundsInRoot
        val x = (row.right - 60f).toInt()
        val y = ((row.top + row.bottom) / 2f).toInt()
        val beforeImage = onRoot().captureToImage().toPixelMap()
        val before = beforeImage[x, y]
        // Reference: the page background at the bottom-right corner of the window.
        val background = beforeImage[beforeImage.width - 8, beforeImage.height - 8]

        mainClock.autoAdvance = false
        selected = DesktopDestination.Updates
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeBy(80)
        val mid = onRoot().captureToImage().toPixelMap()[x, y]
        println("OVERLAP history row before=$before mid=$mid at $x,$y")
        // The History row colour differs from the page background; mid-transition it must be gone.
        fun dist(a: androidx.compose.ui.graphics.Color, b: androidx.compose.ui.graphics.Color) =
            maxOf(abs(a.red - b.red), abs(a.green - b.green), abs(a.blue - b.blue))
        // The sampled History pixel must differ from the background, otherwise the check proves nothing.
        (dist(before, background) > 0.015f) shouldBe true
        (dist(mid, background) < 0.01f) shouldBe true
        mainClock.autoAdvance = true
    }
}
