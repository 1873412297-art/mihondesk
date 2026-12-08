package mihon.desktop.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import mihon.desktop.DesktopRuntime
import mihon.desktop.i18n.DesktopStrings
import mihon.desktop.logging.DesktopLogger
import mihon.desktop.window.DisplayLayout
import mihon.desktop.window.WindowPlacement
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.event.WindowStateListener
import androidx.compose.ui.window.WindowPlacement as ComposeWindowPlacement

private const val WINDOW_PLACEMENT_SAVE_DEBOUNCE_MS = 400L

internal class AppWindowSetup(
    val controller: MainWindowController,
    val screen: DisplayLayout,
    val tray: DesktopTray,
    val updates: mihon.desktop.updates.AppUpdatePresenter,
    val close: (Boolean) -> Unit,
)

@Composable
internal fun rememberAppWindowSetup(
    app: AppSession,
    runtime: DesktopRuntime,
    host: MainWindowHost?,
    exitApplication: () -> Unit,
): AppWindowSetup {
    val screen = remember { DisplayLayout.current() }
    val initialPlacement = remember {
        screen.sanitize(app.state.preferences.windowPlacement ?: WindowPlacement(0, 0, 1280, 800, false))
    }
    val state = host?.windowState ?: appWindowState(initialPlacement)
    val controller = remember(state) {
        MainWindowController(state, screen, initialPlacement, runtime.preferences).also { ctrl ->
            runtime.onShutdown {
                val placement = ctrl.trackedWindowPlacement()
                runCatching {
                    runtime.preferences.updatePreferences { it.copy(windowPlacement = placement) }
                }.onFailure {
                    DesktopLogger.warn("Window", "Failed to save window placement on shutdown", it)
                }
            }
        }
    }
    lateinit var closeRef: (Boolean) -> Unit
    val tray = remember {
        mihon.desktop.StartupTrace.mark("tray created")
        DesktopTray(
            stringsProvider = { DesktopStrings.resolve(app.state.preferences.language) },
            onShow = { controller.showMainWindow() },
            onQuit = { closeRef(true) },
        ).also { runtime.onShutdown(it::dispose) }
    }
    fun close(force: Boolean) = closeApplication(app, runtime, controller, tray, force, exitApplication)
    closeRef = ::close
    val updates = remember(runtime.appUpdateService) {
        mihon.desktop.updates.AppUpdatePresenter(runtime.appUpdateService, app.scope, runtime.appUpdateInstaller) {
            close(true)
        }.also { runtime.onShutdown(it::shutdown) }
    }
    // A release found by the background check shows up on the update card right away.
    LaunchedEffect(updates, runtime.appUpdateWatcher) {
        runtime.appUpdateWatcher?.latest?.collect { release -> release?.let(updates::offer) }
    }
    return AppWindowSetup(controller, screen, tray, updates, ::close)
}

@Composable
internal fun ObserveWindowPlacementPersistence(
    window: ComposeWindow,
    windowController: MainWindowController,
    app: AppSession,
    runtime: DesktopRuntime,
) {
    val updates = remember(windowController) {
        MutableSharedFlow<WindowPlacement>(
            extraBufferCapacity = 1,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )
    }
    DisposableEffect(window, windowController, updates) {
        val emitIfChanged = {
            windowController.recordLiveBounds()?.let { updates.tryEmit(it) }
        }
        val componentListener = object : ComponentAdapter() {
            override fun componentResized(e: ComponentEvent) {
                emitIfChanged()
            }

            override fun componentMoved(e: ComponentEvent) {
                emitIfChanged()
            }

            override fun componentShown(e: ComponentEvent) {
                emitIfChanged()
            }
        }
        val stateListener = WindowStateListener { emitIfChanged() }
        window.addComponentListener(componentListener)
        window.addWindowStateListener(stateListener)
        emitIfChanged()
        onDispose {
            window.removeComponentListener(componentListener)
            window.removeWindowStateListener(stateListener)
        }
    }
    LaunchedEffect(updates, runtime, app) {
        updates.collectLatest { placement ->
            delay(WINDOW_PLACEMENT_SAVE_DEBOUNCE_MS)
            val updated = withContext(Dispatchers.IO) {
                runtime.preferences.updatePreferences { it.copy(windowPlacement = placement) }
            }
            app.state.preferences = updated
        }
    }
}

@Composable
private fun appWindowState(placement: WindowPlacement): WindowState = rememberWindowState(
    placement = if (placement.maximized) ComposeWindowPlacement.Maximized else ComposeWindowPlacement.Floating,
    position = WindowPosition(placement.x.dp, placement.y.dp),
    width = placement.width.dp,
    height = placement.height.dp,
)

private fun closeApplication(
    app: AppSession,
    runtime: DesktopRuntime,
    window: MainWindowController,
    tray: DesktopTray,
    force: Boolean,
    exitApplication: () -> Unit,
) {
    val stay = DesktopTray.shouldStayInBackground(
        app.state.preferences.runInBackgroundOnClose,
        tray.isSupported,
        window.composeWindow != null,
        force,
    )
    savePlacement(app, runtime, window)
    if (stay) {
        tray.ensureInstalled()
        window.composeWindow?.isVisible = false
        val strings = DesktopStrings.resolve(app.state.preferences.language)
        tray.showNotificationOnce(strings.trayHiddenTitle, strings.trayHiddenHint)
    } else {
        tray.dispose()
        exitApplication()
    }
}

private fun savePlacement(
    app: AppSession,
    runtime: DesktopRuntime,
    window: MainWindowController,
) {
    if (window.composeWindow == null) return
    window.recordLiveBounds()
    val placement = window.trackedWindowPlacement()
    app.state.preferences = runtime.preferences.updatePreferences {
        it.copy(windowPlacement = placement)
    }
}
