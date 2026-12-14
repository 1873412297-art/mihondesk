package mihon.desktop.reader.input

import androidx.compose.ui.geometry.Offset
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class ReaderDragTrackerTest {

    private val slop = 18f

    @Test
    fun `movement inside touch slop is still reported once the slop is crossed`() {
        val tracker = ReaderDragTracker(slop)

        tracker.onFrame(Offset(10f, 0f), zoomChange = 1f, centroidSize = 100f).shouldBeNull()
        // 20px travelled > 18px slop: the very first frame carries the full distance, not 2px.
        tracker.onFrame(Offset(10f, 0f), zoomChange = 1f, centroidSize = 100f)?.pan shouldBe
            Offset(20f, 0f)
    }

    @Test
    fun `later frames report exactly their own delta`() {
        val tracker = ReaderDragTracker(slop)
        crossSlop(tracker)

        tracker.onFrame(Offset(5f, -3f), zoomChange = 1f, centroidSize = 100f)?.pan shouldBe
            Offset(5f, -3f)
    }

    @Test
    fun `did not start before the slop is crossed`() {
        val tracker = ReaderDragTracker(slop)

        tracker.onFrame(Offset(4f, 4f), zoomChange = 1f, centroidSize = 100f).shouldBeNull()
        tracker.started shouldBe false
        tracker.onFrame(Offset(20f, 0f), zoomChange = 1f, centroidSize = 100f)
        tracker.started shouldBe true
    }

    @Test
    fun `pinch accumulated before the slop is reported once and then reset`() {
        val tracker = ReaderDragTracker(slop)

        tracker.onFrame(Offset.Zero, zoomChange = 1.1f, centroidSize = 100f).shouldBeNull()
        tracker.onFrame(Offset.Zero, zoomChange = 1.1f, centroidSize = 100f)?.zoom?.let {
            (it > 1.2f) shouldBe true
        }
        tracker.onFrame(Offset.Zero, zoomChange = 1.05f, centroidSize = 100f)?.zoom shouldBe 1.05f
    }

    private fun crossSlop(tracker: ReaderDragTracker) {
        tracker.onFrame(Offset(10f, 0f), zoomChange = 1f, centroidSize = 100f)
        tracker.onFrame(Offset(10f, 0f), zoomChange = 1f, centroidSize = 100f)
    }

    @Test
    fun `pre-shifted touch input reports only the distance beyond the slop`() {
        val tracker = ReaderDragTracker(slop, includeSlop = false)
        tracker.onFrame(Offset(-58f, 0f), zoomChange = 1f, centroidSize = 100f)?.pan shouldBe Offset(-40f, 0f)
        tracker.onFrame(Offset(-5f, 0f), zoomChange = 1f, centroidSize = 100f)?.pan shouldBe Offset(-5f, 0f)
    }
}
