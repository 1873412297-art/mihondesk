package mihon.desktop.ui.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import mihon.desktop.i18n.LocalStrings
import mihon.desktop.i18n.UiText
import mihon.desktop.i18n.text
import mihon.desktop.ui.common.trackTextInputFocus

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReaderPageJumpDialog(
    currentPage: Int,
    totalPages: Int,
    onDismiss: () -> Unit,
    onJump: (Int) -> Unit,
) {
    val strings = LocalStrings.current
    var input by remember(currentPage) { mutableStateOf(currentPage.toString()) }
    val focusRequester = remember { FocusRequester() }
    val parsedPage = input.toIntOrNull()?.takeIf { it in 1..totalPages }
    val presets = remember(totalPages) { pageJumpPresets(totalPages) }

    LaunchedEffect(Unit) { runCatching { focusRequester.requestFocus() } }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.testTag("reader-page-jump-dialog"),
        title = { PageJumpTitle(currentPage, totalPages) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { next -> input = next.filter { it.isDigit() } },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    placeholder = { Text("1..$totalPages") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        .trackTextInputFocus()
                        .onPreviewKeyEvent { event -> confirmsPageJump(event, parsedPage, onJump) }
                        .testTag("reader-page-jump-input"),
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    presets.forEach { page ->
                        PageJumpPreset(page, selected = page == currentPage) { onJump(page - 1) }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { parsedPage?.let { onJump(it - 1) } },
                enabled = parsedPage != null,
                modifier = Modifier.testTag("reader-page-jump-confirm"),
            ) {
                Text(strings.dialogOk)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(strings.dialogCancel)
            }
        },
    )
}

private fun pageJumpPresets(totalPages: Int): List<Int> = listOf(
    1,
    (totalPages * 0.25f).toInt().coerceIn(1, totalPages),
    (totalPages * 0.5f).toInt().coerceIn(1, totalPages),
    (totalPages * 0.75f).toInt().coerceIn(1, totalPages),
    totalPages,
).distinct()

private fun confirmsPageJump(event: KeyEvent, parsedPage: Int?, onJump: (Int) -> Unit): Boolean {
    val isEnter = event.key == Key.Enter || event.key == Key.NumPadEnter
    if (event.type != KeyEventType.KeyDown || !isEnter || parsedPage == null) return false
    onJump(parsedPage - 1)
    return true
}

@Composable
private fun PageJumpTitle(currentPage: Int, totalPages: Int) {
    val strings = LocalStrings.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(strings.text(UiText.ReaderPageSlider), style = MaterialTheme.typography.titleLarge)
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
        ) {
            Text(
                text = strings.text(UiText.ReaderPagePosition, currentPage, totalPages),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
            )
        }
    }
}

@Composable
private fun PageJumpPreset(page: Int, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val borderColor = if (selected) {
        colors.primary.copy(alpha = 0.5f)
    } else {
        colors.outlineVariant.copy(alpha = 0.45f)
    }
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (selected) colors.primaryContainer else colors.surfaceContainerHigh,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .testTag("reader-page-jump-preset-$page"),
    ) {
        Text(
            text = page.toString(),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}
