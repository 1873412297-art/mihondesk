package mihon.desktop.ui.library

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import mihon.desktop.i18n.DesktopStrings
import mihon.desktop.i18n.LocalStrings
import mihon.desktop.i18n.UiText
import mihon.desktop.i18n.chapterCountLabel
import mihon.desktop.i18n.text
import mihon.desktop.library.model.LibraryManga
import mihon.desktop.ui.common.LocalSpacing
import mihon.desktop.ui.common.MangaCover
import mihon.desktop.ui.common.coverHeaders
import mihon.desktop.ui.motion.MotionTokens
import mihon.desktop.ui.motion.motionTween

@Composable
internal fun ListMangaItem(
    manga: LibraryManga,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    showUnreadBadge: Boolean,
    showDownloadedBadge: Boolean,
    sourceBaseUrl: String? = null,
    onClick: () -> Unit,
) {
    val strings = LocalStrings.current
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val colors = MaterialTheme.colorScheme
    val containerColor by animateColorAsState(
        targetValue = listItemContainerColor(colors, isSelected, hovered),
        animationSpec = motionTween(MotionTokens.SHORT),
        label = "list-item-bg",
    )
    val borderColor by animateColorAsState(
        targetValue = listItemBorderColor(colors, isSelected, hovered),
        animationSpec = motionTween(MotionTokens.SHORT),
        label = "list-item-border",
    )

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("library-item-${manga.id}")
            .hoverable(interaction)
            .clip(RoundedCornerShape(12.dp))
            .clickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onClick,
            )
            .librarySelectionSemantics(isSelectionMode, isSelected, strings),
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        border = BorderStroke(if (isSelected) 1.5.dp else 1.dp, borderColor),
        tonalElevation = if (isSelected) 3.dp else 1.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(LocalSpacing.current.listRowPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (isSelectionMode) {
                Checkbox(
                    checked = isSelected,
                    onCheckedChange = { onClick() },
                    modifier = Modifier.testTag("item-select-${manga.id}"),
                )
            }

            val itemCoverHeaders = remember(sourceBaseUrl, manga.thumbnailUrl) {
                coverHeaders(sourceBaseUrl, manga.thumbnailUrl)
            }
            MangaCover(
                thumbnailUrl = manga.thumbnailUrl,
                mangaId = manga.id,
                contentDescription = manga.title,
                modifier = Modifier
                    .width(LocalSpacing.current.listCoverHeight * (55f / 78f))
                    .height(LocalSpacing.current.listCoverHeight)
                    .clip(RoundedCornerShape(6.dp)),
                headers = itemCoverHeaders,
            )

            ListMangaTexts(manga, strings)
            ListMangaBadges(manga, strings, showUnreadBadge, showDownloadedBadge)
        }
    }
}

private fun listItemContainerColor(colors: ColorScheme, isSelected: Boolean, hovered: Boolean): Color = when {
    isSelected -> colors.primaryContainer.copy(alpha = 0.45f)
    hovered -> colors.surfaceContainerHigh
    else -> colors.surfaceContainerLow
}

private fun listItemBorderColor(colors: ColorScheme, isSelected: Boolean, hovered: Boolean): Color = when {
    isSelected -> colors.primary.copy(alpha = 0.7f)
    hovered -> colors.outlineVariant.copy(alpha = 0.7f)
    else -> colors.outlineVariant.copy(alpha = 0.3f)
}

@Composable
private fun RowScope.ListMangaTexts(manga: LibraryManga, strings: DesktopStrings) {
    val colors = MaterialTheme.colorScheme
    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = manga.title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = manga.author?.takeIf { it.isNotBlank() } ?: strings.text(UiText.SourceFallback, manga.sourceId),
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
        Text(
            text = strings.chapterCountLabel(manga.chapterCount),
            style = MaterialTheme.typography.labelSmall,
            color = colors.outline,
        )
        ReadProgressBar(manga)
    }
}

@Composable
private fun ReadProgressBar(manga: LibraryManga) {
    val colors = MaterialTheme.colorScheme
    val readCount = (manga.chapterCount - manga.unreadCount).coerceAtLeast(0L)
    if (manga.chapterCount <= 0L || readCount <= 0L) return
    val fraction = (readCount.toFloat() / manga.chapterCount.toFloat()).coerceIn(0f, 1f)
    Box(
        modifier = Modifier
            .fillMaxWidth(0.45f)
            .height(3.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(colors.surfaceVariant.copy(alpha = 0.7f)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction)
                .fillMaxHeight()
                .clip(RoundedCornerShape(999.dp))
                .background(colors.primary),
        )
    }
}

@Composable
private fun ListMangaBadges(
    manga: LibraryManga,
    strings: DesktopStrings,
    showUnreadBadge: Boolean,
    showDownloadedBadge: Boolean,
) {
    if (showUnreadBadge && manga.unreadCount > 0) {
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            shape = RoundedCornerShape(12.dp),
        ) {
            Text(
                text = strings.libraryUnreadCount(manga.unreadCount.toInt()),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }
    if (showDownloadedBadge && manga.downloadedCount > 0) {
        Icon(
            imageVector = Icons.Rounded.Download,
            contentDescription = strings.text(UiText.LibraryBadgeDownloaded),
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp).testTag("library-item-downloaded-${manga.id}"),
        )
    }
}
