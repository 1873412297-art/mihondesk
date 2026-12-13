package mihon.desktop.ui.warmup

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import io.kotest.matchers.shouldBe
import mihon.desktop.i18n.AppLanguage
import mihon.desktop.i18n.ProvideDesktopStrings
import mihon.desktop.navigation.DesktopBackHandler
import mihon.desktop.navigation.DesktopDestination
import mihon.desktop.navigation.DesktopNavigator
import mihon.desktop.navigation.LocalDesktopNavigator
import mihon.desktop.preferences.ThemeMode
import mihon.desktop.ui.MihonDesktopTheme
import mihon.desktop.ui.library.MangaDetailScreen
import org.junit.jupiter.api.Test

@OptIn(ExperimentalTestApi::class)
class DetailPageWarmupTest {
    @Test
    fun `the sample detail state renders the loaded layout`() = runComposeUiTest {
        setContent {
            ProvideDesktopStrings(AppLanguage.SimplifiedChinese) {
                MihonDesktopTheme(themeMode = ThemeMode.Light) {
                    Surface(Modifier.requiredSize(900.dp, 700.dp)) {
                        MangaDetailScreen(sampleLoadedState(), onBack = {}, showBack = true)
                    }
                }
            }
        }
        waitForIdle()
        onNodeWithText("示例漫画 Warmup Sample", substring = true).assertIsDisplayed()
        onNodeWithText("第 1 话 Chapter 1", substring = true).assertIsDisplayed()
    }

    @Test
    fun `detail warmup mounts, runs its frames, reports done once and is inert`() = runComposeUiTest {
        val warmup = StartupPageWarmupState<String>()
        val navigator = DesktopNavigator(DesktopDestination.Library) {}
        var underClicks = 0
        var backs = 0
        var mounts = 0
        var disposes = 0
        var doneCalls = 0
        mainClock.autoAdvance = false
        setContent {
            CompositionLocalProvider(LocalDesktopNavigator provides navigator) {
                ProvideDesktopStrings(AppLanguage.English) {
                    MihonDesktopTheme(themeMode = ThemeMode.Dark) {
                        Box(Modifier.requiredSize(900.dp, 700.dp)) {
                            DesktopBackHandler {
                                backs++
                                true
                            }
                            Box(Modifier.fillMaxSize().testTag("under").clickable { underClicks++ })
                            if (warmup.detailWarmupVisible) {
                                DisposableEffect(Unit) {
                                    mounts++
                                    onDispose { disposes++ }
                                }
                                DetailPageWarmup(onDone = {
                                    doneCalls++
                                    warmup.onDetailWarmed()
                                })
                            }
                        }
                    }
                }
            }
            LaunchedEffect(Unit) {
                warmup.run(listOf(StartupWarmupStep.DetailPage), StartupWarmupTimings(settleFrames = 1, settleMs = 0))
            }
        }
        repeat(4) { mainClock.advanceTimeByFrame() }
        mounts shouldBe 1
        warmup.detailWarmupVisible shouldBe true
        onAllNodesWithTag(DETAIL_PAGE_WARMUP_TEST_TAG, useUnmergedTree = true).fetchSemanticsNodes().size shouldBe 1
        // The overlay sits on top of this fixture, so it must swallow input; its own Back handler is off.
        onNodeWithTag("under").performClick()
        underClicks shouldBe 0
        runOnIdle { navigator.back() shouldBe true }
        backs shouldBe 1
        mainClock.autoAdvance = true
        waitForIdle()
        doneCalls shouldBe 1
        mounts shouldBe 1
        disposes shouldBe 1
        warmup.detailWarmupVisible shouldBe false
        onAllNodesWithTag(DETAIL_PAGE_WARMUP_TEST_TAG, useUnmergedTree = true).fetchSemanticsNodes().size shouldBe 0
        onNodeWithTag("under").performClick()
        underClicks shouldBe 1
    }
}
