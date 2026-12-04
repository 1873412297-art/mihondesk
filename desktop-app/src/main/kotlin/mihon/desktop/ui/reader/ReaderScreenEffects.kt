package mihon.desktop.ui.reader

import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.focusRequester
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import mihon.desktop.logging.DesktopLogger
import mihon.reader.model.PageId
import mihon.reader.model.ReaderPan
import mihon.reader.model.ReadingMode
import mihon.reader.session.ReaderAction
import mihon.reader.session.ReaderLoadState
import mihon.reader.session.ReaderState

data class PredecodedPageFrame(
    val lease: AutoCloseable,
    val size: PageSize? = null,
) : AutoCloseable {
    override fun close() = lease.close()
}

/** Composition effects for one open reader screen; state lives on the receiver. */
@Composable
internal fun ReaderScreenState.ReaderScreenEffects(
    state: ReaderState,
    initialTransitionDirection: ReaderChapterTransitionDirection?,
    foreground: Boolean,
    chapterBookmarked: Boolean,
    predecodePageFrame: (suspend (PageId, Boolean) -> PredecodedPageFrame?)? = null,
) {
    ReaderLifecycleEffects(state, foreground)
    ReaderChapterEffects(state, initialTransitionDirection, chapterBookmarked, predecodePageFrame)
    ReaderSettingsEffect()
    ReaderHudEffects(state)
    ReaderAutoPlayEffect(state)
}

@Composable
private fun ReaderScreenState.ReaderAutoPlayEffect(state: ReaderState) {
    val ready = state.loadState is ReaderLoadState.Ready
    val pagedActive = autoScrolling && ready && !settings.mode.isContinuousForAutoScroll() && !hasInteractiveOverlay
    LaunchedEffect(
        pagedActive,
        settings.mode,
        settings.autoPageIntervalSeconds,
        state.chapterId,
        state.selectedIndex,
    ) {
        if (!pagedActive) return@LaunchedEffect
        delay(mihon.desktop.reader.AutoPageTurnPolicy.intervalMillis(settings.autoPageIntervalSeconds))
        if (state.selectedIndex >= state.pages.lastIndex && !state.hasNextChapter && !hasNextChapter) {
            autoScrolling = false
            autoScrollHudTick++
        } else {
            dispatchCore(ReaderAction.Next)
        }
    }
}

/** Reader settings and the chapter bookmark touch the database; read them off the UI thread. */
@Composable
private fun ReaderScreenState.ReaderSettingsEffect() {
    LaunchedEffect(settingsStore, readerSettingsOverride, this) {
        val store = settingsStore ?: return@LaunchedEffect
        settings = withContext(Dispatchers.IO) { store.loadEffective(readerSettingsOverride) }
    }
}

@Composable
private fun ReaderScreenState.ReaderLifecycleEffects(state: ReaderState, foreground: Boolean) {
    LaunchedEffect(chromeHideRequests) {
        chromeHideRequests.collectLatest {
            delay(CHROME_HIDE_DELAY_MILLIS)
            overlayVisibility = reduceReaderOverlayVisibility(overlayVisibility, ReaderOverlayEvent.IdleTimeout)
        }
    }
    val overlayOpen = hasInteractiveOverlay
    var wasOverlayOpen by remember { mutableStateOf(overlayOpen) }
    LaunchedEffect(overlayOpen) {
        if (wasOverlayOpen && !overlayOpen) {
            overlayVisibility = reduceReaderOverlayVisibility(overlayVisibility, ReaderOverlayEvent.PointerMoved)
            chromeHideRequests.tryEmit(Unit)
        }
        wasOverlayOpen = overlayOpen
    }
    LaunchedEffect(session, foreground) {
        session.dispatch(ReaderAction.SetForeground(foreground))
    }
    // Keep the display awake while the reader is open and the window is not minimized
    // (mirrors Android's keepScreenOn). No-op off Windows; restored on dispose.
    DisposableEffect(screenAwake, settings.keepScreenOn, foreground) {
        if (settings.keepScreenOn && foreground) screenAwake.acquireDisplay()
        onDispose {
            if (settings.keepScreenOn && foreground) screenAwake.releaseDisplay()
        }
    }
    LaunchedEffect(session, state.chapterId) {
        if (state.chapterId != null) {
            session.dispatch(ReaderAction.SetPan(ReaderPan(0f, 0f)))
        }
    }
    LaunchedEffect(focusRequester) {
        focusRequester.requestFocus()
    }
    DisposableEffect(session) {
        session.dispatch(ReaderAction.SetContentVisible(true))
        onDispose { session.dispatch(ReaderAction.SetContentVisible(false)) }
    }
}

@Composable
private fun ReaderScreenState.ReaderChapterEffects(
    state: ReaderState,
    initialTransitionDirection: ReaderChapterTransitionDirection?,
    chapterBookmarked: Boolean,
    predecodePageFrame: (suspend (PageId, Boolean) -> PredecodedPageFrame?)?,
) {
    LaunchedEffect(session, state.chapterId) {
        val chapterId = state.chapterId ?: return@LaunchedEffect
        val previous = sizeChapterId
        sizeChapterId = chapterId
        if (previous != null && previous != chapterId) {
            // Keep both the outgoing and incoming chapters' sizes while AnimatedContent transitions.
            val keepIds = setOf(chapterId.toString(), previous.toString())
            decodedPageSizes.keys.filter { it.chapterId !in keepIds }.forEach { decodedPageSizes.remove(it) }
            delay(CHAPTER_SWITCH_DURATION_MILLIS + 100L)
            val currentChapterKey = chapterId.toString()
            decodedPageSizes.keys.filter { it.chapterId != currentChapterKey }.forEach { decodedPageSizes.remove(it) }
        }
    }
    LaunchedEffect(state.selectedIndex, state.chapterId) {
        panAccumulator.value = null
        livePan = null
    }
    LaunchedEffect(livePan) {
        val pending = livePan ?: return@LaunchedEffect
        delay(PAN_COMMIT_DELAY_MILLIS)
        if (livePan == pending) commitLivePan()
    }
    LaunchedEffect(state.chapterId, chapterBookmarked, effectiveBookmarkStore, this) {
        bookmarked = withContext(Dispatchers.IO) {
            state.chapterId?.let { effectiveBookmarkStore?.isBookmarked(it) } ?: chapterBookmarked
        }
    }
    LaunchedEffect(
        session,
        state.chapterId,
        state.loadState,
        state.pages,
        state.selectedIndex,
        state.viewportAnchor,
    ) {
        syncSameChapterOrTerminalState(state, predecodePageFrame)
    }
    LaunchedEffect(
        session,
        state.chapterId,
        state.loadState is ReaderLoadState.Ready,
        state.pages.isNotEmpty(),
        predecodePageFrame,
    ) {
        predecodeAndSwapChapterIfNeeded(state, predecodePageFrame)
    }
    val waitingForChapterSwap = lastReadyState != null && (
        state.loadState is ReaderLoadState.Loading ||
            state.loadState is ReaderLoadState.Idle ||
            (
                state.loadState is ReaderLoadState.Ready &&
                    lastReadyState?.chapterId != state.chapterId &&
                    predecodePageFrame != null
                )
        )
    LaunchedEffect(session, waitingForChapterSwap) {
        if (waitingForChapterSwap) {
            showDelayedLoading = false
            delay(CHAPTER_LOADING_SPINNER_DELAY_MILLIS)
            showDelayedLoading = true
        } else {
            showDelayedLoading = false
        }
    }
    LaunchedEffect(session, state.chapterId) {
        val chapterId = state.chapterId
        if (chapterId != observedChapterId) {
            navigatingFromChapterId = null
        }
        observedChapterId = chapterId
        pendingChapterDirection = null
        skipArrivalTransition = false
    }
    LaunchedEffect(session, state.chapterId, initialTransitionDirection) {
        // Chapter transitions are seamless; never show a blocking arrival prompt.
    }
}

@Composable
private fun ReaderScreenState.ReaderHudEffects(state: ReaderState) {
    val ready = state.loadState is ReaderLoadState.Ready
    LaunchedEffect(state.zoom, ready) {
        if (!ready) {
            lastZoom = state.zoom
            return@LaunchedEffect
        }
        if (state.zoom == lastZoom) return@LaunchedEffect
        lastZoom = state.zoom
        if (overlayVisibility.chromeVisible) return@LaunchedEffect
        zoomHudVisible = true
        delay(READER_ZOOM_HUD_MILLIS)
        zoomHudVisible = false
    }
    LaunchedEffect(state.selectedIndex, state.chapterId, overlayVisibility.chromeVisible, ready) {
        val chapterId = state.chapterId ?: 0L
        val index = state.selectedIndex
        if (!ready || overlayVisibility.chromeVisible || index < 0) {
            acknowledgedIndicator = index to chapterId
            pageIndicatorIndex = null
            pageIndicatorAlpha.snapTo(0f)
            return@LaunchedEffect
        }
        if (acknowledgedIndicator == index to chapterId) return@LaunchedEffect
        acknowledgedIndicator = index to chapterId
        pageIndicatorIndex = index
        pageIndicatorAlpha.snapTo(1f)
        delay(READER_PAGE_INDICATOR_MILLIS)
        pageIndicatorAlpha.animateTo(0f, animationSpec = tween(READER_PAGE_INDICATOR_FADE_MILLIS))
        pageIndicatorIndex = null
    }
    LaunchedEffect(state.selectedIndex, state.chapterId, settings.pageFlash, ready) {
        if (!settings.pageFlash) {
            isPageFlashing = false
            return@LaunchedEffect
        }
        val chapterId = state.chapterId ?: 0L
        val index = state.selectedIndex
        if (!ready || index < 0) {
            acknowledgedFlashPage = index to chapterId
            isPageFlashing = false
            return@LaunchedEffect
        }
        if (acknowledgedFlashPage == -1 to 0L) {
            acknowledgedFlashPage = index to chapterId
            return@LaunchedEffect
        }
        if (acknowledgedFlashPage == index to chapterId) return@LaunchedEffect
        acknowledgedFlashPage = index to chapterId
        isPageFlashing = true
        delay(100)
        isPageFlashing = false
    }
}

/** Pan is committed to the session once the gesture has been still for this long. */
private const val PAN_COMMIT_DELAY_MILLIS = 120L

private fun ReaderScreenState.syncSameChapterOrTerminalState(
    state: ReaderState,
    predecodePageFrame: (suspend (PageId, Boolean) -> PredecodedPageFrame?)?,
) {
    when (state.loadState) {
        ReaderLoadState.Ready -> {
            if (state.pages.isEmpty()) return
            val previousChapter = lastReadyState?.chapterId
            val switchingChapter = previousChapter != null && previousChapter != state.chapterId
            if (!switchingChapter || predecodePageFrame == null) {
                if (switchingChapter) chapterTransitionZIndex += 1f
                lastReadyState = state
                showDelayedLoading = false
            }
        }
        is ReaderLoadState.Failed,
        ReaderLoadState.Closed,
        -> {
            lastReadyState = null
            showDelayedLoading = false
        }
        ReaderLoadState.Idle,
        is ReaderLoadState.Loading,
        -> Unit
    }
}

private suspend fun ReaderScreenState.predecodeAndSwapChapterIfNeeded(
    state: ReaderState,
    predecodePageFrame: (suspend (PageId, Boolean) -> PredecodedPageFrame?)?,
) {
    if (predecodePageFrame == null || state.loadState !is ReaderLoadState.Ready || state.pages.isEmpty()) return
    val previousChapter = lastReadyState?.chapterId ?: return
    if (previousChapter == state.chapterId) return

    val pagesToWarm = initialVisiblePagesForChapter(state)
    val cropBorders = if (state.mode == ReadingMode.WEBTOON) settings.cropBordersWebtoon else settings.cropBorders
    val decoded = mutableListOf<Pair<PageId, PredecodedPageFrame>>()
    try {
        val results = coroutineScope {
            pagesToWarm.map { pageId ->
                async { decodeSinglePredecodeFrame(pageId, cropBorders, predecodePageFrame) }
            }.awaitAll()
        }
        results.filterNotNull().forEach { (pageId, frame) ->
            decoded += pageId to frame
            frame.size?.let { decodedPageSizes[pageId] = it }
        }
        val latestState = session.state.value.takeIf {
            it.loadState is ReaderLoadState.Ready && it.chapterId == state.chapterId && it.pages.isNotEmpty()
        } ?: state
        chapterTransitionZIndex += 1f
        lastReadyState = latestState
        showDelayedLoading = false
        // Hold temporary leases across composition so DecodedReaderPage hits tryPeekCachedFrame first.
        withFrameNanos { }
        withFrameNanos { }
    } finally {
        decoded.forEach { (_, frame) ->
            runCatching { frame.close() }
                .onFailure { DesktopLogger.debug("Reader", "Failed to close predecode lease", it) }
        }
    }
}

private suspend fun decodeSinglePredecodeFrame(
    pageId: PageId,
    cropBorders: Boolean,
    predecodePageFrame: suspend (PageId, Boolean) -> PredecodedPageFrame?,
): Pair<PageId, PredecodedPageFrame>? {
    val frame = try {
        predecodePageFrame(pageId, cropBorders)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Throwable) {
        DesktopLogger.debug("Reader", "Initial page predecode failed for $pageId", failure)
        null
    }
    return if (frame != null) pageId to frame else null
}

private fun ReaderScreenState.initialVisiblePagesForChapter(state: ReaderState): List<PageId> {
    if (state.mode.isDualPage) {
        val spreadPages = state.visibleSpread(effectivePageSizes).pages.map { it.id }.distinct()
        if (spreadPages.isNotEmpty()) return spreadPages
    }
    if (state.mode == ReadingMode.WEBTOON || state.mode == ReadingMode.VERTICAL) {
        if (state.selectedIndex == state.pages.lastIndex && state.pages.size > 1) {
            val start = (state.pages.lastIndex - WEBTOON_PREDECODE_WINDOW + 1).coerceAtLeast(0)
            return (state.pages.lastIndex downTo start).map { state.pages[it].id }
        }
        val end = (state.selectedIndex + WEBTOON_PREDECODE_WINDOW - 1).coerceAtMost(state.pages.lastIndex)
        return (state.selectedIndex..end).map { state.pages[it].id }
    }
    return listOfNotNull(state.pages.getOrNull(state.selectedIndex)?.id)
}

private const val WEBTOON_PREDECODE_WINDOW = 4
