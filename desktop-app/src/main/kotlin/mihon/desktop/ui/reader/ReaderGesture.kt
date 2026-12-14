package mihon.desktop.ui.reader

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import mihon.desktop.reader.input.InputPoint
import mihon.desktop.reader.input.ReaderSideButton
import mihon.reader.model.ReaderPan
import mihon.reader.model.ReaderViewport

/**
 * Pointer-input edge for the reader surface. It only translates Compose pointer events into
 * semantic callbacks; state clamping and double-tap decisions live in [ReaderGesturePolicy], and
 * the one-to-one drag rule lives in [readerPageGestures].
 */
@Composable
@OptIn(ExperimentalComposeUiApi::class)
internal fun ReaderGestureArea(
    enabled: Boolean,
    onPress: (normalizedX: Float) -> Unit,
    onTap: (normalizedX: Float) -> Unit,
    onDoubleTap: (viewport: ReaderViewport) -> Unit,
    onPan: (delta: ReaderPan, viewport: ReaderViewport) -> Unit,
    onZoomBy: (factor: Float, centroid: InputPoint, viewport: ReaderViewport) -> Unit,
    modifier: Modifier = Modifier,
    onPanEnd: (ReaderPanRelease) -> Unit = {},
    onLongPress: (normalizedX: Float) -> Unit = {},
    onSecondaryClick: () -> Unit = {},
    onSideButton: (ReaderSideButton) -> Unit = {},
    onPointerMove: () -> Unit = {},
    content: @Composable BoxScope.() -> Unit,
) {
    val currentOnPress by rememberUpdatedState(onPress)
    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnDoubleTap by rememberUpdatedState(onDoubleTap)
    val currentOnLongPress by rememberUpdatedState(onLongPress)
    val currentOnSecondaryClick by rememberUpdatedState(onSecondaryClick)
    val currentOnSideButton by rememberUpdatedState(onSideButton)
    val currentOnPointerMove by rememberUpdatedState(onPointerMove)
    val currentOnPan by rememberUpdatedState(onPan)
    val currentOnPanEnd by rememberUpdatedState(onPanEnd)
    val currentOnZoomBy by rememberUpdatedState(onZoomBy)
    val pointerButtonModifier = if (enabled) {
        Modifier.onPointerEvent(PointerEventType.Press, PointerEventPass.Initial) { event ->
            when (event.button) {
                PointerButton.Secondary -> currentOnSecondaryClick()
                PointerButton.Back -> currentOnSideButton(ReaderSideButton.BACK)
                PointerButton.Forward -> currentOnSideButton(ReaderSideButton.FORWARD)
                else -> return@onPointerEvent
            }
            event.changes.forEach { it.consume() }
        }
    } else {
        Modifier
    }
    // Movement reporting is passive: it must keep working even when the gesture area is disabled,
    // because a hidden cursor is only restored by movement (see readerCursorVisible).
    val pointerMoveModifier = Modifier.onPointerEvent(PointerEventType.Move, PointerEventPass.Initial) {
        currentOnPointerMove()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                val areaSize = size
                detectTapGestures(
                    onPress = { position ->
                        val width = areaSize.width.coerceAtLeast(1)
                        currentOnPress((position.x / width).coerceIn(0f, 1f))
                    },
                    onTap = { position ->
                        val width = areaSize.width.coerceAtLeast(1)
                        currentOnTap((position.x / width).coerceIn(0f, 1f))
                    },
                    onDoubleTap = {
                        currentOnDoubleTap(areaSize.toReaderViewport())
                    },
                    onLongPress = { position ->
                        val width = areaSize.width.coerceAtLeast(1)
                        currentOnLongPress((position.x / width).coerceIn(0f, 1f))
                    },
                )
            }
            .readerPageGestures(
                enabled = enabled,
                onPan = { delta, viewport -> currentOnPan(ReaderPan(delta.x, delta.y), viewport) },
                onPanEnd = { currentOnPanEnd(it) },
                onZoom = { factor, centroid, viewport ->
                    val inputCentroid = InputPoint(
                        x = (centroid.x / viewport.width).coerceIn(0f, 1f),
                        y = (centroid.y / viewport.height).coerceIn(0f, 1f),
                    )
                    currentOnZoomBy(factor, inputCentroid, viewport)
                },
            )
            .then(pointerButtonModifier)
            .then(pointerMoveModifier),
        content = content,
    )
}
