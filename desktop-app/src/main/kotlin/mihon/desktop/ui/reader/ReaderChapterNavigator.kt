package mihon.desktop.ui.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonColors
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import mihon.desktop.i18n.LocalStrings
import mihon.desktop.i18n.UiText
import mihon.desktop.i18n.text
import mihon.desktop.reader.input.ReaderShortcutAction
import mihon.desktop.ui.common.trackTextInputFocus

@Composable
internal fun ReaderChapterNavigator(
    currentPage: Int,
    totalPages: Int,
    isRtl: Boolean,
    onPageSelected: (Int) -> Unit,
    onPreviousPage: () -> Unit = {},
    onNextPage: () -> Unit = {},
    onPreviousChapter: () -> Unit,
    onNextChapter: () -> Unit,
    hasPreviousChapter: Boolean,
    hasNextChapter: Boolean,
    modifier: Modifier = Modifier,
) {
    val strings = LocalStrings.current
    var showPageJump by remember { mutableStateOf(false) }
    val background = MaterialTheme.colorScheme.surfaceColorAtElevation(3.dp).copy(alpha = 0.94f)
    val buttonColors = IconButtonDefaults.filledIconButtonColors(
        containerColor = background,
        disabledContainerColor = background.copy(alpha = 0.6f),
    )
    val canPreviousPage = currentPage > 1 || hasPreviousChapter
    val canNextPage = (totalPages > 0 && currentPage < totalPages) || hasNextChapter
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .testTag("reader-chapter-navigator"),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ReaderShortcutTooltip(
                label = if (isRtl) strings.readerNextChapter else strings.readerPreviousChapter,
                action = if (isRtl) ReaderShortcutAction.NEXT_CHAPTER else ReaderShortcutAction.PREVIOUS_CHAPTER,
            ) {
                FilledIconButton(
                    onClick = if (isRtl) onNextChapter else onPreviousChapter,
                    enabled = if (isRtl) hasNextChapter else hasPreviousChapter,
                    colors = buttonColors,
                    modifier = Modifier.testTag(
                        if (isRtl) "reader-scrubber-next-chapter" else "reader-scrubber-prev-chapter",
                    ),
                ) {
                    Icon(
                        Icons.Rounded.SkipPrevious,
                        contentDescription = if (isRtl) strings.readerNextChapter else strings.readerPreviousChapter,
                    )
                }
            }
            NavigatorPageButton(
                isLeft = true,
                isRtl = isRtl,
                enabled = if (isRtl) canNextPage else canPreviousPage,
                colors = buttonColors,
                onClick = if (isRtl) onNextPage else onPreviousPage,
            )

            if (totalPages > 1) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(24.dp))
                        .background(background)
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                            RoundedCornerShape(24.dp),
                        )
                        .padding(horizontal = 16.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StablePageLabel(
                        currentPage,
                        totalPages,
                        Modifier.testTag("reader-current-page"),
                        onClick = { showPageJump = true },
                    )
                    CompositionLocalProvider(
                        LocalLayoutDirection provides if (isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
                    ) {
                        Box(
                            Modifier
                                .weight(1f)
                                .testTag(if (isRtl) "reader-scrubber-slider-rtl" else "reader-scrubber-slider-ltr"),
                        ) {
                            Slider(
                                value = currentPage.toFloat(),
                                onValueChange = {
                                    onPageSelected((it.toInt() - 1).coerceIn(0, totalPages - 1))
                                },
                                valueRange = 1f..totalPages.toFloat(),
                                steps = (totalPages - 2).coerceAtLeast(0),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .semantics {
                                        // The raw float value means nothing to a screen reader.
                                        contentDescription = strings.text(UiText.ReaderPageSlider)
                                        stateDescription = strings.text(
                                            UiText.ReaderPagePosition,
                                            currentPage,
                                            totalPages,
                                        )
                                    }
                                    .testTag("reader-scrubber-slider"),
                            )
                        }
                    }
                    StablePageLabel(
                        totalPages,
                        totalPages,
                        Modifier.testTag("reader-total-pages"),
                    )
                }
            } else {
                Spacer(Modifier.weight(1f))
                Text(
                    text = if (totalPages == 0) "0 / 0" else "1 / 1",
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.weight(1f))
            }

            NavigatorPageButton(
                isLeft = false,
                isRtl = isRtl,
                enabled = if (isRtl) canPreviousPage else canNextPage,
                colors = buttonColors,
                onClick = if (isRtl) onPreviousPage else onNextPage,
            )
            ReaderShortcutTooltip(
                label = if (isRtl) strings.readerPreviousChapter else strings.readerNextChapter,
                action = if (isRtl) ReaderShortcutAction.PREVIOUS_CHAPTER else ReaderShortcutAction.NEXT_CHAPTER,
            ) {
                FilledIconButton(
                    onClick = if (isRtl) onPreviousChapter else onNextChapter,
                    enabled = if (isRtl) hasPreviousChapter else hasNextChapter,
                    colors = buttonColors,
                    modifier = Modifier.testTag(
                        if (isRtl) "reader-scrubber-prev-chapter" else "reader-scrubber-next-chapter",
                    ),
                ) {
                    Icon(
                        Icons.Rounded.SkipNext,
                        contentDescription = if (isRtl) strings.readerPreviousChapter else strings.readerNextChapter,
                    )
                }
            }
        }
    }
    if (showPageJump && totalPages > 1) {
        ReaderPageJumpDialog(
            currentPage = currentPage,
            totalPages = totalPages,
            onDismiss = { showPageJump = false },
            onJump = { pageIndex ->
                showPageJump = false
                onPageSelected(pageIndex)
            },
        )
    }
}

@Composable
private fun NavigatorPageButton(
    isLeft: Boolean,
    isRtl: Boolean,
    enabled: Boolean,
    colors: IconButtonColors,
    onClick: () -> Unit,
) {
    val strings = LocalStrings.current
    val isNext = if (isLeft) isRtl else !isRtl
    val label = strings.text(
        if (isNext) UiText.ReaderShortcutNextPage else UiText.ReaderShortcutPreviousPage,
    )
    ReaderShortcutTooltip(
        label = label,
        action = if (isLeft) ReaderShortcutAction.PAGE_LEFT else ReaderShortcutAction.PAGE_RIGHT,
    ) {
        FilledIconButton(
            onClick = onClick,
            enabled = enabled,
            colors = colors,
            modifier = Modifier.testTag(if (isNext) "reader-next-page" else "reader-prev-page"),
        ) {
            Icon(
                imageVector = if (isLeft) {
                    Icons.AutoMirrored.Rounded.KeyboardArrowLeft
                } else {
                    Icons.AutoMirrored.Rounded.KeyboardArrowRight
                },
                contentDescription = label,
            )
        }
    }
}

@Composable
private fun StablePageLabel(
    value: Int,
    totalPages: Int,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    Box(
        modifier = Modifier.width(((totalPages.toString().length * 9) + 12).dp),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Text(
            text = value.toString(),
            modifier = modifier.then(
                if (onClick != null) {
                    Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(role = Role.Button, onClick = onClick)
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                } else {
                    Modifier
                },
            ),
            style = MaterialTheme.typography.labelLarge,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReaderPageJumpDialog(
    currentPage: Int,
    totalPages: Int,
    onDismiss: () -> Unit,
    onJump: (Int) -> Unit,
) {
    val strings = LocalStrings.current
    var input by remember(currentPage) { mutableStateOf(currentPage.toString()) }
    val focusRequester = remember { FocusRequester() }
    val parsedPage = input.toIntOrNull()?.takeIf { it in 1..totalPages }
    val presets = remember(totalPages) {
        listOf(
            1,
            (totalPages * 0.25f).toInt().coerceIn(1, totalPages),
            (totalPages * 0.5f).toInt().coerceIn(1, totalPages),
            (totalPages * 0.75f).toInt().coerceIn(1, totalPages),
            totalPages,
        ).distinct()
    }

    LaunchedEffect(Unit) { runCatching { focusRequester.requestFocus() } }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.testTag("reader-page-jump-dialog"),
        title = {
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
        },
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
                        .onPreviewKeyEvent { event ->
                            if (event.type == KeyEventType.KeyDown &&
                                (event.key == Key.Enter || event.key == Key.NumPadEnter) &&
                                parsedPage != null
                            ) {
                                onJump(parsedPage - 1)
                                true
                            } else {
                                false
                            }
                        }
                        .testTag("reader-page-jump-input"),
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    presets.forEach { page ->
                        val selected = page == currentPage
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (selected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            border = BorderStroke(
                                1.dp,
                                if (selected) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                                },
                            ),
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { onJump(page - 1) }
                                .testTag("reader-page-jump-preset-$page"),
                        ) {
                            Text(
                                text = page.toString(),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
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
