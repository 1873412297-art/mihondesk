package mihon.desktop.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import io.kotest.matchers.shouldBe
import mihon.desktop.preferences.DesktopPreferenceStore
import mihon.desktop.reader.DesktopReaderSettingsStore
import mihon.desktop.ui.MihonDesktopTheme
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

@OptIn(ExperimentalTestApi::class)
class SettingsFullscreenLayoutTest {

    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `fullscreen settings arranges general cards in balanced two-column bento grid`() = runDesktopComposeUiTest(
        width = 1600,
        height = 900,
    ) {
        val store = DesktopPreferenceStore(tempDir.resolve("fullscreen-settings.properties"))
        setContent {
            MihonDesktopTheme {
                Box(Modifier.fillMaxSize()) {
                    SettingsScreen(
                        preferenceStore = store,
                        readerSettingsStore = DesktopReaderSettingsStore(store),
                    )
                }
            }
        }

        val incognitoBounds = onNodeWithTag("incognito-switch").getBoundsInRoot()
        val backgroundBounds = onNodeWithTag("run-in-background-switch").getBoundsInRoot()
        (backgroundBounds.left > incognitoBounds.right) shouldBe true
        (kotlin.math.abs(incognitoBounds.top.value - backgroundBounds.top.value) < 40f) shouldBe true

        // Switch to Appearance and verify wide palette layout renders cleanly
        onNodeWithTag("settings-section-Appearance").performClick()
        onNodeWithTag("theme-palette-NORD").performScrollTo().assertExists()
    }
}
