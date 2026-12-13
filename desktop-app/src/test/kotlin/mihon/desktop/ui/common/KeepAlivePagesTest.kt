package mihon.desktop.ui.common

import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import io.kotest.matchers.shouldBe
import mihon.desktop.navigation.DesktopBackHandler
import mihon.desktop.navigation.DesktopDestination
import mihon.desktop.navigation.DesktopNavigator
import mihon.desktop.navigation.LocalDesktopNavigator
import mihon.desktop.navigation.LocalShellPageActive
import mihon.desktop.ui.motion.LocalReducedMotion
import org.junit.jupiter.api.Test

@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.placed(tag: String): Boolean =
    onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().any { it.layoutInfo.isPlaced }

@OptIn(ExperimentalTestApi::class)
class KeepAlivePagesTest {
    private val mounts = mutableMapOf<String, Int>()
    private val disposes = mutableMapOf<String, Int>()
    private val clicks = mutableMapOf<String, Int>()

    private fun ComposeUiTest.pages(active: () -> String, reduced: Boolean = false) {
        setContent {
            CompositionLocalProvider(LocalReducedMotion provides reduced) {
                Box(Modifier.size(400.dp)) {
                    KeepAlivePages(activeKey = active(), modifier = Modifier.fillMaxSize()) { key ->
                        DisposableEffect(Unit) {
                            mounts.merge(key, 1, Int::plus)
                            onDispose { disposes.merge(key, 1, Int::plus) }
                        }
                        var count by remember { mutableIntStateOf(0) }
                        // Only page "a" is clickable, so a click that reaches it through "b" is a leak.
                        val click = if (key == "a") {
                            Modifier.clickable {
                                count++
                                clicks.merge(key, 1, Int::plus)
                            }
                        } else {
                            Modifier
                        }
                        Box(Modifier.fillMaxSize().testTag("page-$key").then(click)) {
                            Text("$key:$count", Modifier.testTag("label-$key"))
                        }
                    }
                }
            }
        }
    }

    @Test
    fun `returning to a visited page keeps its composition and state`() = runComposeUiTest {
        var active by mutableStateOf("a")
        pages({ active })
        onNodeWithTag("page-a").performClick()
        onNodeWithTag("page-a").performClick()
        active = "b"
        waitForIdle()
        active = "a"
        waitForIdle()
        onNodeWithTag("label-a", useUnmergedTree = true).assertTextEquals("a:2")
        mounts shouldBe mapOf("a" to 1, "b" to 1)
        disposes shouldBe emptyMap()
    }

    @Test
    fun `pages are composed lazily on first visit only`() = runComposeUiTest {
        var active by mutableStateOf("a")
        pages({ active })
        waitForIdle()
        mounts shouldBe mapOf("a" to 1)
        active = "b"
        waitForIdle()
        mounts shouldBe mapOf("a" to 1, "b" to 1)
        active = "a"
        waitForIdle()
        mounts shouldBe mapOf("a" to 1, "b" to 1)
    }

    @Test
    fun `hidden pages are not placed and never receive clicks, even mid fade`() = runComposeUiTest {
        var active by mutableStateOf("a")
        pages({ active })
        waitForIdle()
        mainClock.autoAdvance = false
        active = "b"
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeBy(48)
        placed("page-a") shouldBe true // still fading out
        onRoot().performTouchInput { click(center) }
        clicks["a"] shouldBe null
        mainClock.advanceTimeBy(400)
        placed("page-a") shouldBe false
        placed("page-b") shouldBe true
        onRoot().performTouchInput { click(center) }
        clicks["a"] shouldBe null
        mainClock.autoAdvance = true
    }

    @Test
    fun `reduced motion swaps pages without a fade`() = runComposeUiTest {
        var active by mutableStateOf("a")
        pages({ active }, reduced = true)
        waitForIdle()
        mainClock.autoAdvance = false
        active = "b"
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeByFrame()
        placed("page-a") shouldBe false
        placed("page-b") shouldBe true
        mainClock.autoAdvance = true
    }

    @Test
    fun `leaving a page clears focus held inside it`() = runComposeUiTest {
        var active by mutableStateOf("a")
        var aFocused = false
        val requester = FocusRequester()
        setContent {
            Box(Modifier.size(400.dp)) {
                KeepAlivePages(activeKey = active) { key ->
                    if (key == "a") {
                        Box(
                            Modifier.size(40.dp).focusRequester(requester)
                                .onFocusChanged { aFocused = it.isFocused }.focusable(),
                        )
                    } else {
                        Box(Modifier.fillMaxSize())
                    }
                }
            }
        }
        runOnIdle { requester.requestFocus() }
        waitForIdle()
        aFocused shouldBe true
        active = "b"
        waitForIdle()
        aFocused shouldBe false
    }

    @Test
    fun `hidden pages report inactive and their back handlers stop consuming Back`() = runComposeUiTest {
        var active by mutableStateOf("a")
        val navigator = DesktopNavigator(DesktopDestination.Library) {}
        val seen = mutableMapOf<String, Boolean>()
        var aBacks = 0
        setContent {
            CompositionLocalProvider(LocalDesktopNavigator provides navigator) {
                KeepAlivePages(activeKey = active) { key ->
                    seen[key] = LocalShellPageActive.current
                    if (key == "a") {
                        DesktopBackHandler {
                            aBacks++
                            true
                        }
                    }
                }
            }
        }
        runOnIdle { navigator.back() shouldBe true }
        aBacks shouldBe 1
        active = "b"
        waitForIdle()
        seen shouldBe mapOf("a" to false, "b" to true)
        runOnIdle { navigator.back() shouldBe false }
        aBacks shouldBe 1
        active = "a"
        waitForIdle()
        runOnIdle { navigator.back() shouldBe true }
        aBacks shouldBe 2
    }

    @Test
    fun `keep alive layer mounts lazily and hides without disposing`() = runComposeUiTest {
        var visible by mutableStateOf(false)
        var layerMounts = 0
        var layerDisposes = 0
        setContent {
            Box(Modifier.size(200.dp)) {
                KeepAliveLayer(visible = visible) {
                    DisposableEffect(Unit) {
                        layerMounts++
                        onDispose { layerDisposes++ }
                    }
                    Box(Modifier.fillMaxSize().testTag("layer"))
                }
            }
        }
        waitForIdle()
        layerMounts shouldBe 0
        visible = true
        waitForIdle()
        layerMounts shouldBe 1
        placed("layer") shouldBe true
        visible = false
        waitForIdle()
        placed("layer") shouldBe false
        visible = true
        waitForIdle()
        placed("layer") shouldBe true
        layerMounts shouldBe 1
        layerDisposes shouldBe 0
    }
}
