package mihon.desktop.ui.reader

import androidx.compose.animation.animateColorAsState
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Badge
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import mihon.desktop.i18n.LocalStrings
import mihon.desktop.i18n.UiText
import mihon.desktop.i18n.text
import mihon.desktop.ui.motion.MotionTokens
import mihon.desktop.ui.motion.motionTween

@Composable
internal fun DrawerChapterItem(
    chapter: ReaderChapterTransitionChapter,
    isCurrent: Boolean,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val colors = MaterialTheme.colorScheme
    val itemBg by animateColorAsState(
        targetValue = drawerItemBackground(colors, isCurrent, hovered),
        animationSpec = motionTween(MotionTokens.SHORT),
        label = "drawer-item-bg",
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(itemBg, RoundedCornerShape(10.dp))
            .hoverable(interaction)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 11.dp)
            .testTag("reader-drawer-item-${chapter.id ?: chapter.title}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(if (isCurrent) 20.dp else 0.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(if (isCurrent) colors.primary else Color.Transparent),
        )
        if (isCurrent) {
            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = colors.primary,
            )
        }

        DrawerChapterText(chapter, isCurrent)
        DrawerChapterTrailing(chapter, isCurrent)
    }
}

@Composable
private fun RowScope.DrawerChapterText(chapter: ReaderChapterTransitionChapter, isCurrent: Boolean) {
    val colors = MaterialTheme.colorScheme
    Column(modifier = Modifier.weight(1f)) {
        Text(
            text = chapter.title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
            color = when {
                isCurrent -> colors.onPrimaryContainer
                chapter.read -> colors.onSurface.copy(alpha = 0.45f)
                else -> colors.onSurface
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (!chapter.scanlator.isNullOrBlank()) {
            Text(
                text = chapter.scanlator,
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant.copy(alpha = 0.75f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun DrawerChapterTrailing(chapter: ReaderChapterTransitionChapter, isCurrent: Boolean) {
    val strings = LocalStrings.current
    val colors = MaterialTheme.colorScheme
    if (chapter.downloaded) {
        Icon(
            imageVector = Icons.Rounded.CheckCircle,
            contentDescription = strings.text(UiText.Downloaded),
            modifier = Modifier.size(16.dp),
            tint = colors.primary,
        )
    }
    if (isCurrent) {
        Badge(
            containerColor = colors.primary,
            contentColor = colors.onPrimary,
        ) {
            Text(
                text = strings.readerCurrentChapter,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
            )
        }
    }
}

private fun drawerItemBackground(colors: ColorScheme, isCurrent: Boolean, hovered: Boolean): Color = when {
    isCurrent -> colors.primaryContainer.copy(alpha = 0.72f)
    hovered -> colors.surfaceContainerHigh
    else -> colors.surfaceContainerHigh.copy(alpha = 0f)
}
