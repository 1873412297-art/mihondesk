package mihon.desktop.ui.reader

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import kotlinx.coroutines.CompletableDeferred
import mihon.desktop.preferences.DesktopPreferenceStore
import mihon.desktop.reader.DesktopReaderSettings
import mihon.desktop.reader.DesktopReaderSettingsStore
import mihon.reader.model.PageId
import mihon.reader.model.ReaderErrorCode
import mihon.reader.model.ReadingMode
import mihon.reader.session.ReaderAction
import mihon.reader.session.ReaderLoadState
import mihon.reader.session.ReaderSessionError
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalTestApi::class)
class ReaderChromeAndTransitionPolishTest {

    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `arrow-key page turns keep hidden chrome hidden`() = runComposeUiTest(testTimeout = UI_TEST_TIMEOUT) {
        mainClock.autoAdvance = false
        val session = TestReaderSession(
            testReaderState(chapterId = 1L, pageCount = 4, selectedIndex = 0, mode = ReadingMode.SINGLE_LTR),
        )
        setReader(session = session, chapterTitle = "Chapter 1")
        onNodeWithTag("reader-next-region").performClick()
        mainClock.advanceTimeBy(2_600)
        waitForIdle()
        onNodeWithTag("reader-chrome")
            .assert(SemanticsMatcher.expectValue(ReaderChromeVisibleKey, false))

        onNodeWithTag("reader-screen").performKeyInput {
            keyDown(Key.DirectionRight)
            keyUp(Key.DirectionRight)
        }
        mainClock.advanceTimeBy(100)
        waitForIdle()

        session.actions.count { it == ReaderAction.Next } shouldBe 2
        onNodeWithTag("reader-chrome")
            .assert(SemanticsMatcher.expectValue(ReaderChromeVisibleKey, false))
    }

    @Test
    fun `chapter switch preserves hidden chrome even when chapter metadata updates`() = runComposeUiTest(
        testTimeout = UI_TEST_TIMEOUT,
    ) {
        mainClock.autoAdvance = false
        val session = TestReaderSession(
            testReaderState(chapterId = 1L, pageCount = 4, selectedIndex = 3, hasNextChapter = true),
        )
        var chapterTitle by mutableStateOf("Chapter 1")
        var hasNext by mutableStateOf(true)
        setReader(
            session = session,
            chapterTitle = chapterTitle,
            hasNextChapter = hasNext,
            onNextChapter = {
                chapterTitle = "Chapter 2"
                hasNext = false
                session.mutable.value = testReaderState(
                    chapterId = 2L,
                    pageCount = 4,
                    selectedIndex = 0,
                    hasPreviousChapter = true,
                    hasNextChapter = false,
                )
            },
        )
        onNodeWithTag("reader-next-region").performClick()
        mainClock.advanceTimeBy(2_600)
        waitForIdle()
        onNodeWithTag("reader-chrome")
            .assert(SemanticsMatcher.expectValue(ReaderChromeVisibleKey, false))

        onNodeWithTag("reader-screen").performKeyInput {
            keyDown(Key.DirectionRight)
            keyUp(Key.DirectionRight)
        }
        mainClock.advanceTimeBy(400)
        waitForIdle()

        session.state.value.chapterId shouldBe 2L
        onNodeWithTag("reader-chrome")
            .assert(SemanticsMatcher.expectValue(ReaderChromeVisibleKey, false))
    }

    @Test
    fun `manually opened chrome stays open during arrow-key page turns`() = runComposeUiTest(
        testTimeout = UI_TEST_TIMEOUT,
    ) {
        mainClock.autoAdvance = false
        val session = TestReaderSession(
            testReaderState(chapterId = 1L, pageCount = 4, selectedIndex = 0),
        )
        setReader(session = session, chapterTitle = "Chapter 1")
        onNodeWithTag("reader-next-region").performClick()
        mainClock.advanceTimeBy(2_600)
        waitForIdle()
        onNodeWithTag("reader-chrome")
            .assert(SemanticsMatcher.expectValue(ReaderChromeVisibleKey, false))

        onNodeWithTag("reader-gesture-area").performMouseInput { click(center) }
        mainClock.advanceTimeBy(400)
        waitForIdle()
        onNodeWithTag("reader-chrome")
            .assert(SemanticsMatcher.expectValue(ReaderChromeVisibleKey, true))

        onNodeWithTag("reader-screen").performKeyInput {
            keyDown(Key.DirectionRight)
            keyUp(Key.DirectionRight)
        }
        mainClock.advanceTimeBy(100)
        waitForIdle()

        session.actions.count { it == ReaderAction.Next } shouldBe 2
        onNodeWithTag("reader-chrome")
            .assert(SemanticsMatcher.expectValue(ReaderChromeVisibleKey, true))
    }

    @Test
    fun `fast chapter switch holds previous canvas without flashing loading spinner`() = runComposeUiTest(
        testTimeout = UI_TEST_TIMEOUT,
    ) {
        mainClock.autoAdvance = false
        val session = TestReaderSession(
            testReaderState(chapterId = 1L, pageCount = 4, selectedIndex = 3, hasNextChapter = true),
        )
        setReader(session = session, chapterTitle = "Chapter 1", hasNextChapter = true)
        waitForIdle()
        onNodeWithTag("reader-canvas").assertIsDisplayed()

        // Simulate a brief Loading state (< 280ms) before the next chapter becomes Ready.
        session.mutable.value = session.mutable.value.copy(
            loadState = ReaderLoadState.Loading(generation = 2L),
            visiblePages = emptyList(),
        )
        mainClock.advanceTimeBy(100)
        waitForIdle()

        onNodeWithTag("reader-loading").assertDoesNotExist()
        onNodeWithTag("reader-canvas").assertIsDisplayed()

        session.mutable.value = testReaderState(chapterId = 2L, pageCount = 4, selectedIndex = 0)
        mainClock.advanceTimeBy(300)
        waitForIdle()

        onNodeWithTag("reader-loading").assertDoesNotExist()
        onNodeWithTag("reader-canvas").assertIsDisplayed()
    }

    @Test
    fun `slow chapter load shows loading after delay and failed load shows error panel`() = runComposeUiTest(
        testTimeout = UI_TEST_TIMEOUT,
    ) {
        mainClock.autoAdvance = false
        val session = TestReaderSession(
            testReaderState(chapterId = 1L, pageCount = 4, selectedIndex = 3),
        )
        setReader(session = session, chapterTitle = "Chapter 1")
        waitForIdle()

        session.mutable.value = session.mutable.value.copy(
            loadState = ReaderLoadState.Loading(generation = 2L),
            visiblePages = emptyList(),
        )
        mainClock.advanceTimeBy(150)
        waitForIdle()
        onNodeWithTag("reader-loading").assertDoesNotExist()

        mainClock.advanceTimeBy(200)
        waitForIdle()
        onNodeWithTag("reader-loading").assertIsDisplayed()

        val error = ReaderSessionError(ReaderErrorCode.SOURCE_UNAVAILABLE)
        session.mutable.value = session.mutable.value.copy(
            loadState = ReaderLoadState.Failed(error),
            error = error,
        )
        mainClock.advanceTimeBy(100)
        waitForIdle()
        onNodeWithTag("reader-error").assertIsDisplayed()
    }

    @Test
    fun `chapter switch waits for initial page predecode and releases lease after swap`() = runComposeUiTest(
        testTimeout = UI_TEST_TIMEOUT,
    ) {
        mainClock.autoAdvance = false
        val session = TestReaderSession(
            testReaderState(chapterId = 1L, pageCount = 4, selectedIndex = 0),
        )
        val predecodeGate = CompletableDeferred<PredecodedPageFrame?>()
        var predecodedPage: PageId? = null
        var leaseClosed = false
        setReader(
            session = session,
            chapterTitle = "Chapter 1",
            predecodePageFrame = { pageId, _ ->
                predecodedPage = pageId
                predecodeGate.await()
            },
            pageContent = { page, _, modifier ->
                Text(
                    "${page.id.chapterId}-${page.id.entryName}",
                    modifier.testTag("page-${page.id.chapterId}-${page.id.entryName}"),
                )
            },
        )
        waitForIdle()
        onNodeWithTag("page-chapter-page-0.png").assertIsDisplayed()

        session.mutable.value = testReaderState(chapterId = 2L, pageCount = 4, selectedIndex = 0).let { ch2 ->
            ch2.copy(
                pages = ch2.pages.map { it.copy(id = PageId("2", it.id.entryName)) },
                visiblePages = listOf(PageId("2", "page-0.png")),
            )
        }
        mainClock.advanceTimeBy(100)
        waitForIdle()

        predecodedPage shouldBe PageId("2", "page-0.png")
        onNodeWithTag("page-chapter-page-0.png").assertIsDisplayed()
        onNodeWithTag("page-2-page-0.png").assertDoesNotExist()
        onNodeWithTag("reader-loading").assertDoesNotExist()

        predecodeGate.complete(PredecodedPageFrame(AutoCloseable { leaseClosed = true }, PageSize(600, 900)))
        mainClock.advanceTimeBy(400)
        waitForIdle()

        onNodeWithTag("page-2-page-0.png").assertIsDisplayed()
        leaseClosed shouldBe true
    }

    @Test
    fun `chapter switch falls through when initial page predecode fails`() = runComposeUiTest(
        testTimeout = UI_TEST_TIMEOUT,
    ) {
        mainClock.autoAdvance = false
        val session = TestReaderSession(
            testReaderState(chapterId = 1L, pageCount = 4, selectedIndex = 0),
        )
        setReader(
            session = session,
            chapterTitle = "Chapter 1",
            predecodePageFrame = { _, _ -> throw IllegalStateException("decode failed") },
            pageContent = { page, _, modifier ->
                Text(
                    "${page.id.chapterId}-${page.id.entryName}",
                    modifier.testTag("page-${page.id.chapterId}-${page.id.entryName}"),
                )
            },
        )
        waitForIdle()

        session.mutable.value = testReaderState(chapterId = 2L, pageCount = 4, selectedIndex = 0).let { ch2 ->
            ch2.copy(
                pages = ch2.pages.map { it.copy(id = PageId("2", it.id.entryName)) },
                visiblePages = listOf(PageId("2", "page-0.png")),
            )
        }
        mainClock.advanceTimeBy(300)
        waitForIdle()

        onNodeWithTag("page-2-page-0.png").assertIsDisplayed()
    }

    @Test
    fun `chapter switch transition uses opaque overlay with increasing zIndex and respects reduced motion`() {
        val opaque = chapterSwitchTransition(
            mode = ReadingMode.SINGLE_LTR,
            direction = ReaderChapterTransitionDirection.NEXT,
            reduced = false,
            targetZIndex = 3f,
        )
        opaque.targetContentZIndex shouldBe 3f
        opaque.initialContentExit shouldNotBe ExitTransition.None

        val webtoonPush = chapterSwitchTransition(
            mode = ReadingMode.WEBTOON,
            direction = ReaderChapterTransitionDirection.NEXT,
            reduced = false,
            targetZIndex = 2f,
        )
        webtoonPush.targetContentZIndex shouldBe 2f
        webtoonPush.targetContentEnter shouldNotBe EnterTransition.None
        webtoonPush.initialContentExit shouldNotBe ExitTransition.None

        val reduced = chapterSwitchTransition(
            mode = ReadingMode.WEBTOON,
            direction = ReaderChapterTransitionDirection.NEXT,
            reduced = true,
            targetZIndex = 4f,
        )
        reduced.targetContentEnter shouldBe EnterTransition.None
        reduced.initialContentExit shouldBe ExitTransition.None
    }

    private fun androidx.compose.ui.test.ComposeUiTest.setReader(
        session: TestReaderSession,
        chapterTitle: String,
        hasNextChapter: Boolean = false,
        onNextChapter: () -> Unit = {},
        predecodePageFrame: (suspend (PageId, Boolean) -> PredecodedPageFrame?)? = null,
        pageContent: ReaderPageContent = { _, pageIndex, contentModifier ->
            ReaderPagePlaceholder(pageIndex, contentModifier)
        },
    ) {
        val store = DesktopReaderSettingsStore(
            DesktopPreferenceStore(tempDir.resolve("settings-${System.nanoTime()}.properties")),
        ).also { it.save(DesktopReaderSettings(mode = session.state.value.mode)) }
        setContent {
            MaterialTheme {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopStart) {
                    Box(Modifier.requiredSize(1024.dp, 700.dp)) {
                        ReaderScreen(
                            session = session,
                            title = "Manga title",
                            chapterTitle = chapterTitle,
                            settingsStore = store,
                            onBack = {},
                            onNextChapter = onNextChapter,
                            hasNextChapter = hasNextChapter,
                            predecodePageFrame = predecodePageFrame,
                            pageContent = pageContent,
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
