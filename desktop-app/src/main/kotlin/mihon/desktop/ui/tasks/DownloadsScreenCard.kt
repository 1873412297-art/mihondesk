package mihon.desktop.ui.tasks

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import mihon.desktop.download.DesktopDownload
import mihon.desktop.download.DownloadStatus
import mihon.desktop.ui.common.onSecondaryClick
import mihon.desktop.ui.motion.MotionTokens
import mihon.desktop.ui.motion.motionTween

@Composable
internal fun DownloadCard(
    download: DesktopDownload,
    progressOf: (Long) -> DownloadProgressInfo,
    isRunning: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onRead: () -> Unit,
) {
    var showContextMenu by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val colors = MaterialTheme.colorScheme
    val containerColor by animateColorAsState(
        targetValue = if (hovered) colors.surfaceContainer else colors.surfaceContainerLow,
        animationSpec = motionTween(MotionTokens.SHORT),
        label = "download-card-bg",
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            download.status == DownloadStatus.ERROR -> colors.error.copy(alpha = 0.55f)
            hovered -> colors.primary.copy(alpha = 0.35f)
            else -> colors.outlineVariant.copy(alpha = 0.4f)
        },
        animationSpec = motionTween(MotionTokens.SHORT),
        label = "download-card-border",
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .onSecondaryClick { showContextMenu = true },
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .hoverable(interaction)
                .testTag(DOWNLOAD_ITEM_TEST_TAG_PREFIX + download.chapterId),
            shape = RoundedCornerShape(14.dp),
            color = containerColor,
            border = BorderStroke(1.dp, borderColor),
            tonalElevation = if (hovered) 2.dp else 1.dp,
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                DownloadCardHeader(
                    download = download,
                    isRunning = isRunning,
                    canMoveUp = canMoveUp,
                    canMoveDown = canMoveDown,
                    progressOf = progressOf,
                    onMoveUp = onMoveUp,
                    onMoveDown = onMoveDown,
                )
                DownloadCardProgressSection(
                    download = download,
                    isRunning = isRunning,
                    progressOf = progressOf,
                )
                DownloadCardFooter(
                    download = download,
                    progressOf = progressOf,
                    onRead = onRead,
                    onResume = onResume,
                    onPause = onPause,
                    onRetry = onRetry,
                    onCancel = onCancel,
                )
            }
        }
        if (showContextMenu) {
            DownloadCardContextMenu(
                download = download,
                canMoveUp = canMoveUp,
                canMoveDown = canMoveDown,
                onDismiss = { showContextMenu = false },
                onRead = onRead,
                onResume = onResume,
                onPause = onPause,
                onMoveUp = onMoveUp,
                onMoveDown = onMoveDown,
                onRetry = onRetry,
                onCancel = onCancel,
            )
        }
    }
}
