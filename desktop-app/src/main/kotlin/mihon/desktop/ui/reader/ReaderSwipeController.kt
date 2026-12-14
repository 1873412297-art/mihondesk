package mihon.desktop.ui.reader

import mihon.desktop.reader.input.ReaderSwipePolicy
import mihon.desktop.reader.input.ReaderSwipeTurn
import mihon.reader.model.ReaderPan
import mihon.reader.model.ReaderViewport
import mihon.reader.model.ReadingMode

/** One drag frame on the page: pans live and records what the page bounds refused for swipe-to-turn. */
internal fun ReaderScreenState.handleGesturePan(delta: ReaderPan, viewport: ReaderViewport) {
    val current = session.state.value
    if (current.pages.isEmpty()) return
    val paged = current.mode != ReadingMode.VERTICAL && current.mode != ReadingMode.WEBTOON
    if (paged) {
        val base = panAccumulator.value ?: current.pan
        val target = panBoundsFor(current, viewport, current.zoom).panBy(base, delta)
        swipe.record(delta.x, delta.y, target.x - base.x, target.y - base.y)
    }
    handlePan(delta, viewport, live = true)
}

/** End of a page drag: commits the pan and turns the page when a touch swipe asks for it. */
internal fun ReaderScreenState.endGesturePan(release: ReaderPanRelease, viewport: ReaderViewport?) {
    commitLivePan()
    val overscrollX = swipe.overscrollX
    val overscrollY = swipe.overscrollY
    swipe.reset()
    if (!release.touch || viewport == null) return
    val turn = ReaderSwipePolicy.decide(
        mode = session.state.value.mode,
        overscrollX = overscrollX,
        overscrollY = overscrollY,
        velocityX = release.velocity.x,
        viewportWidth = viewport.width,
        density = density.density,
    ) ?: return
    when (turn) {
        ReaderSwipeTurn.NEXT -> nextPage()
        ReaderSwipeTurn.PREVIOUS -> previousPage()
    }
}
