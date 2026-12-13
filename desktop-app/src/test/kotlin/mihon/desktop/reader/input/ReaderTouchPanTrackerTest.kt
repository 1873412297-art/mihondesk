package mihon.desktop.reader.input

import androidx.compose.ui.geometry.Offset
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class ReaderTouchPanTrackerTest {

    @Test
    fun `a tap without movement needs no pan commit`() {
        val tracker = ReaderTouchPanTracker()
        tracker.begin(Offset(100f, 100f))
        tracker.end() shouldBe false
    }

    @Test
    fun `updates report per-frame finger deltas and the end asks for a commit`() {
        val tracker = ReaderTouchPanTracker()
        tracker.begin(Offset(100f, 100f))
        tracker.update(Offset(100f, 120f)) shouldBe Offset(0f, 20f)
        tracker.update(Offset(90f, 130f)) shouldBe Offset(-10f, 10f)
        tracker.end() shouldBe true
        tracker.end() shouldBe false
    }

    @Test
    fun `an update without a begin anchors instead of jumping`() {
        val tracker = ReaderTouchPanTracker()
        tracker.update(Offset(400f, 400f)) shouldBe Offset.Zero
        tracker.update(Offset(400f, 410f)) shouldBe Offset(0f, 10f)
    }
}
