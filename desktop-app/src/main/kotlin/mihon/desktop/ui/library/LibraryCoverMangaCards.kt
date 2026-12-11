package mihon.desktop.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import mihon.desktop.i18n.LocalStrings
import mihon.desktop.i18n.UiText
import mihon.desktop.i18n.text
import mihon.desktop.library.model.LibraryManga
import mihon.desktop.ui.common.MangaCover
import mihon.desktop.ui.common.coverHeaders
import mihon.desktop.ui.motion.liftingClickable

@Composable
internal fun CoverOnlyMangaCard(
    manga: LibraryManga,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    showUnreadBadge: Boolean,
    showDownloadedBadge: Boolean,
    sourceBaseUrl: String? = null,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(0.68f)
            .testTag("library-item-${manga.id}")
            .liftingClickable(onClick = onClick)
            .librarySelectionSemantics(isSelectionMode, isSelected, LocalStrings.current),
        shape = RoundedCornerShape(8.dp),
        tonalElevation = if (isSelected) 6.dp else 1.dp,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            val itemCoverHeaders = remember(sourceBaseUrl, manga.thumbnailUrl) {
                coverHeaders(sourceBaseUrl, manga.thumbnailUrl)
            }
            MangaCover(
                thumbnailUrl = manga.thumbnailUrl,
                mangaId = manga.id,
                contentDescription = manga.title,
                modifier = Modifier.fillMaxSize(),
                headers = itemCoverHeaders,
            )

            // Top-right unread badge
            if (showUnreadBadge && manga.unreadCount > 0) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp),
                    color = MaterialTheme.colorScheme.primary,
                    shape = CircleShape,
                ) {
                    Text(
                        text = manga.unreadCount.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimary,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                }
            }

            // Selection Checkbox
            if (showDownloadedBadge && manga.downloadedCount > 0) {
                DownloadedBadge(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(4.dp)
                        .testTag("library-item-downloaded-${manga.id}"),
                )
            }

            if (isSelectionMode) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(4.dp)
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
    }
}

/**
 * Downloaded indicator shared by the library cards. Relies on [LibraryManga.downloadedCount],
 * which the repository derives from registered chapter assets - no disk scanning here.
 */

@Composable
internal fun DownloadedBadge(modifier: Modifier = Modifier) {
    val strings = LocalStrings.current
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
        contentColor = MaterialTheme.colorScheme.primary,
        shape = CircleShape,
    ) {
        Icon(
            imageVector = Icons.Rounded.Download,
            contentDescription = strings.text(UiText.LibraryBadgeDownloaded),
            modifier = Modifier.padding(4.dp).size(14.dp),
        )
    }
}

// 4. List Item: Full horizontal row
