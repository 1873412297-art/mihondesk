package mihon.desktop.window

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import mihon.desktop.preferences.DesktopPreferenceStore
import mihon.desktop.reader.ReaderWindowMode
import mihon.desktop.ui.MainWindowController
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import androidx.compose.ui.window.WindowPlacement as ComposeWindowPlacement

class WindowPlacementTrackerTest {
    private val primary = ScreenBounds(0, 0, 1920, 1040)
    private val secondary = ScreenBounds(1920, 0, 1920, 1040)
    private val singleScreen = DisplayLayout(listOf(primary))
    private val dualScreen = DisplayLayout(listOf(primary, secondary))

    @Test
    fun `manual resize updates floating bounds while maximized preserves last normal bounds`() {
        val initial = WindowPlacement(100, 80, 1280, 800, maximized = false)
        val tracker = WindowPlacementTracker(initial, singleScreen)

        val resized = WindowPlacement(160, 90, 1480, 920, maximized = false)
        tracker.record(resized, isVisible = true, isIconified = false, inTransientMode = false, singleScreen) shouldBe
            resized
        tracker.lastNormalBounds shouldBe resized
        tracker.currentPlacement shouldBe resized

        // Identical duplicate event produces no redundant write.
        tracker.record(resized, isVisible = true, isIconified = false, inTransientMode = false, singleScreen)
            .shouldBeNull()

        // Maximizing records maximized = true without overwriting the manual floating size.
        val maximizedFrame = WindowPlacement(0, 0, 1920, 1040, maximized = true)
        val persistedMaximized = tracker.record(
            maximizedFrame,
            isVisible = true,
            isIconified = false,
            inTransientMode = false,
            singleScreen,
        )
        persistedMaximized shouldBe resized.copy(maximized = true)
        tracker.lastNormalBounds shouldBe resized
        tracker.currentPlacement shouldBe resized.copy(maximized = true)

        // Restoring from maximized returns to floating placement.
        tracker.record(resized, isVisible = true, isIconified = false, inTransientMode = false, singleScreen) shouldBe
            resized
        tracker.currentPlacement shouldBe resized
    }

    @Test
    fun `minimized, tray-hidden, invalid, and transient reader bounds never overwrite saved size`() {
        val initial = WindowPlacement(120, 60, 1440, 880, maximized = false)
        val tracker = WindowPlacementTracker(initial, singleScreen)

        // Windows minimized sentinel geometry.
        tracker.record(
            WindowPlacement(-32000, -32000, 160, 28, maximized = false),
            isVisible = true,
            isIconified = true,
            inTransientMode = false,
            singleScreen,
        ).shouldBeNull()

        // Hidden to system tray.
        tracker.record(
            WindowPlacement(0, 0, 900, 600, maximized = false),
            isVisible = false,
            isIconified = false,
            inTransientMode = false,
            singleScreen,
        ).shouldBeNull()

        // Transient reader fullscreen / borderless mode.
        tracker.record(
            WindowPlacement(0, 0, 1920, 1080, maximized = false),
            isVisible = true,
            isIconified = false,
            inTransientMode = true,
            singleScreen,
        ).shouldBeNull()

        // Zero-dimension frame before native peer layout.
        tracker.record(
            WindowPlacement(0, 0, 0, 0, maximized = false),
            isVisible = true,
            isIconified = false,
            inTransientMode = false,
            singleScreen,
        ).shouldBeNull()

        tracker.lastNormalBounds shouldBe initial
        tracker.currentPlacement shouldBe initial
    }

    @Test
    fun `moving manually resized window onto a second monitor keeps its bounds`() {
        val tracker = WindowPlacementTracker(WindowPlacement(100, 80, 1280, 800, false), singleScreen)
        val onSecondMonitor = WindowPlacement(2050, 70, 1520, 940, maximized = false)

        tracker.record(
            onSecondMonitor,
            isVisible = true,
            isIconified = false,
            inTransientMode = false,
            dualScreen,
        ) shouldBe
            onSecondMonitor
        tracker.currentPlacement shouldBe onSecondMonitor
    }

    @Test
    fun `leaving reader in normal mode keeps manually resized window size`(@TempDir tempDir: Path) {
        val store = DesktopPreferenceStore(tempDir.resolve("preferences.properties"))
        val startup = WindowPlacement(100, 80, 1280, 800, maximized = false)
        val windowState = WindowState(
            placement = ComposeWindowPlacement.Floating,
            position = WindowPosition(startup.x.dp, startup.y.dp),
            size = DpSize(startup.width.dp, startup.height.dp),
        )
        val controller = MainWindowController(
            windowState = windowState,
            screen = singleScreen,
            savedPlacement = startup,
            preferenceStore = store,
            layoutProvider = { singleScreen },
        )

        // User manually resizes the window while browsing.
        val manual = WindowPlacement(210, 95, 1560, 930, maximized = false)
        windowState.position = WindowPosition(manual.x.dp, manual.y.dp)
        windowState.size = DpSize(manual.width.dp, manual.height.dp)
        controller.recordBounds(manual)

        // Leaving Reader calls transitionReaderWindow(NORMAL); it must NOT snap back to startup bounds.
        controller.transitionReaderWindow(ReaderWindowMode.NORMAL)

        windowState.size shouldBe DpSize(1560.dp, 930.dp)
        windowState.position shouldBe WindowPosition(210.dp, 95.dp)
        controller.trackedWindowPlacement() shouldBe manual
    }

    @Test
    fun `leaving reader fullscreen restores manual floating bounds or maximized state`(@TempDir tempDir: Path) {
        val store = DesktopPreferenceStore(tempDir.resolve("preferences.properties"))
        val startup = WindowPlacement(100, 80, 1280, 800, maximized = false)
        val windowState = WindowState(
            placement = ComposeWindowPlacement.Floating,
            position = WindowPosition(startup.x.dp, startup.y.dp),
            size = DpSize(startup.width.dp, startup.height.dp),
        )
        val controller = MainWindowController(
            windowState = windowState,
            screen = singleScreen,
            savedPlacement = startup,
            preferenceStore = store,
            layoutProvider = { singleScreen },
        )

        // 1) Floating manual resize -> Reader Fullscreen -> Normal restores exact manual size.
        val manual = WindowPlacement(180, 75, 1500, 910, maximized = false)
        controller.recordBounds(manual)
        controller.toggleReaderFullscreen()
        controller.readerWindowMode shouldBe ReaderWindowMode.FULLSCREEN
        windowState.placement shouldBe ComposeWindowPlacement.Fullscreen

        controller.transitionReaderWindow(ReaderWindowMode.NORMAL)
        windowState.placement shouldBe ComposeWindowPlacement.Floating
        windowState.size shouldBe DpSize(1500.dp, 910.dp)
        windowState.position shouldBe WindowPosition(180.dp, 75.dp)

        // 2) Maximized window -> Reader Fullscreen -> Normal restores Maximized AND preserves floating bounds.
        controller.recordBounds(WindowPlacement(0, 0, 1920, 1040, maximized = true))
        controller.toggleReaderFullscreen()
        controller.transitionReaderWindow(ReaderWindowMode.NORMAL)

        windowState.placement shouldBe ComposeWindowPlacement.Maximized
        windowState.size shouldBe DpSize(1500.dp, 910.dp)
        controller.trackedWindowPlacement() shouldBe manual.copy(maximized = true)
    }
}
