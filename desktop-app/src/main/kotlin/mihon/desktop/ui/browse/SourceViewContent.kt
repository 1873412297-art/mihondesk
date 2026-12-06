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
import mihon.desktop.ui.category.EditMangaCategoriesDialog
import mihon.desktop.ui.common.LocalSnackbarHostState
import mihon.desktop.ui.library.LibraryImportActions
import mihon.extension.model.SourceDescriptor
import mihon.extension.source.model.SManga

internal fun selectableUserCategories(categories: List<DesktopCategory>): List<DesktopCategory> =
    categories.filter { it.id > 0 && it.name.isNotBlank() }.sortedBy { it.order }

/** One source's listing: paging, search, filters and library toggles. */
@Composable
internal fun SourceViewContent(
    runtime: DesktopRuntime,
    source: SourceDescriptor,
    mode: SourceListingMode,
    importActions: LibraryImportActions,
    onOpenManga: (SourceDescriptor, SManga) -> Unit,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val strings = LocalStrings.current
    val snackbarHostState = LocalSnackbarHostState.current
    val categoryFlow = runtime.categoryService?.categories
    val allCategories = if (categoryFlow != null) categoryFlow.collectAsState().value else emptyList()
    val userCategories = remember(allCategories) { selectableUserCategories(allCategories) }
    val controller = remember(source.id, mode) {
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
        )
    }
    val state by controller.state.collectAsState()
    var webPageOpen by remember(source.id) { mutableStateOf(false) }
    var pendingCategoryManga by remember(source.id) { mutableStateOf<SManga?>(null) }
    DisposableEffect(controller) {
        onDispose { controller.cancel() }
    }
    LaunchedEffect(controller) {
        controller.start()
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
        onMangaSelected = { manga -> onOpenManga(source, manga) },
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
    )
    pendingCategoryManga?.let { manga ->
        EditMangaCategoriesDialog(
            allCategories = userCategories,
            assignedCategoryIds = emptySet(),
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
