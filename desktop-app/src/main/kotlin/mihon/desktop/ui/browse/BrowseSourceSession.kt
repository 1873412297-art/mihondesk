package mihon.desktop.ui.browse

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import mihon.desktop.extension.DesktopSourceManager
import mihon.desktop.extension.loadFilterList
import mihon.extension.ipc.applyStateFrom
import mihon.extension.ipc.decodeFilterList
import mihon.extension.ipc.toFilterList
import mihon.extension.ipc.toFilterListDto
import mihon.extension.model.SourceDescriptor
import mihon.extension.source.model.FilterList

internal data class BrowseSourceSnapshot(
    val uiState: BrowseSourceUiState,
    val lastRequest: SourcePageRequest?,
    val needsReload: Boolean,
    val restoredFromDisk: Boolean = false,
    val persistedRequestFiltersJson: String? = null,
) {
    fun toRestoredUiState(source: SourceDescriptor): BrowseSourceUiState = uiState.copy(
        source = source,
        isLoading = needsReload,
        isLoadingMore = false,
        libraryPendingUrls = emptySet(),
        isFilterDialogOpen = false,
    )
}

internal data class BrowseSourceSession(
    val token: Long,
    val sourceId: Long,
    val snapshot: BrowseSourceSnapshot? = null,
    val scrollIndex: Int = 0,
    val scrollOffset: Int = 0,
)

internal class SourceScrollPosition(
    var index: Int = 0,
    var offset: Int = 0,
)

@Composable
internal fun ObserveSourceGridScroll(
    gridState: LazyGridState,
    state: BrowseSourceUiState,
    onLoadMore: () -> Unit,
    onScrollPositionChange: (Int, Int) -> Unit,
) {
    val shouldLoadMore by remember {
        derivedStateOf {
            val layoutInfo = gridState.layoutInfo
            val totalItems = layoutInfo.totalItemsCount
            if (totalItems == 0) return@derivedStateOf false
            val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            lastVisible >= totalItems - 4 ||
                (lastVisible >= totalItems - 1 && layoutInfo.visibleItemsInfo.size == totalItems)
        }
    }

    LaunchedEffect(shouldLoadMore, state.hasNextPage, state.isLoading, state.isLoadingMore, state.errorMessage) {
        if (shouldLoadMore && state.hasNextPage && !state.isLoading && !state.isLoadingMore &&
            state.errorMessage == null
        ) {
            onLoadMore()
        }
    }

    val currentOnScrollPositionChange by rememberUpdatedState(onScrollPositionChange)
    LaunchedEffect(gridState) {
        snapshotFlow { gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset }
            .distinctUntilChanged()
            .collect { (index, offset) -> currentOnScrollPositionChange(index, offset) }
    }

    var appliedListRevision by remember { mutableStateOf(state.listRevision) }
    LaunchedEffect(state.listRevision, state.isLoading) {
        if (!state.isLoading && state.listRevision != appliedListRevision) {
            appliedListRevision = state.listRevision
            gridState.scrollToItem(0, 0)
        }
    }
}

internal data class RehydratedSourceFilters(
    val filterList: FilterList,
    val defaultFilterList: FilterList,
    val requestFilters: FilterList,
)

internal suspend fun rehydrateRestoredFilters(
    sourceId: Long,
    sourceManager: DesktopSourceManager,
    persistedUiFilters: FilterList,
    persistedRequestFiltersJson: String?,
): RehydratedSourceFilters? {
    val uiFilters = sourceManager.loadFilterList(sourceId)
    if (uiFilters.isEmpty()) return null
    val defaultFilterList = uiFilters.toFilterListDto().toFilterList()
    uiFilters.applyStateFrom(persistedUiFilters)
    val reqFilters = sourceManager.loadFilterList(sourceId)
    val decodedReq = persistedRequestFiltersJson?.let(::decodeFilterList) ?: persistedUiFilters
    reqFilters.applyStateFrom(decodedReq)
    return RehydratedSourceFilters(
        filterList = uiFilters,
        defaultFilterList = defaultFilterList,
        requestFilters = reqFilters,
    )
}
