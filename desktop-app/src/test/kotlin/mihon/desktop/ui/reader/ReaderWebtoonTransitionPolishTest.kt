package mihon.desktop.ui.reader

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CompletableDeferred
import mihon.desktop.preferences.DesktopPreferenceStore
import mihon.desktop.reader.DesktopReaderSettings
import mihon.desktop.reader.DesktopReaderSettingsStore
import mihon.desktop.ui.motion.LocalReducedMotion
import mihon.reader.model.PageDescriptor
import mihon.reader.model.PageId
import mihon.reader.model.ReaderPosition
import mihon.reader.model.ReaderViewport
import mihon.reader.model.ReadingMode
import mihon.reader.model.ScaleMode
import mihon.reader.session.ReaderAction
import mihon.reader.session.ReaderState
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.Collections
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalTestApi::class)
class ReaderWebtoonTransitionPolishTest {

    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `webtoon predecodes up to 4 initial pages and viewportAnchor updates do not cancel predecode`() =
        runComposeUiTest(testTimeout = UI_TEST_TIMEOUT) {
            mainClock.autoAdvance = false
            val session = TestReaderSession(
                testReaderState(chapterId = 1L, pageCount = 6, selectedIndex = 0, mode = ReadingMode.WEBTOON),
            )
            val predecodeGate = CompletableDeferred<Unit>()
            val predecodedPages = Collections.synchronizedList(mutableListOf<PageId>())
            var leasesClosed = 0
            setReader(
                session = session,
                predecodePageFrame = { pageId, _ ->
                    predecodedPages += pageId
                    predecodeGate.await()
                    PredecodedPageFrame(
                        lease = AutoCloseable { leasesClosed++ },
                        size = PageSize(800, 1400),
                    )
                },
            )
            waitForIdle()
            onNodeWithTag("page-chapter-page-0.png").assertIsDisplayed()

            val ch2Pages = List(6) { index -> PageDescriptor(PageId("2", "page-$index.png"), 600, 900) }
            session.mutable.value = ReaderState.ready(2L, ch2Pages, 0)
                .copy(mode = ReadingMode.WEBTOON, viewport = ReaderViewport(1024, 700))
            mainClock.advanceTimeBy(50)
            waitForIdle()

            // Simulate a viewportAnchor echo on the outgoing chapter while predecode is in flight.
            session.dispatch(ReaderAction.SetViewportAnchor(ReaderPosition(0, 40)))
            mainClock.advanceTimeBy(50)
            waitForIdle()

            leasesClosed shouldBe 0
            onNodeWithTag("page-2-page-0.png").assertDoesNotExist()

            predecodeGate.complete(Unit)
            mainClock.advanceTimeBy(400)
            waitForIdle()

            predecodedPages.toSet() shouldBe setOf(
                PageId("2", "page-0.png"),
                PageId("2", "page-1.png"),
                PageId("2", "page-2.png"),
                PageId("2", "page-3.png"),
            )
            leasesClosed shouldBe 4
            onNodeWithTag("page-2-page-0.png").assertIsDisplayed()
        }

    @Test
    fun `webtoon landing at end predecodes trailing pages and keeps outgoing chapter sizes during transition`() =
        runComposeUiTest(testTimeout = UI_TEST_TIMEOUT) {
            mainClock.autoAdvance = false
            val session = TestReaderSession(
                testReaderState(chapterId = 1L, pageCount = 6, selectedIndex = 0, mode = ReadingMode.WEBTOON),
            )
            val predecodedPages = Collections.synchronizedList(mutableListOf<PageId>())
            setReader(
                session = session,
                predecodePageFrame = { pageId, _ ->
                    predecodedPages += pageId
                    PredecodedPageFrame(AutoCloseable { }, PageSize(800, 1200))
                },
            )
            mainClock.advanceTimeBy(50)
            waitForIdle()

            val ch2Pages = List(6) { index -> PageDescriptor(PageId("2", "page-$index.png"), 600, 900) }
            session.mutable.value = ReaderState.ready(2L, ch2Pages, 5)
                .copy(mode = ReadingMode.WEBTOON, viewport = ReaderViewport(1024, 700))
            mainClock.advanceTimeBy(100)
            waitForIdle()

            predecodedPages.toSet() shouldBe setOf(
                PageId("2", "page-5.png"),
                PageId("2", "page-4.png"),
                PageId("2", "page-3.png"),
                PageId("2", "page-2.png"),
            )
            onNodeWithTag("page-2-page-5.png").assertIsDisplayed()
        }

    @Test
    fun `webtoon predecodes additional pages when short strips do not cover viewport`() =
        runComposeUiTest(testTimeout = UI_TEST_TIMEOUT) {
            mainClock.autoAdvance = false
            val session = TestReaderSession(
                testReaderState(chapterId = 1L, pageCount = 6, selectedIndex = 0, mode = ReadingMode.WEBTOON),
            )
            val predecodedPages = Collections.synchronizedList(mutableListOf<PageId>())
            var leasesClosed = 0
            setReader(
                session = session,
                predecodePageFrame = { pageId, _ ->
                    predecodedPages += pageId
                    PredecodedPageFrame(
                        lease = AutoCloseable { leasesClosed++ },
                        size = PageSize(1024, 150),
                    )
                },
            )
            mainClock.advanceTimeBy(50)
            waitForIdle()

            val ch2Pages = List(10) { index -> PageDescriptor(PageId("2", "page-$index.png"), 1024, 150) }
            session.mutable.value = ReaderState.ready(2L, ch2Pages, 0)
                .copy(mode = ReadingMode.WEBTOON, viewport = ReaderViewport(1024, 700))
            mainClock.advanceTimeBy(450)
            waitForIdle()

            // Viewport is 700px -> coverage target 875px; 4 * 150 = 600 < 875, so a second batch runs.
            predecodedPages.toSet() shouldBe (0 until 8).map { PageId("2", "page-$it.png") }.toSet()
            leasesClosed shouldBe 8
        }

    @Test
    fun `slow predecode holds leases and delays outgoing cleanup until after swap`() =
        runComposeUiTest(testTimeout = UI_TEST_TIMEOUT) {
            mainClock.autoAdvance = false
            val session = TestReaderSession(
                testReaderState(chapterId = 1L, pageCount = 6, selectedIndex = 0, mode = ReadingMode.WEBTOON),
            )
            val predecodeGate = CompletableDeferred<Unit>()
            var leasesClosed = 0
            setReader(
                session = session,
                predecodePageFrame = { _, _ ->
                    predecodeGate.await()
                    PredecodedPageFrame(AutoCloseable { leasesClosed++ }, PageSize(800, 1400))
                },
            )
            mainClock.advanceTimeBy(50)
            waitForIdle()

            val ch2Pages = List(6) { index -> PageDescriptor(PageId("2", "page-$index.png"), 600, 900) }
            session.mutable.value = ReaderState.ready(2L, ch2Pages, 0)
                .copy(mode = ReadingMode.WEBTOON, viewport = ReaderViewport(1024, 700))
            mainClock.advanceTimeBy(400)
            waitForIdle()

            // Even after 400ms (> 370ms), chapter 1 is still displayed while predecode is suspended.
            onNodeWithTag("page-chapter-page-0.png").assertIsDisplayed()
            leasesClosed shouldBe 0

            predecodeGate.complete(Unit)
            mainClock.advanceTimeBy(100)
            waitForIdle()

            // Chapter 2 is now displayed, and leases are still held during the 220ms transition.
            onNodeWithTag("page-2-page-0.png").assertIsDisplayed()
            leasesClosed shouldBe 0

            mainClock.advanceTimeBy(300)
            waitForIdle()
            leasesClosed shouldBe 4
        }

    @Test
    fun `same-chapter SetVisiblePages and SetViewportAnchor during transition keep outgoing chapter alive`() =
        runComposeUiTest(testTimeout = UI_TEST_TIMEOUT) {
            mainClock.autoAdvance = false
            val session = TestReaderSession(
                testReaderState(chapterId = 1L, pageCount = 6, selectedIndex = 0, mode = ReadingMode.WEBTOON),
            )
            setReader(
                session = session,
                predecodePageFrame = { _, _ ->
                    PredecodedPageFrame(AutoCloseable { }, PageSize(800, 1400))
                },
            )
            mainClock.advanceTimeBy(50)
            waitForIdle()
            onNodeWithTag("page-chapter-page-0.png").assertIsDisplayed()

            val ch2Pages = List(6) { index -> PageDescriptor(PageId("2", "page-$index.png"), 600, 900) }
            session.mutable.value = ReaderState.ready(2L, ch2Pages, 0)
                .copy(mode = ReadingMode.WEBTOON, viewport = ReaderViewport(1024, 700))
            // Advance into the 220ms transition, then emit same-chapter state updates on Chapter 2.
            mainClock.advanceTimeBy(50)
            waitForIdle()
            session.dispatch(ReaderAction.SetVisiblePages(listOf(PageId("2", "page-0.png"), PageId("2", "page-1.png"))))
            session.dispatch(ReaderAction.SetViewportAnchor(ReaderPosition(0, 12)))
            mainClock.advanceTimeBy(30)
            waitForIdle()

            // Both outgoing Chapter 1 and incoming Chapter 2 must still be composed mid-transition.
            onNodeWithTag("page-chapter-page-0.png").assertExists()
            onNodeWithTag("page-2-page-0.png").assertExists()

            // After the 220ms transition completes, only Chapter 2 remains.
            mainClock.advanceTimeBy(300)
            waitForIdle()
            onNodeWithTag("page-chapter-page-0.png").assertDoesNotExist()
            onNodeWithTag("page-2-page-0.png").assertIsDisplayed()
        }

    @Test
    fun `resolveContinuousInitialAnchor bottom-aligns last page when landing at end`() {
        val pages = List(3) { index -> PageDescriptor(PageId("1", "page-$index.png"), 800, 400) }
        val state = ReaderState.ready(1L, pages, selectedIndex = 2).copy(
            mode = ReadingMode.WEBTOON,
            viewportAnchor = ReaderPosition(2, 0),
        )
        val viewport = ReaderViewport(800, 700)

        val resolved = resolveContinuousInitialAnchor(
            state = state,
            viewport = viewport,
            scaleMode = ScaleMode.FIT_WIDTH,
            gapPixels = 0,
            pageSizes = emptyMap(),
        )

        // Page 2 is 400px, Page 1 is 400px -> 800px total from bottom, overflow = 100px into Page 1.
        resolved shouldBe ReaderPosition(pageIndex = 1, offsetPixels = 100)
    }

    @Test
    fun `resolveContinuousInitialAnchor keeps normal anchor and handles short chapters`() {
        val pages = List(2) { index -> PageDescriptor(PageId("1", "page-$index.png"), 800, 200) }
        val shortEndState = ReaderState.ready(1L, pages, selectedIndex = 1).copy(
            mode = ReadingMode.WEBTOON,
            viewportAnchor = ReaderPosition(1, 0),
        )
        resolveContinuousInitialAnchor(
            state = shortEndState,
            viewport = ReaderViewport(800, 700),
            scaleMode = ScaleMode.FIT_WIDTH,
            gapPixels = 0,
            pageSizes = emptyMap(),
        ) shouldBe ReaderPosition(0, 0)

        val midState = shortEndState.copy(viewportAnchor = ReaderPosition(0, 50))
        resolveContinuousInitialAnchor(
            state = midState,
            viewport = ReaderViewport(800, 700),
            scaleMode = ScaleMode.FIT_WIDTH,
            gapPixels = 0,
            pageSizes = emptyMap(),
        ) shouldBe ReaderPosition(0, 50)
    }

    private fun androidx.compose.ui.test.ComposeUiTest.setReader(
        session: TestReaderSession,
        predecodePageFrame: (suspend (PageId, Boolean) -> PredecodedPageFrame?)?,
    ) {
        val store = DesktopReaderSettingsStore(
            DesktopPreferenceStore(tempDir.resolve("settings-${System.nanoTime()}.properties")),
        ).also { it.save(DesktopReaderSettings(mode = ReadingMode.WEBTOON)) }
        setContent {
            CompositionLocalProvider(LocalReducedMotion provides false) {
                MaterialTheme {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopStart) {
                        Box(Modifier.requiredSize(1024.dp, 700.dp)) {
                            ReaderScreen(
                                session = session,
                                title = "Manga title",
                                chapterTitle = "Chapter",
                                settingsStore = store,
                                onBack = {},
                                predecodePageFrame = predecodePageFrame,
                                pageContent = { page, _, modifier ->
                                    Text(
                                        "${page.id.chapterId}-${page.id.entryName}",
                                        modifier.testTag("page-${page.id.chapterId}-${page.id.entryName}"),
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    private companion object {
        val UI_TEST_TIMEOUT = 60.seconds
    }
}
