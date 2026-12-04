package mihon.desktop.ui.reader

internal data class ReaderOverlayVisibilityState(
    val chromeVisible: Boolean = true,
    val cursorVisible: Boolean = true,
    val pointerOverControls: Boolean = false,
)

internal sealed interface ReaderOverlayEvent {
    data object PointerAtEdge : ReaderOverlayEvent
    data object PointerMoved : ReaderOverlayEvent
    data object ReadingInput : ReaderOverlayEvent
    data object ControlEntered : ReaderOverlayEvent
    data object ControlExited : ReaderOverlayEvent
    data object IdleTimeout : ReaderOverlayEvent
}

internal fun reduceReaderOverlayVisibility(
    state: ReaderOverlayVisibilityState,
    event: ReaderOverlayEvent,
): ReaderOverlayVisibilityState = when (event) {
    ReaderOverlayEvent.PointerAtEdge -> state.copy(chromeVisible = true, cursorVisible = true)

    // Keyboard/page-turn input must not reveal hidden chrome; when chrome is already visible
    // it keeps the pointer visible and resets the idle timer via chromeHideRequests.
    ReaderOverlayEvent.ReadingInput -> if (state.chromeVisible) state.copy(cursorVisible = true) else state

    ReaderOverlayEvent.PointerMoved -> state.copy(cursorVisible = true)

    ReaderOverlayEvent.ControlEntered -> state.copy(
        chromeVisible = true,
        cursorVisible = true,
        pointerOverControls = true,
    )

    ReaderOverlayEvent.ControlExited -> state.copy(pointerOverControls = false)
    ReaderOverlayEvent.IdleTimeout -> if (state.pointerOverControls) {
        state
    } else {
        state.copy(chromeVisible = false, cursorVisible = false)
    }
}

/**
 * The cursor is hidden only while actively reading. States that render interactive UI instead of
 * pages (loading, failed, closed) always need a visible pointer - otherwise a hide triggered before
 * the failure would leave the retry button unreachable without a cursor.
 */
internal fun readerCursorVisible(
    cursorVisible: Boolean,
    readerReady: Boolean,
    interactiveOverlayOpen: Boolean = false,
): Boolean = cursorVisible || !readerReady || interactiveOverlayOpen
