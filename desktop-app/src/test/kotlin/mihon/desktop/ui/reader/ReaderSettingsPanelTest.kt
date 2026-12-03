package mihon.desktop.ui.reader

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import io.kotest.matchers.shouldBe
import mihon.desktop.library.model.MangaReaderSettingsOverride
import mihon.desktop.preferences.DesktopPreferenceStore
import mihon.desktop.reader.DesktopReaderSettings
import mihon.desktop.reader.DesktopReaderSettingsStore
import mihon.desktop.reader.ReaderPageTransition
import mihon.reader.model.ReadingMode
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

@OptIn(ExperimentalTestApi::class)
class ReaderSettingsPanelTest {

    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `reader settings panel allows selecting page transitions and saves`() = runComposeUiTest {
        var savedSettings: DesktopReaderSettings? = null
        val initial = DesktopReaderSettings(pageTransition = ReaderPageTransition.NONE)

        setContent {
            MaterialTheme {
                Box(Modifier.requiredSize(800.dp, 600.dp)) {
                    ReaderSettingsPanel(
                        settings = initial,
                        onChange = { savedSettings = it },
                        onDismiss = {},
                    )
                }
            }
        }

        // Initially in Reading tab
        onNodeWithTag("reader-setting-transition").assertIsDisplayed()
        onNodeWithTag("reader-setting-transition").performClick()

        // Click SLIDE option
        onNodeWithTag("reader-setting-transition-SLIDE").assertIsDisplayed()
        onNodeWithTag("reader-setting-transition-SLIDE").performClick()

        savedSettings?.pageTransition shouldBe ReaderPageTransition.SLIDE
    }

    @Test
    fun `reader settings panel can select fade transition`() = runComposeUiTest {
        var savedSettings: DesktopReaderSettings? = null
        val initial = DesktopReaderSettings(pageTransition = ReaderPageTransition.NONE)

        setContent {
            MaterialTheme {
                Box(Modifier.requiredSize(800.dp, 600.dp)) {
                    ReaderSettingsPanel(
                        settings = initial,
                        onChange = { savedSettings = it },
                        onDismiss = {},
                    )
                }
            }
        }

        onNodeWithTag("reader-setting-transition").performClick()
        onNodeWithTag("reader-setting-transition-FADE").performClick()
        savedSettings?.pageTransition shouldBe ReaderPageTransition.FADE
    }

    @Test
    fun `reader settings panel toggles seamless dual page checkbox`() = runComposeUiTest {
        var savedSettings: DesktopReaderSettings? = null
        val initial = DesktopReaderSettings(dualPageSeamless = true)

        setContent {
            MaterialTheme {
                Box(Modifier.requiredSize(800.dp, 600.dp)) {
                    ReaderSettingsPanel(
                        settings = initial,
                        onChange = { savedSettings = it },
                        onDismiss = {},
                    )
                }
            }
        }

        onNodeWithTag("reader-setting-dual-page-seamless").performScrollTo().performClick()
        savedSettings?.dualPageSeamless shouldBe false
    }

    @Test
    fun `per-manga scope selector defaults to This Manga and exposes Follow Global when active`() = runComposeUiTest {
        var lastScope: ReaderSettingsScope? = null
        var followedGlobal = false

        setContent {
            MaterialTheme {
                Box(Modifier.requiredSize(800.dp, 600.dp)) {
                    ReaderSettingsPanel(
                        settings = DesktopReaderSettings(mode = ReadingMode.WEBTOON),
                        onChange = {},
                        onDismiss = {},
                        globalSettings = DesktopReaderSettings(mode = ReadingMode.SINGLE_LTR),
                        currentOverride = MangaReaderSettingsOverride(readingMode = ReadingMode.WEBTOON),
                        hasPerMangaScope = true,
                        onChangeInScope = { _, scope -> lastScope = scope },
                        onFollowGlobal = { followedGlobal = true },
                    )
                }
            }
        }

        onNodeWithTag("reader-settings-scope-manga").assertIsSelected()
        onNodeWithTag("reader-settings-follow-global").assertIsDisplayed()

        onNodeWithTag("reader-setting-dual-page-seamless").performScrollTo().performClick()
        lastScope shouldBe ReaderSettingsScope.THIS_MANGA

        onNodeWithTag("reader-settings-scope-global").performClick()
        onNodeWithTag("reader-settings-scope-global").assertIsSelected()
        onNodeWithTag("reader-setting-dual-page-seamless").performScrollTo().performClick()
        lastScope shouldBe ReaderSettingsScope.GLOBAL

        onNodeWithTag("reader-settings-follow-global").performClick()
        followedGlobal shouldBe true
    }

    @Test
    fun `reader screen saves per-manga override without mutating global store and can follow global`() =
        runComposeUiTest {
            val store = DesktopReaderSettingsStore(DesktopPreferenceStore(tempDir.resolve("prefs.properties")))
            store.save(DesktopReaderSettings(mode = ReadingMode.SINGLE_LTR, dualPageSeamless = true))
            val session = TestReaderSession(testReaderState(mode = ReadingMode.SINGLE_LTR))
            val savedOverrides = mutableListOf<MangaReaderSettingsOverride?>()

            setContent {
                MaterialTheme {
                    ReaderScreen(
                        session = session,
                        title = "Test Manga",
                        chapterTitle = "Chapter 1",
                        settingsStore = store,
                        onBack = {},
                        onSaveMangaOverride = { savedOverrides += it },
                    )
                }
            }

            // Open settings drawer from bottom bar
            onNodeWithTag("reader-settings").performClick()
            onNodeWithTag("reader-settings-scope-manga").assertIsSelected()
            onNodeWithTag("reader-settings-follow-global").assertDoesNotExist()

            // Toggle seamless dual-page in This Manga scope
            onNodeWithTag("reader-setting-dual-page-seamless").performScrollTo().performClick()
            savedOverrides.last() shouldBe MangaReaderSettingsOverride(dualPageSeamless = false)
            store.load().dualPageSeamless shouldBe true
            onNodeWithTag("reader-settings-follow-global").assertIsDisplayed()

            // Click Follow Global to clear override
            onNodeWithTag("reader-settings-follow-global").performClick()
            savedOverrides.last() shouldBe null
            onNodeWithTag("reader-settings-follow-global").assertDoesNotExist()
        }
}
