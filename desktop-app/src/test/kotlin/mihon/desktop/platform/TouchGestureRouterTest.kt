package mihon.desktop.platform

import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class TouchGestureRouterTest {
    private val slop = 18f

    @Test
    fun tapStaysOnTheMousePathAndInjectsNothing() {
        // JBR 21 on Windows, one tap: begin, end, then mouse moved/pressed/released/clicked.
        val router = TouchGestureRouter()
        router.onTouch(TouchScrollPhase.BEGIN, 300f, 200f, 0L, slop).shouldBeEmpty()
        router.onTouch(TouchScrollPhase.END, 300f, 200f, 1L, slop).shouldBeEmpty()
        router.onMouse(pressed = false) shouldBe true
        router.onMouse(pressed = true) shouldBe true
        router.onMouse(pressed = false) shouldBe true
    }

    @Test
    fun swipeBecomesPressMovesAndReleaseShiftedBySlop() {
        val router = TouchGestureRouter()
        router.onTouch(TouchScrollPhase.BEGIN, 300f, 200f, 10L, slop).shouldBeEmpty()
        val first = router.onTouch(TouchScrollPhase.UPDATE, 300f, 220f, 40L, slop)
        first.map { it.kind } shouldBe listOf(SyntheticTouch.Kind.PRESS, SyntheticTouch.Kind.MOVE)
        // The press stays where the finger landed so hit testing picks the right container.
        (first[0].x to first[0].y) shouldBe (300f to 200f)
        first[0].timeMillis shouldBe 10L
        // Moves carry one slop along the first direction, so Compose starts dragging at once.
        (first[1].x to first[1].y) shouldBe (300f to 238f)
        val next = router.onTouch(TouchScrollPhase.UPDATE, 300f, 230f, 70L, slop).single()
        (next.x to next.y) shouldBe (300f to 248f)
        router.dragging shouldBe true
        val release = router.onTouch(TouchScrollPhase.END, 300f, 230f, 80L, slop).single()
        release.kind shouldBe SyntheticTouch.Kind.RELEASE
        (release.x to release.y) shouldBe (300f to 248f)
        router.dragging shouldBe false
        setOf(first[0].pointerId, first[1].pointerId, next.pointerId, release.pointerId).size shouldBe 1
    }

    @Test
    fun mouseEventsAreDroppedOnlyWhileASwipeIsDelivered() {
        val router = TouchGestureRouter()
        router.onTouch(TouchScrollPhase.BEGIN, 0f, 0f, 0L, slop)
        router.onMouse(pressed = false) shouldBe true
        router.onTouch(TouchScrollPhase.UPDATE, 0f, 30f, 1L, slop)
        router.onMouse(pressed = true) shouldBe false
        router.onTouch(TouchScrollPhase.END, 0f, 30f, 2L, slop)
        router.onMouse(pressed = true) shouldBe true
    }

    @Test
    fun aMousePressedTapNeverTurnsIntoATouchDrag() {
        val router = TouchGestureRouter()
        router.onTouch(TouchScrollPhase.BEGIN, 0f, 0f, 0L, slop)
        router.onMouse(pressed = true) shouldBe true
        router.onTouch(TouchScrollPhase.UPDATE, 0f, 40f, 1L, slop).shouldBeEmpty()
        router.onTouch(TouchScrollPhase.END, 0f, 40f, 2L, slop).shouldBeEmpty()
    }

    @Test
    fun everySwipeGetsAFreshPointerIdAndAnUpdateWithoutBeginAnchors() {
        val router = TouchGestureRouter()
        router.onTouch(TouchScrollPhase.UPDATE, 0f, 0f, 0L, slop).shouldBeEmpty()
        val a = router.onTouch(TouchScrollPhase.UPDATE, 0f, 10f, 1L, slop).first().pointerId
        router.onTouch(TouchScrollPhase.END, 0f, 10f, 2L, slop)
        router.onTouch(TouchScrollPhase.BEGIN, 0f, 0f, 3L, slop)
        val b = router.onTouch(TouchScrollPhase.UPDATE, 10f, 0f, 4L, slop).first().pointerId
        (a == b) shouldBe false
    }
}
