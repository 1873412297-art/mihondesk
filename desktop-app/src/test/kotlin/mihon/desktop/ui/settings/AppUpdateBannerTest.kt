package mihon.desktop.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import mihon.desktop.i18n.AppLanguage
import mihon.desktop.i18n.ProvideDesktopStrings
import mihon.desktop.navigation.DesktopDestination
import mihon.desktop.preferences.ThemeMode
import mihon.desktop.ui.MihonDesktopTheme
import mihon.desktop.ui.TestDesktopShell
import mihon.desktop.updates.AppReleaseAsset
import mihon.desktop.updates.AppReleaseInfo
import mihon.desktop.updates.AppUpdateDiscovery
import mihon.desktop.updates.AppUpdatePhase
import mihon.desktop.updates.AppUpdatePresenter
import mihon.desktop.updates.AppUpdateState
import mihon.desktop.updates.DesktopAppUpdateService
import mihon.desktop.updates.UpdateCheckResult
import org.junit.jupiter.api.Test
import java.nio.file.Path

@OptIn(ExperimentalTestApi::class)
class AppUpdateBannerTest {
    private val asset = AppReleaseAsset("mihondesk-0.3.0.exe", "unused", 10_000_000)
    private val release = UpdateCheckResult.UpdateAvailable(
        AppReleaseInfo("0.3.0", "v0.3.0", assets = listOf(asset)),
        "0.2.18",
        asset,
    )

    @Test
    fun `banner shows progress, ready state, and triggers action, details, and later`() = runComposeUiTest {
        val state = mutableStateOf(AppUpdateState(AppUpdatePhase.Available, release))
        var actions = 0
        var cancels = 0
        var details = 0
        var dismissals = 0
        setContent {
            ProvideDesktopStrings(AppLanguage.English) {
                MihonDesktopTheme(themeMode = ThemeMode.Light, isAmoled = false) {
                    Surface(Modifier.requiredSize(960.dp, 200.dp)) {
                        AppUpdateBanner(
                            state = state.value,
                            canInstall = true,
                            installsWithWizard = false,
                            onAction = { actions++ },
                            onCancel = { cancels++ },
                            onDetails = { details++ },
                            onDismiss = { dismissals++ },
                        )
                    }
                }
            }
        }
        onNodeWithTag("app-update-banner").assertIsDisplayed()
        onNodeWithTag("app-update-banner-text").assertTextContains("0.3.0", substring = true)
        onNodeWithTag("app-update-banner-action").assertTextContains("Update now").performClick()
        actions shouldBe 1

        runOnIdle {
            state.value = state.value.copy(
                phase = AppUpdatePhase.Downloading,
                received = 4_500_000,
                total = 10_000_000,
            )
        }
        onNodeWithTag("app-update-banner-text").assertTextContains("45%", substring = true)
        onNodeWithTag("app-update-banner-action").assertTextContains("Cancel").performClick()
        cancels shouldBe 1

        runOnIdle {
            state.value = state.value.copy(
                phase = AppUpdatePhase.Ready,
                savedFile = Path.of("C:/tmp/mihondesk-0.3.0.exe"),
                verifiedSha256 = "a".repeat(64),
            )
        }
        onNodeWithTag("app-update-banner-action").assertTextContains("Restart to update").performClick()
        actions shouldBe 2

        onNodeWithTag("app-update-banner-details").performClick()
        details shouldBe 1
        onNodeWithTag("app-update-banner-dismiss").performClick()
        dismissals shouldBe 1
    }

    @Test
    fun `shell banner host hides on dismiss and reappears for a newer release`() = runComposeUiTest {
        org.junit.jupiter.api.Assumptions.assumeTrue(
            System.getProperty("os.name").orEmpty().startsWith("Windows"),
            "The app update banner is Windows-only",
        )
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        val presenter = AppUpdatePresenter(DesktopAppUpdateService(), scope)
        var detailsClicks = 0
        try {
            presenter.offer(AppUpdateDiscovery(release))
            setContent {
                ProvideDesktopStrings(AppLanguage.English) {
                    MihonDesktopTheme(themeMode = ThemeMode.Light, isAmoled = false) {
                        Box(Modifier.requiredSize(960.dp, 680.dp)) {
                            TestDesktopShell(
                                selected = DesktopDestination.Library,
                                onDestinationSelected = {},
                                appUpdateBannerContent = {
                                    AppUpdateBannerHost(presenter, onOpenDetails = { detailsClicks++ })
                                },
                            )
                        }
                    }
                }
            }
            onNodeWithTag("app-update-banner").assertIsDisplayed()
            onNodeWithTag("app-update-banner-details").performClick()
            detailsClicks shouldBe 1

            onNodeWithTag("app-update-banner-dismiss").performClick()
            waitForIdle()
            onNodeWithTag("app-update-banner").assertDoesNotExist()

            val newerAsset = AppReleaseAsset("mihondesk-0.4.0.exe", "unused", 10_000_000)
            val newerRelease = UpdateCheckResult.UpdateAvailable(
                AppReleaseInfo("0.4.0", "v0.4.0", assets = listOf(newerAsset)),
                "0.2.18",
                newerAsset,
            )
            runOnIdle { presenter.offer(AppUpdateDiscovery(newerRelease)) }
            waitForIdle()
            onNodeWithTag("app-update-banner").assertIsDisplayed()
        } finally {
            scope.cancel()
        }
    }
}
