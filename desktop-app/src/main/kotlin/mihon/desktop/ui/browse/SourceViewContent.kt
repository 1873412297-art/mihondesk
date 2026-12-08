package mihon.desktop.ui.browse

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import mihon.desktop.DesktopRuntime
import mihon.desktop.category.DesktopCategory
import mihon.desktop.extension.builtin.isLocalSource
import mihon.desktop.i18n.LocalStrings
import mihon.desktop.navigation.DesktopBackHandler
import mihon.desktop.ui.category.EditMangaCategoriesDialog
import mihon.desktop.ui.common.LocalSnackbarHostState
import mihon.desktop.ui.library.LibraryImportActions
import mihon.extension.model.SourceDescriptor
import mihon.extension.source.model.SManga
import mihon.desktop.category.selectableUserCategories as filterUserCategories

internal fun selectableUserCategories(categories: List<DesktopCategory>): List<DesktopCategory> =
    filterUserCategories(categories)

/** One source's listing: paging, search, filters and library toggles. */
@Composable
internal fun SourceViewContent(
    runtime: DesktopRuntime,
    browseRequests: BrowseRequests,
    source: SourceDescriptor,
    mode: SourceListingMode,
    explicitModeSelection: Boolean = false,
    importActions: LibraryImportActions,
    onOpenManga: (SourceDescriptor, SManga) -> Unit,
    onBack: () -> Unit,
    onOpenPreferences: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val strings = LocalStrings.current
    val snackbarHostState = LocalSnackbarHostState.current
    val categoryFlow = runtime.categoryService?.categories
    val allCategories = if (categoryFlow != null) categoryFlow.collectAsState().value else emptyList()
    val userCategories = remember(allCategories) { selectableUserCategories(allCategories) }
    val sessionStore = runtime.browseSourceSessionStore
    val session = remember(source.id, mode, explicitModeSelection) {
        browseRequests.openOrResumeSourceSession(
            source = source,
            requestedMode = mode,
            explicitModeSelection = explicitModeSelection,
            store = sessionStore,
        )
    }
    val scrollPosition = remember(session.token) {
        SourceScrollPosition(session.scrollIndex, session.scrollOffset)
    }
    val controller = remember(source.id, session.token) {
        BrowseSourceController(
            source = source,
            initialMode = mode,
            sourceManager = runtime.sourceManager,
            library = runtime.library,
            onlineSync = runtime.onlineMangaSyncService,
            scope = scope,
            strings = strings,
            showSnackbar = { message -> snackbarHostState?.showSnackbar(message) },
            onSetCategories = { mangaId, categoryIds ->
                withContext(Dispatchers.IO) {
                    runtime.library.setMangaCategories(mangaId, categoryIds)
                }
            },
            initialSnapshot = session.snapshot,
        )
    }
    val state by controller.state.collectAsState()
    val sourcePrefRevisions by runtime.sourceManager.sourcePreferenceRevisions.collectAsState()
    val currentPrefRevision = sourcePrefRevisions[source.id] ?: 0L
    val observedPrefRevision = remember(source.id, session.token) { LongArray(1) { currentPrefRevision } }
    LaunchedEffect(controller, currentPrefRevision) {
        if (currentPrefRevision > observedPrefRevision[0]) {
            observedPrefRevision[0] = currentPrefRevision
            sessionStore.remove(source.id)
            controller.changeMode(state.mode)
        }
    }
    val persistSession = {
        browseRequests.updateSourceSession(
            token = session.token,
            snapshot = controller.snapshot(),
            scrollIndex = scrollPosition.index,
            scrollOffset = scrollPosition.offset,
            store = sessionStore,
        )
    }
    var webPageOpen by remember(source.id) { mutableStateOf(false) }
    var pendingCategoryManga by remember(source.id) { mutableStateOf<SManga?>(null) }
    DisposableEffect(controller) {
        onDispose {
            persistSession()
            sessionStore.flushAsync()
            controller.cancel()
        }
    }
    LaunchedEffect(controller) {
        controller.start()
    }
    LaunchedEffect(controller, state) {
        persistSession()
    }
    BrowseSourceScreen(
        state = state,
        onOpenWebPage = if (source.isLocalSource()) null else ({ webPageOpen = true }),
        onBack = onBack,
        onModeChange = controller::changeMode,
        onQueryChange = controller::setQuery,
        onSearch = controller::search,
        onPageChange = controller::changePage,
        onLoadMore = controller::loadMore,
        onMangaSelected = { manga ->
            persistSession()
            sessionStore.flushAsync()
            onOpenManga(source, manga)
        },
        onToggleLibrary = { manga ->
            if (manga.url in state.inLibraryUrls || userCategories.isEmpty()) {
                controller.toggleLibrary(manga)
            } else {
                pendingCategoryManga = manga
            }
        },
        onRetry = controller::retry,
        onOpenFilters = controller::openFilters,
        onCloseFilters = controller::closeFilters,
        onApplyFilters = controller::applyFilters,
        onImportLocal = { controller.importLocal(importActions::chooseAndImportLocal) },
        initialScrollIndex = session.scrollIndex,
        initialScrollOffset = session.scrollOffset,
        onScrollPositionChange = { index, offset ->
            scrollPosition.index = index
            scrollPosition.offset = offset
            persistSession()
        },
        onOpenPreferences = onOpenPreferences,
    )
    DesktopBackHandler(enabled = pendingCategoryManga != null) {
        pendingCategoryManga = null
        true
    }
    DesktopBackHandler(enabled = webPageOpen) {
        webPageOpen = false
        true
    }
    pendingCategoryManga?.let { manga ->
        EditMangaCategoriesDialog(
            allCategories = userCategories,
            assignedCategoryIds = emptySet(),
            confirmLabel = strings.mangaDetailAddToLibrary,
            onDismiss = { pendingCategoryManga = null },
            onSave = { selectedIds ->
                controller.addToLibrary(manga, selectedIds)
            },
        )
    }
    if (webPageOpen) {
        SourceWebPageDialog(
            runtime,
            source,
            onDismiss = { webPageOpen = false },
            onRetry = controller::retry,
        )
    }
}
