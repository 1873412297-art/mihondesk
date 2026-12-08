package mihon.companion.update

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import mihon.companion.CompanionLog
import java.io.File

enum class UpdatePhase {
    Idle,
    Checking,
    UpToDate,
    Available,
    Downloading,
    ReadyToInstall,
    NeedsPermission,
    Error,
}

data class CompanionUpdateState(
    val currentVersion: String,
    val phase: UpdatePhase = UpdatePhase.Idle,
    val release: CompanionRelease? = null,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val downloadedFile: File? = null,
    val errorMessage: String? = null,
    val lastCheckedAt: Long = 0L,
    val bannerDismissed: Boolean = false,
) {
    val showBanner: Boolean
        get() = release != null && !bannerDismissed && phase in setOf(
            UpdatePhase.Available,
            UpdatePhase.Downloading,
            UpdatePhase.ReadyToInstall,
            UpdatePhase.NeedsPermission,
        )
}

@Serializable
private data class PersistedUpdatePrefs(
    val lastCheckedAt: Long = 0L,
    val dismissedVersion: String = "",
)

/**
 * Coordinates automatic/manual companion update checks, resumable-safe downloads, permission
 * handoff, and Android APK installation across the app lifecycle.
 */
class CompanionUpdateManager(
    private val service: CompanionUpdateService,
    private val installer: ApkInstaller,
    private val cacheDirectory: File,
    private val prefsFile: File,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true }
    private var prefs: PersistedUpdatePrefs = loadPrefs()
    private var checkJob: Job? = null
    private var downloadJob: Job? = null

    private val _state = MutableStateFlow(
        CompanionUpdateState(
            currentVersion = service.currentVersion,
            lastCheckedAt = prefs.lastCheckedAt,
        ),
    )
    val state: StateFlow<CompanionUpdateState> = _state.asStateFlow()

    fun onForegroundResume() {
        val current = _state.value
        if (current.phase == UpdatePhase.NeedsPermission && current.downloadedFile != null &&
            installer.canInstallPackages()
        ) {
            installDownloaded()
            return
        }
        checkAutomaticallyIfDue()
    }

    fun checkAutomaticallyIfDue() {
        val now = clock()
        if (now - prefs.lastCheckedAt < AUTO_CHECK_INTERVAL_MS) return
        val phase = _state.value.phase
        if (phase == UpdatePhase.Checking || phase == UpdatePhase.Downloading) return
        launchCheck(silent = true)
    }

    fun checkNow() {
        if (_state.value.phase == UpdatePhase.Downloading) return
        launchCheck(silent = false)
    }

    fun downloadUpdate() {
        val release = _state.value.release ?: return
        if (downloadJob?.isActive == true) return
        downloadJob = scope.launch {
            _state.update {
                it.copy(
                    phase = UpdatePhase.Downloading,
                    downloadedBytes = 0L,
                    totalBytes = release.asset.size,
                    errorMessage = null,
                    bannerDismissed = false,
                )
            }
            try {
                val destination = File(cacheDirectory, release.asset.name)
                val verified = service.downloadApk(release.asset, destination) { done, total ->
                    _state.update {
                        it.copy(downloadedBytes = done, totalBytes = total)
                    }
                }
                _state.update {
                    it.copy(
                        phase = UpdatePhase.ReadyToInstall,
                        downloadedFile = verified,
                        downloadedBytes = verified.length(),
                        totalBytes = verified.length(),
                        errorMessage = null,
                    )
                }
                installDownloaded()
            } catch (cancelled: CancellationException) {
                _state.update {
                    it.copy(
                        phase = UpdatePhase.Available,
                        downloadedBytes = 0L,
                        errorMessage = null,
                    )
                }
                throw cancelled
            } catch (error: Exception) {
                CompanionLog.warn("Update", "Companion APK download failed", error)
                _state.update {
                    it.copy(
                        phase = UpdatePhase.Error,
                        errorMessage = error.message ?: "Download failed",
                    )
                }
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
    }

    fun installDownloaded() {
        val file = _state.value.downloadedFile ?: return
        when (installer.install(file)) {
            InstallLaunchResult.Launched -> _state.update {
                it.copy(phase = UpdatePhase.ReadyToInstall, errorMessage = null)
            }
            InstallLaunchResult.NeedsInstallPermission -> _state.update {
                it.copy(phase = UpdatePhase.NeedsPermission, errorMessage = null)
            }
            InstallLaunchResult.Failed -> _state.update {
                it.copy(phase = UpdatePhase.Error, errorMessage = "Unable to launch package installer")
            }
        }
    }

    fun dismissBanner() {
        val version = _state.value.release?.version ?: return
        prefs = prefs.copy(dismissedVersion = version)
        savePrefs(prefs)
        _state.update { it.copy(bannerDismissed = true) }
    }

    fun openReleasePage() {
        val url = _state.value.release?.htmlUrl?.takeIf { it.isNotBlank() } ?: DEFAULT_RELEASES_URL
        installer.openReleasePage(url)
    }

    private fun launchCheck(silent: Boolean) {
        if (checkJob?.isActive == true) return
        checkJob = scope.launch {
            if (!silent) {
                _state.update { it.copy(phase = UpdatePhase.Checking, errorMessage = null) }
            }
            when (val result = service.checkForUpdates()) {
                is CompanionUpdateCheckResult.UpdateAvailable -> {
                    val now = clock()
                    prefs = prefs.copy(lastCheckedAt = now)
                    savePrefs(prefs)
                    val dismissed = silent && prefs.dismissedVersion == result.release.version
                    _state.update {
                        it.copy(
                            phase = UpdatePhase.Available,
                            release = result.release,
                            errorMessage = null,
                            lastCheckedAt = now,
                            bannerDismissed = dismissed,
                        )
                    }
                }
                is CompanionUpdateCheckResult.UpToDate -> {
                    val now = clock()
                    prefs = prefs.copy(lastCheckedAt = now)
                    savePrefs(prefs)
                    _state.update {
                        it.copy(
                            phase = if (silent) it.phase else UpdatePhase.UpToDate,
                            release = null,
                            downloadedFile = null,
                            errorMessage = null,
                            lastCheckedAt = now,
                        )
                    }
                }
                is CompanionUpdateCheckResult.CheckFailed -> {
                    CompanionLog.warn("Update", "Companion update check failed: ${result.message}")
                    if (!silent) {
                        _state.update {
                            it.copy(phase = UpdatePhase.Error, errorMessage = result.message)
                        }
                    }
                }
            }
        }
    }

    private fun loadPrefs(): PersistedUpdatePrefs {
        if (!prefsFile.isFile) return PersistedUpdatePrefs()
        return try {
            json.decodeFromString<PersistedUpdatePrefs>(prefsFile.readText())
        } catch (error: Exception) {
            CompanionLog.warn("Update", "Failed to load update prefs; resetting", error)
            PersistedUpdatePrefs()
        }
    }

    private fun savePrefs(value: PersistedUpdatePrefs) {
        try {
            prefsFile.parentFile?.mkdirs()
            val temp = File(prefsFile.parentFile, "${prefsFile.name}.tmp")
            temp.writeText(json.encodeToString(value))
            if (!temp.renameTo(prefsFile)) {
                temp.copyTo(prefsFile, overwrite = true)
                temp.delete()
            }
        } catch (error: Exception) {
            CompanionLog.warn("Update", "Failed to save update prefs", error)
        }
    }

    companion object {
        private const val AUTO_CHECK_INTERVAL_MS = 24L * 60L * 60L * 1000L
        private const val DEFAULT_RELEASES_URL =
            "https://github.com/${CompanionUpdateService.DEFAULT_REPOSITORY}/releases"
    }
}
