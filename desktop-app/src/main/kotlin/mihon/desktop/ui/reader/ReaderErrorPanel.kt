package mihon.desktop.ui.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import mihon.desktop.i18n.LocalStrings
import mihon.desktop.i18n.hint
import mihon.desktop.i18n.text
import mihon.desktop.i18n.title
import mihon.reader.model.ReaderErrorCode
import mihon.reader.session.ReaderSessionError

@Composable
internal fun ReaderErrorPanel(message: String, error: ReaderSessionError, retryable: Boolean, onRetry: () -> Unit) {
    val strings = LocalStrings.current
    val reason = remember(error) { readerFailureReason(error) }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Surface(
            modifier = Modifier.padding(24.dp).widthIn(max = 760.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f)),
            tonalElevation = 4.dp,
            shadowElevation = 12.dp,
        ) {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()).padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ReaderErrorIcon()
                Text(
                    if (reason == null) message else strings.text(reason.title),
                    modifier = Modifier.testTag("reader-error"),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                ReaderErrorDetail(reason, error)
                if (retryable) {
                    FilledTonalButton(
                        onClick = onRetry,
                        modifier = Modifier.padding(top = 6.dp).testTag("reader-error-retry"),
                    ) { Text(strings.downloadsRetry) }
                }
            }
        }
    }
}

private fun readerFailureReason(error: ReaderSessionError): mihon.desktop.download.DownloadFailureReason? {
    val cause = error.cause ?: return null
    val reason = mihon.desktop.download.classifyDownloadFailure(cause)
    val sourceUnavailable = error.code == ReaderErrorCode.SOURCE_UNAVAILABLE &&
        reason != mihon.desktop.download.DownloadFailureReason.UNKNOWN
    return reason.takeIf { cause is mihon.reader.source.ReaderFailure.RemoteImage || sourceUnavailable }
}

@Composable
private fun ReaderErrorIcon() {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
        modifier = Modifier.size(56.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(28.dp),
            )
        }
    }
}

@Composable
private fun ReaderErrorDetail(reason: mihon.desktop.download.DownloadFailureReason?, error: ReaderSessionError) {
    val strings = LocalStrings.current
    val detail = error.cause?.message
    if (reason != null) {
        Text(
            strings.text(reason.hint),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    if (reason != null || !detail.isNullOrBlank()) {
        mihon.desktop.ui.common.ErrorDetails(detail, "reader-error")
    }
}
