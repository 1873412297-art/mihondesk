package mihon.desktop.platform

import kotlin.math.sqrt

/** One synthetic touch pointer event for the Compose scene, in scene pixels. */
data class SyntheticTouch(val kind: Kind, val x: Float, val y: Float, val timeMillis: Long, val pointerId: Long) {
    enum class Kind { PRESS, MOVE, RELEASE }
}

/**
 * Turns the JBR touch stream into real touch pointer input.
 *
 * JBR reports a tap as begin, mouse press/release, end; a swipe as begin, updates, end with no
 * mouse events. Taps therefore keep going through the mouse path untouched (exactly one click),
 * while a swipe becomes press/move/release touch events, so Compose scrollables drag 1:1 and
 * fling on release with their own velocity tracking and decay, with no wheel animation.
 *
 * JBR only starts sending updates once the finger is past its own threshold, and Compose then
 * waits for its touch slop again. Every synthetic move is shifted by one slop along the first
 * movement direction, so the drag starts on the first update and the content stays under the
 * finger instead of a slop-width behind it. The press itself stays where the finger went down,
 * so hit testing picks the right scroll container.
 */
class TouchGestureRouter {
    private enum class State { IDLE, PENDING, MOUSE_TAP, DRAGGING }

    private var state = State.IDLE
    private var beginX = 0f
    private var beginY = 0f
    private var beginTime = 0L
    private var offsetX = 0f
    private var offsetY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var pointerId = 0L

    /** True while a swipe is being delivered as touch pointer input. */
    val dragging: Boolean get() = state == State.DRAGGING

    fun onTouch(phase: TouchScrollPhase, x: Float, y: Float, timeMillis: Long, slopPx: Float): List<SyntheticTouch> =
        when (phase) {
            TouchScrollPhase.BEGIN -> {
                begin(x, y, timeMillis)
                emptyList()
            }
            TouchScrollPhase.UPDATE -> update(x, y, timeMillis, slopPx)
            TouchScrollPhase.END -> {
                val wasDragging = state == State.DRAGGING
                state = State.IDLE
                if (wasDragging) listOf(touch(SyntheticTouch.Kind.RELEASE, lastX, lastY, timeMillis)) else emptyList()
            }
        }

    /** Whether a mouse event may reach Compose; the ones JBR synthesizes during a swipe may not. */
    fun onMouse(pressed: Boolean): Boolean {
        if (pressed && state == State.PENDING) state = State.MOUSE_TAP
        return state != State.DRAGGING
    }

    private fun begin(x: Float, y: Float, timeMillis: Long) {
        state = State.PENDING
        beginX = x
        beginY = y
        beginTime = timeMillis
    }

    private fun update(x: Float, y: Float, timeMillis: Long, slopPx: Float): List<SyntheticTouch> {
        when (state) {
            State.IDLE -> {
                begin(x, y, timeMillis)
                return emptyList()
            }
            State.MOUSE_TAP -> return emptyList()
            State.DRAGGING -> {
                lastX = x + offsetX
                lastY = y + offsetY
                return listOf(touch(SyntheticTouch.Kind.MOVE, lastX, lastY, timeMillis))
            }
            State.PENDING -> Unit
        }
        val dx = x - beginX
        val dy = y - beginY
        val length = sqrt(dx * dx + dy * dy)
        if (length == 0f) return emptyList()
        state = State.DRAGGING
        pointerId++
        offsetX = dx / length * slopPx
        offsetY = dy / length * slopPx
        lastX = x + offsetX
        lastY = y + offsetY
        return listOf(
            touch(SyntheticTouch.Kind.PRESS, beginX, beginY, beginTime),
            touch(SyntheticTouch.Kind.MOVE, lastX, lastY, timeMillis),
        )
    }

    private fun touch(kind: SyntheticTouch.Kind, x: Float, y: Float, timeMillis: Long) =
        SyntheticTouch(kind, x, y, timeMillis, INJECTED_POINTER_ID_BASE + pointerId)

    companion object {
        /** Far above the ids Compose assigns to the mouse, so the two never collide; marks injected swipes. */
        const val INJECTED_POINTER_ID_BASE = 1L shl 40
    }
}
