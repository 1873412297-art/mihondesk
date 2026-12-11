package mihon.desktop.ui.library

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Below this library area width the header drops its search field onto a second row. */
private val TWO_ROW_BELOW = 820.dp

/** Below this library area width the header stacks title, controls and search. */
private val STACKED_BELOW = 600.dp

/** [compact] is the two-row title/controls plus search layout, [stacked] the three stacked rows. */
internal data class LibraryHeaderLayout(val compact: Boolean, val stacked: Boolean)

/**
 * Which header layout fits. The library area width is measured, never the current column: opening
 * the side detail pane narrows the column, and deciding from it swapped the header to a different
 * number of rows, shoving the whole grid by one header row under the finger that had just tapped a
 * card. With the area width the choice is the same with the pane open or closed, at every window
 * size. The cost is a tight single-row header when the pane leaves a narrow column.
 */
internal fun libraryHeaderLayout(areaWidth: Dp): LibraryHeaderLayout = LibraryHeaderLayout(
    compact = areaWidth < TWO_ROW_BELOW,
    stacked = areaWidth < STACKED_BELOW,
)
