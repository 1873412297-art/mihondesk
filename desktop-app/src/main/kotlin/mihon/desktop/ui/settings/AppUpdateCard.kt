package mihon.desktop.ui.settings

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import mihon.desktop.i18n.LocalStrings
import mihon.desktop.i18n.UiText
import mihon.desktop.i18n.text
import mihon.desktop.updates.AppUpdateOutcome
import mihon.desktop.updates.AppUpdateOutcomeKind
import mihon.desktop.updates.AppUpdatePhase
import mihon.desktop.updates.AppUpdateState
import mihon.desktop.updates.DesktopAppUpdateService
import java.util.Locale

@Composable
fun AppUpdateCard(
    state: AppUpdateState,
    onCheck: () -> Unit,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onOpenFolder: () -> Unit,
    onOpenRelease: () -> Unit,
    canInstall: Boolean = false,
    onInstall: () -> Unit = {},
    onOpenLog: () -> Unit = {},
    /** Whether the app checks for releases on its own; null hides the switch. */
    autoCheck: Boolean? = null,
    onAutoCheckChange: (Boolean) -> Unit = {},
    /** Whether a found release is downloaded in the background; null hides the switch. */
    autoDownload: Boolean? = null,
    onAutoDownloadChange: (Boolean) -> Unit = {},
    /** Installing opens the setup wizard (installed builds) instead of replacing files in place. */
    installsWithWizard: Boolean = false,
    onDismissOutcome: () -> Unit = {},
) {
    val strings = LocalStrings.current
    Card(Modifier.fillMaxWidth().animateContentSize().testTag("app-update-card")) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(strings.text(UiText.AppUpdateTitle), style = MaterialTheme.typography.titleMedium)
            Text(
                strings.aboutVersion(
                    state.release?.currentVersion ?: DesktopAppUpdateService.CURRENT_VERSION,
                ),
            )
            UpdatePreferenceSwitches(autoCheck, onAutoCheckChange, autoDownload, onAutoDownloadChange)
            UpdateStatusText(state)
            UpdateReleaseDetails(state)
            if (state.busy) UpdateProgressSection(state)
            if (state.savedFile != null) {
                Text(strings.text(UiText.AppUpdateReady), Modifier.testTag("app-update-saved"))
                Text(
                    strings.text(installHint(canInstall, installsWithWizard, state.installsMsi())),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (state.installFailed) {
                Text(strings.text(UiText.AppUpdateInstallFailed), color = MaterialTheme.colorScheme.error)
            }
            state.previousOutcome?.let { outcome ->
                UpdateOutcomeRow(outcome, onOpenLog, onDismissOutcome)
            }
            if (state.openFailed) {
                Text(strings.text(UiText.AppUpdateOpenFailed), color = MaterialTheme.colorScheme.error)
            }
            UpdateActionsRow(
                state = state,
                canInstall = canInstall,
                installsWithWizard = installsWithWizard,
                onCheck = onCheck,
                onDownload = onDownload,
                onCancel = onCancel,
                onInstall = onInstall,
                onOpenFolder = onOpenFolder,
                onOpenRelease = onOpenRelease,
            )
        }
    }
}

@Composable
private fun UpdatePreferenceSwitches(
    autoCheck: Boolean?,
    onAutoCheckChange: (Boolean) -> Unit,
    autoDownload: Boolean?,
    onAutoDownloadChange: (Boolean) -> Unit,
) {
    if (autoCheck != null) {
        UpdateSwitchRow(UiText.AppUpdateAutoCheck, "app-update-auto-check", autoCheck, true, onAutoCheckChange)
    }
    if (autoCheck != null && autoDownload != null) {
        UpdateSwitchRow(
            UiText.AppUpdateAutoDownload,
            "app-update-auto-download",
            autoDownload,
            enabled = autoCheck,
            onCheckedChange = onAutoDownloadChange,
        )
    }
}

@Composable
private fun UpdateStatusText(state: AppUpdateState) {
    val strings = LocalStrings.current
    val retryAfter = state.retryAfterSeconds
    if (state.phase == AppUpdatePhase.Failed && retryAfter != null) {
        Text(
            strings.text(UiText.AppUpdateRateLimited, ((retryAfter + 59) / 60).coerceAtLeast(1)),
            Modifier.testTag("app-update-status"),
            color = MaterialTheme.colorScheme.error,
        )
        return
    }
    val status = when (state.phase) {
        AppUpdatePhase.Idle, AppUpdatePhase.Available, AppUpdatePhase.Ready -> null
        AppUpdatePhase.Checking -> UiText.AppUpdateChecking
        AppUpdatePhase.Current -> UiText.AppUpdateCurrent
        AppUpdatePhase.Downloading -> if (state.total > 0) null else UiText.AppUpdatePreparing
        AppUpdatePhase.Publishing -> UiText.AppUpdatePublishing
        AppUpdatePhase.Cancelling -> UiText.AppUpdateCancelling
        AppUpdatePhase.Cancelled -> UiText.AppUpdateCancelled
        AppUpdatePhase.Failed -> UiText.AppUpdateFailed
        AppUpdatePhase.PreparingUpdate -> UiText.AppUpdatePreparingInstall
        AppUpdatePhase.Exiting -> if (state.installsMsi()) UiText.AppUpdateExitingMsi else UiText.AppUpdateExiting
    }
    status?.let {
        val color = if (state.phase == AppUpdatePhase.Failed) {
            MaterialTheme.colorScheme.error
        } else {
            MaterialTheme.colorScheme.onSurface
        }
        Text(strings.text(it), Modifier.testTag("app-update-status"), color = color)
    }
}

@Composable
private fun UpdateReleaseDetails(state: AppUpdateState) {
    val strings = LocalStrings.current
    val release = state.release ?: return
    Text(
        strings.text(UiText.AppUpdateVersionTransition, release.currentVersion, release.release.version),
        style = MaterialTheme.typography.titleSmall,
        modifier = Modifier.testTag("app-update-version-transition"),
    )
    ReleaseNotesView(release.release.releaseNotes)
    if (release.matchedAsset == null) {
        Text(strings.text(UiText.AppUpdateUnsupported))
    }
}

@Composable
private fun UpdateProgressSection(state: AppUpdateState) {
    val strings = LocalStrings.current
    if (state.phase == AppUpdatePhase.Downloading && state.total > 0) {
        LinearProgressIndicator(
            progress = { (state.received.toFloat() / state.total).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth(),
        )
        val percent = ((state.received * 100) / state.total).coerceIn(0, 100).toInt()
        Text(strings.text(UiText.AppUpdateProgress, percent, mb(state.received), mb(state.total)))
    } else {
        LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}

@Composable
private fun UpdateOutcomeRow(
    outcome: AppUpdateOutcome,
    onOpenLog: () -> Unit,
    onDismissOutcome: () -> Unit,
) {
    val strings = LocalStrings.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            strings.text(previousOutcomeText(outcome), outcome.exitCode ?: 0),
            modifier = Modifier.weight(1f).testTag("app-update-outcome"),
            style = MaterialTheme.typography.bodySmall,
            color = if (outcome.succeeded) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
        )
        TextButton(onOpenLog, Modifier.testTag("app-update-log")) { Text(strings.text(UiText.AppUpdateLog)) }
        TextButton(onDismissOutcome, Modifier.testTag("app-update-dismiss-outcome")) {
            Text(strings.text(UiText.AppUpdateDismiss))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UpdateActionsRow(
    state: AppUpdateState,
    canInstall: Boolean,
    installsWithWizard: Boolean,
    onCheck: () -> Unit,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onInstall: () -> Unit,
    onOpenFolder: () -> Unit,
    onOpenRelease: () -> Unit,
) {
    val strings = LocalStrings.current
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.busy) {
            val cancellable = state.phase in
                setOf(AppUpdatePhase.Checking, AppUpdatePhase.Downloading, AppUpdatePhase.PreparingUpdate)
            TextButton(onCancel, enabled = cancellable, modifier = Modifier.testTag("app-update-cancel")) {
                Text(strings.text(UiText.AppUpdateCancel))
            }
        } else {
            UpdateIdleActions(
                state = state,
                canInstall = canInstall,
                installsWithWizard = installsWithWizard,
                onCheck = onCheck,
                onDownload = onDownload,
                onInstall = onInstall,
                onOpenFolder = onOpenFolder,
            )
        }
        TextButton(onOpenRelease) { Text(strings.text(UiText.AppUpdateRelease)) }
    }
}

@Composable
private fun UpdateIdleActions(
    state: AppUpdateState,
    canInstall: Boolean,
    installsWithWizard: Boolean,
    onCheck: () -> Unit,
    onDownload: () -> Unit,
    onInstall: () -> Unit,
    onOpenFolder: () -> Unit,
) {
    val strings = LocalStrings.current
    val readyToInstall = canInstall && state.savedFile != null && state.verifiedSha256 != null
    if (readyToInstall) {
        val installLabel = if (installsWithWizard) UiText.AppUpdateInstallWizard else UiText.AppUpdateInstall
        Button(onInstall, Modifier.testTag("app-update-install")) { Text(strings.text(installLabel)) }
    }
    if (state.release?.matchedAsset != null && state.savedFile == null) {
        val downloadLabel = downloadActionLabel(state.phase, canInstall)
        Button(onDownload, Modifier.testTag("app-update-download")) { Text(strings.text(downloadLabel)) }
    }
    if (state.savedFile != null) {
        UpdateFolderAction(canInstall = canInstall, onOpenFolder = onOpenFolder)
    }
    TextButton(onCheck, Modifier.testTag("app-update-check")) { Text(strings.text(UiText.AppUpdateCheck)) }
}

@Composable
private fun UpdateFolderAction(canInstall: Boolean, onOpenFolder: () -> Unit) {
    val strings = LocalStrings.current
    val modifier = Modifier.testTag("app-update-folder")
    if (canInstall) {
        TextButton(onOpenFolder, modifier) { Text(strings.text(UiText.AppUpdateFolder)) }
    } else {
        Button(onOpenFolder, modifier) { Text(strings.text(UiText.AppUpdateFolder)) }
    }
}

private fun downloadActionLabel(phase: AppUpdatePhase, canInstall: Boolean): UiText = when {
    phase == AppUpdatePhase.Failed -> UiText.AppUpdateRetry
    canInstall -> UiText.AppUpdateNow
    else -> UiText.AppUpdateDownload
}

private fun mb(bytes: Long): String = String.format(Locale.ROOT, "%.1f", bytes / 1048576.0)

/** What the last installer hand-over ended with; the failure code is passed as the text's argument. */
internal fun previousOutcomeText(outcome: AppUpdateOutcome): UiText = when (outcome.kind) {
    AppUpdateOutcomeKind.Succeeded -> UiText.AppUpdatePreviousSuccess
    AppUpdateOutcomeKind.RebootRequired -> UiText.AppUpdatePreviousRebootRequired
    AppUpdateOutcomeKind.Cancelled -> UiText.AppUpdatePreviousCancelled
    AppUpdateOutcomeKind.Failed -> when (outcome.exitCode) {
        null -> UiText.AppUpdatePreviousFailed
        1618 -> UiText.AppUpdatePreviousBusy
        else -> UiText.AppUpdatePreviousFailedCode
    }
}

private fun AppUpdateState.installsMsi(): Boolean =
    release?.matchedAsset?.name?.endsWith(".msi", ignoreCase = true) == true

private fun installHint(canInstall: Boolean, wizard: Boolean, msi: Boolean): UiText = when {
    !canInstall -> UiText.AppUpdateManual
    wizard -> UiText.AppUpdateWizardHint
    msi -> UiText.AppUpdateMsiHint
    else -> UiText.AppUpdateAutomaticHint
}

@Composable
private fun UpdateSwitchRow(
    label: UiText,
    tag: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val strings = LocalStrings.current
    Row(
        modifier = Modifier.fillMaxWidth().toggleable(
            value = checked,
            enabled = enabled,
            role = Role.Switch,
            onValueChange = onCheckedChange,
        )
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            strings.text(label),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}
