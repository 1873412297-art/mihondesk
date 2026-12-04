package mihon.desktop.ui.reader

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe
import mihon.desktop.preferences.DesktopPreferenceStore
import mihon.desktop.reader.DesktopReaderSettings
import mihon.desktop.reader.DesktopReaderSettingsStore
import mihon.reader.model.ReadingMode
import mihon.reader.session.ReaderAction
import mihon.reader.session.ReaderSession
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalTestApi::class)
class ReaderChapterBoundaryNavigationTest {

    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `webtoon scroll to end auto-advances to next chapter without prompt and saves last page progress`() =
        runComposeUiTest(testTimeout = UI_TEST_TIMEOUT) {
            val session = TestReaderSession(
                testReaderState(
                    chapterId = 10L,
                    pageCount = 2,
                    hasNextChapter = true,
                    mode = ReadingMode.WEBTOON,
                ),
            )
            var nextRequests = 0
            setReader(
                session = session,
                mode = ReadingMode.WEBTOON,
                hasNextChapter = true,
                onNextChapter = { nextRequests++ },
            )
            waitForIdle()

            // Rapidly scroll down past the end of the 2-page chapter.
            onNodeWithTag("reader-continuous").performMouseInput {
                moveTo(center)
                repeat(4) { scroll(30f) }
            }

            waitUntil(timeoutMillis = 30_000) { nextRequests == 1 }
            waitForIdle()
            nextRequests shouldBe 1
            onNodeWithTag("reader-chapter-transition").assertDoesNotExist()
            session.actions.any {
                it is ReaderAction.SetViewportAnchor && it.position.pageIndex == 1
            } shouldBe true
        }

    @Test
    fun `webtoon scroll to end of last chapter shows non-blocking toast`() = runComposeUiTest(
        testTimeout = UI_TEST_TIMEOUT,
    ) {
        mainClock.autoAdvance = false
        val session = TestReaderSession(
            testReaderState(
                chapterId = 11L,
                pageCount = 1,
                hasNextChapter = false,
                mode = ReadingMode.WEBTOON,
            ),
        )
        setReader(
            session = session,
            mode = ReadingMode.WEBTOON,
            hasNextChapter = false,
        )
        mainClock.advanceTimeBy(100)
        waitForIdle()

        onNodeWithTag("reader-continuous").performMouseInput {
            moveTo(center)
            scroll(30f)
        }
        mainClock.advanceTimeBy(1_000)
        waitForIdle()

        onNodeWithTag("reader-chapter-transition").assertDoesNotExist()
        onNodeWithTag("reader-toast").assertIsDisplayed()
        onNodeWithText("No next chapter").assertIsDisplayed()
    }

    @Test
    fun `webtoon scroll up past start navigates to previous chapter`() = runComposeUiTest(
        testTimeout = UI_TEST_TIMEOUT,
    ) {
        val session = TestReaderSession(
            testReaderState(
                chapterId = 12L,
                pageCount = 2,
                hasPreviousChapter = true,
                mode = ReadingMode.WEBTOON,
            ),
        )
        var previousRequests = 0
        setReader(
            session = session,
            mode = ReadingMode.WEBTOON,
            hasPreviousChapter = true,
            onPreviousChapter = { previousRequests++ },
        )
        waitForIdle()

        onNodeWithTag("reader-continuous").performMouseInput {
            moveTo(center)
            scroll(-5f)
        }

        waitUntil(timeoutMillis = 30_000) { previousRequests == 1 }
        previousRequests shouldBe 1
        onNodeWithTag("reader-chapter-transition").assertDoesNotExist()
    }

    @Test
    fun `webtoon landing at end of previous chapter does not bounce back to next chapter`() = runComposeUiTest(
        testTimeout = UI_TEST_TIMEOUT,
    ) {
        val session = TestReaderSession(
            testReaderState(
                chapterId = 13L,
                pageCount = 2,
                selectedIndex = 1,
                hasNextChapter = true,
                mode = ReadingMode.WEBTOON,
            ),
        )
        var nextRequests = 0
        setReader(
            session = session,
            mode = ReadingMode.WEBTOON,
            hasNextChapter = true,
            onNextChapter = { nextRequests++ },
        )
        waitForIdle()

        nextRequests shouldBe 0
    }

    @Test
    fun `dual page last spread advances directly to next chapter and completes last page`() = runComposeUiTest(
        testTimeout = UI_TEST_TIMEOUT,
    ) {
        val session = TestReaderSession(
            testReaderState(
                chapterId = 14L,
                pageCount = 4,
                selectedIndex = 2,
                hasNextChapter = true,
                mode = ReadingMode.DUAL_LTR,
            ),
        )
        var nextRequests = 0
        setReader(
            session = session,
            mode = ReadingMode.DUAL_LTR,
            hasNextChapter = true,
            onNextChapter = { nextRequests++ },
        )
        waitForIdle()

        onNodeWithTag("reader-screen").performKeyInput {
            keyDown(Key.DirectionRight)
            keyUp(Key.DirectionRight)
        }

        waitUntil(timeoutMillis = 30_000) { nextRequests == 1 }
        onNodeWithTag("reader-chapter-transition").assertDoesNotExist()
        session.actions shouldContain ReaderAction.SelectPage(3)
    }

    @Test
    fun `paged rtl mode advances past last page and retreats past first page without prompt`() = runComposeUiTest(
        testTimeout = UI_TEST_TIMEOUT,
    ) {
        val forwardSession = TestReaderSession(
            testReaderState(
                chapterId = 15L,
                pageCount = 4,
                selectedIndex = 3,
                hasNextChapter = true,
                mode = ReadingMode.SINGLE_RTL,
            ),
        )
        var nextRequests = 0
        setReader(
            session = forwardSession,
            mode = ReadingMode.SINGLE_RTL,
            hasNextChapter = true,
            onNextChapter = { nextRequests++ },
        )
        waitForIdle()

        onNodeWithTag("reader-screen").performKeyInput {
            keyDown(Key.DirectionLeft)
            keyUp(Key.DirectionLeft)
        }

        waitUntil(timeoutMillis = 30_000) { nextRequests == 1 }
        onNodeWithTag("reader-chapter-transition").assertDoesNotExist()
    }

    private fun androidx.compose.ui.test.ComposeUiTest.setReader(
        session: ReaderSession,
        mode: ReadingMode,
        hasPreviousChapter: Boolean = false,
        hasNextChapter: Boolean = false,
        onPreviousChapter: () -> Unit = {},
        onNextChapter: () -> Unit = {},
    ) {
        val store = DesktopReaderSettingsStore(
            DesktopPreferenceStore(tempDir.resolve("settings-${System.nanoTime()}.properties")),
        ).also { it.save(DesktopReaderSettings(mode = mode)) }
        setContent {
            MaterialTheme {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopStart) {
                    Box(Modifier.requiredSize(1024.dp, 700.dp)) {
                        ReaderScreen(
                            session = session,
                            title = "Manga title",
                            chapterTitle = "Chapter",
                            settingsStore = store,
                            onBack = {},
                            onPreviousChapter = onPreviousChapter,
                            onNextChapter = onNextChapter,
                            hasPreviousChapter = hasPreviousChapter,
                            hasNextChapter = hasNextChapter,
                        )
                    }
                }
            }
        }
    }

    private companion object {
        val UI_TEST_TIMEOUT = 60.seconds
    }
}
