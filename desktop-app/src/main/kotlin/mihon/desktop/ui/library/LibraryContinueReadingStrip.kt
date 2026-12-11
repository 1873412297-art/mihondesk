package mihon.desktop.ui.library

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import mihon.desktop.i18n.LocalStrings
import mihon.desktop.i18n.UiText
import mihon.desktop.i18n.text
import mihon.desktop.library.model.LibraryManga
import mihon.desktop.ui.motion.LocalReducedMotion

private const val QUICK_RESUME_LIMIT = 12

@Composable
internal fun LibraryContinueReadingStrip(
    items: List<LibraryManga>,
    sourceBaseUrlFor: (Long) -> String?,
    onOpenDetails: (Long) -> Unit,
    onContinueReading: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val recent = remember(items) {
        items.filter { it.lastRead > 0L }.sortedByDescending { it.lastRead }.take(QUICK_RESUME_LIMIT)
    }
    if (recent.isEmpty()) return

    val strings = LocalStrings.current
    val reducedMotion = LocalReducedMotion.current
    var collapsed by rememberContinueReadingCollapsed()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val canScrollPrev by remember { derivedStateOf { listState.canScrollBackward } }
    val canScrollNext by remember { derivedStateOf { listState.canScrollForward } }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 2.dp)
            .testTag("library-resume-strip"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.PlayCircle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = strings.text(UiText.ContextResumeReading),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ) {
                Text(
                    text = recent.size.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp),
                )
            }
            Spacer(modifier = Modifier.weight(1f))
            if (!collapsed && (canScrollPrev || canScrollNext)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.8f),
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .clickable(enabled = canScrollPrev, role = Role.Button) {
                                val target = (listState.firstVisibleItemIndex - 1).coerceAtLeast(0)
                                scope.launch {
                                    if (reducedMotion) {
                                        listState.scrollToItem(target)
                                    } else {
                                        listState.animateScrollToItem(target)
                                    }
                                }
                            }
                            .testTag("library-resume-scroll-prev"),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.ChevronLeft,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                                    alpha = if (canScrollPrev) 1f else 0.35f,
                                ),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.8f),
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .clickable(enabled = canScrollNext, role = Role.Button) {
                                val target = (listState.firstVisibleItemIndex + 1).coerceAtMost(recent.lastIndex)
                                scope.launch {
                                    if (reducedMotion) {
                                        listState.scrollToItem(target)
                                    } else {
                                        listState.animateScrollToItem(target)
                                    }
                                }
                            }
                            .testTag("library-resume-scroll-next"),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                                    alpha = if (canScrollNext) 1f else 0.35f,
                                ),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.7f),
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(role = Role.Button) { collapsed = !collapsed }
                    .testTag("library-resume-strip-toggle"),
            ) {
                Icon(
                    imageVector = if (collapsed) Icons.Rounded.KeyboardArrowDown else Icons.Rounded.KeyboardArrowUp,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp).size(16.dp),
                )
            }
        }

        AnimatedVisibility(
            visible = !collapsed,
            enter = if (reducedMotion) {
                androidx.compose.animation.EnterTransition.None
            } else {
                expandVertically() + fadeIn()
            },
            exit = if (reducedMotion) {
                androidx.compose.animation.ExitTransition.None
            } else {
                shrinkVertically() + fadeOut()
            },
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val spacing = 14.dp
                val compactHeight = maxWidth < 900.dp
                val targetCols = when {
                    maxWidth >= 1440.dp -> 4
                    maxWidth >= 1020.dp -> 3
                    maxWidth >= 660.dp -> 2
                    else -> 1
                }
                val hasOverflow = recent.size > targetCols
                val cardWidth = if (hasOverflow) {
                    val peek = if (targetCols == 1) 28.dp else 44.dp
                    ((maxWidth - spacing * targetCols - peek) / targetCols).coerceIn(280.dp, 440.dp)
                } else {
                    val effectiveCols = recent.size.coerceIn(1, targetCols)
                    val maxAllowed = when (effectiveCols) {
                        1 -> 520.dp
                        2 -> 500.dp
                        else -> 460.dp
                    }
                    ((maxWidth - spacing * (effectiveCols - 1)) / effectiveCols).coerceIn(280.dp, maxAllowed)
                }

                LazyRow(
                    state = listState,
                    horizontalArrangement = Arrangement.spacedBy(spacing),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    items(recent, key = { "resume-${it.id}" }) { manga ->
                        QuickResumeCard(
                            manga = manga,
                            cardWidth = cardWidth,
                            compactHeight = compactHeight,
                            sourceBaseUrl = sourceBaseUrlFor(manga.sourceId),
                            onOpenDetails = { onOpenDetails(manga.id) },
                            onContinueReading = { onContinueReading(manga.id) },
                        )
                    }
                }
            }
        }
    }
}
