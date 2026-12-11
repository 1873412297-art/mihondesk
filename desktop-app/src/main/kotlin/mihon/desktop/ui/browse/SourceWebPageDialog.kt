package mihon.desktop.ui.browse

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mihon.desktop.DesktopRuntime
import mihon.desktop.extension.getSourceStates
import mihon.desktop.extension.sourceWebPage
import mihon.desktop.i18n.LocalStrings
import mihon.desktop.i18n.UiText
import mihon.desktop.i18n.text
import mihon.desktop.logging.DesktopLogger
import mihon.desktop.platform.DesktopBrowserHelper
import mihon.desktop.webview.InteractiveBrowser
import mihon.extension.model.SourceDescriptor

/**
 * Sign-in / verification for a source. The page opens in a separate Edge/Chrome window whose cookies
 * flow back into the app automatically; without Edge/Chrome it falls back to the default browser.
 */
@Composable
fun SourceWebPageDialog(
    runtime: DesktopRuntime,
    source: SourceDescriptor,
    urlOverride: String? = null,
    onDismiss: () -> Unit,
    onRetry: () -> Unit,
) {
    var browser by remember(source.id, urlOverride) { mutableStateOf<InteractiveBrowser?>(null) }
    var fallback by remember(source.id, urlOverride) { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val strings = LocalStrings.current
    LaunchedEffect(source.id, urlOverride) {
        var owned: InteractiveBrowser? = null
        try {
            val url = urlOverride ?: runtime.sourceManager.sourceWebPage(source.id)
                ?: error("This source does not provide a web address")
            owned = openControlledBrowser(runtime, source, url)
            if (owned == null) {
                val ok = withContext(Dispatchers.IO) { DesktopBrowserHelper.openInBrowser(url) }
                check(ok) { "Unable to open the system browser" }
                fallback = true
            }
            browser = owned
            awaitCancellation()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = failure.message
        } finally {
            withContext(NonCancellable + Dispatchers.IO) {
                owned?.let {
                    runCatching { it.syncCookies() }
                    it.close()
                }
            }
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
                val current = browser
                when {
                    current != null -> {
                        Text(strings.text(UiText.SourceWebPageInstructions))
                        val closed by current.closed.collectAsState()
                        if (closed) Text(strings.text(UiText.SourceWebPageClosed))
                    }
                    fallback -> Text(strings.text(UiText.SourceWebPageFallback))
                    error == null -> Text(strings.text(UiText.SourceWebPageOpening))
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = (browser != null || fallback) && !saving, onClick = {
                scope.launch {
                    saving = true
                    try {
                        browser?.syncCookies()
                        onDismiss()
                        onRetry()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        error = failure.message
                    } finally {
                        saving = false
                    }
                }
            }) { Text(strings.text(UiText.SourceWebPageDoneRetry)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(strings.actionCancel) } },
    )
}

/** Null when no Edge/Chrome could be started, so the caller uses the default browser instead. */
private suspend fun openControlledBrowser(
    runtime: DesktopRuntime,
    source: SourceDescriptor,
    url: String,
): InteractiveBrowser? {
    val manager = runtime.webViews ?: return null
    val owner = runtime.sourceManager.getSourceStates().firstOrNull { it.source.id == source.id }
        ?.extensionPackage ?: "builtin"
    return try {
        manager.openInteractive(source.id, owner, url)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        DesktopLogger.warn("SourceWebPageDialog", "Edge/Chrome unavailable, using the default browser", failure)
        null
    }
}
