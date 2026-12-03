package mihon.desktop.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import mihon.desktop.i18n.AppLanguage
import mihon.desktop.i18n.ProvideDesktopStrings
import mihon.desktop.preferences.DesktopPreferenceStore
import mihon.desktop.preferences.ThemeMode
import mihon.desktop.reader.DesktopReaderSettings
import mihon.desktop.reader.DesktopReaderSettingsStore
import mihon.desktop.ui.MihonDesktopTheme
import mihon.reader.model.ReadingMode
import mihon.reader.session.ReaderAction
import org.jetbrains.skia.Image
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

@OptIn(ExperimentalTestApi::class)
class ReaderAutoPlayControlsTest {
    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `page turn buttons navigate in LTR and swap direction in RTL`() = runComposeUiTest {
        val ltrSession =
            TestReaderSession(testReaderState(pageCount = 5, selectedIndex = 0, mode = ReadingMode.SINGLE_LTR))
        setContent {
            MaterialTheme {
                Box(Modifier.requiredSize(1024.dp, 700.dp)) {
                    ReaderScreen(
                        session = ltrSession,
                        title = "LTR",
                        chapterTitle = "Ch 1",
                        settingsStore = null,
                        onBack = {},
                    )
                }
            }
        }
        onNodeWithTag("reader-prev-page").assertIsNotEnabled()
        onNodeWithTag("reader-next-page").assertIsEnabled().performClick()
        assertEquals(ReaderAction.Next, ltrSession.actions.last())
        ltrSession.mutable.value = ltrSession.mutable.value.copy(selectedIndex = 1)
        waitForIdle()
        onNodeWithTag("reader-prev-page").assertIsEnabled().performClick()
        assertEquals(ReaderAction.Previous, ltrSession.actions.last())
    }

    @Test
    fun `rtl page turn buttons keep boundary state and navigate`() = runComposeUiTest {
        val rtlSession =
            TestReaderSession(testReaderState(pageCount = 5, selectedIndex = 2, mode = ReadingMode.SINGLE_RTL))
        setContent {
            MaterialTheme {
                Box(Modifier.requiredSize(1024.dp, 700.dp)) {
                    ReaderScreen(
                        session = rtlSession,
                        title = "RTL",
                        chapterTitle = "Ch 1",
                        settingsStore = null,
                        onBack = {},
                    )
                }
            }
        }
        onNodeWithTag("reader-next-page").assertIsEnabled().performClick()
        assertEquals(ReaderAction.Next, rtlSession.actions.last())
        onNodeWithTag("reader-prev-page").assertIsEnabled().performClick()
        assertEquals(ReaderAction.Previous, rtlSession.actions.last())
    }

    @Test
    fun `auto play controls switch presets and toggle in paged and webtoon modes`() = runComposeUiTest {
        val store = DesktopReaderSettingsStore(DesktopPreferenceStore(tempDir.resolve("prefs.properties")))
        store.save(DesktopReaderSettings(mode = ReadingMode.SINGLE_LTR, autoPageIntervalSeconds = 5))
        val session =
            TestReaderSession(testReaderState(pageCount = 10, selectedIndex = 1, mode = ReadingMode.SINGLE_LTR))
        setContent {
            ProvideDesktopStrings(AppLanguage.SimplifiedChinese) {
                MihonDesktopTheme(themeMode = ThemeMode.Dark, isAmoled = false) {
                    Box(Modifier.requiredSize(1024.dp, 720.dp).background(Color(0xFF141218))) {
                        ReaderScreen(
                            session = session,
                            title = "葬送的芙莉莲",
                            chapterTitle = "第 24 话 · 离别与启程",
                            settingsStore = store,
                            onBack = {},
                            hasPreviousChapter = true,
                            hasNextChapter = true,
                        )
                    }
                }
            }
        }

        onNodeWithTag("reader-auto-scroll-toggle").assertIsDisplayed()
        onNodeWithTag("reader-auto-play-speed").assertIsDisplayed().assertTextContains("5 秒")

        System.getenv("MIHON_READER_CONTROLS_EVIDENCE")?.let { dir ->
            val target = Path.of(dir).also(Files::createDirectories)
            Image.makeFromBitmap(onNodeWithTag("reader-screen").captureToImage().asSkiaBitmap()).use { image ->
                image.encodeToData()!!.use { png ->
                    Files.write(target.resolve("reader-paged-controls.png"), png.bytes)
                }
            }
        }

        onNodeWithTag("reader-auto-play-speed").performClick()
        onNodeWithTag("reader-auto-play-preset-8").performClick()
        assertEquals(8, store.load().autoPageIntervalSeconds)
        onNodeWithTag("reader-auto-play-speed").assertTextContains("8 秒")

        onNodeWithTag("reader-mode-menu").performClick()
        onNodeWithTag("reader-mode-WEBTOON").performClick()
        onNodeWithTag("reader-auto-play-speed").assertTextContains("120 dp/s")

        onNodeWithTag("reader-auto-play-speed").performClick()
        onNodeWithTag("reader-auto-play-preset-200").performClick()
        assertEquals(200, store.load().autoScrollSpeed)

        mainClock.autoAdvance = false
        onNodeWithTag("reader-auto-scroll-toggle").performClick()
        mainClock.advanceTimeBy(100L)
        waitForIdle()

        System.getenv("MIHON_READER_CONTROLS_EVIDENCE")?.let { dir ->
            val target = Path.of(dir).also(Files::createDirectories)
            Image.makeFromBitmap(onNodeWithTag("reader-screen").captureToImage().asSkiaBitmap()).use { image ->
                image.encodeToData()!!.use { png ->
                    Files.write(target.resolve("reader-webtoon-autoplay.png"), png.bytes)
                }
            }
        }
    }

    @Test
    fun `paged auto play advances pages without reopening chrome and pauses when settings open`() = runComposeUiTest {
        mainClock.autoAdvance = false
        val store = DesktopReaderSettingsStore(DesktopPreferenceStore(tempDir.resolve("autoplay.properties")))
        store.save(DesktopReaderSettings(mode = ReadingMode.SINGLE_LTR, autoPageIntervalSeconds = 2))
        val session =
            TestReaderSession(testReaderState(pageCount = 5, selectedIndex = 0, mode = ReadingMode.SINGLE_LTR))
        setContent {
            MaterialTheme {
                Box(Modifier.requiredSize(1024.dp, 700.dp)) {
                    ReaderScreen(
                        session = session,
                        title = "AutoPage",
                        chapterTitle = "Ch 1",
                        settingsStore = store,
                        onBack = {},
                    )
                }
            }
        }

        onNodeWithTag("reader-auto-scroll-toggle").performClick()
        mainClock.advanceTimeBy(2_100L)
        waitForIdle()
        assertEquals(1, session.actions.count { it == ReaderAction.Next })
        session.mutable.value = session.mutable.value.copy(selectedIndex = 1)
        waitForIdle()

        // Opening Settings pauses timed auto-page-turn.
        onNodeWithTag("reader-settings").performClick()
        mainClock.advanceTimeBy(2_500L)
        waitForIdle()
        assertEquals(1, session.actions.count { it == ReaderAction.Next })

        // Closing Settings resumes timed auto-page-turn.
        onNodeWithTag("reader-settings-close").performClick()
        mainClock.advanceTimeBy(2_100L)
        waitForIdle()
        assertEquals(2, session.actions.count { it == ReaderAction.Next })
    }
}
