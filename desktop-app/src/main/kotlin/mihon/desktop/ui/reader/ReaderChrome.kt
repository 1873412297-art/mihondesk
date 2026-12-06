package mihon.desktop.ui.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import mihon.desktop.i18n.LocalStrings
import mihon.desktop.i18n.UiText
import mihon.desktop.i18n.text
import mihon.desktop.reader.DesktopReaderSettings
import mihon.desktop.reader.ReaderBackgroundColor
import mihon.desktop.reader.ReaderColorFilter
import mihon.desktop.reader.input.ReaderShortcutAction
import mihon.desktop.ui.motion.LocalReducedMotion
import mihon.desktop.ui.motion.MotionTokens
import mihon.desktop.ui.shortcut.shortcutLabel
import mihon.reader.model.ReadingMode
import mihon.reader.model.ScaleMode
import mihon.reader.session.ReaderState

@Composable
@OptIn(ExperimentalComposeUiApi::class)
internal fun ReaderChrome(
    state: ReaderState,
    title: String,
    chapterTitle: String,
    settings: DesktopReaderSettings,
    visible: Boolean,
    canRetry: Boolean,
    debugEnabled: Boolean,
    onBack: () -> Unit,
    onMode: (ReadingMode) -> Unit,
    onScale: (ScaleMode) -> Unit,
    onCoverOffset: (Boolean) -> Unit,
    onZoom: (Float) -> Unit,
    onRetry: () -> Unit,
    onFullscreen: () -> Unit,
    onOpenSettings: () -> Unit,
    onColorFilter: (ReaderColorFilter) -> Unit = {},
    onBackgroundColor: (ReaderBackgroundColor) -> Unit = {},
    onCropBorders: (Boolean) -> Unit = {},
    onCropBordersWebtoon: (Boolean) -> Unit = {},
    onPageSelected: (Int) -> Unit = {},
    onPreviousPage: () -> Unit = {},
    onNextPage: () -> Unit = {},
    onPreviousChapter: () -> Unit = {},
    onNextChapter: () -> Unit = {},
    hasPreviousChapter: Boolean = false,
    hasNextChapter: Boolean = false,
    bookmarked: Boolean = false,
    onToggleBookmark: () -> Unit = {},
    onOpenPageActions: () -> Unit = {},
    onOpenShortcuts: () -> Unit = {},
    chapterCatalog: List<ReaderChapterTransitionChapter> = emptyList(),
    currentChapterId: Long? = null,
    onChapterSelected: (Long) -> Unit = {},
    onOpenMangaDetails: (() -> Unit)? = null,
    onControlsHovered: (Boolean) -> Unit = {},
    showChapterDrawer: Boolean? = null,
    onShowChapterDrawerChange: ((Boolean) -> Unit)? = null,
    autoScrolling: Boolean = false,
    onToggleAutoPlay: () -> Unit = {},
    onAutoScrollSpeedChange: (Int) -> Unit = {},
    onAutoPageIntervalChange: (Int) -> Unit = {},
) {
    val strings = LocalStrings.current
    val reducedMotion = LocalReducedMotion.current
    var localChapterDrawerOpen by remember { mutableStateOf(false) }
    val isChapterDrawerOpen = showChapterDrawer ?: localChapterDrawerOpen
    val setChapterDrawerOpen: (Boolean) -> Unit = { open ->
        localChapterDrawerOpen = open
        onShowChapterDrawerChange?.invoke(open)
    }
    var overflowExpanded by remember { mutableStateOf(false) }
    val controlsHover = Modifier
        .onPointerEvent(PointerEventType.Enter) { onControlsHovered(true) }
        .onPointerEvent(PointerEventType.Exit) { onControlsHovered(false) }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .testTag("reader-chrome")
            .semantics {
                readerChromeVisible = visible
                readerBookmarked = bookmarked
            },
    ) {
        val topEnter = if (reducedMotion) {
            EnterTransition.None
        } else {
            slideInVertically(tween(READER_BARS_SLIDE_MILLIS, easing = MotionTokens.EmphasizedDecelerate)) { -it } +
                fadeIn(tween(READER_BARS_FADE_MILLIS, easing = MotionTokens.EmphasizedDecelerate))
        }
        val topExit = if (reducedMotion) {
            ExitTransition.None
        } else {
            slideOutVertically(tween(READER_BARS_SLIDE_MILLIS, easing = MotionTokens.EmphasizedAccelerate)) { -it } +
                fadeOut(tween(READER_BARS_FADE_MILLIS, easing = MotionTokens.EmphasizedAccelerate))
        }
        AnimatedVisibility(
            visible = visible,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            enter = topEnter,
            exit = topExit,
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(controlsHover)
                    .testTag("reader-top-bar"),
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                contentColor = MaterialTheme.colorScheme.onSurface,
                tonalElevation = 3.dp,
                shadowElevation = 10.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.42f)),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("reader-back")) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = strings.mangaDetailBack,
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            title,
                            modifier = Modifier.testTag("reader-title"),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            chapterTitle,
                            modifier = Modifier
                                .then(
                                    if (chapterCatalog.isNotEmpty()) {
                                        Modifier.clickable { setChapterDrawerOpen(true) }
                                    } else {
                                        Modifier
                                    },
                                )
                                .testTag("reader-chapter"),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (onOpenMangaDetails != null) {
                        TextButton(
                            onClick = onOpenMangaDetails,
                            modifier = Modifier.testTag("reader-manga-details"),
                        ) {
                            Text(strings.readerMangaDetails)
                        }
                    }
                    if (chapterCatalog.isNotEmpty()) {
                        IconButton(
                            onClick = { setChapterDrawerOpen(true) },
                            modifier = Modifier.testTag("reader-chapter-list-button"),
                        ) {
                            Icon(
                                Icons.AutoMirrored.Rounded.FormatListBulleted,
                                contentDescription = strings.readerChapterList,
                            )
                        }
                    }
                    val bookmarkLabel = if (bookmarked) strings.removeBookmark else strings.bookmarkChapter
                    ReaderShortcutTooltip(
                        label = bookmarkLabel,
                        action = ReaderShortcutAction.TOGGLE_BOOKMARK,
                    ) {
                        IconButton(
                            onClick = onToggleBookmark,
                            modifier = Modifier.testTag("reader-bookmark-toggle"),
                        ) {
                            Icon(
                                imageVector = if (bookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                                contentDescription = bookmarkLabel,
                            )
                        }
                    }
                    Box {
                        IconButton(
                            onClick = { overflowExpanded = true },
                            modifier = Modifier.testTag("reader-overflow"),
                        ) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = strings.text(UiText.MoreReaderActions))
                        }
                        DropdownMenu(
                            expanded = overflowExpanded,
                            onDismissRequest = { overflowExpanded = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text(strings.text(UiText.PageActions)) },
                                onClick = {
                                    overflowExpanded = false
                                    onOpenPageActions()
                                },
                                modifier = Modifier.testTag("reader-page-actions"),
                            )
                            DropdownMenuItem(
                                text = { Text(strings.readerShortcutsHelp) },
                                onClick = {
                                    overflowExpanded = false
                                    onOpenShortcuts()
                                },
                                leadingIcon = { Icon(Icons.Rounded.Keyboard, contentDescription = null) },
                                modifier = Modifier.testTag("reader-shortcuts-btn"),
                            )
                            if (state.mode.isDualPage) {
                                DropdownMenuItem(
                                    text = { Text(strings.readerCoverOffsetToggle(state.coverOffset)) },
                                    onClick = {
                                        overflowExpanded = false
                                        onCoverOffset(!state.coverOffset)
                                    },
                                    modifier = Modifier.testTag("reader-cover-toggle"),
                                )
                            }
                            if (canRetry) {
                                DropdownMenuItem(
                                    text = { Text(strings.downloadsRetry) },
                                    onClick = {
                                        overflowExpanded = false
                                        onRetry()
                                    },
                                    modifier = Modifier.testTag("reader-retry"),
                                )
                            }
                            if (debugEnabled) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            "Core ${state.cacheMetrics.residentBytes / MIB} MiB · " +
                                                "pinned ${state.cacheMetrics.pinnedBytes / MIB} MiB",
                                        )
                                    },
                                    onClick = { overflowExpanded = false },
                                    modifier = Modifier.testTag("reader-cache-diagnostic"),
                                )
                            }
                        }
                    }
                }
            }
        }
        val bottomEnter = if (reducedMotion) {
            EnterTransition.None
        } else {
            slideInVertically(tween(READER_BARS_SLIDE_MILLIS, easing = MotionTokens.EmphasizedDecelerate)) { it } +
                fadeIn(tween(READER_BARS_FADE_MILLIS, easing = MotionTokens.EmphasizedDecelerate))
        }
        val bottomExit = if (reducedMotion) {
            ExitTransition.None
        } else {
            slideOutVertically(tween(READER_BARS_SLIDE_MILLIS, easing = MotionTokens.EmphasizedAccelerate)) { it } +
                fadeOut(tween(READER_BARS_FADE_MILLIS, easing = MotionTokens.EmphasizedAccelerate))
        }
        AnimatedVisibility(
            visible = visible,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            enter = bottomEnter,
            exit = bottomExit,
        ) {
            Surface(
                modifier = Modifier
                    .widthIn(max = 960.dp)
                    .fillMaxWidth()
                    .then(controlsHover)
                    .testTag("reader-bottom-bar"),
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                contentColor = MaterialTheme.colorScheme.onSurface,
                tonalElevation = 3.dp,
                shadowElevation = 12.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.42f)),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    ReaderChapterNavigator(
                        currentPage = if (state.pages.isEmpty()) 0 else state.selectedIndex + 1,
                        totalPages = state.pages.size,
                        isRtl = state.mode.isRightToLeft,
                        onPageSelected = onPageSelected,
                        onPreviousPage = onPreviousPage,
                        onNextPage = onNextPage,
                        onPreviousChapter = onPreviousChapter,
                        onNextChapter = onNextChapter,
                        hasPreviousChapter = hasPreviousChapter,
                        hasNextChapter = hasNextChapter,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ReadingModeMenu(state.mode, onMode)
                        ScaleModeMenu(state.scaleMode, onScale)
                        ReaderAutoPlayControls(
                            mode = state.mode,
                            autoScrolling = autoScrolling,
                            autoScrollSpeed = settings.autoScrollSpeed,
                            autoPageIntervalSeconds = settings.autoPageIntervalSeconds,
                            onToggleAutoPlay = onToggleAutoPlay,
                            onSpeedChange = onAutoScrollSpeedChange,
                            onIntervalChange = onAutoPageIntervalChange,
                        )
                        val isWebtoon = state.mode == ReadingMode.WEBTOON
                        val cropActive = if (isWebtoon) settings.cropBordersWebtoon else settings.cropBorders
                        TextButton(
                            onClick = {
                                if (isWebtoon) {
                                    onCropBordersWebtoon(!settings.cropBordersWebtoon)
                                } else {
                                    onCropBorders(!settings.cropBorders)
                                }
                            },
                            modifier = Modifier.testTag("reader-crop-toggle"),
                        ) {
                            Text(strings.readerCropToggle(cropActive))
                        }
                        ReaderZoomAndWindowActions(
                            zoom = state.zoom,
                            onZoom = onZoom,
                            onFullscreen = onFullscreen,
                            onOpenSettings = onOpenSettings,
                        )
                    }
                }
            }
        }
        ReaderChapterDrawer(
            isOpen = isChapterDrawerOpen,
            onDismissRequest = { setChapterDrawerOpen(false) },
            title = title,
            chapters = chapterCatalog,
            currentChapterId = currentChapterId,
            onSelectChapter = {
                setChapterDrawerOpen(false)
                onChapterSelected(it)
            },
        )
    }
}
