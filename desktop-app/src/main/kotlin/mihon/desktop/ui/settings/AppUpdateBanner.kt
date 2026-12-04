package mihon.desktop.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mihon.desktop.i18n.LocalStrings
import mihon.desktop.i18n.UiText
import mihon.desktop.i18n.text
import mihon.desktop.platform.DesktopPlatform
import mihon.desktop.updates.AppUpdatePhase
import mihon.desktop.updates.AppUpdatePresenter
import mihon.desktop.updates.AppUpdateState
import java.awt.Desktop

@Composable
internal fun AppUpdateBannerHost(
    presenter: AppUpdatePresenter,
    onOpenDetails: () -> Unit,
) {
    if (!DesktopPlatform.isWindows) return
    val state by presenter.state.collectAsState()
    if (!state.showBanner) return
    val scope = rememberCoroutineScope()
    val openFolder: () -> Unit = {
        state.savedFile?.toAbsolutePath()?.parent?.let { folder ->
            scope.launch {
                try {
                    withContext(Dispatchers.IO) { Desktop.getDesktop().open(folder.toFile()) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    presenter.reportOpenFailure()
                }
            }
        }
    }
    AppUpdateBanner(
        state = state,
        canInstall = presenter.canInstall,
        installsWithWizard = presenter.installsWithWizard,
        onAction = {
            when {
                presenter.canInstall && state.savedFile != null && state.verifiedSha256 != null ->
                    presenter.install()
                presenter.canInstall -> presenter.downloadAndInstall()
                state.savedFile != null -> openFolder()
                else -> presenter.download()
            }
        },
        onCancel = presenter::cancel,
        onDetails = onOpenDetails,
        onDismiss = presenter::dismissBanner,
    )
}

@Composable
internal fun AppUpdateBanner(
    state: AppUpdateState,
    canInstall: Boolean,
    installsWithWizard: Boolean,
    onAction: () -> Unit,
    onCancel: () -> Unit,
    onDetails: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = LocalStrings.current
    val version = state.release?.release?.version ?: return
    val isError = state.phase == AppUpdatePhase.Failed
    val containerColor = if (isError) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.secondaryContainer
    }
    val contentColor = if (isError) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onSecondaryContainer
    }
    AnimatedVisibility(visible = state.showBanner) {
        Surface(
            color = containerColor,
            contentColor = contentColor,
            shape = RoundedCornerShape(8.dp),
            modifier = modifier.fillMaxWidth().padding(bottom = 12.dp).testTag("app-update-banner"),
        ) {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SystemUpdateAlt,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = bannerMessage(state, version),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).testTag("app-update-banner-text"),
                    )
                    BannerButtons(
                        state = state,
                        canInstall = canInstall,
                        installsWithWizard = installsWithWizard,
                        onAction = onAction,
                        onCancel = onCancel,
                        onDetails = onDetails,
                        onDismiss = onDismiss,
                    )
                }
                if (state.busy) {
                    BannerProgress(state)
                }
            }
        }
    }
}

@Composable
private fun BannerButtons(
    state: AppUpdateState,
    canInstall: Boolean,
    installsWithWizard: Boolean,
    onAction: () -> Unit,
    onCancel: () -> Unit,
    onDetails: () -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalStrings.current
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (state.busy) {
            val cancellable = state.phase in
                setOf(AppUpdatePhase.Checking, AppUpdatePhase.Downloading, AppUpdatePhase.PreparingUpdate)
            TextButton(
                onClick = onCancel,
                enabled = cancellable,
                modifier = Modifier.testTag("app-update-banner-action"),
            ) {
                Text(strings.text(UiText.AppUpdateCancel))
            }
        } else {
            val actionLabel = when {
                canInstall && state.savedFile != null && state.verifiedSha256 != null ->
                    if (installsWithWizard) UiText.AppUpdateInstallWizard else UiText.AppUpdateInstall
                state.phase == AppUpdatePhase.Failed -> UiText.AppUpdateRetry
                canInstall -> UiText.AppUpdateNow
                state.savedFile != null -> UiText.AppUpdateFolder
                else -> UiText.AppUpdateDownload
            }
            Button(
                onClick = onAction,
                modifier = Modifier.testTag("app-update-banner-action"),
            ) {
                Text(strings.text(actionLabel))
            }
        }
        TextButton(onClick = onDetails, modifier = Modifier.testTag("app-update-banner-details")) {
            Text(strings.text(UiText.AppUpdateBannerDetails))
        }
        TextButton(onClick = onDismiss, modifier = Modifier.testTag("app-update-banner-dismiss")) {
            Text(strings.text(UiText.AppUpdateBannerLater))
        }
    }
}

@Composable
private fun BannerProgress(state: AppUpdateState) {
    if (state.phase == AppUpdatePhase.Downloading && state.total > 0) {
        LinearProgressIndicator(
            progress = { (state.received.toFloat() / state.total).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth(),
        )
    } else {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun bannerMessage(state: AppUpdateState, version: String): String {
    val strings = LocalStrings.current
    return when (state.phase) {
        AppUpdatePhase.Downloading -> if (state.total > 0) {
            val percent = ((state.received * 100) / state.total).coerceIn(0, 100).toInt()
            strings.text(UiText.AppUpdateBannerDownloading, version, percent)
        } else {
            strings.text(UiText.AppUpdateBannerPreparing, version)
        }
        AppUpdatePhase.Cancelling -> strings.text(UiText.AppUpdateCancelling)
        AppUpdatePhase.Publishing, AppUpdatePhase.PreparingUpdate, AppUpdatePhase.Exiting ->
            strings.text(UiText.AppUpdateBannerPreparing, version)
        AppUpdatePhase.Ready -> strings.text(UiText.AppUpdateBannerReady, version)
        AppUpdatePhase.Failed -> strings.text(UiText.AppUpdateBannerFailed, version)
        else -> strings.text(UiText.AppUpdateBannerAvailable, version)
    }
}
