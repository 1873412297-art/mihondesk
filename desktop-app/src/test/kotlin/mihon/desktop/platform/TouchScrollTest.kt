package mihon.desktop.platform

import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import org.junit.jupiter.api.Test
import java.awt.Component
import java.awt.event.MouseEvent
import java.awt.event.MouseWheelEvent

class TouchScrollTest {

    private val component = object : Component() {}.apply { setSize(800, 1000) }

    private fun wheel(scrollType: Int, y: Int, rotation: Double, x: Int = 300) = MouseWheelEvent(
        component, MouseEvent.MOUSE_WHEEL, 0L, 0, x, y, x, y, 0, false, scrollType, 1, rotation.toInt(), rotation,
    )

    @Test
    fun `jbr touch scroll types map to phases and plain wheel events do not`() {
        TouchScrollPhase.of(wheel(2, 0, 1.0)) shouldBe TouchScrollPhase.BEGIN
        TouchScrollPhase.of(wheel(3, 0, -10.0)) shouldBe TouchScrollPhase.UPDATE
        TouchScrollPhase.of(wheel(4, 0, 1.0)) shouldBe TouchScrollPhase.END
        TouchScrollPhase.of(wheel(MouseWheelEvent.WHEEL_UNIT_SCROLL, 0, 1.0)) shouldBe null
        TouchScrollPhase.of(wheel(MouseWheelEvent.WHEEL_BLOCK_SCROLL, 0, 1.0)) shouldBe null
        TouchScrollPhase.of("not an event") shouldBe null
    }

    @Test
    fun `a tap's begin and end events never scroll`() {
        // Captured from JBR 21 on Windows for one injected tap: begin(+1), press, release, end(+1).
        val normalizer = TouchScrollNormalizer()
        (normalizeTouchScroll(wheel(2, 200, 1.0), normalizer) as MouseWheelEvent).preciseWheelRotation shouldBe 0.0
        (normalizeTouchScroll(wheel(4, 200, 1.0), normalizer) as MouseWheelEvent).preciseWheelRotation shouldBe 0.0
    }

    @Test
    fun `swipe frames become one-to-one wheel rotations instead of one notch per pixel`() {
        val normalizer = TouchScrollNormalizer()
        normalizer.step(TouchScrollPhase.BEGIN, 300, 200, 800, 1000)
        // Finger moves down 20px: Compose scrolls rotation * 1000 / 20 = -20px, i.e. content follows.
        val step = normalizer.step(TouchScrollPhase.UPDATE, 300, 220, 800, 1000)
        step.horizontal shouldBe false
        step.rotation shouldBe -0.4
        normalizer.step(TouchScrollPhase.UPDATE, 300, 210, 800, 1000).rotation shouldBe 0.2
    }

    @Test
    fun `horizontal swipes become shift wheel events scaled by width`() {
        val normalizer = TouchScrollNormalizer()
        normalizeTouchScroll(wheel(2, 200, 1.0, x = 300), normalizer)
        val event = normalizeTouchScroll(wheel(3, 202, -40.0, x = 340), normalizer) as MouseWheelEvent
        event.isShiftDown shouldBe true
        event.preciseWheelRotation shouldBe -1.0
        event.scrollType shouldBe 3
        event.scrollAmount shouldBe 1
    }

    @Test
    fun `an update without a begin is treated as the start of the gesture`() {
        val normalizer = TouchScrollNormalizer()
        normalizer.step(TouchScrollPhase.UPDATE, 0, 500, 800, 1000).rotation shouldBe 0.0
        normalizer.step(TouchScrollPhase.UPDATE, 0, 450, 800, 1000).rotation shouldBe 1.0
        normalizer.step(TouchScrollPhase.END, 0, 450, 800, 1000).rotation shouldBe 0.0
        normalizer.step(TouchScrollPhase.UPDATE, 0, 900, 800, 1000).rotation shouldBe 0.0
    }

    @Test
    fun `ordinary mouse wheel events pass through untouched`() {
        val event = wheel(MouseWheelEvent.WHEEL_UNIT_SCROLL, 200, 1.0)
        normalizeTouchScroll(event, TouchScrollNormalizer()) shouldBeSameInstanceAs event
    }
}
