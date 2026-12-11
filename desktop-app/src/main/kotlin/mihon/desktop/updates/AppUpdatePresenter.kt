package mihon.desktop.updates

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mihon.desktop.logging.DesktopLogger
import java.nio.file.Path

enum class AppUpdatePhase {
    Idle,
    Checking,
    Available,
    Downloading,
    Cancelling,
    Publishing,
    Ready,
    Current,
    Failed,
    Cancelled,
    PreparingUpdate,
    Exiting,
}

data class AppUpdateState(
    val phase: AppUpdatePhase = AppUpdatePhase.Idle,
    val release: UpdateCheckResult.UpdateAvailable? = null,
    val received: Long = 0,
    val total: Long = 0,
    val savedFile: Path? = null,
    val openFailed: Boolean = false,
    val verifiedSha256: String? = null,
    val installFailed: Boolean = false,
    val previousOutcome: AppUpdateOutcome? = null,
    /** Set when GitHub rate-limited the last request; seconds until a retry is accepted. */
    val retryAfterSeconds: Long? = null,
    /** Release tag for which the user dismissed the shell update banner. */
    val dismissedVersion: String? = null,
) {
    val busy: Boolean
        get() = phase in BUSY_PHASES

    val showBanner: Boolean
        get() {
            val currentRelease = release ?: return false
            if (currentRelease.matchedAsset == null) return false
            if (currentRelease.release.tagName == dismissedVersion) return false
            return phase in BANNER_PHASES
        }
}

/** UI entry points and state transitions are confined to the supplied application UI scope. */
class AppUpdatePresenter(
    private val service: DesktopAppUpdateService,
    private val scope: CoroutineScope,
    private val installer: AppUpdateInstaller? = null,
    private val downloadDirectory: () -> Path = ::appUpdateDownloadDirectory,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val onExit: () -> Unit = {},
) {
    val canInstall: Boolean get() = installer?.available == true

    /** True when installing hands over to the setup wizard instead of replacing files in place. */
    val installsWithWizard: Boolean
        get() = installer?.wizard == true ||
            (canInstall && state.value.release?.matchedAsset?.name?.endsWith(".exe", ignoreCase = true) == true)
    private val mutableState = MutableStateFlow(AppUpdateState(previousOutcome = installer?.lastOutcome()))
    val state = mutableState.asStateFlow()
    private var operation: Job? = null
    private val uiContext = scope.coroutineContext.minusKey(Job)

    /**
     * Shows a release found by the background check, unless an update flow is already under way.
     * A package the check already downloaded and verified goes straight to the install step.
     */
    fun offer(discovery: AppUpdateDiscovery) {
        val current = state.value
        val downloaded = discovery.download
        val newTag = discovery.update.release.tagName
        val sameRelease = current.release?.release?.tagName == newTag
        val upgrade = current.phase == AppUpdatePhase.Available && downloaded != null && sameRelease
        val replaceDismissed = !sameRelease &&
            current.phase in setOf(AppUpdatePhase.Available, AppUpdatePhase.Ready) &&
            current.dismissedVersion == current.release?.release?.tagName
        if (current.phase !in OFFERABLE_PHASES && !upgrade && !replaceDismissed) return
        val assetSize = discovery.update.matchedAsset?.size ?: 0L
        mutableState.value = AppUpdateState(
            phase = if (downloaded == null) AppUpdatePhase.Available else AppUpdatePhase.Ready,
            release = discovery.update,
            received = if (downloaded != null) assetSize else 0L,
            total = if (downloaded != null) assetSize else 0L,
            savedFile = downloaded?.file,
            verifiedSha256 = downloaded?.sha256,
            previousOutcome = current.previousOutcome,
            dismissedVersion = current.dismissedVersion.takeIf { sameRelease },
        )
    }

    fun check() {
        if (state.value.busy) return
        val previous = state.value
        mutableState.value = AppUpdateState(
            phase = AppUpdatePhase.Checking,
            previousOutcome = previous.previousOutcome,
            dismissedVersion = previous.dismissedVersion,
        )
        operation = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                mutableState.value = when (val result = service.checkForUpdates()) {
                    is UpdateCheckResult.UpdateAvailable -> stateForAvailableRelease(result, previous)
                    is UpdateCheckResult.UpToDate -> AppUpdateState(
                        phase = AppUpdatePhase.Current,
                        previousOutcome = previous.previousOutcome,
                    )
                    is UpdateCheckResult.CheckFailed -> AppUpdateState(
                        phase = AppUpdatePhase.Failed,
                        previousOutcome = previous.previousOutcome,
                        retryAfterSeconds = result.retryAfterSeconds,
                    )
                }
            } catch (cancelled: CancellationException) {
                mutableState.value = AppUpdateState(
                    phase = AppUpdatePhase.Cancelled,
                    previousOutcome = previous.previousOutcome,
                )
                throw cancelled
            }
        }
    }

    private suspend fun stateForAvailableRelease(
        result: UpdateCheckResult.UpdateAvailable,
        previous: AppUpdateState,
    ): AppUpdateState {
        val cached = findVerifiedCachedPackage(service, result, downloadDirectory(), ioDispatcher)
        val sameRelease = previous.release?.release?.tagName == result.release.tagName
        val dismissed = previous.dismissedVersion.takeIf { sameRelease }
        val assetSize = result.matchedAsset?.size ?: 0L
        return if (cached != null) {
            AppUpdateState(
                phase = AppUpdatePhase.Ready,
                release = result,
                received = assetSize,
                total = assetSize,
                savedFile = cached.file,
                verifiedSha256 = cached.sha256,
                previousOutcome = previous.previousOutcome,
                dismissedVersion = dismissed,
            )
        } else {
            AppUpdateState(
                phase = AppUpdatePhase.Available,
                release = result,
                previousOutcome = previous.previousOutcome,
                dismissedVersion = dismissed,
            )
        }
    }

    fun download(destination: Path? = null) {
        if (state.value.busy) return
        startDownload(destination = destination, autoInstall = false)
    }

    fun downloadAndInstall() {
        if (state.value.busy) return
        val current = state.value
        if (canInstall && current.phase == AppUpdatePhase.Ready &&
            current.savedFile != null && current.verifiedSha256 != null
        ) {
            install()
            return
        }
        startDownload(destination = null, autoInstall = canInstall)
    }

    private fun startDownload(destination: Path?, autoInstall: Boolean) {
        val release = state.value.release ?: return
        val asset = release.matchedAsset ?: return
        mutableState.value = state.value.copy(
            phase = AppUpdatePhase.Downloading,
            received = 0,
            total = asset.size,
            openFailed = false,
            installFailed = false,
            retryAfterSeconds = null,
        )
        operation = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            runDownload(release, asset, destination, autoInstall)
        }
    }

    private suspend fun runDownload(
        release: UpdateCheckResult.UpdateAvailable,
        asset: AppReleaseAsset,
        destination: Path?,
        autoInstall: Boolean,
    ) {
        try {
            val target = destination ?: resolveStagingDestination(downloadDirectory(), asset.name, ioDispatcher)
            val checksum = service.releaseChecksum(release.release, asset)
            val alreadyVerified = withContext(ioDispatcher) { hasVerifiedFile(target, asset.size, checksum) }
            val saved = alreadyVerified || service.downloadAsset(
                asset = asset,
                destination = target,
                expectedSha256 = checksum,
                onProgress = { received, total ->
                    withContext(uiContext) {
                        mutableState.value = state.value.copy(received = received, total = total)
                    }
                },
                onPublishing = {
                    withContext(uiContext) {
                        mutableState.value = state.value.copy(phase = AppUpdatePhase.Publishing)
                    }
                },
            )
            if (!saved) {
                mutableState.value = state.value.copy(phase = AppUpdatePhase.Failed)
                return
            }
            mutableState.value = state.value.copy(
                phase = AppUpdatePhase.Ready,
                received = asset.size,
                total = asset.size,
                savedFile = target,
                verifiedSha256 = checksum,
            )
            if (autoInstall) {
                prepareAndCommitInstall(target, checksum)
            }
        } catch (cancelled: CancellationException) {
            mutableState.value = state.value.copy(phase = AppUpdatePhase.Cancelled)
            throw cancelled
        } catch (e: UpdateRateLimitedException) {
            DesktopLogger.warn("AppUpdate", "Rate limited while downloading update", e)
            mutableState.value = state.value.copy(
                phase = AppUpdatePhase.Failed,
                retryAfterSeconds = e.retryAfterSeconds,
            )
        } catch (e: Exception) {
            DesktopLogger.warn("AppUpdate", "Failed to download update", e)
            mutableState.value = state.value.copy(phase = AppUpdatePhase.Failed)
        }
    }

    fun cancel() {
        if (state.value.phase !in CANCELLABLE_PHASES) return
        mutableState.value = state.value.copy(phase = AppUpdatePhase.Cancelling)
        operation?.cancel()
    }

    fun dismissBanner() {
        val tag = state.value.release?.release?.tagName ?: return
        mutableState.value = state.value.copy(dismissedVersion = tag)
    }

    fun dismissOutcome() {
        mutableState.value = state.value.copy(previousOutcome = null)
    }

    fun reportOpenFailure() {
        mutableState.value = state.value.copy(openFailed = true)
    }

    fun install() {
        if (!canInstall || state.value.busy ||
            state.value.phase !in setOf(AppUpdatePhase.Ready, AppUpdatePhase.Cancelled)
        ) {
            return
        }
        val file = state.value.savedFile ?: return
        val checksum = state.value.verifiedSha256 ?: return
        operation = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            prepareAndCommitInstall(file, checksum)
        }
    }

    private suspend fun prepareAndCommitInstall(file: Path, checksum: String) {
        mutableState.value = state.value.copy(phase = AppUpdatePhase.PreparingUpdate, installFailed = false)
        var prepared: PreparedAppUpdate? = null
        try {
            val layer = state.value.release?.matchedAsset?.takeIf { it.isPortableAppLayer() }
            prepared = requireNotNull(installer).let { target ->
                if (layer ==
                    null
                ) {
                    target.prepare(file, checksum)
                } else {
                    target.prepareAppLayer(file, checksum, layer.runtimeSha256)
                }
            }
            mutableState.value = state.value.copy(phase = AppUpdatePhase.Exiting)
            prepared.commit()
            onExit()
        } catch (cancelled: CancellationException) {
            abortPrepared(prepared)
            mutableState.value = state.value.copy(phase = AppUpdatePhase.Cancelled)
            throw cancelled
        } catch (e: Exception) {
            DesktopLogger.warn("AppUpdate", "Failed to prepare or commit update", e)
            abortPrepared(prepared)
            mutableState.value = state.value.copy(
                phase = AppUpdatePhase.Ready,
                installFailed = true,
                previousOutcome = installer?.lastOutcome(),
            )
        }
    }

    suspend fun shutdown() {
        operation?.cancelAndJoin()
    }

    /** Rolls back a staged update; a failed rollback is logged because the next start may find it. */
    private fun abortPrepared(prepared: PreparedAppUpdate?) {
        runCatching { prepared?.abort() }
            .onFailure { DesktopLogger.warn("AppUpdate", "Unable to abort prepared update", it) }
    }
}

private val BUSY_PHASES = setOf(
    AppUpdatePhase.Checking,
    AppUpdatePhase.Downloading,
    AppUpdatePhase.Cancelling,
    AppUpdatePhase.Publishing,
    AppUpdatePhase.PreparingUpdate,
    AppUpdatePhase.Exiting,
)

private val CANCELLABLE_PHASES = setOf(
    AppUpdatePhase.Checking,
    AppUpdatePhase.Downloading,
    AppUpdatePhase.PreparingUpdate,
)

private val BANNER_PHASES = setOf(
    AppUpdatePhase.Available,
    AppUpdatePhase.Downloading,
    AppUpdatePhase.Cancelling,
    AppUpdatePhase.Publishing,
    AppUpdatePhase.Ready,
    AppUpdatePhase.PreparingUpdate,
    AppUpdatePhase.Exiting,
    AppUpdatePhase.Failed,
)

private val OFFERABLE_PHASES = setOf(
    AppUpdatePhase.Idle,
    AppUpdatePhase.Current,
    AppUpdatePhase.Failed,
    AppUpdatePhase.Cancelled,
)
