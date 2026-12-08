package mihon.desktop.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.MouseButton
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import mihon.desktop.i18n.AppLanguage
import mihon.desktop.i18n.ProvideDesktopStrings
import mihon.desktop.navigation.DesktopDestination
import mihon.desktop.navigation.DesktopNavigator
import mihon.desktop.navigation.LocalDesktopNavigator
import mihon.desktop.ui.library.LibraryScreen
import mihon.desktop.ui.library.LibrarySelectionState
import mihon.desktop.ui.library.LibraryUiState
import mihon.desktop.ui.shortcut.DesktopShortcutMatcher
import mihon.desktop.ui.shortcut.ShellShortcutAction
import org.junit.jupiter.api.Test
import java.awt.Dialog
import java.awt.Frame
import java.awt.GraphicsEnvironment
import java.awt.Panel
import java.awt.event.MouseEvent

@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
class ShellMouseNavigationTest {

    @Test
    fun `dispatch guard deduplicates same AWT event timestamp but allows rapid consecutive clicks`() {
        var now = 1_000_000L
        val guard = MouseBackDispatchGuard(nowNanos = { now })

        // First hardware click (timestamp 5000): AWT listener claims it, Compose fallback is deduplicated.
        guard.tryClaim(5000L) shouldBe true
        guard.tryClaim(5000L) shouldBe false

        // Rapid second hardware click (distinct timestamp 5020) succeeds immediately.
        now += 10_000_000L
        guard.tryClaim(5020L) shouldBe true

        // Fallback window without timestamps deduplicates within 40ms, then allows after.
        val fallbackGuard = MouseBackDispatchGuard(nowNanos = { now })
        fallbackGuard.tryClaim(0L) shouldBe true
        now += 10_000_000L
        fallbackGuard.tryClaim(0L) shouldBe false
        now += 45_000_000L
        fallbackGuard.tryClaim(0L) shouldBe true
    }

    @Test
    fun `AWT filter accepts button 4 press for root and owned dialog and rejects others`() {
        if (GraphicsEnvironment.isHeadless()) return
        val root = Frame()
        val ownedDialog = Dialog(root)
        val otherWindow = Frame()
        val childPanel = Panel()
        root.add(childPanel)
        try {
            val pressOnChild = MouseEvent(childPanel, MouseEvent.MOUSE_PRESSED, 100L, 0, 10, 10, 1, false, 4)
            shouldHandleAwtMouseBack(pressOnChild, root).shouldNotBeNull()

            val pressOnOwnedDialog = MouseEvent(ownedDialog, MouseEvent.MOUSE_PRESSED, 101L, 0, 10, 10, 1, false, 4)
            shouldHandleAwtMouseBack(pressOnOwnedDialog, root).shouldNotBeNull()

            val releaseOnChild = MouseEvent(childPanel, MouseEvent.MOUSE_RELEASED, 102L, 0, 10, 10, 1, false, 4)
            shouldHandleAwtMouseBack(releaseOnChild, root).shouldBeNull()

            val forwardButton = MouseEvent(childPanel, MouseEvent.MOUSE_PRESSED, 103L, 0, 10, 10, 1, false, 5)
            shouldHandleAwtMouseBack(forwardButton, root).shouldBeNull()

            val leftClick = MouseEvent(childPanel, MouseEvent.MOUSE_PRESSED, 104L, 0, 10, 10, 1, false, 1)
            shouldHandleAwtMouseBack(leftClick, root).shouldBeNull()

            val pressOnOtherWindow = MouseEvent(otherWindow, MouseEvent.MOUSE_PRESSED, 105L, 0, 10, 10, 1, false, 4)
            shouldHandleAwtMouseBack(pressOnOtherWindow, root).shouldBeNull()
        } finally {
            ownedDialog.dispose()
            otherWindow.dispose()
            root.dispose()
        }
    }

    @Test
    fun `hardware browser back keys bypass text input focus as non-plain keys`() {
        DesktopShortcutMatcher.isPlainKey(Key.Back, ctrl = false, alt = false) shouldBe false
        DesktopShortcutMatcher.isPlainKey(Key.NavigatePrevious, ctrl = false, alt = false) shouldBe false

        DesktopShortcutMatcher.matchAction(Key.Back, isTextInputFocused = true) shouldBe
            ShellShortcutAction.NavigateBack
        DesktopShortcutMatcher.matchAction(Key.NavigatePrevious, isTextInputFocused = true) shouldBe
            ShellShortcutAction.NavigateBack
    }

    @Test
    fun `mouse back side button works over buttons, scroll lists, text fields, and across recompositions`() =
        runComposeUiTest {
            var backs = 0
            var recomposeTick by mutableIntStateOf(0)
            var query by mutableStateOf("hello")
            setContent {
                val tick = recomposeTick
                Box(
                    Modifier
                        .requiredSize(500.dp, 400.dp)
                        .navigateBackOnMouseBack(enabled = { true }, allowConsumed = { true }) {
                            // Fresh lambda capturing tick verifies recomposition does not break pointerInput.
                            if (tick >= 0) backs++
                        },
                ) {
                    Column(Modifier.fillMaxSize()) {
                        Button(onClick = {}, modifier = Modifier.testTag("action-btn")) {
                            Text("Action $tick")
                        }
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            modifier = Modifier.testTag("search-box"),
                        )
                        LazyColumn(Modifier.fillMaxSize().testTag("scroll-list")) {
                            items(20) { idx ->
                                Box(Modifier.clickable {}.testTag("row-$idx")) {
                                    Text("Item $idx")
                                }
                            }
                        }
                    }
                }
            }

            val backButton = MouseButton(PointerButton.Back.index)
            onNodeWithTag("action-btn").performMouseInput {
                press(backButton)
                release(backButton)
            }
            backs shouldBe 1

            recomposeTick++
            waitForIdle()

            onNodeWithTag("search-box").performMouseInput {
                press(backButton)
                release(backButton)
            }
            backs shouldBe 2

            onNodeWithTag("row-0").performMouseInput {
                press(backButton)
                release(backButton)
            }
            backs shouldBe 3
        }

    @Test
    fun `reader mode yields mouse back button when child consumes it in initial pass`() = runComposeUiTest {
        var shellBacks = 0
        var readerPages = 0
        setContent {
            Box(
                Modifier
                    .requiredSize(400.dp, 300.dp)
                    .navigateBackOnMouseBack(enabled = { true }, allowConsumed = { false }) {
                        shellBacks++
                    },
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .testTag("reader-surface")
                        .onPointerEvent(PointerEventType.Press, PointerEventPass.Initial) { event ->
                            if (event.button == PointerButton.Back) {
                                readerPages++
                                event.changes.forEach { it.consume() }
                            }
                        },
                )
            }
        }

        val backButton = MouseButton(PointerButton.Back.index)
        onNodeWithTag("reader-surface").performMouseInput {
            press(backButton)
            release(backButton)
        }

        readerPages shouldBe 1
        shellBacks shouldBe 0
    }

    @Test
    fun `closeOnMouseBack responds to PointerButton Back and deduplicates with shared guard`() = runComposeUiTest {
        var closes = 0
        var now = 1_000_000L
        val guard = MouseBackDispatchGuard(nowNanos = { now })
        setContent {
            CompositionLocalProvider(LocalMouseBackGuard provides guard) {
                Box(
                    Modifier
                        .requiredSize(300.dp, 300.dp)
                        .testTag("detail-pane")
                        .closeOnMouseBack { closes++ },
                )
            }
        }

        val backButton = MouseButton(PointerButton.Back.index)
        onNodeWithTag("detail-pane").performMouseInput {
            press(backButton)
            release(backButton)
        }
        closes shouldBe 1

        // Pre-claim simulates AWT listener handling the press first; Compose fallback must skip.
        now += 100_000_000L
        guard.tryClaim(0L) shouldBe true
        onNodeWithTag("detail-pane").performMouseInput {
            press(backButton)
            release(backButton)
        }
        closes shouldBe 1
    }

    @Test
    fun `library registers LIFO back handlers for filter dialog, selection mode, and detail pane`() =
        runComposeUiTest {
            val navigator = DesktopNavigator(DesktopDestination.Library) {}
            var uiState by mutableStateOf(
                LibraryUiState(
                    selectedMangaId = 42L,
                    isFilterDialogOpen = true,
                    selectionState = LibrarySelectionState(isSelectionMode = true, selectedMangaIds = setOf(42L)),
                ),
            )
            setContent {
                ProvideDesktopStrings(AppLanguage.English) {
                    CompositionLocalProvider(LocalDesktopNavigator provides navigator) {
                        LibraryScreen(
                            state = uiState,
                            onQueryChange = {},
                            onMangaSelected = {},
                            onBackFromDetail = { uiState = uiState.copy(selectedMangaId = null) },
                            onImportBackup = {},
                            onImportLocal = {},
                            onCloseFilterDialog = { uiState = uiState.copy(isFilterDialogOpen = false) },
                            onDeselectAll = { uiState = uiState.copy(selectionState = LibrarySelectionState()) },
                        )
                    }
                }
            }

            // 1st Back closes the filter dialog.
            runOnIdle { navigator.back() shouldBe true }
            waitForIdle()
            uiState.isFilterDialogOpen shouldBe false
            uiState.selectionState.isAnySelected shouldBe true
            uiState.selectedMangaId shouldBe 42L

            // 2nd Back exits selection mode.
            runOnIdle { navigator.back() shouldBe true }
            waitForIdle()
            uiState.selectionState.isAnySelected shouldBe false
            uiState.selectedMangaId shouldBe 42L

            // 3rd Back closes the open manga detail pane.
            runOnIdle { navigator.back() shouldBe true }
            waitForIdle()
            uiState.selectedMangaId shouldBe null
        }
}
