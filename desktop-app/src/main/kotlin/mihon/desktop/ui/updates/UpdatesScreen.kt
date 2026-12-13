package mihon.desktop.ui.updates

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import mihon.desktop.i18n.UiText
import mihon.desktop.i18n.locale
import mihon.desktop.i18n.text
import mihon.desktop.ui.common.MangaCover
import mihon.desktop.ui.common.PageHeader
import mihon.desktop.ui.common.onSecondaryClick
import mihon.desktop.updates.LibraryUpdateResult
import mihon.desktop.updates.UpdatedChapterItem
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

const val UPDATES_SCREEN_TEST_TAG = "updates_screen"
const val UPDATES_CHECK_NOW_BUTTON_TEST_TAG = "updates_check_now"
const val UPDATES_OPEN_UPCOMING_BUTTON_TEST_TAG = "updates_open_upcoming"
const val UPDATES_ITEM_TEST_TAG_PREFIX = "updates_item_"
const val UPDATES_MARK_READ_TEST_TAG_PREFIX = "updates_mark_read_"
const val UPDATES_DOWNLOAD_TEST_TAG_PREFIX = "updates_download_"

@Composable
fun UpdatesScreen(
    updatedChapters: List<UpdatedChapterItem>,
    isUpdating: Boolean,
    lastResult: LibraryUpdateResult?,
    onCheckForUpdates: () -> Unit,
    onReadChapter: (chapterId: Long) -> Unit,
    onOpenUpcoming: () -> Unit = {},
    modifier: Modifier = Modifier,
    runState: mihon.desktop.library.update.LibraryUpdateRunState? = null,
    progress: mihon.desktop.library.update.LibraryUpdateProgress? = null,
    sourceNameFor: ((Long) -> String)? = null,
    onCancelUpdate: () -> Unit = {},
    onMarkChapterRead: (mangaId: Long, chapterId: Long) -> Unit = { _, _ -> },
    onDownloadChapter: (mangaId: Long, chapterId: Long) -> Unit = { _, _ -> },
) {
    val strings = mihon.desktop.i18n.LocalStrings.current
    val zone = remember { ZoneId.systemDefault() }
    val today = remember { LocalDate.now(zone) }
    val groups = remember(updatedChapters, zone, today) { groupUpdatesByDay(updatedChapters, zone, today) }
    val dateFormatter = remember(strings) {
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(strings.locale)
    }
    val timeFormatter = remember(strings) {
        DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(strings.locale)
    }
    val dateTimeFormatter = remember(strings) {
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(strings.locale)
    }
    val resolveSourceName = sourceNameFor ?: { id -> strings.text(UiText.SourceNumberFallback, id) }
    Column(
        modifier = modifier
            .fillMaxSize()
            // The shell already pads every page; a second inset pushed this page off the others' grid.
            .testTag(UPDATES_SCREEN_TEST_TAG),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text(
                    text = strings.updatesTitle,
                    modifier = Modifier.testTag("page-header-title"),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                )
                val subtitle = when {
                    isUpdating -> strings.updatesChecking
                    lastResult != null -> {
                        if (lastResult.newChaptersFound > 0) {
                            strings.updatesResultSummary(
                                lastResult.mangaWithNewChapters,
                                lastResult.newChaptersFound,
                            )
                        } else {
                            null
                        }
                    }
                    else -> null
                }
                // "Up to date" is said once, by the empty state under the header.
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalButton(
                    onClick = onOpenUpcoming,
                    modifier = Modifier.testTag(UPDATES_OPEN_UPCOMING_BUTTON_TEST_TAG),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CalendarMonth,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(strings.updatesUpcomingButton)
                }

                Button(
                    onClick = if (isUpdating) onCancelUpdate else onCheckForUpdates,
                    modifier = Modifier.testTag(UPDATES_CHECK_NOW_BUTTON_TEST_TAG),
                ) {
                    if (isUpdating) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.dp,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(strings.updatesCancelUpdate)
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(strings.updatesCheckButton)
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        if (isUpdating && progress != null) {
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        listOfNotNull(
                            "${progress.currentIndex}/${progress.totalManga}",
                            progress.currentSourceId?.let(resolveSourceName),
                            progress.currentMangaTitle,
                        ).joinToString(" · "),
                        modifier = Modifier.testTag("library-update-progress"),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    LinearProgressIndicator(
                        progress = {
                            (progress.currentIndex.toFloat() / progress.totalManga.coerceAtLeast(1).toFloat())
                                .coerceIn(0f, 1f)
                        },
                        modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(999.dp)),
                    )
                }
            }
        }
        if (!isUpdating && runState != null) {
            val notice = when (runState.status) {
                mihon.desktop.library.update.LibraryUpdateStatus.FAILED -> {
                    val retry = runState.retryAfterEpochMillis.takeIf { it > System.currentTimeMillis() }
                        ?.let { Instant.ofEpochMilli(it).atZone(zone).format(dateTimeFormatter) }
                    listOfNotNull(
                        strings.updatesFailedNotice,
                        retry?.let { strings.updatesRetryAfter(it) },
                    ).joinToString("\n")
                }
                mihon.desktop.library.update.LibraryUpdateStatus.CANCELLED ->
                    strings.updatesCancelledNotice
                else -> null
            }
            notice?.let {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = MaterialTheme.shapes.extraSmall,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp).testTag("library-update-recovery"),
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text(it, style = MaterialTheme.typography.bodyMedium)
                        if (runState.status == mihon.desktop.library.update.LibraryUpdateStatus.FAILED) {
                            mihon.desktop.ui.common.FailureExplanation(
                                mihon.desktop.download.classifyDownloadFailure(runState.error),
                            )
                            mihon.desktop.ui.common.ErrorDetails(runState.error, "library-update-error")
                        }
                    }
                }
            }
        }

        if (updatedChapters.isEmpty()) {
            // Quiet, roughly centered: no big icon, no void with a tiny line in the corner.
            androidx.compose.foundation.layout.Box(
                modifier = Modifier.fillMaxSize().padding(bottom = 120.dp),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    modifier = Modifier.testTag("updates-empty-state"),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = strings.text(UiText.UpdatesUpToDate),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (!isUpdating) {
                        androidx.compose.material3.TextButton(
                            onClick = onCheckForUpdates,
                            modifier = Modifier.testTag("updates-empty-check"),
                        ) {
                            Text(strings.updatesCheckButton)
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                groups.forEach { group ->
                    item(key = "header-${group.kind}", contentType = { "header" }) {
                        val header = when (group.kind) {
                            UpdatesGroupKind.Today -> strings.text(UiText.UpdatesGroupToday)
                            UpdatesGroupKind.Yesterday -> strings.text(UiText.UpdatesGroupYesterday)
                            UpdatesGroupKind.ThisWeek -> strings.text(UiText.UpdatesGroupThisWeek)
                            UpdatesGroupKind.Earlier -> strings.text(UiText.UpdatesGroupEarlier)
                        }
                        Text(
                            text = header,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("updates-group-${group.kind.name.lowercase()}"),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    items(group.entries, key = { it.latest.chapterId }, contentType = { "update" }) { entry ->
                        val item = entry.latest
                        UpdateRow(
                            item = item,
                            chapterCount = entry.chapters.size,
                            timeFormatter = timeFormatter,
                            zone = zone,
                            onReadChapter = { onReadChapter(item.chapterId) },
                            onMarkRead = { onMarkChapterRead(item.mangaId, item.chapterId) },
                            onDownload = { onDownloadChapter(item.mangaId, item.chapterId) },
                        )
                    }
                }
            }
        }
    }
}
