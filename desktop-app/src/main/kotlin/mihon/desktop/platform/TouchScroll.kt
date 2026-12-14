package mihon.desktop.platform

import java.awt.AWTEvent
import java.awt.Component
import java.awt.EventQueue
import java.awt.Toolkit
import java.awt.event.InputEvent
import java.awt.event.MouseEvent
import java.awt.event.MouseWheelEvent
import kotlin.math.abs

/**
 * Touchscreen scrolling as the JetBrains Runtime delivers it on Windows.
 *
 * The JBR turns a finger on the screen into [MouseWheelEvent]s whose [MouseWheelEvent.getScrollType]
 * is one of the phases below, with the wheel rotation holding raw pixels. Compose Desktop treats
 * every one of them as a mouse-wheel notch: the begin and end events of a plain tap each scroll the
 * list under the finger by 1/20 of its height (the page jumps and the tap lands on the wrong item;
 * in the paged reader the begin event turns a page on top of the tap), and every pixel of a swipe
 * becomes a whole notch, so the content races far ahead of the finger.
 */
enum class TouchScrollPhase(val awtScrollType: Int) {
    BEGIN(2),
    UPDATE(3),
    END(4),
    ;

    companion object {
        fun of(event: Any?): TouchScrollPhase? {
            val wheel = event as? MouseWheelEvent ?: return null
            return entries.firstOrNull { it.awtScrollType == wheel.scrollType }
        }
    }
}

/** Wheel rotation that makes Compose's Windows wheel formula move content one-to-one with the finger. */
data class TouchScrollStep(val rotation: Double, val horizontal: Boolean)

/**
 * Converts finger positions into wheel rotations. Compose scrolls rotation * extent / 20 pixels per
 * wheel event on Windows, so a finger delta of d logical pixels needs -d * 20 / extent. Deltas come
 * from event positions rather than the JBR rotation, so they stay in the same logical units as the
 * component extent at every display scale. Begin and end never scroll.
 */
class TouchScrollNormalizer {
    private var lastX = 0
    private var lastY = 0
    private var active = false

    fun step(phase: TouchScrollPhase, x: Int, y: Int, width: Int, height: Int): TouchScrollStep {
        if (phase == TouchScrollPhase.END) {
            active = false
            return NONE
        }
        if (phase == TouchScrollPhase.BEGIN || !active) {
            active = true
            lastX = x
            lastY = y
            return NONE
        }
        val dx = x - lastX
        val dy = y - lastY
        lastX = x
        lastY = y
        val horizontal = abs(dx) > abs(dy)
        val delta = if (horizontal) dx else dy
        val extent = (if (horizontal) width else height).coerceAtLeast(1)
        return TouchScrollStep(rotation = -delta * WHEEL_EXTENT_DIVISOR / extent, horizontal = horizontal)
    }

    private companion object {
        const val WHEEL_EXTENT_DIVISOR = 20.0
        val NONE = TouchScrollStep(0.0, horizontal = false)
    }
}

/** Rewrites a JBR touch event so Compose scrolls one-to-one; any other event is returned unchanged. */
fun normalizeTouchScroll(event: AWTEvent, normalizer: TouchScrollNormalizer): AWTEvent {
    val wheel = event as? MouseWheelEvent ?: return event
    val phase = TouchScrollPhase.of(wheel) ?: return event
    val component = wheel.component
    val step = normalizer.step(phase, wheel.x, wheel.y, component?.width ?: 1, component?.height ?: 1)
    val modifiers = if (step.horizontal) {
        wheel.modifiersEx or InputEvent.SHIFT_DOWN_MASK
    } else {
        wheel.modifiersEx and InputEvent.SHIFT_DOWN_MASK.inv()
    }
    return MouseWheelEvent(
        wheel.component,
        wheel.id,
        wheel.`when`,
        modifiers,
        wheel.x,
        wheel.y,
        wheel.xOnScreen,
        wheel.yOnScreen,
        wheel.clickCount,
        wheel.isPopupTrigger,
        wheel.scrollType,
        1,
        0,
        step.rotation,
    )
}

/**
 * Event queue for JBR touch input on Windows. Swipes are delivered to the Compose scene as real
 * touch pointer events through [ComposeSceneTouchInjector] (1:1 drag, native fling, no wheel
 * animation); taps keep JBR's single mouse click. When the scene cannot be reached the touch
 * stream falls back to the normalized wheel path, and ordinary mouse wheel events are untouched.
 */
class TouchScrollEventQueue : EventQueue() {
    private val normalizer = TouchScrollNormalizer()
    private val router = TouchGestureRouter()
    private var injectorSource: Component? = null
    private var injector: ComposeSceneTouchInjector? = null
    private var injectionBroken = false

    // JBR touch timestamps are not reliable enough for velocity tracking; dispatch time is.
    private val clock = object {
        private var last = 0L

        fun next(): Long = maxOf(last, System.currentTimeMillis()).also { last = it }
    }

    override fun dispatchEvent(event: AWTEvent) {
        if (event is MouseWheelEvent) {
            val phase = TouchScrollPhase.of(event)
            if (phase != null && injectTouch(event, phase)) return
        } else if (event is MouseEvent && !router.onMouse(event.id == MouseEvent.MOUSE_PRESSED)) {
            return
        }
        super.dispatchEvent(normalizeTouchScroll(event, normalizer))
    }

    private fun injectTouch(event: MouseWheelEvent, phase: TouchScrollPhase): Boolean {
        if (injectionBroken) return false
        val target = injectorFor(event.component) ?: return false
        return runCatching {
            val position = target.scenePosition(event)
            router.onTouch(phase, position.x, position.y, clock.next(), touchSlopPx(event.component))
                .forEach(target::send)
            true
        }.getOrElse {
            injectionBroken = true
            false
        }
    }

    private fun injectorFor(component: Component?): ComposeSceneTouchInjector? {
        if (component !== injectorSource) {
            injectorSource = component
            injector = ComposeSceneTouchInjector.resolve(component)
        }
        return injector
    }

    companion object {
        @Volatile private var installed = false

        /** Compose Desktop's touch slop (18dp) in scene pixels for the component's screen. */
        fun touchSlopPx(component: Component?): Float {
            val scale = component?.graphicsConfiguration?.defaultTransform?.scaleX ?: 1.0
            return (TOUCH_SLOP_DP * scale).toFloat()
        }

        private const val TOUCH_SLOP_DP = 18.0

        /** Installs once, on Windows only; other platforms deliver real touchpad deltas. */
        fun install() {
            if (installed || !System.getProperty("os.name").orEmpty().startsWith("Windows")) return
            installed = true
            runCatching { Toolkit.getDefaultToolkit().systemEventQueue.push(TouchScrollEventQueue()) }
        }
    }
}
