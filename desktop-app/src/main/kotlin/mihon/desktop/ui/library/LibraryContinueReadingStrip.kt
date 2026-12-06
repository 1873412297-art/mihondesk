package mihon.desktop.ui.library

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import mihon.desktop.i18n.LocalStrings
import mihon.desktop.i18n.UiText
import mihon.desktop.i18n.chapterCountLabel
import mihon.desktop.i18n.text
import mihon.desktop.library.model.LibraryManga
import mihon.desktop.ui.common.DesktopTooltipBox
import mihon.desktop.ui.common.MangaCover
import mihon.desktop.ui.common.coverHeaders
import mihon.desktop.ui.motion.LocalReducedMotion
import mihon.desktop.ui.motion.MotionTokens
import mihon.desktop.ui.motion.hoverLift
import mihon.desktop.ui.motion.motionTween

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
    var collapsed by rememberSaveable { mutableStateOf(false) }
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

@Composable
private fun QuickResumeCard(
    manga: LibraryManga,
    cardWidth: Dp,
    compactHeight: Boolean,
    sourceBaseUrl: String?,
    onOpenDetails: () -> Unit,
    onContinueReading: () -> Unit,
) {
    val strings = LocalStrings.current
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val colors = MaterialTheme.colorScheme
    val containerColor by animateColorAsState(
        targetValue = if (hovered) colors.surfaceContainerHigh else colors.surfaceContainerLow,
        animationSpec = motionTween(MotionTokens.SHORT),
        label = "resume-card-bg",
    )
    val borderColor by animateColorAsState(
        targetValue = if (hovered) colors.primary.copy(alpha = 0.5f) else colors.outlineVariant.copy(alpha = 0.42f),
        animationSpec = motionTween(MotionTokens.SHORT),
        label = "resume-card-border",
    )
    val resumeBtnContainer by animateColorAsState(
        targetValue = if (hovered) colors.primary else colors.primaryContainer,
        animationSpec = motionTween(MotionTokens.SHORT),
        label = "resume-btn-bg",
    )
    val resumeBtnContent by animateColorAsState(
        targetValue = if (hovered) colors.onPrimary else colors.onPrimaryContainer,
        animationSpec = motionTween(MotionTokens.SHORT),
        label = "resume-btn-fg",
    )
    val headers = remember(sourceBaseUrl, manga.thumbnailUrl) {
        coverHeaders(sourceBaseUrl, manga.thumbnailUrl)
    }

    val coverWidth = if (compactHeight) 68.dp else 80.dp
    val coverHeight = if (compactHeight) 96.dp else 114.dp
    val innerPadding = if (compactHeight) 12.dp else 14.dp
    val cardHeight = coverHeight + innerPadding * 2

    Surface(
        modifier = Modifier
            .width(cardWidth)
            .height(cardHeight)
            .hoverable(interaction)
            .hoverLift(interaction, hoverScale = 1.012f, hoverElevationY = (-3).dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable(role = Role.Button, onClick = onOpenDetails)
            .testTag("library-resume-card-${manga.id}"),
        shape = RoundedCornerShape(18.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        tonalElevation = if (hovered) 2.dp else 1.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.35f)),
            ) {
                MangaCover(
                    thumbnailUrl = manga.thumbnailUrl,
                    mangaId = manga.id,
                    contentDescription = manga.title,
                    modifier = Modifier.size(width = coverWidth, height = coverHeight),
                    headers = headers,
                )
            }

            Column(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = manga.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!manga.author.isNullOrBlank()) {
                        Text(
                            text = manga.author.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val readCount = (manga.chapterCount - manga.unreadCount).coerceAtLeast(0L)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (manga.unreadCount > 0) {
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = colors.primaryContainer.copy(alpha = 0.72f),
                                    contentColor = colors.onPrimaryContainer,
                                ) {
                                    Text(
                                        text = strings.libraryUnreadCount(manga.unreadCount.toInt()),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    )
                                }
                            } else {
                                Text(
                                    text = strings.chapterCountLabel(manga.chapterCount),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (manga.chapterCount > 0L) {
                                Text(
                                    text = "$readCount/${manga.chapterCount}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }
                        if (manga.chapterCount > 0L) {
                            val fraction = (readCount.toFloat() / manga.chapterCount.toFloat()).coerceIn(0f, 1f)
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(colors.surfaceVariant.copy(alpha = 0.75f)),
                            ) {
                                if (fraction > 0f) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(fraction)
                                            .fillMaxHeight()
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(colors.primary),
                                    )
                                }
                            }
                        }
                    }

                    DesktopTooltipBox(text = strings.text(UiText.ContextResumeReading)) {
                        FilledIconButton(
                            onClick = onContinueReading,
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = resumeBtnContainer,
                                contentColor = resumeBtnContent,
                            ),
                            modifier = Modifier.size(40.dp).testTag("library-quick-resume-${manga.id}"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = strings.text(UiText.ContextResumeReading),
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
