package mihon.desktop.ui.palette

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.ViewSidebar
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CollectionsBookmark
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import mihon.desktop.i18n.LocalStrings
import mihon.desktop.i18n.UiText
import mihon.desktop.i18n.text
import mihon.desktop.ui.common.MangaCover
import mihon.desktop.ui.motion.MotionTokens
import mihon.desktop.ui.motion.motionTween

@Composable
internal fun PaletteKeycap(text: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@Composable
internal fun PaletteHeader(row: PaletteRow.Header) {
    val strings = LocalStrings.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 4.dp)
            .testTag("palette-${row.key}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = row.title,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold,
        )
        when {
            row.loading -> Text(
                strings.text(UiText.PaletteSearching),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            row.error != null -> Text(
                row.error,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun PaletteEntryRow(item: PaletteItem, isSelected: Boolean, onHover: () -> Unit, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val background by animateColorAsState(
        targetValue = if (isSelected) {
            colors.primaryContainer.copy(alpha = 0.85f)
        } else {
            colors.primaryContainer.copy(alpha = 0f)
        },
        animationSpec = motionTween(MotionTokens.SHORT),
        label = "palette-row-bg",
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(color = background, shape = RoundedCornerShape(10.dp))
            .onPointerEvent(PointerEventType.Move) { if (!isSelected) onHover() }
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .testTag("palette-item-${item.key}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(if (isSelected) 18.dp else 0.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(if (isSelected) colors.primary else Color.Transparent),
        )

        PaletteItemLeading(item = item, isSelected = isSelected)

        PaletteItemText(item, isSelected)

        if (isSelected) {
            PaletteKeycap("↵")
        }
    }
}

@Composable
private fun RowScope.PaletteItemText(item: PaletteItem, isSelected: Boolean) {
    val colors = MaterialTheme.colorScheme
    Column(modifier = Modifier.weight(1f)) {
        Text(
            text = item.title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (isSelected) colors.onPrimaryContainer else colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }

    item.subtitle?.let {
        Text(
            text = it,
            style = MaterialTheme.typography.bodySmall,
            color = if (isSelected) colors.onPrimaryContainer.copy(alpha = 0.8f) else colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PaletteItemLeading(item: PaletteItem, isSelected: Boolean) {
    val colors = MaterialTheme.colorScheme
    when (val target = item.target) {
        is PaletteTarget.Manga -> {
            if (!item.thumbnailUrl.isNullOrBlank()) {
                MangaCover(
                    thumbnailUrl = item.thumbnailUrl,
                    mangaId = target.mangaId,
                    modifier = Modifier
                        .size(width = 26.dp, height = 36.dp)
                        .clip(RoundedCornerShape(6.dp)),
                )
            } else {
                PaletteIconBadge(Icons.AutoMirrored.Rounded.MenuBook, isSelected)
            }
        }
        is PaletteTarget.SourceManga -> {
            if (!item.thumbnailUrl.isNullOrBlank()) {
                MangaCover(
                    thumbnailUrl = item.thumbnailUrl,
                    mangaId = 0L,
                    modifier = Modifier
                        .size(width = 26.dp, height = 36.dp)
                        .clip(RoundedCornerShape(6.dp)),
                )
            } else {
                PaletteIconBadge(Icons.Rounded.AutoAwesome, isSelected)
            }
        }
        is PaletteTarget.Settings -> PaletteIconBadge(Icons.Rounded.Settings, isSelected)
        is PaletteTarget.Command -> PaletteIconBadge(commandIcon(target.command), isSelected)
    }
}

@Composable
private fun PaletteIconBadge(icon: ImageVector, isSelected: Boolean) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (isSelected) colors.surface.copy(alpha = 0.65f) else colors.surfaceContainerHigh,
        modifier = Modifier.size(28.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = if (isSelected) colors.primary else colors.onSurfaceVariant,
            )
        }
    }
}

private fun commandIcon(command: PaletteCommand): ImageVector = when (command) {
    PaletteCommand.OpenLibrary -> Icons.Rounded.CollectionsBookmark
    PaletteCommand.OpenUpdates -> Icons.Rounded.NewReleases
    PaletteCommand.OpenHistory -> Icons.Rounded.History
    PaletteCommand.OpenBrowse -> Icons.Rounded.Explore
    PaletteCommand.OpenDownloads -> Icons.Rounded.Download
    PaletteCommand.OpenStats -> Icons.Rounded.BarChart
    PaletteCommand.OpenUpcoming -> Icons.Rounded.CalendarMonth
    PaletteCommand.UpdateLibrary -> Icons.Rounded.Refresh
    PaletteCommand.OpenRandomManga -> Icons.Rounded.Shuffle
    PaletteCommand.ToggleIncognito -> Icons.Rounded.VisibilityOff
    PaletteCommand.CycleThemeMode -> Icons.Rounded.DarkMode
    PaletteCommand.ShowShortcuts -> Icons.Rounded.Keyboard
    PaletteCommand.ToggleNavigationRail -> Icons.AutoMirrored.Rounded.ViewSidebar
}
