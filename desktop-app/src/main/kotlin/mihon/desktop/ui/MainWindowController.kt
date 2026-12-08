package mihon.desktop.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import mihon.desktop.preferences.DesktopPreferenceStore
import mihon.desktop.reader.DesktopReaderSettingsStore
import mihon.desktop.reader.ReaderWindowMode
import mihon.desktop.reader.window.ReaderWindowController
import mihon.desktop.reader.window.ReaderWindowEscape
import mihon.desktop.window.DisplayLayout
import mihon.desktop.window.WindowPlacement
import mihon.desktop.window.WindowPlacementTracker
import java.awt.EventQueue
import java.awt.Frame
import androidx.compose.ui.window.WindowPlacement as ComposeWindowPlacement

/** The main AWT window and the reader's fullscreen / borderless window modes. */
@Stable
internal class MainWindowController(
    val windowState: WindowState,
    val screen: DisplayLayout,
    savedPlacement: WindowPlacement,
    private val preferenceStore: DesktopPreferenceStore,
    private val layoutProvider: () -> DisplayLayout = DisplayLayout::current,
) {
    private val placementTracker = WindowPlacementTracker(savedPlacement, screen)

    var composeWindow: ComposeWindow? by mutableStateOf(null)
    var readerWindowMode by mutableStateOf(ReaderWindowMode.NORMAL)
        private set
    var readerWindowController = ReaderWindowController(placementTracker.currentPlacement)
        private set

    fun recordLiveBounds(): WindowPlacement? {
        val window = composeWindow ?: return null
        val extendedState = window.extendedState
        val isIconified = (extendedState and Frame.ICONIFIED) != 0 || windowState.isMinimized
        val isMaximized = (extendedState and Frame.MAXIMIZED_BOTH) != 0 ||
            windowState.placement == ComposeWindowPlacement.Maximized
        val inTransientMode = readerWindowMode != ReaderWindowMode.NORMAL ||
            windowState.placement == ComposeWindowPlacement.Fullscreen
        val live = WindowPlacement(
            x = window.x,
            y = window.y,
            width = window.width,
            height = window.height,
            maximized = isMaximized,
        )
        val changed = placementTracker.record(
            bounds = live,
            isVisible = window.isVisible,
            isIconified = isIconified,
            inTransientMode = inTransientMode,
            layout = layoutProvider(),
        )
        if (!inTransientMode) {
            readerWindowController.syncNormalBounds(placementTracker.currentPlacement)
        }
        return changed
    }

    /** Records an external/synthetic bounds update (useful for tests without a native AWT frame). */
    internal fun recordBounds(
        bounds: WindowPlacement,
        isVisible: Boolean = true,
        isIconified: Boolean = false,
    ): WindowPlacement? {
        val inTransientMode = readerWindowMode != ReaderWindowMode.NORMAL ||
            windowState.placement == ComposeWindowPlacement.Fullscreen
        val changed = placementTracker.record(
            bounds = bounds,
            isVisible = isVisible,
            isIconified = isIconified,
            inTransientMode = inTransientMode,
            layout = layoutProvider(),
        )
        if (!inTransientMode) {
            readerWindowController.syncNormalBounds(placementTracker.currentPlacement)
        }
        return changed
    }

    fun trackedWindowPlacement(): WindowPlacement =
        layoutProvider().sanitize(placementTracker.currentPlacement)

    fun currentWindowPlacement(): WindowPlacement {
        recordLiveBounds()
        return placementTracker.currentPlacement
    }

    fun applyReaderWindowMode(mode: ReaderWindowMode) {
        readerWindowMode = mode
        when (mode) {
            ReaderWindowMode.FULLSCREEN -> windowState.placement = ComposeWindowPlacement.Fullscreen
            ReaderWindowMode.BORDERLESS -> windowState.placement = ComposeWindowPlacement.Floating
            ReaderWindowMode.NORMAL -> {
                val restore = layoutProvider().sanitize(readerWindowController.restorePlacement)
                val normal = restore.normalBounds()
                if (restore.maximized) {
                    windowState.position = WindowPosition(normal.x.dp, normal.y.dp)
                    windowState.size = DpSize(normal.width.dp, normal.height.dp)
                    windowState.placement = ComposeWindowPlacement.Maximized
                } else {
                    windowState.placement = ComposeWindowPlacement.Floating
                    windowState.position = WindowPosition(normal.x.dp, normal.y.dp)
                    windowState.size = DpSize(normal.width.dp, normal.height.dp)
                }
            }
        }
        val settingsStore = DesktopReaderSettingsStore(preferenceStore)
        settingsStore.save(settingsStore.load().copy(lastWindowMode = mode))
    }

    fun transitionReaderWindow(mode: ReaderWindowMode) {
        if (readerWindowController.mode == mode && readerWindowMode == mode) return
        val current = currentWindowPlacement()
        readerWindowController.transition(mode, current)
        applyReaderWindowMode(mode)
    }

    fun toggleReaderFullscreen() =
        applyReaderWindowMode(readerWindowController.toggleFullscreen(currentWindowPlacement()))

    fun toggleReaderBorderless() =
        applyReaderWindowMode(readerWindowController.toggleBorderless(currentWindowPlacement()))

    /** Restores the reader's last window mode when a reader opens in a normal window. */
    fun restoreReaderWindowMode() {
        if (readerWindowController.mode != ReaderWindowMode.NORMAL) return
        val savedReaderMode = DesktopReaderSettingsStore(preferenceStore).load().lastWindowMode
        if (savedReaderMode != ReaderWindowMode.NORMAL) {
            readerWindowController.restore(savedReaderMode, currentWindowPlacement())
            applyReaderWindowMode(savedReaderMode)
        }
    }

    /** Returns true when Escape should close the reader rather than leave a window mode. */
    fun handleReaderEscape(): Boolean = when (readerWindowController.onEscape(currentWindowPlacement())) {
        ReaderWindowEscape.ReturnedToNormal -> {
            applyReaderWindowMode(ReaderWindowMode.NORMAL)
            false
        }
        ReaderWindowEscape.CloseReader -> true
    }

    fun showMainWindow(fromAnotherProcess: Boolean = false) {
        val window = composeWindow ?: return
        EventQueue.invokeLater {
            if (!window.isVisible) {
                window.isVisible = true
            }
            if ((window.extendedState and Frame.ICONIFIED) != 0) {
                window.extendedState = window.extendedState and Frame.ICONIFIED.inv()
            }
            if (fromAnotherProcess && !window.isAlwaysOnTop) {
                // Windows may only flash the taskbar for toFront() from a background process.
                window.isAlwaysOnTop = true
                window.isAlwaysOnTop = false
            }
            window.toFront()
            window.requestFocus()
        }
    }
}
