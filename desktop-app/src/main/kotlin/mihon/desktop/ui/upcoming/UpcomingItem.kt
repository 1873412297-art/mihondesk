package mihon.desktop.ui.upcoming

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import mihon.desktop.i18n.LocalStrings
import mihon.desktop.i18n.UiText
import mihon.desktop.i18n.locale
import mihon.desktop.i18n.text
import mihon.desktop.ui.common.MangaCover
import mihon.desktop.ui.motion.MotionTokens
import mihon.desktop.ui.motion.motionTween
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

const val UPCOMING_ITEM_TEST_TAG_PREFIX = "upcoming_item_"

@Composable
fun UpcomingItem(
    entry: UpcomingChapterEntry,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = LocalStrings.current
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val colors = MaterialTheme.colorScheme
    val bg by animateColorAsState(
        targetValue = if (hovered) colors.surfaceContainerHigh else colors.surfaceContainerLow,
        animationSpec = motionTween(MotionTokens.SHORT),
        label = "upcoming-item-bg",
    )
    val border by animateColorAsState(
        targetValue = if (hovered) colors.primary.copy(alpha = 0.35f) else colors.outlineVariant.copy(alpha = 0.4f),
        animationSpec = motionTween(MotionTokens.SHORT),
        label = "upcoming-item-border",
    )
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .hoverable(interaction)
            .clip(RoundedCornerShape(14.dp))
            .clickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                onClick = onClick,
            )
            .testTag(UPCOMING_ITEM_TEST_TAG_PREFIX + entry.chapterId),
        shape = RoundedCornerShape(14.dp),
        color = bg,
        border = BorderStroke(1.dp, border),
        tonalElevation = if (hovered) 2.dp else 1.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MangaCover(
                thumbnailUrl = entry.mangaThumbnailUrl,
                mangaId = entry.mangaId,
                contentDescription = entry.mangaTitle,
                modifier = Modifier
                    .size(width = 48.dp, height = 68.dp)
                    .clip(RoundedCornerShape(8.dp)),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = entry.mangaTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = entry.chapterName,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = formatUpcomingDate(entry.dateUpload, locale = strings.locale),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline,
                    )
                    Text(
                        text = "•",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline,
                    )
                    Text(
                        text =
                        entry.sourceName?.takeIf { it.isNotBlank() }
                            ?: strings.text(UiText.SourceFallback, entry.sourceId),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

internal fun formatUpcomingDate(
    dateUpload: Long,
    zoneId: ZoneId = ZoneId.systemDefault(),
    locale: Locale = Locale.getDefault(),
): String = Instant.ofEpochMilli(dateUpload)
    .atZone(zoneId)
    .format(
        DateTimeFormatter.ofPattern(
            if (locale.language ==
                "zh"
            ) {
                "yyyy年M月d日 HH:mm"
            } else {
                "MMM d, yyyy HH:mm"
            },
            locale,
        ),
    )

internal fun formatUpcomingDayHeading(
    date: LocalDate,
    locale: Locale = Locale.getDefault(),
): String = date.format(
    DateTimeFormatter.ofPattern(
        if (locale.language ==
            "zh"
        ) {
            "yyyy年M月d日 EEEE"
        } else {
            "EEEE, MMM d, yyyy"
        },
        locale,
    ),
)
