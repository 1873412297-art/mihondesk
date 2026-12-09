package mihon.desktop.ui.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Badge
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import mihon.desktop.i18n.LocalStrings
import mihon.desktop.i18n.UiText
import mihon.desktop.i18n.text
import mihon.desktop.ui.common.trackTextInputFocus
import mihon.desktop.ui.motion.LocalReducedMotion
import mihon.desktop.ui.motion.MotionTokens
import mihon.desktop.ui.motion.motionTween

/**
 * Floating studio chapter drawer for in-reader chapter browsing, search, and navigation.
 */
@Composable
fun ReaderChapterDrawer(
    isOpen: Boolean,
    onDismissRequest: () -> Unit,
    title: String,
    chapters: List<ReaderChapterTransitionChapter>,
    currentChapterId: Long?,
    onSelectChapter: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = LocalStrings.current
    val reducedMotion = LocalReducedMotion.current
    val coroutineScope = rememberCoroutineScope()
    var searchQuery by remember { mutableStateOf("") }
    var isAscending by remember { mutableStateOf(false) }

    val filteredChapters = remember(chapters, searchQuery, isAscending) {
        val list = if (searchQuery.isBlank()) {
            chapters
        } else {
            chapters.filter { chapter ->
                chapter.title.contains(searchQuery, ignoreCase = true) ||
                    (chapter.scanlator?.contains(searchQuery, ignoreCase = true) == true) ||
                    (chapter.chapterNumber != null && chapter.chapterNumber.toString().contains(searchQuery))
            }
        }
        if (isAscending) {
            list.sortedBy { it.chapterNumber ?: 0.0 }
        } else {
            list.sortedByDescending { it.chapterNumber ?: 0.0 }
        }
    }

    val listState = rememberLazyListState()
    val currentFilteredIndex = remember(filteredChapters, currentChapterId) {
        if (currentChapterId == null) -1 else filteredChapters.indexOfFirst { it.id == currentChapterId }
    }

    LaunchedEffect(isOpen, currentChapterId) {
        if (isOpen && currentFilteredIndex >= 0) {
            listState.scrollToItem((currentFilteredIndex - 2).coerceAtLeast(0))
        }
    }

    AnimatedVisibility(
        visible = isOpen,
        modifier = modifier.fillMaxSize(),
        enter = if (reducedMotion) {
            EnterTransition.None
        } else {
            fadeIn(tween(MotionTokens.MEDIUM, easing = MotionTokens.EmphasizedDecelerate))
        },
        exit = if (reducedMotion) {
            ExitTransition.None
        } else {
            fadeOut(tween(MotionTokens.SHORT, easing = MotionTokens.EmphasizedAccelerate))
        },
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.45f))
                .clickable(onClick = onDismissRequest)
                .testTag("reader-chapter-drawer-overlay"),
        ) {
            Surface(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .fillMaxHeight()
                    .padding(12.dp)
                    .width(360.dp)
                    .animateEnterExit(
                        enter = if (reducedMotion) {
                            EnterTransition.None
                        } else {
                            slideInHorizontally(
                                tween(MotionTokens.MEDIUM, easing = MotionTokens.EmphasizedDecelerate),
                            ) { -it }
                        },
                        exit = if (reducedMotion) {
                            ExitTransition.None
                        } else {
                            slideOutHorizontally(
                                tween(MotionTokens.SHORT, easing = MotionTokens.EmphasizedAccelerate),
                            ) { -it }
                        },
                    )
                    .clickable(enabled = false, onClick = {})
                    .testTag("reader-chapter-drawer-content"),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                tonalElevation = 4.dp,
                shadowElevation = 16.dp,
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    // Header
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("reader-drawer-title"),
                            )
                            Text(
                                text = "${chapters.size} ${strings.readerChapterList.lowercase()}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (currentFilteredIndex >= 0) {
                            IconButton(
                                onClick = {
                                    coroutineScope.launch {
                                        listState.animateScrollToItem((currentFilteredIndex - 2).coerceAtLeast(0))
                                    }
                                },
                                modifier = Modifier.testTag("reader-drawer-jump-current"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MyLocation,
                                    contentDescription = strings.readerCurrentChapter,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                        IconButton(
                            onClick = { isAscending = !isAscending },
                            modifier = Modifier.testTag("reader-drawer-sort"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Sort,
                                contentDescription = strings.text(UiText.SortOrder),
                                tint = if (isAscending) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                        IconButton(
                            onClick = onDismissRequest,
                            modifier = Modifier.testTag("reader-drawer-close"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = strings.dialogClose,
                            )
                        }
                    }

                    // Search box
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                            .trackTextInputFocus()
                            .testTag("reader-drawer-search"),
                        placeholder = {
                            Text(strings.readerChapterDrawerSearch, style = MaterialTheme.typography.bodyMedium)
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = strings.text(UiText.ClearSearch),
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.2f),
                        ),
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(top = 6.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                    )

                    // Chapters list
                    if (filteredChapters.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(32.dp)
                                .testTag("reader-drawer-empty"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = strings.readerChapterDrawerNoResults,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.outline,
                            )
                        }
                    } else {
                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("reader-drawer-list"),
                        ) {
                            items(filteredChapters, key = { it.id ?: it.title }) { chapter ->
                                val isCurrent = chapter.id != null && chapter.id == currentChapterId
                                DrawerChapterItem(
                                    chapter = chapter,
                                    isCurrent = isCurrent,
                                    onClick = {
                                        chapter.id?.let {
                                            onSelectChapter(it)
                                            onDismissRequest()
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DrawerChapterItem(
    chapter: ReaderChapterTransitionChapter,
    isCurrent: Boolean,
    onClick: () -> Unit,
) {
    val strings = LocalStrings.current
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val colors = MaterialTheme.colorScheme
    val itemBg by animateColorAsState(
        targetValue = when {
            isCurrent -> colors.primaryContainer.copy(alpha = 0.72f)
            hovered -> colors.surfaceContainerHigh
            else -> colors.surfaceContainerHigh.copy(alpha = 0f)
        },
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
}
