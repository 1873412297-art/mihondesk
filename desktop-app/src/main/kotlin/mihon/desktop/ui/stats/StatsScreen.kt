package mihon.desktop.ui.stats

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import mihon.desktop.i18n.LocalStrings
import mihon.desktop.navigation.DesktopDestination
import mihon.desktop.stats.DesktopStatsData
import java.util.Locale

const val STATS_SCREEN_TEST_TAG = "stats-screen"

@Composable
fun StatsScreen(
    data: DesktopStatsData,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenHistory: (() -> Unit)? = null,
) {
    val strings = LocalStrings.current
    val colors = MaterialTheme.colorScheme

    if (data.isLoading) {
        Box(
            modifier = modifier.fillMaxSize().testTag(STATS_SCREEN_TEST_TAG),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator()
        }
        return
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .testTag(STATS_SCREEN_TEST_TAG),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        // Header with title and refresh button
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = strings.statsTitle,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (onOpenHistory != null) {
                    FilledTonalButton(
                        onClick = onOpenHistory,
                        modifier = Modifier.testTag("stats-open-history"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.History,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(strings.destinationLabel(DesktopDestination.History))
                    }
                }
                Button(
                    onClick = onRefresh,
                    modifier = Modifier.testTag("stats-refresh-button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(strings.statsRefresh)
                }
            }
        }

        // 1. Overview Section
        Text(
            text = strings.statsOverview,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            OverviewCard(
                title = data.overview.libraryMangaCount.toString(),
                subtitle = strings.statsTotalManga,
                icon = Icons.AutoMirrored.Rounded.MenuBook,
                accentColor = colors.primary,
                modifier = Modifier.weight(1f),
            )
            OverviewCard(
                title = data.overview.formattedReadDuration,
                subtitle = strings.statsReadDuration,
                icon = Icons.Rounded.Schedule,
                accentColor = colors.secondary,
                modifier = Modifier.weight(1f),
            )
            OverviewCard(
                title = data.overview.completedMangaCount.toString(),
                subtitle = strings.statsCompletedManga,
                icon = Icons.Rounded.CheckCircle,
                accentColor = colors.tertiary,
                modifier = Modifier.weight(1f),
            )
            ChapterCompletionCard(
                readChapterCount = data.overview.readChapterCount,
                totalChapterCount = data.overview.totalChapterCount,
                readPercentage = data.overview.readPercentage,
                chaptersLabel = strings.statsChapters,
                percentageLabel = strings.statsReadPercentage,
                modifier = Modifier.weight(1.35f),
            )
        }

        // 2. Reading Status & Progress
        val statusPalette = listOf(
            colors.primary,
            colors.tertiary,
            colors.secondary,
            colors.error,
            colors.outline,
        )
        val progressPalette = listOf(
            colors.tertiary,
            colors.primary,
            colors.outlineVariant,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            StudioStatCard(modifier = Modifier.weight(1f)) {
                Text(
                    text = strings.statsStatuses,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                val statusItems = listOf(
                    Triple(strings.statsStatusOngoing, data.statuses.ongoingCount, statusPalette[0]),
                    Triple(strings.statsStatusCompleted, data.statuses.completedCount, statusPalette[1]),
                    Triple(strings.statsStatusHiatus, data.statuses.onHiatusCount, statusPalette[2]),
                    Triple(strings.statsStatusCancelled, data.statuses.cancelledCount, statusPalette[3]),
                    Triple(strings.statsStatusUnknown, data.statuses.unknownCount, statusPalette[4]),
                )
                SegmentedDistributionBar(
                    segments = statusItems.map { it.second to it.third },
                    modifier = Modifier.fillMaxWidth().height(10.dp),
                )
                statusItems.forEach { (label, count, dotColor) ->
                    StatRow(label = label, count = count, dotColor = dotColor)
                }
            }

            StudioStatCard(modifier = Modifier.weight(1f)) {
                Text(
                    text = strings.statsReadingProgress,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                val progressItems = listOf(
                    Triple(strings.statsProgressFinished, data.progress.finishedCount, progressPalette[0]),
                    Triple(strings.statsProgressInProgress, data.progress.inProgressCount, progressPalette[1]),
                    Triple(strings.statsProgressUnread, data.progress.unreadCount, progressPalette[2]),
                )
                SegmentedDistributionBar(
                    segments = progressItems.map { it.second to it.third },
                    modifier = Modifier.fillMaxWidth().height(10.dp),
                )
                StatRow(strings.statsProgressUnread, data.progress.unreadCount, dotColor = progressPalette[2])
                StatRow(strings.statsProgressInProgress, data.progress.inProgressCount, dotColor = progressPalette[1])
                StatRow(strings.statsProgressFinished, data.progress.finishedCount, dotColor = progressPalette[0])
            }
        }

        // 3. Top Genres Preference
        StudioStatCard(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = strings.statsTopGenres,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            if (data.topGenres.isEmpty()) {
                Text(
                    text = strings.statsNoGenres,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.outline,
                )
            } else {
                data.topGenres.forEachIndexed { index, item ->
                    GenreBarItem(index + 1, item.genre, item.count, item.percentage)
                }
            }
        }

        // 4. Categories & Tracking
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            StudioStatCard(modifier = Modifier.weight(1f)) {
                Text(
                    text = strings.statsCategories,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                if (data.categories.isEmpty()) {
                    Text(
                        text = strings.statsNoCategories,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.outline,
                    )
                } else {
                    val maxCat = data.categories.maxOfOrNull { it.mangaCount }?.coerceAtLeast(1) ?: 1
                    data.categories.forEach { cat ->
                        CategoryStatRow(cat.categoryName, cat.mangaCount, maxCat)
                    }
                }
            }

            StudioStatCard(modifier = Modifier.weight(1f)) {
                Text(
                    text = strings.statsTrackers,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                StatRow(strings.statsTrackedTitles, data.tracking.trackedMangaCount)
                val scoreText = if (data.tracking.meanScore > 0.0) {
                    String.format(Locale.US, "%.1f ★", data.tracking.meanScore)
                } else {
                    "-"
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = strings.statsMeanScore,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                    ) {
                        Text(
                            text = scoreText,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
                        )
                    }
                }
                StatRow(strings.statsActiveTrackers, data.tracking.trackerCount)
            }
        }
    }
}
