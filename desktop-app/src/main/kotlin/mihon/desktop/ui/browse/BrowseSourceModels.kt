package mihon.desktop.ui.browse

import mihon.extension.model.SourceDescriptor
import mihon.extension.source.model.Filter
import mihon.extension.source.model.FilterList
import mihon.extension.source.model.SManga

enum class SourceListingMode {
    Popular,
    Latest,
    Search,
}

data class BrowseSourceUiState(
    val source: SourceDescriptor,
    val mode: SourceListingMode = SourceListingMode.Popular,
    val query: String = "",
    val page: Int = 1,
    val hasNextPage: Boolean = false,
    val mangas: List<SManga> = emptyList(),
    val inLibraryUrls: Set<String> = emptySet(),
    /** Cards whose add/remove-library request is still running. */
    val libraryPendingUrls: Set<String> = emptySet(),
    val chapterCounts: Map<String, Long> = emptyMap(),
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val errorMessage: String? = null,
    val networkFailure: mihon.extension.ipc.NetworkFailure? = null,
    val filterList: FilterList = FilterList(),
    val defaultFilterList: FilterList? = null,
    val isFilterDialogOpen: Boolean = false,
    val unsupportedMode: SourceListingMode? = null,
    val listRevision: Long = 0L,
) {
    val activeFilterCount: Int
        get() {
            var count = 0
            for (f in filterList) {
                when (f) {
                    is Filter.CheckBox -> if (f.state) count++
                    is Filter.Select<*> -> if (f.state > 0) count++
                    is Filter.Text -> if (f.state.isNotBlank()) count++
                    is Filter.TriState -> if (f.state != Filter.TriState.STATE_IGNORE) count++
                    is Filter.Group<*> -> {
                        for (child in f.state) {
                            if (child is Filter.CheckBox && child.state) count++
                            if (child is Filter.TriState && child.state != Filter.TriState.STATE_IGNORE) count++
                        }
                    }
                    is Filter.Sort -> {
                        if (f.state != null && (f.state!!.index != 0 || f.state!!.ascending)) count++
                    }
                    else -> {}
                }
            }
            return count
        }
}
