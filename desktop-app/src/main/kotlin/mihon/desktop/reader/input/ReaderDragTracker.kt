package mihon.desktop.reader.input

import androidx.compose.ui.geometry.Offset
import kotlin.math.abs

/** One frame's worth of movement for the reader page surface. */
data class ReaderDragFrame(val pan: Offset, val zoom: Float)

/**
 * Slop-inclusive drag accumulation for the reader page surface.
 *
 * Android's `detectTransformGestures` swallows every movement of the first `touchSlop` pixels: it
 * reports the current frame's pan only *after* the slop is crossed, so the content starts moving a
 * constant distance behind the finger and then jumps. On a touchscreen, where slop is scaled with
 * display density, that reads as "the page does not follow my finger".
 *
 * The first frame after the slop therefore carries the whole distance travelled since the finger
 * went down, and every later frame carries exactly its own delta, so motion stays one-to-one with
 * the finger. Pure, so the rule is unit-testable without a pointer harness.
 */
class ReaderDragTracker(private val touchSlop: Float, private val includeSlop: Boolean = true) {
    init {
        require(touchSlop >= 0f) { "touchSlop must not be negative" }
    }

    private var pastSlop = false
    private var travelled = Offset.Zero
    private var reported = Offset.Zero
    private var zoomTravelled = 1f

    /** True once the gesture is recognised as a drag; before that nothing may be consumed. */
    val started: Boolean get() = pastSlop

    /** Records one pointer frame; returns null while the gesture is still inside the slop. */
    fun onFrame(panChange: Offset, zoomChange: Float, centroidSize: Float): ReaderDragFrame? {
        travelled += panChange
        zoomTravelled *= zoomChange
        if (!pastSlop) {
            val motion = maxOf(travelled.getDistance(), abs(zoomTravelled - 1f) * centroidSize)
            if (motion <= touchSlop) return null
            pastSlop = true
            val zoom = zoomTravelled
            zoomTravelled = 1f
            reported = travelled
            return ReaderDragFrame(pan = firstPan(), zoom = zoom)
        }
        val delta = travelled - reported
        reported = travelled
        return ReaderDragFrame(pan = delta, zoom = zoomChange)
    }

    /** Slop-inclusive by default; an input already shifted by one slop reports only what lies beyond it. */
    private fun firstPan(): Offset {
        val distance = travelled.getDistance()
        if (includeSlop || distance == 0f) return travelled
        return travelled * ((distance - touchSlop).coerceAtLeast(0f) / distance)
    }
}
