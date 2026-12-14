package mihon.desktop.reader.input

import mihon.reader.model.ReadingMode
import kotlin.math.abs
import kotlin.math.sign

enum class ReaderSwipeTurn { NEXT, PREVIOUS }

/**
 * Swipe-to-turn for the paged reader. Only the part of a swipe the page could not pan through
 * (its overscroll) counts, so an unzoomed page turns on the swipe itself and a zoomed page keeps
 * panning and turns only once the swipe carries on past its edge. A swipe turns when it travels
 * far enough or is flung fast enough in the same direction; anything shorter or slower snaps back.
 */
object ReaderSwipePolicy {
    const val DISTANCE_FRACTION = 0.18f
    const val MIN_FLING_DISTANCE_DP = 24f
    const val FLING_VELOCITY_DP = 450f

    fun decide(
        mode: ReadingMode,
        overscrollX: Float,
        overscrollY: Float,
        velocityX: Float,
        viewportWidth: Int,
        density: Float,
    ): ReaderSwipeTurn? {
        if (mode == ReadingMode.VERTICAL || mode == ReadingMode.WEBTOON) return null
        if (overscrollX == 0f || abs(overscrollX) <= abs(overscrollY)) return null
        val far = abs(overscrollX) >= viewportWidth * DISTANCE_FRACTION
        val flung = abs(overscrollX) >= MIN_FLING_DISTANCE_DP * density &&
            abs(velocityX) >= FLING_VELOCITY_DP * density &&
            sign(velocityX) == sign(overscrollX)
        if (!far && !flung) return null
        val fingerMovedLeft = overscrollX < 0f
        return if (fingerMovedLeft != mode.isRightToLeft) ReaderSwipeTurn.NEXT else ReaderSwipeTurn.PREVIOUS
    }
}

/** Accumulates, per gesture, the drag distance the page bounds refused. */
class ReaderSwipeTracker {
    var overscrollX = 0f
        private set
    var overscrollY = 0f
        private set

    fun record(requestedX: Float, requestedY: Float, appliedX: Float, appliedY: Float) {
        overscrollX += requestedX - appliedX
        overscrollY += requestedY - appliedY
    }

    fun reset() {
        overscrollX = 0f
        overscrollY = 0f
    }
}
