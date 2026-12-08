package mihon.companion.ui.sync

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import mihon.companion.R
import mihon.companion.ui.components.SectionLabel
import mihon.companion.update.CompanionUpdateState
import mihon.companion.update.UpdatePhase
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun UpdateSection(state: CompanionUpdateState, onAction: (SyncAction) -> Unit) {
    SectionLabel(stringResource(R.string.update_section), Modifier.padding(top = 16.dp))
    Card {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(R.string.update_current_version, state.currentVersion),
                style = MaterialTheme.typography.titleSmall,
            )
            UpdateStatusText(state)
            if (state.phase == UpdatePhase.Downloading) {
                DownloadProgressRow(state)
            }
            val notes = state.release?.releaseNotes.orEmpty()
            if (notes.isNotBlank() && state.phase != UpdatePhase.UpToDate) {
                Text(
                    text = notes,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            UpdateActionsRow(state, onAction)
        }
    }
}

@Composable
private fun UpdateStatusText(state: CompanionUpdateState) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    when (state.phase) {
        UpdatePhase.Checking -> {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                Text(
                    stringResource(R.string.update_checking),
                    style = MaterialTheme.typography.bodySmall,
                    color = muted,
                )
            }
        }
        UpdatePhase.UpToDate -> Text(
            stringResource(R.string.update_up_to_date),
            style = MaterialTheme.typography.bodySmall,
            color = muted,
        )
        UpdatePhase.Available -> Text(
            stringResource(R.string.update_available, state.release?.version.orEmpty()),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
        )
        UpdatePhase.Downloading -> Text(
            stringResource(R.string.update_downloading, state.release?.version.orEmpty()),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
        )
        UpdatePhase.ReadyToInstall -> Text(
            stringResource(R.string.update_ready_to_install, state.release?.version.orEmpty()),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
        )
        UpdatePhase.NeedsPermission -> Text(
            stringResource(R.string.update_permission_needed),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
        UpdatePhase.Error -> Text(
            stringResource(R.string.update_error, state.errorMessage.orEmpty()),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
        UpdatePhase.Idle -> Text(
            stringResource(R.string.update_idle_desc),
            style = MaterialTheme.typography.bodySmall,
            color = muted,
        )
    }
}

@Composable
private fun DownloadProgressRow(state: CompanionUpdateState) {
    val progress = if (state.totalBytes > 0L) {
        (state.downloadedBytes.toFloat() / state.totalBytes.toFloat()).coerceIn(0f, 1f)
    } else {
        null
    }
    if (progress != null) {
        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
    } else {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
    }
    val label = if (state.totalBytes > 0L) {
        stringResource(
            R.string.update_download_progress,
            formatMegabytes(state.downloadedBytes),
            formatMegabytes(state.totalBytes),
        )
    } else {
        stringResource(R.string.update_download_progress_unknown, formatMegabytes(state.downloadedBytes))
    }
    Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UpdateActionsRow(state: CompanionUpdateState, onAction: (SyncAction) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (state.phase) {
            UpdatePhase.Downloading -> {
                OutlinedButton(
                    onClick = { onAction(SyncAction.CancelUpdateDownload) },
                    shape = MaterialTheme.shapes.small,
                ) {
                    Text(stringResource(R.string.update_cancel))
                }
            }
            UpdatePhase.ReadyToInstall -> {
                Button(
                    onClick = { onAction(SyncAction.InstallUpdate) },
                    shape = MaterialTheme.shapes.small,
                ) {
                    Text(stringResource(R.string.update_install_now))
                }
                TextButton(onClick = { onAction(SyncAction.CheckUpdates) }) {
                    Text(stringResource(R.string.update_check_now))
                }
            }
            UpdatePhase.NeedsPermission -> {
                Button(
                    onClick = { onAction(SyncAction.InstallUpdate) },
                    shape = MaterialTheme.shapes.small,
                ) {
                    Text(stringResource(R.string.update_grant_permission))
                }
            }
            UpdatePhase.Available -> {
                Button(
                    onClick = { onAction(SyncAction.DownloadUpdate) },
                    shape = MaterialTheme.shapes.small,
                ) {
                    Text(stringResource(R.string.update_download_and_install))
                }
            }
            else -> {
                Button(
                    onClick = { onAction(SyncAction.CheckUpdates) },
                    enabled = state.phase != UpdatePhase.Checking,
                    shape = MaterialTheme.shapes.small,
                ) {
                    Text(stringResource(R.string.update_check_now))
                }
                if (state.release != null && state.phase == UpdatePhase.Error) {
                    OutlinedButton(
                        onClick = { onAction(SyncAction.DownloadUpdate) },
                        shape = MaterialTheme.shapes.small,
                    ) {
                        Text(stringResource(R.string.update_retry_download))
                    }
                }
            }
        }
        if (state.release != null) {
            TextButton(onClick = { onAction(SyncAction.OpenUpdateRelease) }) {
                Text(stringResource(R.string.update_open_release))
            }
        }
    }
}

private fun formatMegabytes(bytes: Long): String = String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
