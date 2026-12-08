package mihon.desktop.ui.browse

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mihon.desktop.extension.DesktopSourceManager
import mihon.desktop.extension.OnlineMangaSyncService
import mihon.desktop.extension.builtin.isLocalSource
import mihon.desktop.extension.getLatest
import mihon.desktop.extension.getPopular
import mihon.desktop.extension.loadFilterList
import mihon.desktop.extension.searchManga
import mihon.desktop.i18n.DesktopStrings
import mihon.desktop.i18n.UiText
import mihon.desktop.i18n.text
import mihon.desktop.library.repository.LibraryRepository
import mihon.desktop.logging.DesktopLogger
import mihon.desktop.ui.library.ImportActionState
import mihon.extension.ipc.IpcException
import mihon.extension.ipc.findNetworkFailure
import mihon.extension.ipc.toFilterList
import mihon.extension.ipc.toFilterListDto
import mihon.extension.model.SourceDescriptor
import mihon.extension.source.model.FilterList
import mihon.extension.source.model.SManga

/** Paging, filtering and library toggles of one source listing. */
internal class BrowseSourceController(
    private val source: SourceDescriptor,
    private val initialMode: SourceListingMode,
    private val sourceManager: DesktopSourceManager,
    private val library: LibraryRepository,
    private val onlineSync: OnlineMangaSyncService,
    private val scope: CoroutineScope,
    private val strings: DesktopStrings,
    private val showSnackbar: suspend (String) -> Unit,
    private val onSetCategories: (suspend (Long, List<Long>) -> Unit)? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    initialSnapshot: BrowseSourceSnapshot? = null,
) {
    private val restoredSnapshot = initialSnapshot?.takeIf { it.uiState.source.id == source.id }
    private val _state = MutableStateFlow(
        restoredSnapshot?.toRestoredUiState(source) ?: BrowseSourceUiState(
            source = source,
            mode = initialMode,
            isLoading = true,
            filterList = FilterList(),
        ),
    )
    val state: StateFlow<BrowseSourceUiState> = _state
    private var pageJob: Job? = null
    private var libraryRefreshJob: Job? = null
    private var filterRehydrateJob: Job? = null
    private var lastRequest: SourcePageRequest? = restoredSnapshot?.lastRequest

    fun start() {
        val snapshot = restoredSnapshot
        if (snapshot == null) {
            loadFilters()
            loadPage(initialMode, 1, "")
            return
        }
        if (snapshot.restoredFromDisk) {
            rehydrateFilters(snapshot)
        } else if (_state.value.filterList.isEmpty() && _state.value.defaultFilterList == null) {
            loadFilters()
        }
        if (snapshot.needsReload) {
            val request = lastRequest
            if (request != null) {
                loadPage(request.mode, request.page, request.query, request.filters, append = false)
            } else {
                loadPage(initialMode, 1, "")
            }
        } else {
            refreshLibraryStatus()
        }
    }

    fun snapshot(): BrowseSourceSnapshot {
        val current = _state.value
        return BrowseSourceSnapshot(
            uiState = current,
            lastRequest = lastRequest,
            needsReload = current.isLoading,
        )
    }

    fun cancel() {
        pageJob?.cancel()
        libraryRefreshJob?.cancel()
        filterRehydrateJob?.cancel()
    }

    fun setQuery(query: String) {
        _state.update { it.copy(query = query) }
    }

    fun openFilters() {
        _state.update { it.copy(isFilterDialogOpen = true) }
    }

    fun closeFilters() {
        _state.update { it.copy(isFilterDialogOpen = false) }
    }

    fun applyFilters(applied: FilterList) {
        _state.update { it.copy(filterList = applied, isFilterDialogOpen = false) }
        loadPage(SourceListingMode.Search, 1, _state.value.query, applied)
    }

    fun changeMode(mode: SourceListingMode) {
        loadPage(mode, 1, _state.value.query)
    }

    fun search() {
        val mode = if (_state.value.query.isBlank() && _state.value.activeFilterCount == 0) {
            SourceListingMode.Popular
        } else {
            SourceListingMode.Search
        }
        loadPage(mode, 1, _state.value.query)
    }

    fun changePage(newPage: Int) {
        if (newPage > _state.value.page) {
            loadMore()
        } else {
            lastRequest?.let { loadPage(it.mode, newPage, it.query, it.filters) }
        }
    }

    fun loadMore() {
        val current = _state.value
        if (current.isLoading || current.isLoadingMore || !current.hasNextPage) return
        val request = lastRequest ?: return
        loadPage(request.mode, current.page + 1, request.query, request.filters, append = true)
    }

    fun retry() {
        val request = lastRequest ?: return
        loadPage(request.mode, request.page, request.query, request.filters, request.append)
    }

    fun toggleLibrary(manga: SManga) {
        val current = _state.value
        if (manga.url in current.libraryPendingUrls) return
        val adding = manga.url !in current.inLibraryUrls
        updateLibraryMembership(manga, adding = adding, categoryIds = emptyList())
    }

    fun addToLibrary(manga: SManga, categoryIds: List<Long>) {
        val current = _state.value
        if (manga.url in current.libraryPendingUrls) return
        updateLibraryMembership(manga, adding = true, categoryIds = categoryIds)
    }

    private fun updateLibraryMembership(manga: SManga, adding: Boolean, categoryIds: List<Long>) {
        _state.update { it.copy(libraryPendingUrls = it.libraryPendingUrls + manga.url) }
        scope.launch {
            val outcome = try {
                if (adding) {
                    val mangaId = onlineSync.addOrUpdateOnlineManga(source.id, manga)
                    if (categoryIds.isNotEmpty()) {
                        onSetCategories?.invoke(mangaId, categoryIds)
                    }
                } else {
                    onlineSync.removeFromLibrary(source.id, manga.url)
                }
                null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                e
            }
            val urls = _state.value.inLibraryUrls
            _state.update {
                it.copy(
                    libraryPendingUrls = it.libraryPendingUrls - manga.url,
                    inLibraryUrls = when {
                        outcome != null -> urls
                        adding -> urls + manga.url
                        else -> urls - manga.url
                    },
                )
            }
            val message = when {
                outcome != null -> strings.text(
                    UiText.BrowseLibraryActionFailed,
                    outcome.message ?: outcome::class.simpleName.orEmpty(),
                )
                adding -> strings.text(UiText.BrowseAddToLibraryDone, manga.title)
                else -> strings.text(UiText.BrowseRemoveFromLibraryDone, manga.title)
            }
            showSnackbar(message)
        }
    }

    fun importLocal(chooseAndImport: suspend () -> ImportActionState) {
        scope.launch {
            when (val result = chooseAndImport()) {
                is ImportActionState.Completed -> loadPage(SourceListingMode.Popular, 1, "")
                is ImportActionState.Failed -> _state.update { it.copy(errorMessage = result.message) }
                is ImportActionState.Rejected ->
                    _state.update { it.copy(errorMessage = "Import rejected: ${result.category}") }
                ImportActionState.Idle, ImportActionState.Running -> Unit
            }
        }
    }

    private fun loadFilters() {
        scope.launch {
            val filters = sourceManager.loadFilterList(source.id)
            if (filters.isNotEmpty()) {
                _state.update {
                    it.copy(filterList = filters, defaultFilterList = filters.toFilterListDto().toFilterList())
                }
            }
        }
    }

    private fun loadPage(
        mode: SourceListingMode,
        page: Int,
        query: String,
        filters: FilterList = _state.value.filterList,
        append: Boolean = false,
    ) {
        pageJob?.cancel()
        lastRequest = SourcePageRequest(mode, page, query, filters, append)
        _state.update {
            it.copy(
                isLoading = !append,
                isLoadingMore = append,
                errorMessage = null,
                networkFailure = null,
                unsupportedMode = null,
                mode = mode,
                page = if (append) it.page else page,
                hasNextPage = append && it.hasNextPage,
                listRevision = if (append) it.listRevision else it.listRevision + 1,
            )
        }
        pageJob = scope.launch {
            try {
                loadPageInto(mode, page, query, filters, append)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                handleLoadFailure(e, mode)
            }
        }
    }

    private suspend fun loadPageInto(
        mode: SourceListingMode,
        page: Int,
        query: String,
        filters: FilterList,
        append: Boolean,
    ) {
        val mangasPage = when (mode) {
            SourceListingMode.Popular -> sourceManager.getPopular(source.id, page)
            SourceListingMode.Latest -> sourceManager.getLatest(source.id, page)
            SourceListingMode.Search -> sourceManager.searchManga(source.id, page, query, filters)
        }
        val (inLibrary, chapterCounts) = loadLibraryOverlay()
        currentCoroutineContext().ensureActive()
        _state.update {
            it.copy(
                isLoading = false,
                isLoadingMore = false,
                page = page,
                mangas = (if (append) it.mangas + mangasPage.mangas else mangasPage.mangas)
                    .distinctBy { manga -> manga.url },
                hasNextPage = mangasPage.hasNextPage,
                inLibraryUrls = inLibrary,
                chapterCounts = if (append) it.chapterCounts + chapterCounts else chapterCounts,
            )
        }
    }

    private suspend fun loadLibraryOverlay(): Pair<Set<String>, Map<String, Long>> = withContext(ioDispatcher) {
        val sourceMangas = library.librarySnapshot(null).filter { it.sourceId == source.id }
        val inLib = sourceMangas.map { it.url }.toSet()
        val counts = if (source.isLocalSource()) {
            sourceMangas.associate { it.url to it.chapterCount }
        } else {
            emptyMap()
        }
        inLib to counts
    }

    private fun refreshLibraryStatus() {
        libraryRefreshJob?.cancel()
        libraryRefreshJob = scope.launch {
            try {
                val (inLibrary, chapterCounts) = loadLibraryOverlay()
                currentCoroutineContext().ensureActive()
                _state.update {
                    it.copy(
                        inLibraryUrls = inLibrary,
                        chapterCounts = if (source.isLocalSource()) chapterCounts else it.chapterCounts,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                DesktopLogger.warn("BrowseSourceController", "Failed to refresh library status for ${source.name}", e)
            }
        }
    }

    private fun rehydrateFilters(snapshot: BrowseSourceSnapshot) {
        filterRehydrateJob?.cancel()
        val initialRevision = _state.value.listRevision
        filterRehydrateJob = scope.launch {
            try {
                val rehydrated = rehydrateRestoredFilters(
                    sourceId = source.id,
                    sourceManager = sourceManager,
                    persistedUiFilters = snapshot.uiState.filterList,
                    persistedRequestFiltersJson = snapshot.persistedRequestFiltersJson,
                ) ?: return@launch
                currentCoroutineContext().ensureActive()
                if (_state.value.listRevision != initialRevision || _state.value.isFilterDialogOpen) return@launch
                _state.update {
                    it.copy(
                        filterList = rehydrated.filterList,
                        defaultFilterList = rehydrated.defaultFilterList,
                    )
                }
                lastRequest = lastRequest?.copy(filters = rehydrated.requestFilters)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                DesktopLogger.warn("BrowseSourceController", "Failed to rehydrate filters for ${source.name}", e)
            }
        }
    }

    private fun handleLoadFailure(e: Exception, mode: SourceListingMode) {
        val isUnsupported = generateSequence<Throwable>(e) { it.cause }.any {
            it is UnsupportedOperationException ||
                (it as? IpcException)?.errorKind == "UnsupportedOperationException" ||
                it.message?.startsWith("UnsupportedOperationException") == true
        }
        _state.update {
            if (isUnsupported) {
                it.copy(
                    isLoading = false,
                    isLoadingMore = false,
                    unsupportedMode = mode,
                    errorMessage = null,
                    networkFailure = null,
                )
            } else {
                it.copy(
                    isLoading = false,
                    isLoadingMore = false,
                    unsupportedMode = null,
                    errorMessage = e.message ?: "Failed to load source page",
                    networkFailure = e.findNetworkFailure(),
                )
            }
        }
    }
}

/** The last page request, so paging and retry repeat the same query and filters. */
internal data class SourcePageRequest(
    val mode: SourceListingMode,
    val page: Int,
    val query: String,
    val filters: FilterList,
    val append: Boolean,
)
