package mihon.desktop.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import mihon.desktop.library.model.LibraryManga

/**
 * Drop shadow for comfortable/compact library cards. A resting card relies on its border and
 * tonal fill; only the hovered card gets a shadow. A resting 1-2 dp shadow on every visible card
 * cost a Skia shadow pass per card per frame (30+ cards during page fades and cover fade-ins).
 */
internal fun libraryCardShadowElevation(hovered: Boolean): Dp = if (hovered) 6.dp else 0.dp

internal fun compactCardBorderColor(colors: ColorScheme, isSelected: Boolean, hovered: Boolean): Color = when {
    isSelected -> colors.primary
    hovered -> colors.primary.copy(alpha = 0.5f)
    else -> colors.outlineVariant.copy(alpha = 0.25f)
}

/** Title gradient, unread/downloaded badges and the selection checkbox drawn over a compact card's cover. */
@Composable
internal fun BoxScope.CompactCardOverlays(
    manga: LibraryManga,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    showUnreadBadge: Boolean,
    showDownloadedBadge: Boolean,
    onClick: () -> Unit,
) {
    CompactCardTitle(manga)
    if (showUnreadBadge && manga.unreadCount > 0) {
        Surface(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(6.dp),
            color = MaterialTheme.colorScheme.primary,
            shape = CircleShape,
        ) {
            Text(
                text = manga.unreadCount.toString(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onPrimary,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
    }
    if (showDownloadedBadge && manga.downloadedCount > 0) {
        DownloadedBadge(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(6.dp)
                .testTag("library-item-downloaded-${manga.id}"),
        )
    }
    if (isSelectionMode) {
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(6.dp)
                .background(Color(0x88000000), shape = CircleShape),
        ) {
            Checkbox(
                checked = isSelected,
                onCheckedChange = { onClick() },
                modifier = Modifier.testTag("item-select-${manga.id}"),
            )
        }
    }
}

@Composable
private fun BoxScope.CompactCardTitle(manga: LibraryManga) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .align(Alignment.BottomCenter)
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color.Transparent,
                        Color(0x88000000),
                        Color(0xD9000000),
                    ),
                ),
            )
            .padding(horizontal = 10.dp, vertical = 10.dp),
    ) {
        Text(
            text = manga.title,
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
