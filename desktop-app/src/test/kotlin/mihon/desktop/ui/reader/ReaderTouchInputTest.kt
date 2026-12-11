package mihon.desktop.ui.reader

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import mihon.reader.model.PageDescriptor
import mihon.reader.model.PageId
import mihon.reader.model.ReaderViewport
import mihon.reader.session.ReaderAction
import mihon.reader.session.ReaderSession
import mihon.reader.session.ReaderState
import org.junit.jupiter.api.Test
import kotlin.math.abs

/** Touch rules for the reader surface: one finger tap is one page, and a drag tracks the finger. */
@OptIn(ExperimentalTestApi::class)
class ReaderTouchInputTest {

    @Test
    fun `a promoted mouse click after a touch tap is not a second page turn`() = runComposeUiTest {
        val session = FakeReaderSession(readyState())
        setContent { ReaderUnderTest(session) }
        waitForIdle()

        // Windows reports one physical tap twice: as a touch and as the mouse click it promotes from
        // that touch. Compose folds the pair into one gesture, and this guards that the reader keeps
        // it so: the promoted click must not add a page turn on top of the touch tap.
        val spot = Offset(720f, 300f)
        onNodeWithTag("reader-gesture-area").performTouchInput { click(spot) }
        onNodeWithTag("reader-gesture-area").performMouseInput {
            moveTo(spot)
            click(spot)
        }
        mainClock.advanceTimeBy(400)
        waitForIdle()

        session.actions.count { it == ReaderAction.Next } shouldBe 1
    }

    @Test
    fun `one finger tap turns exactly one page`() = runComposeUiTest {
        val session = FakeReaderSession(readyState())
        setContent { ReaderUnderTest(session) }
        waitForIdle()

        onNodeWithTag("reader-gesture-area").performTouchInput {
            click(Offset(width * 0.9f, height / 2f))
        }
        // The tap detector reports a tap only after the double-tap window closes.
        mainClock.advanceTimeBy(400)
        waitForIdle()

        session.actions.count { it == ReaderAction.Next } shouldBe 1
    }

    @Test
    fun `finger drag moves the page by exactly the distance the finger travelled`() = runComposeUiTest {
        val session = FakeReaderSession(
            readyState().copy(zoom = 2f, viewport = ReaderViewport(800, 600)),
        )
        setContent { ReaderUnderTest(session) }
        waitForIdle()

        val travel = 120f
        onNodeWithTag("reader-gesture-area").performTouchInput {
            swipe(start = center, end = center + Offset(travel, 0f), durationMillis = 200)
        }
        waitForIdle()

        val committed = session.actions.filterIsInstance<ReaderAction.SetPan>().last().pan
        (abs(committed.x - travel) <= 2f) shouldBe true
    }

    @androidx.compose.runtime.Composable
    private fun ReaderUnderTest(session: ReaderSession) {
        MaterialTheme {
            Box(Modifier.requiredSize(800.dp, 600.dp)) {
                ReaderScreen(
                    session = session,
                    title = "Manga title",
                    chapterTitle = "Chapter 7",
                    settingsStore = null,
                    onBack = {},
                )
            }
        }
    }

    private fun readyState(): ReaderState = ReaderState.ready(
        chapterId = 7,
        pages = List(4) { index -> PageDescriptor(PageId("chapter-7", "page-$index.png"), 600, 900) },
        selectedIndex = 0,
    )

    private class FakeReaderSession(initial: ReaderState) : ReaderSession {
        val mutable = MutableStateFlow(initial)
        override val state: StateFlow<ReaderState> = mutable
        val actions = mutableListOf<ReaderAction>()

        override suspend fun open(chapterId: Long) = Unit

        override fun dispatch(action: ReaderAction) {
            actions += action
            mutable.value = runCatching { mutable.value.reduce(action) }.getOrDefault(mutable.value)
        }

        override suspend fun retry(pageId: PageId) = Unit
        override suspend fun flushProgress() = Unit
        override suspend fun closeAndFlush() = Unit
        override fun cancelWithoutFlush(): Job = Job()
    }
}
