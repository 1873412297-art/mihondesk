package mihon.desktop.reader.input

import androidx.compose.ui.geometry.Offset

/**
 * Touch-scroll swipes on the paged reader. They must pan (when zoomed) and never act as wheel
 * notches, otherwise every frame of a swipe or the begin event of a tap turns a page.
 */
class ReaderTouchPanTracker {
    private var last: Offset? = null
    private var moved = false

    fun begin(position: Offset) {
        last = position
        moved = false
    }

    /** Pixel delta since the previous frame; zero for the first frame of an untracked gesture. */
    fun update(position: Offset): Offset {
        val previous = last
        last = position
        if (previous == null) return Offset.Zero
        val delta = position - previous
        if (delta != Offset.Zero) moved = true
        return delta
    }

    /** Ends the gesture; true when it moved, so a pending live pan needs committing. */
    fun end(): Boolean {
        val result = moved
        last = null
        moved = false
        return result
    }
}
