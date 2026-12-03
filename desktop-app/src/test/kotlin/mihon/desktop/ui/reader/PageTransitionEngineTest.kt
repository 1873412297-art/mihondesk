package mihon.desktop.ui.reader

import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import mihon.desktop.reader.ReaderPageTransition
import mihon.reader.model.ReadingMode
import org.junit.jupiter.api.Test

class PageTransitionEngineTest {

    private fun spread(index: Int): ReaderSpread {
        return ReaderSpread(
            pageIndices = listOf(index),
            pages = listOf(testPage(index)),
        )
    }

    @Test
    fun `resolveForComposition starts transition synchronously on spread change`() {
        val s0 = spread(0)
        val s1 = spread(1)
        val controller = PageTransitionController(
            initialSpread = s0,
            initialChapterId = 1L,
            initialMode = ReadingMode.SINGLE_LTR,
        )

        val renderState = controller.resolveForComposition(
            targetSpread = s1,
            chapterId = 1L,
            mode = ReadingMode.SINGLE_LTR,
            transition = ReaderPageTransition.SLIDE,
            isRtl = false,
            validPageIndices = 0..4,
        )

        val active = renderState.activeTransition.shouldNotBeNull()
        active.outgoingSpread shouldBe s0
        active.incomingSpread shouldBe s1
        active.direction shouldBe 1f
        controller.currentProgress() shouldBe 0f
    }

    @Test
    fun `reversing mid-transition keeps outgoing and incoming without snapping`() {
        val s0 = spread(0)
        val s1 = spread(1)
        val controller = PageTransitionController(
            initialSpread = s0,
            initialChapterId = 1L,
            initialMode = ReadingMode.SINGLE_LTR,
        )

        val first = controller.resolveForComposition(
            targetSpread = s1,
            chapterId = 1L,
            mode = ReadingMode.SINGLE_LTR,
            transition = ReaderPageTransition.SLIDE,
            isRtl = false,
            validPageIndices = 0..4,
        )
        val reversed = controller.resolveForComposition(
            targetSpread = s0,
            chapterId = 1L,
            mode = ReadingMode.SINGLE_LTR,
            transition = ReaderPageTransition.SLIDE,
            isRtl = false,
            validPageIndices = 0..4,
        )

        val active = reversed.activeTransition.shouldNotBeNull()
        active.outgoingSpread shouldBe s0
        active.incomingSpread shouldBe s1
        (reversed.generation > first.generation) shouldBe true
    }

    @Test
    fun `chapter change or NONE transition resets immediately without active transition`() {
        val s0 = spread(0)
        val s1 = spread(1)
        val controller = PageTransitionController(
            initialSpread = s0,
            initialChapterId = 1L,
            initialMode = ReadingMode.SINGLE_LTR,
        )

        controller.resolveForComposition(
            targetSpread = s1,
            chapterId = 1L,
            mode = ReadingMode.SINGLE_LTR,
            transition = ReaderPageTransition.FADE,
            isRtl = false,
            validPageIndices = 0..4,
        )

        val afterChapterChange = controller.resolveForComposition(
            targetSpread = s0,
            chapterId = 2L,
            mode = ReadingMode.SINGLE_LTR,
            transition = ReaderPageTransition.FADE,
            isRtl = false,
            validPageIndices = 0..4,
        )
        afterChapterChange.activeTransition.shouldBeNull()
        afterChapterChange.settledSpread shouldBe s0
        controller.currentProgress() shouldBe 1f

        val afterNone = controller.resolveForComposition(
            targetSpread = s1,
            chapterId = 2L,
            mode = ReadingMode.SINGLE_LTR,
            transition = ReaderPageTransition.NONE,
            isRtl = false,
            validPageIndices = 0..4,
        )
        afterNone.activeTransition.shouldBeNull()
        afterNone.settledSpread shouldBe s1
    }
}
