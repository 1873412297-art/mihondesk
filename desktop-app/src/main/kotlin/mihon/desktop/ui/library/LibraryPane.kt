package mihon.desktop.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import mihon.desktop.category.SYSTEM_ALL_CATEGORY
import mihon.desktop.category.SYSTEM_UNCATEGORIZED_CATEGORY
import mihon.desktop.i18n.DesktopStrings
import mihon.desktop.i18n.LocalStrings
import mihon.desktop.i18n.UiText
import mihon.desktop.i18n.text
import mihon.desktop.ui.common.DesktopTooltipBox
import mihon.desktop.ui.common.LocalSearchFocusRequester
import mihon.desktop.ui.common.trackTextInputFocus

@Composable
internal fun LibraryPane(
    state: LibraryUiState,
    onQueryChange: (String) -> Unit,
    onMangaSelected: (Long) -> Unit,
    onImportBackup: () -> Unit,
    onImportLocal: () -> Unit,
    onPairPhoneSync: (() -> Unit)?,
    onRetry: () -> Unit,
    onCategorySelected: (Long) -> Unit,
    onManageCategories: () -> Unit,
    onDisplayModeChange: (LibraryDisplayMode) -> Unit,
    onGridSizeChange: (Float) -> Unit,
    onUnreadBadgeChange: (Boolean) -> Unit,
    onDownloadedBadgeChange: (Boolean) -> Unit,
    onOpenFilterDialog: () -> Unit,
    onClearFilters: () -> Unit,
    onToggleSelectionMode: (Boolean) -> Unit,
    onToggleMangaSelection: (Long) -> Unit,
    onSelectAll: () -> Unit,
    onDeselectAll: () -> Unit,
    onBatchChangeCategories: () -> Unit,
    onBatchMarkRead: (Boolean) -> Unit,
    onBatchDownload: (Int) -> Unit,
    onBatchRemoveFromLibrary: () -> Unit,
    isUpdatingLibrary: Boolean = false,
    onUpdateLibrary: (() -> Unit)? = null,
    isRepairingCovers: Boolean = false,
    onRepairBrokenCovers: (() -> Unit)? = null,
    onOpenRandomManga: () -> Unit = {},
    onContinueReading: ((Long) -> Unit)? = null,
    sourceBaseUrlFor: (Long) -> String? = { null },
    stableWidthDp: Dp? = null,
    modifier: Modifier,
) {
    val strings = LocalStrings.current
    val coverFailures = mihon.desktop.image.LocalImageLoader.current?.coverFailures
    val failedCovers by (coverFailures?.failuresFlow ?: kotlinx.coroutines.flow.flowOf(emptyMap()))
        .collectAsState(emptyMap())
    var showDisplayOptions by remember { mutableStateOf(false) }

    BoxWithConstraints(modifier = modifier) {
        val header = libraryHeaderLayout(stableWidthDp ?: maxWidth)
        val headerActions: @Composable () -> Unit = {
            LibraryHeaderActions(
                state = state,
                strings = strings,
                failedCovers = failedCovers,
                isUpdatingLibrary = isUpdatingLibrary,
                isRepairingCovers = isRepairingCovers,
                onUpdateLibrary = onUpdateLibrary,
                onRepairBrokenCovers = onRepairBrokenCovers,
                onImportBackup = onImportBackup,
                onImportLocal = onImportLocal,
                onOpenRandomManga = onOpenRandomManga,
                onToggleSelectionMode = onToggleSelectionMode,
                onDisplayModeChange = onDisplayModeChange,
            )
        }
        val libraryActionControls: @Composable () -> Unit = {
            LibraryActionControls(state, strings, { showDisplayOptions = true }, onOpenFilterDialog)
        }

        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (header.stacked) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LibraryTitleWithCount(state, strings)
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        libraryActionControls()
                        headerActions()
                    }
                    LibrarySearchField(
                        query = state.query,
                        onQueryChange = onQueryChange,
                        strings = strings,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            } else if (header.compact) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LibraryTitleWithCount(state, strings)
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            libraryActionControls()
                            headerActions()
                        }
                    }
                    LibrarySearchField(
                        query = state.query,
                        onQueryChange = onQueryChange,
                        strings = strings,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LibraryTitleWithCount(state, strings, modifier = Modifier.weight(1f))
                    LibrarySearchField(
                        query = state.query,
                        onQueryChange = onQueryChange,
                        strings = strings,
                        modifier = Modifier.widthIn(min = 210.dp, max = 340.dp),
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        libraryActionControls()
                        headerActions()
                    }
                }
            }

            // Sleek Editorial Category Pill Bar
            Row(
                modifier = Modifier.fillMaxWidth().testTag("library-categories-row"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LazyRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    items(state.categories, key = { it.id }) { cat ->
                        val label = when (cat.id) {
                            SYSTEM_ALL_CATEGORY.id -> strings.libraryAllCategory
                            SYSTEM_UNCATEGORIZED_CATEGORY.id -> strings.libraryFilterUncategorized
                            else -> cat.name
                        }
                        val isSelected = cat.id == state.selectedCategoryId
                        val totalCount = if (isSelected) state.items.size else null
                        val unreadCount = if (isSelected) state.items.sumOf { it.unreadCount }.toInt() else 0
                        FilterChip(
                            selected = isSelected,
                            onClick = { onCategorySelected(cat.id) },
                            shape = RoundedCornerShape(999.dp),
                            label = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(label)
                                    if (isSelected && totalCount != null && totalCount > 0) {
                                        Surface(
                                            shape = CircleShape,
                                            color = if (unreadCount > 0) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.surfaceVariant
                                            },
                                            contentColor = if (unreadCount > 0) {
                                                MaterialTheme.colorScheme.onPrimary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                        ) {
                                            Text(
                                                text = if (unreadCount > 0) "$unreadCount" else "$totalCount",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                            )
                                        }
                                    }
                                }
                            },
                            modifier = Modifier.testTag("library-category-chip-${cat.id}"),
                        )
                    }
                }
                TextButton(
                    onClick = onManageCategories,
                    modifier = Modifier.testTag("library-manage-categories-button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(strings.libraryManageCategories)
                }
            }

            if (
                !state.loading &&
                state.query.isBlank() &&
                !state.filterState.hasActiveFilters &&
                !state.selectionState.isSelectionMode &&
                onContinueReading != null
            ) {
                LibraryContinueReadingStrip(
                    items = state.items,
                    sourceBaseUrlFor = sourceBaseUrlFor,
                    onOpenDetails = onMangaSelected,
                    onContinueReading = onContinueReading,
                )
            }

            // Shift+click in selection mode adds every title between the last clicked one and this one.
            val windowInfo = androidx.compose.ui.platform.LocalWindowInfo.current
            var selectionAnchorId by remember { mutableStateOf<Long?>(null) }
            androidx.compose.runtime.LaunchedEffect(state.selectionState.isSelectionMode) {
                if (!state.selectionState.isSelectionMode) selectionAnchorId = null
            }
            val toggleWithRange: (Long) -> Unit = { id ->
                if (windowInfo.keyboardModifiers.isShiftPressed) {
                    val selected = state.selectionState.selectedMangaIds
                    chapterRangeSelection(state.items.map { it.id }, selectionAnchorId, id, selected)
                        .minus(selected)
                        .forEach(onToggleMangaSelection)
                } else {
                    onToggleMangaSelection(id)
                }
                selectionAnchorId = id
            }

            // Manga Content Grid / List
            LibraryContent(
                state = state,
                // Desktop convention: Ctrl/Shift+click starts or extends a selection without a mode switch.
                onMangaSelected = { id ->
                    val modifiers = windowInfo.keyboardModifiers
                    if (modifiers.isCtrlPressed || modifiers.isMetaPressed || modifiers.isShiftPressed) {
                        toggleWithRange(id)
                    } else {
                        onMangaSelected(id)
                    }
                },
                onToggleMangaSelection = toggleWithRange,
                onRetry = onRetry,
                onClearFilters = onClearFilters,
                onImportBackup = onImportBackup,
                onImportLocal = onImportLocal,
                onPairPhoneSync = onPairPhoneSync,
                sourceBaseUrlFor = sourceBaseUrlFor,
                onContinueReading = onContinueReading,
                onMangaToggleRead = { id, read ->
                    onToggleSelectionMode(false)
                    onToggleMangaSelection(id)
                    onBatchMarkRead(read)
                },
                onMangaDownload = { id ->
                    onToggleSelectionMode(false)
                    onToggleMangaSelection(id)
                    onBatchDownload(1)
                },
                onMangaEditCategories = { id ->
                    onToggleSelectionMode(false)
                    onToggleMangaSelection(id)
                    onBatchChangeCategories()
                },
                onMangaRemoveFromLibrary = { id ->
                    onToggleSelectionMode(false)
                    onToggleMangaSelection(id)
                    onBatchRemoveFromLibrary()
                },
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
        }

        // Display Options Dialog
        if (showDisplayOptions) {
            LibraryDisplayOptionsDialog(
                showUnreadBadge = state.showUnreadBadge,
                showDownloadedBadge = state.showDownloadedBadge,
                gridSize = state.gridSize,
                showGridSize = state.displayMode != LibraryDisplayMode.List,
                onUnreadBadgeChange = onUnreadBadgeChange,
                onDownloadedBadgeChange = onDownloadedBadgeChange,
                onGridSizeChange = onGridSizeChange,
                onDismiss = { showDisplayOptions = false },
            )
        }

        // Floating Batch Action Bar at bottom
        if (state.selectionState.isSelectionMode || state.selectionState.isAnySelected) {
            LibraryBatchActionBar(
                selectedCount = state.selectionState.count,
                totalCount = state.items.size,
                onSelectAll = onSelectAll,
                onDeselectAll = onDeselectAll,
                onChangeCategories = onBatchChangeCategories,
                onMarkRead = onBatchMarkRead,
                onDownloadChapters = onBatchDownload,
                onRemoveFromLibrary = onBatchRemoveFromLibrary,
                onExitSelection = { onToggleSelectionMode(false) },
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp),
            )
        }
    }
}

@Composable
private fun LibraryTitleWithCount(
    state: LibraryUiState,
    strings: DesktopStrings,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = strings.libraryTitle,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (!state.loading && state.items.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Text(
                    text = state.items.size.toString(),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                )
            }
        }
    }
}

@Composable
private fun LibrarySearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    strings: DesktopStrings,
    modifier: Modifier = Modifier,
) {
    val searchFocusRequester = LocalSearchFocusRequester.current
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier
            .then(if (searchFocusRequester != null) Modifier.focusRequester(searchFocusRequester) else Modifier)
            .trackTextInputFocus()
            .testTag("library-search"),
        shape = RoundedCornerShape(999.dp),
        placeholder = {
            Text(
                text = strings.librarySearchPlaceholder,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        leadingIcon = {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        trailingIcon = {
            if (query.isNotEmpty()) {
                DesktopTooltipBox(text = strings.text(UiText.ClearSearch)) {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(Icons.Rounded.Close, contentDescription = strings.text(UiText.ClearSearch))
                    }
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.padding(end = 8.dp),
                ) {
                    Text(
                        text = "${mihon.desktop.platform.DesktopPlatform.primaryModifierLabel}K",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
        },
        singleLine = true,
    )
}
