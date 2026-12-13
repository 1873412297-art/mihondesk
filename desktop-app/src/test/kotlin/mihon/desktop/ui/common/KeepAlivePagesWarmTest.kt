package mihon.desktop.ui.common

import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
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
import mihon.desktop.navigation.LocalShellPageWarming
import org.junit.jupiter.api.Test

@OptIn(ExperimentalTestApi::class)
class KeepAlivePagesWarmTest {
    private val mounts = mutableMapOf<String, Int>()
    private val disposes = mutableMapOf<String, Int>()
    private val clicks = mutableMapOf<String, Int>()
    private val seenActive = mutableMapOf<String, Boolean>()
    private val seenWarming = mutableMapOf<String, Boolean>()
    private val warmed = mutableListOf<String>()
    private var aBacks = 0
    private val navigator = DesktopNavigator(DesktopDestination.Library) {}

    private fun ComposeUiTest.pages(active: () -> String, warm: () -> String?) {
        setContent {
            CompositionLocalProvider(LocalDesktopNavigator provides navigator) {
                Box(Modifier.size(400.dp)) {
                    KeepAlivePages(
                        activeKey = active(),
                        warmKey = warm(),
                        onWarmed = { warmed += it },
                        modifier = Modifier.fillMaxSize(),
                    ) { key -> Page(key) }
                }
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun Page(key: String) {
        DisposableEffect(Unit) {
            mounts.merge(key, 1, Int::plus)
            onDispose { disposes.merge(key, 1, Int::plus) }
        }
        seenActive[key] = LocalShellPageActive.current
        seenWarming[key] = LocalShellPageWarming.current
        if (key == "a") {
            DesktopBackHandler {
                aBacks++
                true
            }
        }
        var count by remember { mutableIntStateOf(0) }
        // Only "a" is clickable, so any click that reaches it while it is not active is a leak.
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

    @Test
    fun `warming an unvisited page mounts it inactive, then hides it and keeps it for the visit`() = runComposeUiTest {
        var active by mutableStateOf("b")
        var warm by mutableStateOf<String?>(null)
        pages({ active }, { warm })
        waitForIdle()
        mounts shouldBe mapOf("b" to 1)
        mainClock.autoAdvance = false
        warm = "a"
        mainClock.advanceTimeByFrame()
        mounts shouldBe mapOf("b" to 1, "a" to 1)
        placed("page-a") shouldBe true
        seenActive["a"] shouldBe false
        seenWarming["a"] shouldBe true
        // Its back handler is not registered while it is only warming.
        runOnIdle { navigator.back() shouldBe false }
        aBacks shouldBe 0
        repeat(KEEP_ALIVE_WARM_FRAMES + 1) { mainClock.advanceTimeByFrame() }
        warmed shouldBe listOf("a")
        warm = null
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeByFrame()
        placed("page-a") shouldBe false
        placed("page-b") shouldBe true
        mainClock.autoAdvance = true
        waitForIdle()
        seenWarming["a"] shouldBe false
        active = "a"
        waitForIdle()
        onNodeWithTag("page-a").performClick()
        onNodeWithTag("label-a", useUnmergedTree = true).assertTextEquals("a:1")
        seenActive["a"] shouldBe true
        runOnIdle { navigator.back() shouldBe true }
        aBacks shouldBe 1
        mounts shouldBe mapOf("b" to 1, "a" to 1)
        disposes shouldBe emptyMap()
    }

    @Test
    fun `a warming page never receives pointer input`() = runComposeUiTest {
        var warm by mutableStateOf<String?>(null)
        pages({ "b" }, { warm })
        waitForIdle()
        mainClock.autoAdvance = false
        warm = "a"
        mainClock.advanceTimeByFrame()
        placed("page-a") shouldBe true
        onRoot().performTouchInput { click(center) }
        mainClock.advanceTimeByFrame()
        clicks["a"] shouldBe null
        mainClock.autoAdvance = true
    }

    @Test
    fun `selecting the page while it warms activates the same composition`() = runComposeUiTest {
        var active by mutableStateOf("b")
        var warm by mutableStateOf<String?>(null)
        pages({ active }, { warm })
        waitForIdle()
        mainClock.autoAdvance = false
        warm = "a"
        mainClock.advanceTimeByFrame()
        mounts["a"] shouldBe 1
        active = "a"
        mainClock.autoAdvance = true
        waitForIdle()
        mounts shouldBe mapOf("b" to 1, "a" to 1)
        disposes shouldBe emptyMap()
        warmed shouldBe listOf("a")
        warm = null
        waitForIdle()
        placed("page-a") shouldBe true
        placed("page-b") shouldBe false
        seenActive["a"] shouldBe true
        seenWarming["a"] shouldBe false
        onNodeWithTag("page-a").performClick()
        clicks["a"] shouldBe 1
    }

    @Test
    fun `hidden pages do not recompose when the shell inputs they read change`() = runComposeUiTest {
        val input = mutableIntStateOf(0)
        val composed = mutableMapOf<String, Int>()
        val shown = mutableMapOf<String, Int>()
        var active by mutableStateOf("a")
        var warm by mutableStateOf<String?>("b")
        setContent {
            Box(Modifier.size(400.dp)) {
                // The page lambda captures only `input`, like the shell's input holder: it never changes.
                KeepAlivePages(activeKey = active, warmKey = warm, onWarmed = { warm = null }) { key ->
                    val v = frozenWhileHidden { input.intValue }
                    SideEffect {
                        composed.merge(key, 1, Int::plus)
                        shown[key] = v
                    }
                    Text("$key:$v")
                }
            }
        }
        waitForIdle()
        warm shouldBe null
        val before = composed.toMap()
        repeat(5) {
            input.intValue++
            waitForIdle()
        }
        // Hidden "b" is not recomposed; the shown page "a" follows every change.
        composed["b"] shouldBe before["b"]
        shown["b"] shouldBe 0
        composed["a"] shouldBe before["a"]?.plus(5)
        shown["a"] shouldBe 5
        // Showing it again picks the newest value up.
        active = "b"
        waitForIdle()
        shown["b"] shouldBe 5
        input.intValue++
        waitForIdle()
        shown["b"] shouldBe 6
        shown["a"] shouldBe 5
    }

    @Test
    fun `a warming page cannot take focus from the active page`() = runComposeUiTest {
        var warm by mutableStateOf<String?>(null)
        val activeRequester = FocusRequester()
        var activeFocused = false
        var warmFocused = false
        setContent {
            Box(Modifier.size(400.dp)) {
                KeepAlivePages(activeKey = "b", warmKey = warm) { key ->
                    if (key == "b") {
                        Box(
                            Modifier.size(40.dp).focusRequester(activeRequester)
                                .onFocusChanged { activeFocused = it.isFocused }.focusable(),
                        )
                    } else {
                        val requester = remember { FocusRequester() }
                        Box(
                            Modifier.size(40.dp).focusRequester(requester)
                                .onFocusChanged { warmFocused = it.isFocused }.focusable(),
                        )
                        // A page that grabs focus when it is first composed, like an auto-focused search field.
                        LaunchedEffect(Unit) { requester.requestFocus() }
                    }
                }
            }
        }
        runOnIdle { activeRequester.requestFocus() }
        waitForIdle()
        activeFocused shouldBe true
        warm = "a"
        waitForIdle()
        warmFocused shouldBe false
        activeFocused shouldBe true
    }
}
