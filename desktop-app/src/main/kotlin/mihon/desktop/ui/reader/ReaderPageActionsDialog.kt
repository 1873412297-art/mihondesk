package mihon.desktop.ui.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Photo
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import mihon.desktop.i18n.LocalStrings
import mihon.desktop.i18n.UiText
import mihon.desktop.i18n.text

/**
 * Mihon-style page actions. Buttons only emit callbacks so the surface is trivially testable and
 * the reader screen owns the asynchronous/platform work.
 */
@Composable
fun ReaderPageActionsDialog(
    onDismissRequest: () -> Unit,
    onSave: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onSetAsCover: () -> Unit,
    onOpenInBrowser: () -> Unit,
    canSetAsCover: Boolean = true,
    canOpenInBrowser: Boolean = false,
    busy: Boolean = false,
    spreadToggleLabel: String? = null,
    onSpreadToggle: (() -> Unit)? = null,
    spreadShiftLabel: String? = null,
    onSpreadShift: (() -> Unit)? = null,
) {
    val strings = LocalStrings.current
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismissRequest,
        modifier = Modifier
            .onPreviewKeyEvent { dismissOnEscape(it, onDismissRequest) }
            .testTag("reader-page-actions-dialog"),
        title = {
            Text(
                text = strings.text(UiText.PageActions),
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            PageActionsList(
                onSave = onSave,
                onCopy = onCopy,
                onShare = onShare,
                onSetAsCover = onSetAsCover,
                onOpenInBrowser = onOpenInBrowser,
                canSetAsCover = canSetAsCover,
                canOpenInBrowser = canOpenInBrowser,
                busy = busy,
                spreadToggleLabel = spreadToggleLabel,
                onSpreadToggle = onSpreadToggle,
                spreadShiftLabel = spreadShiftLabel,
                onSpreadShift = onSpreadShift,
            )
        },
        confirmButton = {
            TextButton(
                onClick = onDismissRequest,
                modifier = Modifier
                    .focusRequester(focusRequester)
                    .onPreviewKeyEvent { dismissOnEscape(it, onDismissRequest) }
                    .testTag("reader-page-actions-cancel"),
            ) {
                Text(strings.dialogCancel)
            }
        },
    )
}

private fun dismissOnEscape(
    event: androidx.compose.ui.input.key.KeyEvent,
    onDismiss: () -> Unit,
): Boolean {
    if (event.type == KeyEventType.KeyDown && event.key == Key.Escape) {
        onDismiss()
        return true
    }
    return false
}

@Composable
private fun PageActionsList(
    onSave: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onSetAsCover: () -> Unit,
    onOpenInBrowser: () -> Unit,
    canSetAsCover: Boolean,
    canOpenInBrowser: Boolean,
    busy: Boolean,
    spreadToggleLabel: String?,
    onSpreadToggle: (() -> Unit)?,
    spreadShiftLabel: String?,
    onSpreadShift: (() -> Unit)?,
) {
    val strings = LocalStrings.current
    Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        PageActionButton(
            "reader-page-action-save",
            strings.text(UiText.SavePageImage),
            Icons.Rounded.Save,
            !busy,
            onSave,
        )
        PageActionButton(
            "reader-page-action-copy",
            strings.text(UiText.CopyImage),
            Icons.Rounded.ContentCopy,
            !busy,
            onCopy,
        )
        PageActionButton(
            "reader-page-action-share",
            strings.text(UiText.ShareImage),
            Icons.Rounded.Share,
            !busy,
            onShare,
        )
        PageActionButton(
            "reader-page-action-cover",
            strings.text(UiText.SetMangaCover),
            Icons.Rounded.Photo,
            !busy && canSetAsCover,
            onSetAsCover,
        )
        if (canOpenInBrowser) {
            PageActionButton(
                "reader-page-action-browser",
                strings.text(UiText.OpenPageBrowser),
                Icons.Rounded.OpenInBrowser,
                !busy,
                onOpenInBrowser,
            )
        }
        OptionalSpreadPageActions(
            busy = busy,
            spreadToggleLabel = spreadToggleLabel,
            onSpreadToggle = onSpreadToggle,
            spreadShiftLabel = spreadShiftLabel,
            onSpreadShift = onSpreadShift,
        )
    }
}

@Composable
private fun OptionalSpreadPageActions(
    busy: Boolean,
    spreadToggleLabel: String?,
    onSpreadToggle: (() -> Unit)?,
    spreadShiftLabel: String?,
    onSpreadShift: (() -> Unit)?,
) {
    if (spreadToggleLabel != null && onSpreadToggle != null) {
        PageActionButton(
            "reader-page-action-temp-spread",
            spreadToggleLabel,
            Icons.Rounded.AutoStories,
            !busy,
            onSpreadToggle,
        )
    }
    if (spreadShiftLabel != null && onSpreadShift != null) {
        PageActionButton(
            "reader-page-action-spread-shift",
            spreadShiftLabel,
            Icons.Rounded.SwapHoriz,
            !busy,
            onSpreadShift,
        )
    }
}

@Composable
private fun PageActionButton(
    tag: String,
    label: String,
    icon: ImageVector,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().testTag(tag),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (enabled) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            Spacer(Modifier.width(12.dp))
            Text(text = label, modifier = Modifier.weight(1f))
        }
    }
}
