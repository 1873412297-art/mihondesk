package mihon.desktop.ui.stats

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import mihon.desktop.i18n.LocalStrings
import mihon.desktop.navigation.DesktopDestination
import mihon.desktop.stats.DesktopStatsData
import mihon.desktop.ui.motion.MotionTokens
import mihon.desktop.ui.motion.motionTween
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

@Composable
private fun StudioStatCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        tonalElevation = 1.dp,
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

@Composable
private fun OverviewCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    StudioStatCard(modifier = modifier) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = accentColor.copy(alpha = 0.14f),
            modifier = Modifier.size(36.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ChapterCompletionCard(
    readChapterCount: Int,
    totalChapterCount: Int,
    readPercentage: Float,
    chaptersLabel: String,
    percentageLabel: String,
    modifier: Modifier = Modifier,
) {
    val targetFraction = (readPercentage / 100f).coerceIn(0f, 1f)
    val animatedFraction by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = motionTween(MotionTokens.LONG, easing = MotionTokens.EmphasizedDecelerate),
        label = "stats-completion-ring",
    )
    val primary = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.surfaceVariant

    StudioStatCard(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(modifier = Modifier.size(56.dp), contentAlignment = Alignment.Center) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val strokeWidth = 6.dp.toPx()
                    val diameter = size.minDimension - strokeWidth
                    val topLeft = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f)
                    val arcSize = Size(diameter, diameter)
                    drawArc(
                        color = track,
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                    )
                    if (animatedFraction > 0f) {
                        drawArc(
                            color = primary,
                            startAngle = -90f,
                            sweepAngle = 360f * animatedFraction,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                        )
                    }
                }
                Text(
                    text = "${readPercentage.toInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = primary,
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "$readChapterCount / $totalChapterCount",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = chaptersLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        LinearProgressIndicator(
            progress = { animatedFraction },
            modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(999.dp)),
        )
        Text(
            text = String.format(
                Locale.US,
                "%.1f%% %s",
                readPercentage,
                percentageLabel,
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.outline,
        )
    }
}

@Composable
private fun SegmentedDistributionBar(
    segments: List<Pair<Int, Color>>,
    modifier: Modifier = Modifier,
) {
    val trackColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
    val fillProgress by animateFloatAsState(
        targetValue = 1f,
        animationSpec = motionTween(MotionTokens.LONG, easing = MotionTokens.EmphasizedDecelerate),
        label = "stats-segments",
    )
    Canvas(modifier = modifier.clip(RoundedCornerShape(999.dp))) {
        val total = segments.sumOf { it.first.coerceAtLeast(0) }
        if (total <= 0) {
            drawRoundRect(
                color = trackColor,
                cornerRadius = CornerRadius(size.height / 2f, size.height / 2f),
            )
            return@Canvas
        }
        val activeSegments = segments.filter { it.first > 0 }
        val gapPx = if (activeSegments.size > 1) 3.dp.toPx() else 0f
        val totalGap = gapPx * (activeSegments.size - 1)
        val usableWidth = (size.width - totalGap).coerceAtLeast(0f)
        var x = 0f
        val radius = CornerRadius(size.height / 2f, size.height / 2f)
        activeSegments.forEach { (count, color) ->
            val segWidth = usableWidth * (count.toFloat() / total.toFloat()) * fillProgress
            if (segWidth > 0f) {
                drawRoundRect(
                    color = color,
                    topLeft = Offset(x, 0f),
                    size = Size(segWidth, size.height),
                    cornerRadius = radius,
                )
                x += segWidth + gapPx
            }
        }
    }
}

@Composable
private fun StatRow(
    label: String,
    count: Int,
    dotColor: Color? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (dotColor != null) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(dotColor),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Text(
            text = "$count",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun CategoryStatRow(name: String, count: Int, maxCount: Int) {
    val fraction = (count.toFloat() / maxCount.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        StatRow(name, count)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
        ) {
            if (fraction > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(999.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.78f)),
                )
            }
        }
    }
}

@Composable
private fun GenreBarItem(rank: Int, genre: String, count: Int, percentage: Float) {
    val animatedProgress by animateFloatAsState(
        targetValue = (percentage / 100f).coerceIn(0f, 1f),
        animationSpec = motionTween(MotionTokens.LONG, easing = MotionTokens.EmphasizedDecelerate),
        label = "genre-bar-$rank",
    )
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                ) {
                    Text(
                        text = "#$rank",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                Text(
                    text = genre,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
            }
            Text(
                text = "$count (${String.format(Locale.US, "%.1f%%", percentage)})",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline,
            )
        }
        LinearProgressIndicator(
            progress = { animatedProgress },
            modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(999.dp)),
        )
    }
}
