package mihon.desktop.ui.browse

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import mihon.desktop.DesktopRuntime
import mihon.desktop.extension.sourceWebPage
import mihon.desktop.i18n.LocalStrings
import mihon.desktop.i18n.UiText
import mihon.desktop.i18n.text
import mihon.desktop.platform.DesktopBrowserHelper
import mihon.extension.model.SourceDescriptor

@Composable
fun SourceWebPageDialog(
    runtime: DesktopRuntime,
    source: SourceDescriptor,
    urlOverride: String? = null,
    onDismiss: () -> Unit,
    onRetry: () -> Unit,
) {
    var opened by remember(source.id, urlOverride) { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val strings = LocalStrings.current
    LaunchedEffect(source.id, urlOverride) {
        try {
            val url = urlOverride ?: runtime.sourceManager.sourceWebPage(source.id)
                ?: error("This source does not provide a web address")
            val ok = withContext(Dispatchers.IO) { DesktopBrowserHelper.openInBrowser(url) }
            check(ok) { "Unable to open the system browser" }
            opened = true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = failure.message
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(source.name) },
        text = {
            Column(
                modifier = Modifier.testTag("source-web-page-dialog"),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(strings.text(UiText.SourceWebPageInstructions))
                if (!opened && error == null) {
                    Text(strings.text(UiText.SourceWebPageOpening))
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = opened && error == null, onClick = {
                onDismiss()
                onRetry()
            }) { Text(strings.text(UiText.SourceWebPageDoneRetry)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(strings.actionCancel) } },
    )
}
