package mihon.desktop.ui.warmup

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import io.kotest.matchers.shouldBe
import mihon.desktop.ui.common.KeepAlivePages
import org.junit.jupiter.api.Test

@OptIn(ExperimentalTestApi::class)
class StartupPageWarmupTest {
    @Test
    fun `native draw warmup mounts, draws, reports done and is removed`() = runComposeUiTest {
        val warmup = StartupPageWarmupState<String>()
        var mounts = 0
        var disposes = 0
        setContent {
            Box(Modifier.size(200.dp)) {
                if (warmup.nativeWarmupVisible) {
                    DisposableEffect(Unit) {
                        mounts++
                        onDispose { disposes++ }
                    }
                    NativeDrawWarmup(onDone = warmup::onNativeWarmed)
                }
            }
            LaunchedEffect(Unit) {
                warmup.run(listOf(StartupWarmupStep.NativeDraw), StartupWarmupTimings(settleFrames = 1, settleMs = 0))
            }
        }
        waitForIdle()
        mounts shouldBe 1
        disposes shouldBe 1
        warmup.nativeWarmupVisible shouldBe false
        onAllNodesWithTag(NATIVE_DRAW_WARMUP_TEST_TAG, useUnmergedTree = true).fetchSemanticsNodes().size shouldBe 0
    }

    @Test
    fun `steps pre-mount pages in order after ready and leave nothing warming`() = runComposeUiTest {
        val warmup = StartupPageWarmupState<String>()
        val warmKeys = mutableListOf<String?>()
        val mounted = mutableListOf<String>()
        val readyOrder = mutableListOf<String>()
        var done = false
        setContent {
            Box(Modifier.size(200.dp)) {
                warmKeys += warmup.warmKey
                KeepAlivePages(activeKey = "home", warmKey = warmup.warmKey, onWarmed = warmup::onWarmed) { key ->
                    DisposableEffect(Unit) {
                        mounted += key
                        onDispose { }
                    }
                }
                if (warmup.nativeWarmupVisible) NativeDrawWarmup(onDone = warmup::onNativeWarmed)
            }
            LaunchedEffect(Unit) {
                warmup.run(
                    listOf(
                        StartupWarmupStep.NativeDraw,
                        StartupWarmupStep.Page("browse") { readyOrder += "browse" },
                        StartupWarmupStep.Page("stats") { readyOrder += "stats" },
                    ),
                    StartupWarmupTimings(settleFrames = 1, settleMs = 10, pauseMs = 10),
                )
                done = true
            }
        }
        waitForIdle()
        mainClock.advanceTimeBy(5_000)
        waitForIdle()
        done shouldBe true
        readyOrder shouldBe listOf("browse", "stats")
        mounted shouldBe listOf("home", "browse", "stats")
        warmKeys.filterNotNull().distinct() shouldBe listOf("browse", "stats")
        warmup.warmKey shouldBe null
        warmup.nativeWarmupVisible shouldBe false
    }

    @Test
    fun `the process-wide warmup starts once and can be disabled for probing`() {
        StartupWarmupSignal.resetForTests()
        StartupWarmupSignal.tryStart() shouldBe true
        StartupWarmupSignal.tryStart() shouldBe false
        StartupWarmupSignal.done.value shouldBe false
        StartupWarmupSignal.markDone()
        StartupWarmupSignal.done.value shouldBe true
        StartupWarmupSignal.isEnabled(emptyMap()) shouldBe true
        StartupWarmupSignal.isEnabled(mapOf(StartupWarmupSignal.DISABLE_ENV to "0")) shouldBe false
        StartupWarmupSignal.resetForTests()
    }
}
