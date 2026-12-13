package mihon.desktop.ui.browse

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mihon.desktop.extension.ExtensionStoreItem
import mihon.desktop.extension.InstalledExtension
import mihon.desktop.logging.runSuspendCatching

/** Automatic (page activation) refreshes reuse data younger than this; the Refresh button always reloads. */
internal const val BROWSE_AUTO_REFRESH_TTL_MILLIS = 10 * 60 * 1000L

/** Refreshes only when the last refresh is older than [BROWSE_AUTO_REFRESH_TTL_MILLIS]; true if one started. */
internal fun BrowsePresenter.refreshIfStale(): Boolean {
    val last = lastRefreshStartedAtMillis
    if (last != null && clock() - last < BROWSE_AUTO_REFRESH_TTL_MILLIS) return false
    refresh()
    return true
}

private class LocalRefreshResult(
    val repositories: List<String>,
    val installed: List<InstalledExtension>,
    val snapshot: SourceStateSnapshot,
)

internal fun BrowsePresenter.refresh() {
    lastRefreshStartedAtMillis = clock()
    scope.launch {
        stateUpdates.update { it.copy(isLoading = true, installFailure = null, errorMessage = null) }
        try {
            val generation = sourceStateGeneration.get()
            // Preference reads, manifest walks and source-state building stay off the UI thread.
            val local = withContext(computeDispatcher) {
                val repos = storeService.getRepositories()
                val installed = installer.getInstalledExtensions()
                LocalRefreshResult(repos, installed, buildSourceStateSnapshot(installed))
            }
            val installed = local.installed
            val snapshot = local.snapshot

            // Update local state before the network round-trip so installed extensions and
            // sources remain usable when a repository is unreachable.
            stateUpdates.update {
                it.copy(
                    repositories = local.repositories,
                    installedExtensions = installed,
                    sources = snapshot.sources,
                    sourceStates = snapshot.sourceStates,
                    extensionSourceStates = snapshot.extensionSourceStates,
                    incognitoExtensionPackages = snapshot.incognitoExtensionPackages,
                    sourcePreferenceDefinitions = snapshot.sourcePreferenceDefinitions,
                    sourcePreferenceValues = snapshot.sourcePreferenceValues,
                    isLoading = false,
                )
            }
            // A toggle landed while the snapshot was being built: re-apply the fresher local state.
            if (sourceStateGeneration.get() != generation) refreshInstalledAndSources()
            refreshMigrationCounts()

            val successfulItems = mutableListOf<ExtensionStoreItem>()
            val repositoryFailures = mutableListOf<String>()
            for (repo in local.repositories) {
                try {
                    val items = storeService.fetchRepository(repo)
                    successfulItems.addAll(items)
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    val msg = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
                    repositoryFailures.add(msg)
                }
            }

            // Group/sort the (possibly thousands of) store items once, off the UI thread.
            val (available, pendingUpdates) = withContext(computeDispatcher) {
                val selected = mihon.desktop.extension.selectAvailableStoreItems(installed, successfulItems)
                selected to countPendingUpdatesInSelected(installed, selected)
            }

            val repoErrorMessage = if (repositoryFailures.isNotEmpty()) {
                val count = repositoryFailures.size
                val noun = if (count == 1) "repository" else "repositories"
                "Failed to refresh $count $noun: ${repositoryFailures.first()}"
            } else {
                null
            }

            stateUpdates.update {
                it.copy(
                    availableExtensions = available,
                    errorMessage = repoErrorMessage,
                )
            }
            maybeBackfillIcons(successfulItems)
            if (pendingUpdates > 0 && pendingUpdates != lastNotifiedPendingUpdates) {
                onExtensionUpdatesAvailable(pendingUpdates)
            }
            lastNotifiedPendingUpdates = pendingUpdates
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            stateUpdates.update {
                it.copy(
                    isLoading = false,
                    installFailure = null,
                    errorMessage = "Failed to refresh: ${e.message}",
                )
            }
        }
    }
}

/** Once per session: give already-installed extensions a saved icon.png (package first, then repo). */
internal fun BrowsePresenter.maybeBackfillIcons(storeItems: List<ExtensionStoreItem>) {
    if (iconBackfillStarted) return
    iconBackfillStarted = true
    val iconUrls = storeItems.filter { it.iconUrl.isNotBlank() }.associate { it.pkg to it.iconUrl }
    scope.launch {
        val fixed = runSuspendCatching {
            installer.backfillMissingIcons { ext ->
                val url = iconUrls[ext.pkg] ?: return@backfillMissingIcons null
                iconFetcher?.invoke(url)
            }
        }.onFailure {
            mihon.desktop.logging.DesktopLogger.warn("BrowsePresenter", "Extension icon backfill failed", it)
        }.getOrDefault(0)
        if (fixed > 0) {
            mihon.desktop.logging.DesktopLogger.info("BrowsePresenter", "Backfilled $fixed extension icons")
            refreshInstalledAndSources()
        }
    }
}

internal fun BrowsePresenter.refreshInstalledAndSources() {
    sourceStateGeneration.incrementAndGet()
    val installed = installer.getInstalledExtensions()
    val snapshot = buildSourceStateSnapshot(installed)
    stateUpdates.update {
        it.copy(
            installedExtensions = installed,
            sources = snapshot.sources,
            sourceStates = snapshot.sourceStates,
            extensionSourceStates = snapshot.extensionSourceStates,
            incognitoExtensionPackages = snapshot.incognitoExtensionPackages,
            sourcePreferenceDefinitions = snapshot.sourcePreferenceDefinitions,
            sourcePreferenceValues = snapshot.sourcePreferenceValues,
        )
    }
}
