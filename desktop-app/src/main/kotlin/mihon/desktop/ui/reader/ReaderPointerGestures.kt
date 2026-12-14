package mihon.desktop.ui.reader

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.unit.IntSize
import mihon.desktop.platform.TouchGestureRouter
import mihon.desktop.reader.input.ReaderDragFrame
import mihon.desktop.reader.input.ReaderDragTracker
import mihon.reader.model.ReaderViewport

/** How a reader drag ended: release velocity in px/s and whether a finger made it. */
internal data class ReaderPanRelease(val velocity: Offset, val touch: Boolean)

/**
 * Drag/pinch edge for the reader page surface.
 *
 * The one-to-one rule itself lives in [ReaderDragTracker]: the first frame after touch slop carries
 * the whole distance the finger travelled, so a drag never starts a slop-width behind the finger.
 * A drag a child already consumed (a continuous-mode LazyColumn) cancels this gesture instead of
 * competing with it, which keeps vertical scrolling owned by the list. The release reports the
 * finger velocity so a touch swipe can turn the page.
 */
internal fun Modifier.readerPageGestures(
    enabled: Boolean,
    onPan: (delta: Offset, viewport: ReaderViewport) -> Unit,
    onPanEnd: (ReaderPanRelease) -> Unit,
    onZoom: (factor: Float, centroid: Offset, viewport: ReaderViewport) -> Unit,
): Modifier = pointerInput(enabled) {
    if (!enabled) return@pointerInput
    awaitEachGesture { trackReaderGesture(onPan, onPanEnd, onZoom) }
}

private suspend fun AwaitPointerEventScope.trackReaderGesture(
    onPan: (delta: Offset, viewport: ReaderViewport) -> Unit,
    onPanEnd: (ReaderPanRelease) -> Unit,
    onZoom: (factor: Float, centroid: Offset, viewport: ReaderViewport) -> Unit,
) {
    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Main)
    // Swipes injected by TouchGestureRouter are pre-shifted by one slop, so it must not be added again.
    val preShifted = down.id.value >= TouchGestureRouter.INJECTED_POINTER_ID_BASE
    val tracker = ReaderDragTracker(viewConfiguration.touchSlop, includeSlop = !preShifted)
    val velocity = VelocityTracker()
    velocity.addPointerInputChange(down)
    val cancelled = followGesture(tracker, velocity, down.id, onPan, onZoom)
    if (!tracker.started) return
    val released = if (cancelled) Offset.Zero else velocity.calculateVelocity().let { Offset(it.x, it.y) }
    onPanEnd(ReaderPanRelease(released, touch = !cancelled && down.type == PointerType.Touch))
}

/** Feeds frames until every pointer is up (false) or a child consumed the drag (true). */
private suspend fun AwaitPointerEventScope.followGesture(
    tracker: ReaderDragTracker,
    velocity: VelocityTracker,
    downId: PointerId,
    onPan: (delta: Offset, viewport: ReaderViewport) -> Unit,
    onZoom: (factor: Float, centroid: Offset, viewport: ReaderViewport) -> Unit,
): Boolean {
    while (true) {
        val event = awaitPointerEvent(PointerEventPass.Main)
        if (event.changes.any { it.isConsumed }) return true
        event.changes.firstOrNull { it.id == downId && it.pressed }?.let(velocity::addPointerInputChange)
        if (event.changes.none { it.pressed }) return false
        val frame = tracker.onFrame(
            panChange = event.calculatePan(),
            zoomChange = event.calculateZoom(),
            centroidSize = event.calculateCentroidSize(useCurrent = false),
        ) ?: continue
        emitFrame(frame, event.calculateCentroid(useCurrent = false), onPan, onZoom)
        event.changes.forEach { if (it.positionChanged()) it.consume() }
    }
}

private fun AwaitPointerEventScope.emitFrame(
    frame: ReaderDragFrame,
    centroid: Offset,
    onPan: (delta: Offset, viewport: ReaderViewport) -> Unit,
    onZoom: (factor: Float, centroid: Offset, viewport: ReaderViewport) -> Unit,
) {
    val viewport = size.toReaderViewport()
    when {
        frame.zoom != 1f -> onZoom(frame.zoom, centroid, viewport)
        frame.pan != Offset.Zero -> onPan(frame.pan, viewport)
    }
}

internal fun IntSize.toReaderViewport(): ReaderViewport = ReaderViewport(
    width = width.coerceAtLeast(1),
    height = height.coerceAtLeast(1),
)
