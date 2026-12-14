package mihon.desktop.reader.input

import io.kotest.matchers.shouldBe
import mihon.reader.model.ReadingMode
import org.junit.jupiter.api.Test

class ReaderSwipePolicyTest {
    private fun decide(mode: ReadingMode, dx: Float, vx: Float = 0f, dy: Float = 0f) =
        ReaderSwipePolicy.decide(mode, dx, dy, vx, viewportWidth = 1000, density = 1f)

    @Test
    fun longSwipeTurnsFollowingTheReadingDirection() {
        decide(ReadingMode.SINGLE_LTR, dx = -200f) shouldBe ReaderSwipeTurn.NEXT
        decide(ReadingMode.SINGLE_LTR, dx = 200f) shouldBe ReaderSwipeTurn.PREVIOUS
        decide(ReadingMode.SINGLE_RTL, dx = 200f) shouldBe ReaderSwipeTurn.NEXT
        decide(ReadingMode.SINGLE_RTL, dx = -200f) shouldBe ReaderSwipeTurn.PREVIOUS
        decide(ReadingMode.DUAL_LTR, dx = -200f) shouldBe ReaderSwipeTurn.NEXT
        decide(ReadingMode.DUAL_RTL, dx = 200f) shouldBe ReaderSwipeTurn.NEXT
    }

    @Test
    fun shortSlowSwipeSnapsBack() {
        decide(ReadingMode.SINGLE_LTR, dx = -100f, vx = -100f) shouldBe null
    }

    @Test
    fun shortFastFlickTurnsButNotAgainstItsOwnDirection() {
        decide(ReadingMode.SINGLE_LTR, dx = -60f, vx = -900f) shouldBe ReaderSwipeTurn.NEXT
        decide(ReadingMode.SINGLE_LTR, dx = -60f, vx = 900f) shouldBe null
        decide(ReadingMode.SINGLE_LTR, dx = -10f, vx = -2000f) shouldBe null
    }

    @Test
    fun verticalSwipesAndContinuousModesNeverTurn() {
        decide(ReadingMode.SINGLE_LTR, dx = -200f, dy = 400f) shouldBe null
        decide(ReadingMode.WEBTOON, dx = -400f) shouldBe null
        decide(ReadingMode.VERTICAL, dx = -400f) shouldBe null
        decide(ReadingMode.SINGLE_LTR, dx = 0f) shouldBe null
    }

    @Test
    fun trackerCountsOnlyWhatThePageBoundsRefused() {
        val tracker = ReaderSwipeTracker()
        // Zoomed page pans 30px of a 50px drag, then sits on its edge for the next 80px.
        tracker.record(-50f, 0f, -30f, 0f)
        tracker.record(-80f, 2f, 0f, 2f)
        tracker.overscrollX shouldBe -100f
        tracker.overscrollY shouldBe 0f
        tracker.reset()
        tracker.overscrollX shouldBe 0f
    }
}
