package mihon.desktop.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import mihon.desktop.diagnostics.PageTransitionFrameProbe
import mihon.desktop.i18n.LocalStrings
import mihon.desktop.navigation.DesktopDestination
import mihon.desktop.ui.common.KeepAlivePages
import mihon.desktop.ui.common.frozenWhileHidden
import mihon.desktop.ui.library.LibraryScreen
import mihon.desktop.ui.warmup.DetailPageWarmup
import mihon.desktop.ui.warmup.LocalStartupWarmupEnabled
import mihon.desktop.ui.warmup.NativeDrawWarmup
import mihon.desktop.ui.warmup.StartupPageWarmupState
import mihon.desktop.ui.warmup.StartupWarmupSignal
import mihon.desktop.ui.warmup.StartupWarmupStep

/**
 * The page for the selected top-level destination. Visited pages stay composed (see
 * [KeepAlivePages]) so returning to one, above all the library grid, does not rebuild it; switching
 * pages cross-fades for 140 ms. Settings and About are one page (About is a section), so moving
 * between them does not animate.
 */
@Composable
internal fun ShellDestinationContent(
    state: DesktopShellState,
    actions: DesktopShellActions,
    onOpenCookieManager: () -> Unit,
) {
    PageTransitionFrameProbe(
        transitionKey = state.selected,
        label = "shell:" + state.selected.name,
    )
    val settingsPage = remember { SettingsPageMemory() }
    if (state.selected == DesktopDestination.Settings || state.selected == DesktopDestination.About) {
        settingsPage.last = state.selected
    }
    // The page lambda captures only this holder, so it never changes and hidden pages are not
    // invalidated by shell state changes; each page reads the holder only while it is shown.
    val inputs =
        remember { ShellPageInputsHolder(ShellPageInputs(state, actions, onOpenCookieManager, settingsPage.last)) }
    inputs.publish(state, actions, onOpenCookieManager, settingsPage.last)
    val warmup = rememberShellStartupWarmup(state, actions)
    Box(Modifier.fillMaxSize()) {
        // Under the pages: the active page is opaque to input and draws over this 1% alpha warmup.
        if (warmup.detailWarmupVisible) DetailPageWarmup(onDone = warmup::onDetailWarmed)
        KeepAlivePages(
            activeKey = shellPageKey(state.selected),
            modifier = Modifier.fillMaxSize(),
            warmKey = warmup.warmKey,
            onWarmed = warmup::onWarmed,
        ) { page ->
            val live = frozenWhileHidden { inputs.current }
            val selected = if (page == DesktopDestination.Settings) live.settingsLast else page
            DestinationPage(selected, live.state, live.actions, live.onOpenCookieManager)
        }
        if (warmup.nativeWarmupVisible) NativeDrawWarmup(onDone = warmup::onNativeWarmed)
    }
}

/**
 * Post-startup idle warmup (once per process, after the splash): draws the first-use native paths
 * (blur, text, chart) once, then pre-mounts Browse and Stats off screen so their first visit does
 * not pay for first composition and first draw, and finally builds a synthetic manga detail page
 * (loading, then loaded) once under the shell for the same reason. Stats data is loaded (on IO) before its warm draw;
 * Browse loads its data when first warmed and is drawn again once it has arrived.
 */
@Composable
private fun rememberShellStartupWarmup(
    state: DesktopShellState,
    actions: DesktopShellActions,
): StartupPageWarmupState<DesktopDestination> {
    val warmup = remember { StartupPageWarmupState<DesktopDestination>() }
    val enabled = LocalStartupWarmupEnabled.current && StartupWarmupSignal.isEnabled()
    val currentState by rememberUpdatedState(state)
    val currentActions by rememberUpdatedState(actions)
    LaunchedEffect(enabled) {
        if (!enabled || !StartupWarmupSignal.tryStart()) return@LaunchedEffect
        try {
            currentActions.onRefreshStats()
            warmup.run(
                listOf(
                    StartupWarmupStep.NativeDraw,
                    StartupWarmupStep.Page(DesktopDestination.Browse),
                    StartupWarmupStep.Page(DesktopDestination.Stats) {
                        snapshotFlow { currentState.statsData.isLoading }.first { !it }
                    },
                    StartupWarmupStep.Page(DesktopDestination.Browse) { delay(BROWSE_REWARM_DELAY_MS) },
                    StartupWarmupStep.DetailPage,
                ),
            )
        } finally {
            StartupWarmupSignal.markDone()
        }
    }
    return warmup
}

/** Lets Browse's first-warm data load land before it is drawn a second time. */
private const val BROWSE_REWARM_DELAY_MS = 600L

/** What a kept-alive page renders from; replaced as a whole whenever any part changes. */
private class ShellPageInputs(
    val state: DesktopShellState,
    val actions: DesktopShellActions,
    val onOpenCookieManager: () -> Unit,
    val settingsLast: DesktopDestination,
)

private class ShellPageInputsHolder(initial: ShellPageInputs) {
    var current by mutableStateOf(initial)
        private set

    fun publish(
        state: DesktopShellState,
        actions: DesktopShellActions,
        onOpenCookieManager: () -> Unit,
        settingsLast: DesktopDestination,
    ) {
        val c = current
        val same = c.state === state && c.actions === actions &&
            c.onOpenCookieManager === onOpenCookieManager && c.settingsLast == settingsLast
        if (!same) current = ShellPageInputs(state, actions, onOpenCookieManager, settingsLast)
    }
}

/** Settings and About share one kept-alive page. */
internal fun shellPageKey(destination: DesktopDestination): DesktopDestination =
    if (destination == DesktopDestination.About) DesktopDestination.Settings else destination

/** Whether the shared Settings page last showed Settings or About; kept while it is hidden. */
private class SettingsPageMemory(var last: DesktopDestination = DesktopDestination.Settings)

/** [selected] is the page being drawn; a hidden or fading page differs from `state.selected`. */
@Composable
private fun DestinationPage(
    selected: DesktopDestination,
    state: DesktopShellState,
    actions: DesktopShellActions,
    onOpenCookieManager: () -> Unit,
) {
    when (selected) {
        DesktopDestination.Library -> LibraryDestination(state, actions)
        DesktopDestination.History -> HistoryDestination(state, actions)
        DesktopDestination.Downloads -> DownloadsDestination(state, actions)
        DesktopDestination.Updates -> UpdatesDestination(state, actions)
        DesktopDestination.Settings -> SettingsDestination(selected, state, actions, onOpenCookieManager)
        DesktopDestination.About -> SettingsDestination(selected, state, actions, onOpenCookieManager)
        DesktopDestination.Stats -> StatsDestination(state, actions)
        DesktopDestination.Browse -> BrowseDestination(selected, state, actions)
    }
}

@Composable
private fun LibraryDestination(state: DesktopShellState, actions: DesktopShellActions) {
    Column {
        LibraryScreen(
            state = state.libraryState,
            detailState = state.mangaDetailState,
            standaloneDetails = state.standaloneMangaDetails,
            onQueryChange = actions.library.query,
            onMangaSelected = actions.library.selectManga,
            onBackFromDetail = actions.onBackFromMangaDetail,
            detailPaneWidthDp = state.libraryDetailPaneWidth,
            onDetailPaneWidthChange = actions.library.paneWidth,
            onReadChapter = actions.onReadChapter,
            onDetailRetry = actions.library.retryDetail,
            onImportBackup = actions.onImportBackup,
            onImportLocal = actions.onImportLocal,
            onPairPhoneSync = actions.onPairPhoneSync,
            onRetry = actions.library.retry,
            onCategorySelected = actions.library.category,
            onManageCategories = actions.library.manageCategories,
            onEditMangaCategories = actions.library.editCategories,
            onOpenTracking = actions.library.tracking,
            onDisplayModeChange = actions.library.displayMode,
            onGridSizeChange = actions.library.gridSize,
            onUnreadBadgeChange = actions.library.unreadBadge,
            onDownloadedBadgeChange = actions.library.downloadedBadge,
            onOpenFilterDialog = actions.library.openFilter,
            onCloseFilterDialog = actions.library.closeFilter,
            onFilterChange = actions.library.filter,
            onSortChange = actions.library.sort,
            onToggleSelectionMode = actions.library.selectionMode,
            onToggleMangaSelection = actions.library.selectMangaToggle,
            onSelectAll = actions.library.selectAll,
            onDeselectAll = actions.library.deselectAll,
            onBatchChangeCategories = actions.library.batchChangeCategories,
            onBatchSetCategories = actions.library.batchSetCategories,
            onBatchCloseCategoryDialog = actions.library.batchCloseCategories,
            onBatchMarkRead = actions.library.batchRead,
            onBatchDownload = actions.library.batchDownload,
            onBatchRemoveFromLibrary = actions.library.batchRemove,
            isUpdatingLibrary = state.isUpdatingLibrary,
            onUpdateLibrary = actions.onUpdateLibrary,
            isRepairingCovers = state.isRepairingCovers,
            onRepairBrokenCovers = actions.onRepairBrokenCovers,
            onEditInfo = actions.onEditInfo,
            onDismissEditInfo = actions.onDismissEditInfo,
            onSaveMangaInfo = actions.onSaveMangaInfo,
            onResetMangaInfo = actions.onResetMangaInfo,
            onChapterFilterChange = actions.onChapterFilterChange,
            onChapterSortChange = actions.onChapterSortChange,
            onToggleBookmark = actions.onToggleBookmark,
            onToggleRead = actions.onToggleRead,
            onMarkPreviousRead = actions.onMarkPreviousRead,
            onDownloadChapter = actions.onDownloadChapter,
            onDeleteDownload = actions.onDeleteDownload,
            onDownloadBatch = actions.onDownloadBatch,
            onBatchBookmarkChapters = actions.onBatchBookmarkChapters,
            onBatchMarkChaptersRead = actions.onBatchMarkChaptersRead,
            onBatchDownloadChapters = actions.onBatchDownloadChapters,
            onBatchDeleteDownloads = actions.onBatchDeleteDownloads,
            onOpenChapterSettings = actions.onOpenChapterSettings,
            onDismissChapterSettings = actions.onDismissChapterSettings,
            onChapterDisplayModeChange = actions.onChapterDisplayModeChange,
            onExcludedScanlatorsChange = actions.onExcludedScanlatorsChange,
            onShowMissingChaptersChange = actions.onShowMissingChaptersChange,
            onSetChapterSettingsAsDefault = actions.onSetChapterSettingsAsDefault,
            onResetChapterSettingsToDefault = actions.onResetChapterSettingsToDefault,
            mangaDetailActions = actions.mangaDetailActions,
            onToggleMangaLibrary = actions.onToggleMangaLibrary,
            onRefreshMangaSource = actions.onRefreshMangaSource,
            isMangaLibraryActionRunning = state.isMangaLibraryActionRunning,
            isMangaSourceRefreshing = state.isMangaSourceRefreshing,
            onDuplicateOpenManga = actions.onDuplicateOpenManga,
            onDuplicateMigrate = actions.onDuplicateMigrate,
            onDuplicateAddAnyway = actions.onDuplicateAddAnyway,
            onDuplicateDismiss = actions.onDuplicateDismiss,
            onOpenChapterInWebView = actions.onOpenChapterInWebView,
            onOpenRandomManga = actions.onOpenRandomManga,
            onContinueReading = actions.onContinueReading,
            sourceNameFor = state.sourceNameFor,
            sourceBaseUrlFor = state.sourceBaseUrlFor,
        )
    }
}

@Composable
private fun HistoryDestination(state: DesktopShellState, actions: DesktopShellActions) {
    Column {
        mihon.desktop.ui.history.HistoryScreen(
            groups = state.historyGroups,
            onOpenStats = { actions.onDestinationSelected(DesktopDestination.Stats) },
            query = state.historyQuery,
            onQueryChange = actions.onHistoryQueryChange,
            onReadChapter = actions.onReadChapter,
            onDeleteItem = actions.onDeleteHistoryItem,
            onClearAll = actions.onClearAllHistory,
        )
    }
}

@Composable
private fun DownloadsDestination(state: DesktopShellState, actions: DesktopShellActions) {
    mihon.desktop.ui.tasks.DownloadsDestination(
        queue = state.downloadsQueue,
        speedBytesPerSec = state.downloadSpeed,
        isRunning = state.isDownloaderRunning,
        progressOf = state.downloadProgressOf,
        recoveryMessage = state.downloadRecoveryMessage,
        storageError = state.downloadStorageError,
        actions = actions.downloadActions,
    )
}

@Composable
private fun UpdatesDestination(state: DesktopShellState, actions: DesktopShellActions) {
    if (state.isUpcomingOpen || actions.upcomingContent != null) {
        if (actions.upcomingContent != null) {
            actions.upcomingContent.invoke()
        } else {
            mihon.desktop.ui.upcoming.UpcomingScreen(
                state = mihon.desktop.ui.upcoming.UpcomingUiState(loading = false),
                onBack = actions.onCloseUpcoming,
            )
        }
    } else {
        mihon.desktop.ui.updates.UpdatesScreen(
            updatedChapters = state.updatedChapters,
            isUpdating = state.isUpdatingLibrary,
            lastResult = state.lastUpdateResult,
            onCheckForUpdates = actions.onCheckForUpdates,
            onReadChapter = actions.onReadChapter,
            onOpenUpcoming = actions.onOpenUpcoming,
            runState = state.updateRunState,
            progress = state.updateProgress,
            sourceNameFor = state.sourceNameFor,
            onCancelUpdate = actions.onCancelLibraryUpdate,
            onMarkChapterRead = actions.onMarkUpdatesChapterRead,
            onDownloadChapter = actions.onDownloadUpdatesChapter,
        )
    }
}

@Composable
private fun SettingsDestination(
    selected: DesktopDestination,
    state: DesktopShellState,
    actions: DesktopShellActions,
    onOpenCookieManager: () -> Unit,
) {
    val strings = LocalStrings.current
    if (state.preferenceStore != null && state.readerSettingsStore != null) {
        Column {
            mihon.desktop.ui.settings.SettingsScreen(
                preferenceStore = state.preferenceStore,
                readerSettingsStore = state.readerSettingsStore,
                diagnosticService = state.diagnosticService,
                trackerManager = state.trackerManager,
                backupScheduler = state.backupScheduler,
                syncScheduler = state.syncScheduler,
                backgroundScheduler = state.backgroundScheduler,
                updateScheduler = state.updateScheduler,
                onOpenCookieManager = { onOpenCookieManager() },
                onImportBackup = actions.onImportBackup,
                onExportBackup = actions.onExportBackup,
                onOpenOnboarding = actions.onOpenOnboarding,
                onPreferencesChanged = actions.onPreferencesChanged,
                downloadCacheCleaner = state.downloadCacheCleaner,
                downloadsDir = state.downloadsDir,
                diskCacheDir = state.diskCacheDir,
                profileRoot = state.profileRoot,
                databaseCleaner = state.databaseCleaner,
                downloadCategories = state.libraryState.categories,
                appLockController = state.appLockController,
                initialSection = if (selected == DesktopDestination.About) {
                    mihon.desktop.ui.settings.SettingsSection.About
                } else {
                    state.settingsInitialSection
                },
                aboutContent = {
                    mihon.desktop.ui.settings.AboutScreen(
                        updateContent = actions.appUpdateContent,
                    )
                },
                contentDensity = state.contentDensity,
                onContentDensityChange = actions.onContentDensityChange,
            )
        }
    } else {
        Text(
            text = strings.destinationLabel(selected),
            modifier = Modifier.testTag(DESKTOP_MAIN_HEADLINE_TEST_TAG),
            style = androidx.compose.material3.MaterialTheme.typography.headlineMedium,
        )
    }
}

@Composable
private fun StatsDestination(state: DesktopShellState, actions: DesktopShellActions) {
    Column {
        mihon.desktop.ui.stats.StatsScreen(
            data = state.statsData,
            onRefresh = actions.onRefreshStats,
            onOpenHistory = { actions.onDestinationSelected(DesktopDestination.History) },
        )
    }
}

@Composable
private fun BrowseDestination(selected: DesktopDestination, state: DesktopShellState, actions: DesktopShellActions) {
    val strings = LocalStrings.current
    actions.browseContent?.invoke() ?: Text(
        text = strings.destinationLabel(selected),
        modifier = Modifier.testTag(DESKTOP_MAIN_HEADLINE_TEST_TAG),
        style = androidx.compose.material3.MaterialTheme.typography.headlineMedium,
    )
}
