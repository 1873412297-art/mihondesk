@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package mihon.desktop.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.awt.awtEventOrNull
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isBackPressed
import androidx.compose.ui.input.pointer.pointerInput
import java.awt.AWTEvent
import java.awt.Component
import java.awt.Toolkit
import java.awt.Window
import java.awt.event.AWTEventListener
import java.awt.event.MouseEvent
import javax.swing.SwingUtilities

internal const val AWT_MOUSE_BACK_BUTTON = 4

/**
 * Deduplicates a single hardware mouse-back press seen by both the AWT window listener and the
 * Compose pointer pipeline, while still letting rapid consecutive clicks navigate back step by step.
 */
internal class MouseBackDispatchGuard(
    private val nowNanos: () -> Long = System::nanoTime,
) {
    private var lastEventTimestampMillis: Long = 0L
    private var lastClaimNanos: Long = Long.MIN_VALUE

    @Synchronized
    fun tryClaim(eventTimestampMillis: Long = 0L): Boolean {
        val now = nowNanos()
        if (eventTimestampMillis > 0L && lastEventTimestampMillis > 0L) {
            if (eventTimestampMillis == lastEventTimestampMillis) return false
        } else if (lastClaimNanos != Long.MIN_VALUE && now - lastClaimNanos < FALLBACK_DEDUPE_WINDOW_NANOS) {
            return false
        }
        lastEventTimestampMillis = eventTimestampMillis
        lastClaimNanos = now
        return true
    }

    private companion object {
        const val FALLBACK_DEDUPE_WINDOW_NANOS = 40_000_000L
    }
}

internal val LocalMouseBackGuard = staticCompositionLocalOf<MouseBackDispatchGuard?> { null }

internal fun isMouseBackPress(event: PointerEvent): Boolean {
    if (event.type != PointerEventType.Press) return false
    if (event.button == PointerButton.Back || event.buttons.isBackPressed) return true
    return event.awtEventOrNull?.button == AWT_MOUSE_BACK_BUTTON
}

internal fun isUnhandledBackPress(event: PointerEvent, allowConsumed: Boolean = false): Boolean =
    isMouseBackPress(event) && (allowConsumed || event.changes.none { it.isConsumed })

internal fun isWindowOrOwnedBy(source: Window?, root: Window): Boolean {
    var current: Window? = source
    while (current != null) {
        if (current === root) return true
        current = current.owner
    }
    return false
}

internal fun shouldHandleAwtMouseBack(event: AWTEvent, rootWindow: Window): MouseEvent? {
    val mouseEvent = event as? MouseEvent ?: return null
    if (mouseEvent.id != MouseEvent.MOUSE_PRESSED || mouseEvent.button != AWT_MOUSE_BACK_BUTTON) return null
    val sourceWindow = when (val src = mouseEvent.source) {
        is Window -> src
        is Component -> SwingUtilities.getWindowAncestor(src)
        else -> null
    }
    if (!isWindowOrOwnedBy(sourceWindow, rootWindow)) return null
    return mouseEvent
}

/**
 * Installs a window-wide AWT listener for mouse side-button Back (button 4 / XBUTTON1), matching
 * browser behaviour across the title bar, grids, text inputs, and owned dialogs/popups.
 */
@Composable
internal fun InstallWindowMouseBackNavigation(
    window: ComposeWindow,
    guard: MouseBackDispatchGuard,
    enabled: () -> Boolean,
    onBack: () -> Unit,
) {
    val currentEnabled by rememberUpdatedState(enabled)
    val currentOnBack by rememberUpdatedState(onBack)
    DisposableEffect(window, guard) {
        val listener = AWTEventListener { event ->
            val mouseEvent = shouldHandleAwtMouseBack(event, window) ?: return@AWTEventListener
            if (!currentEnabled()) return@AWTEventListener
            if (!guard.tryClaim(mouseEvent.`when`)) return@AWTEventListener
            mouseEvent.consume()
            currentOnBack()
        }
        val toolkit = Toolkit.getDefaultToolkit()
        toolkit.addAWTEventListener(listener, AWTEvent.MOUSE_EVENT_MASK)
        onDispose {
            toolkit.removeAWTEventListener(listener)
        }
    }
}

private fun dispatchPointerBackIfClaimed(
    event: PointerEvent,
    guard: MouseBackDispatchGuard?,
    onTriggered: () -> Unit,
) {
    val ts = event.awtEventOrNull?.`when` ?: 0L
    if (guard != null && !guard.tryClaim(ts)) return
    event.changes.forEach { it.consume() }
    onTriggered()
}

/**
 * Compose-layer mouse back navigation fallback (also used by Compose UI tests without an AWT frame).
 * Outside the reader, [allowConsumed] stays true so buttons, grids, and text fields never block Back;
 * inside the reader, [allowConsumed] is false so the reader's side-button page turning keeps priority.
 */
@Composable
internal fun Modifier.navigateBackOnMouseBack(
    enabled: () -> Boolean,
    allowConsumed: () -> Boolean = { true },
    onBack: () -> Unit,
): Modifier {
    val currentEnabled by rememberUpdatedState(enabled)
    val currentAllowConsumed by rememberUpdatedState(allowConsumed)
    val currentOnBack by rememberUpdatedState(onBack)
    val guard = LocalMouseBackGuard.current
    return pointerInput(guard) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Final)
                if (isUnhandledBackPress(event, allowConsumed = currentAllowConsumed()) && currentEnabled()) {
                    dispatchPointerBackIfClaimed(event, guard, currentOnBack)
                }
            }
        }
    }
}

/** The mouse's back side button closes details, like Esc, and stops there. */
@Composable
internal fun Modifier.closeOnMouseBack(onClose: (() -> Unit)?): Modifier {
    val currentOnClose by rememberUpdatedState(onClose)
    val guard = LocalMouseBackGuard.current
    if (onClose == null) return this
    return pointerInput(guard) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (isMouseBackPress(event)) {
                    dispatchPointerBackIfClaimed(event, guard) { currentOnClose?.invoke() }
                }
            }
        }
    }
}
