package mihon.desktop.ui.library

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import mihon.desktop.navigation.DesktopBackHandler
import kotlin.math.roundToInt

/** Registers LIFO back handlers so mouse Back / Alt+Left / Backspace dismiss dialogs, selection, then details. */
@Composable
internal fun RegisterLibraryBackHandlers(
    state: LibraryUiState,
    standaloneDetails: Boolean,
    onBackFromDetail: () -> Unit,
    onDeselectAll: () -> Unit,
    onBatchCloseCategoryDialog: () -> Unit,
    onCloseFilterDialog: () -> Unit,
    onDuplicateDismiss: () -> Unit,
) {
    DesktopBackHandler(enabled = state.selectedMangaId != null && !standaloneDetails) {
        onBackFromDetail()
        true
    }
    DesktopBackHandler(enabled = state.selectionState.isAnySelected) {
        onDeselectAll()
        true
    }
    DesktopBackHandler(enabled = state.isBatchCategoryDialogOpen) {
        onBatchCloseCategoryDialog()
        true
    }
    DesktopBackHandler(enabled = state.isFilterDialogOpen) {
        onCloseFilterDialog()
        true
    }
    DesktopBackHandler(enabled = state.duplicateDialog != null) {
        onDuplicateDismiss()
        true
    }
}

/** Reads the live divider width in the layout phase so pointer moves do not recompose the screen. */
internal fun Modifier.livePaneWidth(
    livePx: androidx.compose.runtime.MutableFloatState,
    settled: Dp,
    min: Dp,
    max: Dp,
): Modifier = layout { measurable, constraints ->
    val live = livePx.floatValue
    val width = (if (live.isNaN()) settled.roundToPx() else live.roundToInt())
        .coerceIn(min.roundToPx(), max.roundToPx())
    val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
    layout(width, placeable.height) { placeable.place(0, 0) }
}
