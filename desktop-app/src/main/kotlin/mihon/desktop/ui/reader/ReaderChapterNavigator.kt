package mihon.desktop.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonColors
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import mihon.desktop.i18n.LocalStrings
import mihon.desktop.i18n.UiText
import mihon.desktop.i18n.text
import mihon.desktop.reader.input.ReaderShortcutAction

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
