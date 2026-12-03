package mihon.desktop.ui.reader

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import io.kotest.matchers.floats.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import mihon.desktop.reader.ReaderPageTransition
import mihon.reader.layout.DualPageSplit
import mihon.reader.model.PageDescriptor
import mihon.reader.model.PageId
import mihon.reader.model.ReadingMode
import mihon.reader.model.ScaleMode
import mihon.reader.session.ReaderState
import org.junit.jupiter.api.Test
import kotlin.math.abs

@OptIn(ExperimentalTestApi::class)
class PagedReaderTransitionTest {

    @Test
    fun `calculateSlideDirection normalizes forward and backward in LTR`() {
        // LTR forward
        calculateSlideDirection(fromIndex = 0, toIndex = 1, isRtl = false) shouldBe 1f
        // LTR backward
        calculateSlideDirection(fromIndex = 1, toIndex = 0, isRtl = false) shouldBe -1f
        // LTR same index defaults forward
        calculateSlideDirection(fromIndex = 1, toIndex = 1, isRtl = false) shouldBe 1f
    }

    @Test
    fun `calculateSlideDirection reverses slide direction in RTL`() {
        // RTL forward must reverse LTR (+1f -> -1f)
        calculateSlideDirection(fromIndex = 0, toIndex = 1, isRtl = true) shouldBe -1f
        // RTL backward must reverse LTR (-1f -> +1f)
        calculateSlideDirection(fromIndex = 1, toIndex = 0, isRtl = true) shouldBe 1f
        // RTL same index defaults forward reversed
        calculateSlideDirection(fromIndex = 1, toIndex = 1, isRtl = true) shouldBe -1f
    }

    @Test
    fun `paged reader with NONE transition renders immediately without transition container`() = runComposeUiTest {
        var state by mutableStateOf(testReaderState(pageCount = 3, selectedIndex = 0))

        setContent {
            MaterialTheme {
                Box(Modifier.requiredSize(800.dp, 600.dp)) {
                    PagedReader(
                        state = state,
                        viewportWidth = 800.dp,
                        onAction = {},
                        pageContent = { _, index, modifier ->
                            DefaultTestPage(index, modifier)
                        },
                        pageTransition = ReaderPageTransition.NONE,
                    )
                }
            }
        }

        onNodeWithTag("reader-page-0").assertIsDisplayed()
        onAllNodesWithTag("reader-paged-transition-container").assertCountEquals(0)

        state = state.copy(selectedIndex = 1)
        waitForIdle()

        onNodeWithTag("reader-page-1").assertIsDisplayed()
        onAllNodesWithTag("reader-paged-transition-container").assertCountEquals(0)
    }

    @Test
    fun `paged reader with FADE transition animates between pages and settles`() = runComposeUiTest {
        var state by mutableStateOf(testReaderState(pageCount = 3, selectedIndex = 0))

        setContent {
            MaterialTheme {
                Box(Modifier.requiredSize(800.dp, 600.dp)) {
                    PagedReader(
                        state = state,
                        viewportWidth = 800.dp,
                        onAction = {},
                        pageContent = { _, index, modifier ->
                            DefaultTestPage(index, modifier)
                        },
                        pageTransition = ReaderPageTransition.FADE,
                    )
                }
            }
        }

        onNodeWithTag("reader-page-0").assertIsDisplayed()

        state = state.copy(selectedIndex = 1)
        waitForIdle()

        // After settling, page 1 is displayed and transition container is cleared
        onNodeWithTag("reader-page-1").assertIsDisplayed()
        onAllNodesWithTag("reader-paged-transition-container").assertCountEquals(0)
    }

    @Test
    fun `paged reader with SLIDE transition in LTR and RTL settles cleanly`() = runComposeUiTest {
        var state by mutableStateOf(testReaderState(pageCount = 3, selectedIndex = 0, mode = ReadingMode.SINGLE_RTL))

        setContent {
            MaterialTheme {
                Box(Modifier.requiredSize(800.dp, 600.dp)) {
                    PagedReader(
                        state = state,
                        viewportWidth = 800.dp,
                        onAction = {},
                        pageContent = { _, index, modifier ->
                            DefaultTestPage(index, modifier)
                        },
                        pageTransition = ReaderPageTransition.SLIDE,
                    )
                }
            }
        }

        onNodeWithTag("reader-page-0").assertIsDisplayed()

        // Navigate forward in RTL
        state = state.copy(selectedIndex = 1)
        waitForIdle()

        onNodeWithTag("reader-page-1").assertIsDisplayed()
        onAllNodesWithTag("reader-paged-transition-container").assertCountEquals(0)
    }

    @Test
    fun `rapid page changes retarget and settle cleanly to final target`() = runComposeUiTest {
        var state by mutableStateOf(testReaderState(pageCount = 5, selectedIndex = 0))

        setContent {
            MaterialTheme {
                Box(Modifier.requiredSize(800.dp, 600.dp)) {
                    PagedReader(
                        state = state,
                        viewportWidth = 800.dp,
                        onAction = {},
                        pageContent = { _, index, modifier ->
                            DefaultTestPage(index, modifier)
                        },
                        pageTransition = ReaderPageTransition.SLIDE,
                    )
                }
            }
        }

        onNodeWithTag("reader-page-0").assertIsDisplayed()

        // Rapid forward navigation: 0 -> 1 -> 2
        state = state.copy(selectedIndex = 1)
        state = state.copy(selectedIndex = 2)
        waitForIdle()

        onNodeWithTag("reader-page-2").assertIsDisplayed()

        // Rapid reversal: 2 -> 1 -> 0
        state = state.copy(selectedIndex = 1)
        state = state.copy(selectedIndex = 0)
        waitForIdle()

        onNodeWithTag("reader-page-0").assertIsDisplayed()
    }

    @Test
    fun `SLIDE transition starts synchronously on first frame without 1-frame flicker`() = runComposeUiTest {
        var state by mutableStateOf(testReaderState(pageCount = 3, selectedIndex = 0))
        mainClock.autoAdvance = false

        setContent {
            MaterialTheme {
                Box(Modifier.requiredSize(800.dp, 600.dp)) {
                    PagedReader(
                        state = state,
                        viewportWidth = 800.dp,
                        onAction = {},
                        pageContent = { _, index, modifier ->
                            DefaultTestPage(index, modifier)
                        },
                        pageTransition = ReaderPageTransition.SLIDE,
                    )
                }
            }
        }

        mainClock.advanceTimeByFrame()
        onAllNodesWithTag("reader-paged-transition-container").assertCountEquals(0)

        state = state.copy(selectedIndex = 1)
        mainClock.advanceTimeByFrame()

        // Immediately on the very first frame after spread change, transition container and both spreads exist
        onNodeWithTag("reader-paged-transition-container").assertIsDisplayed()
        onNodeWithTag("reader-transition-outgoing").assertIsDisplayed()
        onNodeWithTag("reader-transition-incoming").assertIsDisplayed()

        mainClock.autoAdvance = true
        waitForIdle()

        onNodeWithTag("reader-page-1").assertIsDisplayed()
        onAllNodesWithTag("reader-paged-transition-container").assertCountEquals(0)
    }

    @Test
    fun `FADE transition animates in draw phase with zero recompositions per frame`() = runComposeUiTest {
        var state by mutableStateOf(testReaderState(pageCount = 3, selectedIndex = 0))
        val compositionCounts = mutableMapOf<Int, Int>()
        mainClock.autoAdvance = false

        setContent {
            MaterialTheme {
                Box(Modifier.requiredSize(800.dp, 600.dp)) {
                    PagedReader(
                        state = state,
                        viewportWidth = 800.dp,
                        onAction = {},
                        pageContent = { _, index, modifier ->
                            compositionCounts[index] = (compositionCounts[index] ?: 0) + 1
                            DefaultTestPage(index, modifier)
                        },
                        pageTransition = ReaderPageTransition.FADE,
                    )
                }
            }
        }

        mainClock.advanceTimeByFrame()
        state = state.copy(selectedIndex = 1)
        mainClock.advanceTimeByFrame()

        onNodeWithTag("reader-paged-transition-container").assertIsDisplayed()
        val countAfterStartPage0 = compositionCounts[0] ?: 0
        val countAfterStartPage1 = compositionCounts[1] ?: 0

        // Step through 10 animation frames (~160ms); pageContent must not recompose per frame
        repeat(10) {
            mainClock.advanceTimeByFrame()
        }

        (compositionCounts[0] ?: 0) shouldBe countAfterStartPage0
        (compositionCounts[1] ?: 0) shouldBe countAfterStartPage1

        mainClock.autoAdvance = true
        waitForIdle()
        onNodeWithTag("reader-page-1").assertIsDisplayed()
        onAllNodesWithTag("reader-paged-transition-container").assertCountEquals(0)
    }

    @Test
    fun `incoming spread stays mounted continuously across transition settle without dispose`() = runComposeUiTest {
        var state by mutableStateOf(testReaderState(pageCount = 3, selectedIndex = 0))
        val disposedPages = mutableListOf<Int>()
        mainClock.autoAdvance = false

        setContent {
            MaterialTheme {
                Box(Modifier.requiredSize(800.dp, 600.dp)) {
                    PagedReader(
                        state = state,
                        viewportWidth = 800.dp,
                        onAction = {},
                        pageContent = { _, index, modifier ->
                            DisposableEffect(index) {
                                onDispose { disposedPages += index }
                            }
                            DefaultTestPage(index, modifier)
                        },
                        pageTransition = ReaderPageTransition.FADE,
                    )
                }
            }
        }

        mainClock.advanceTimeByFrame()
        state = state.copy(selectedIndex = 1)
        mainClock.advanceTimeByFrame()
        onNodeWithTag("reader-paged-transition-container").assertIsDisplayed()

        mainClock.autoAdvance = true
        waitForIdle()

        onNodeWithTag("reader-page-1").assertIsDisplayed()
        disposedPages shouldBe listOf(0)
    }

    @Test
    fun `split page halves have distinct slot keys and transition cleanly`() = runComposeUiTest {
        val widePage = PageDescriptor(PageId("7", "wide.png"), 2000, 1000)
        val state = ReaderState.ready(
            chapterId = 7,
            pages = listOf(widePage),
            selectedIndex = 0,
        ).copy(
            mode = ReadingMode.DUAL_LTR,
            dualPageSplit = DualPageSplit.WIDE,
        )
        mainClock.autoAdvance = false

        setContent {
            MaterialTheme {
                Box(Modifier.requiredSize(800.dp, 600.dp)) {
                    PagedReader(
                        state = state,
                        viewportWidth = 800.dp,
                        onAction = {},
                        pageContent = { page, index, modifier ->
                            Box(modifier.testTag("split-${page.splitSide?.name ?: "none"}-$index"))
                        },
                        pageTransition = ReaderPageTransition.SLIDE,
                    )
                }
            }
        }

        mainClock.advanceTimeByFrame()
        onNodeWithTag("split-LEFT-0").assertIsDisplayed()
        onNodeWithTag("split-RIGHT-0").assertIsDisplayed()
    }

    @Test
    fun `seamless dual page spread hugs center spine while non-seamless keeps gap`() = runComposeUiTest {
        var seamless by mutableStateOf(true)
        val state = testReaderState(
            pageCount = 3,
            selectedIndex = 1,
            mode = ReadingMode.DUAL_LTR,
        ).copy(
            coverOffset = true,
            scaleMode = ScaleMode.FIT_HEIGHT,
        )

        setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalReaderDualPageSeamless provides seamless) {
                    Box(Modifier.requiredSize(1000.dp, 600.dp)) {
                        PagedReader(
                            state = state,
                            viewportWidth = 1000.dp,
                            onAction = {},
                            pageContent = { _, index, modifier ->
                                DefaultTestPage(index, modifier.testTag("dual-page-$index"))
                            },
                            pageTransition = ReaderPageTransition.NONE,
                        )
                    }
                }
            }
        }

        waitForIdle()
        val leftSeamless = onNodeWithTag("dual-page-1").getBoundsInRoot()
        val rightSeamless = onNodeWithTag("dual-page-2").getBoundsInRoot()
        abs((rightSeamless.left - leftSeamless.right).value) shouldBe 0f

        seamless = false
        waitForIdle()
        val leftSpaced = onNodeWithTag("dual-page-1").getBoundsInRoot()
        val rightSpaced = onNodeWithTag("dual-page-2").getBoundsInRoot()
        (rightSpaced.left - leftSpaced.right).value.shouldBeGreaterThan(12f)
    }
}

@androidx.compose.runtime.Composable
private fun DefaultTestPage(pageIndex: Int, modifier: Modifier) {
    Box(modifier = modifier)
}
