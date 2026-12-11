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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.unit.IntSize
import mihon.desktop.reader.input.ReaderDragFrame
import mihon.desktop.reader.input.ReaderDragTracker
import mihon.reader.model.ReaderViewport

/**
 * Drag/pinch edge for the reader page surface.
 *
 * The one-to-one rule itself lives in [ReaderDragTracker]: the first frame after touch slop carries
 * the whole distance the finger travelled, so a drag never starts a slop-width behind the finger.
 * A drag a child already consumed (a continuous-mode LazyColumn) cancels this gesture instead of
 * competing with it, which keeps vertical scrolling owned by the list.
 */
internal fun Modifier.readerPageGestures(
    enabled: Boolean,
    onPan: (delta: Offset, viewport: ReaderViewport) -> Unit,
    onPanEnd: () -> Unit,
    onZoom: (factor: Float, centroid: Offset, viewport: ReaderViewport) -> Unit,
): Modifier = pointerInput(enabled) {
    if (!enabled) return@pointerInput
    awaitEachGesture { trackReaderGesture(onPan, onPanEnd, onZoom) }
}

private suspend fun AwaitPointerEventScope.trackReaderGesture(
    onPan: (delta: Offset, viewport: ReaderViewport) -> Unit,
    onPanEnd: () -> Unit,
    onZoom: (factor: Float, centroid: Offset, viewport: ReaderViewport) -> Unit,
) {
    val tracker = ReaderDragTracker(viewConfiguration.touchSlop)
    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Main)
    gesture@ while (true) {
        val event = awaitPointerEvent(PointerEventPass.Main)
        if (event.changes.any { it.isConsumed }) break@gesture
        if (event.changes.none { it.pressed }) break@gesture
        val frame = tracker.onFrame(
            panChange = event.calculatePan(),
            zoomChange = event.calculateZoom(),
            centroidSize = event.calculateCentroidSize(useCurrent = false),
        )
        if (frame == null) continue
        emitFrame(frame, event.calculateCentroid(useCurrent = false), onPan, onZoom)
        event.changes.forEach { if (it.positionChanged()) it.consume() }
    }
    if (tracker.started) onPanEnd()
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
