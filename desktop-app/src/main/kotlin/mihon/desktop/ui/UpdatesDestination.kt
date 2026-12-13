package mihon.desktop.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.runtime.Composable
import mihon.desktop.ui.motion.LocalReducedMotion
import mihon.desktop.ui.motion.pageHierarchyTransition

@Composable
internal fun UpdatesDestination(state: DesktopShellState, actions: DesktopShellActions) {
    val reduced = LocalReducedMotion.current
    val showUpcoming = state.isUpcomingOpen || actions.upcomingContent != null
    AnimatedContent(
        targetState = showUpcoming,
        transitionSpec = { pageHierarchyTransition(reduced, forward = targetState) },
        label = "updates-upcoming",
    ) { upcoming ->
        if (upcoming) {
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
}
