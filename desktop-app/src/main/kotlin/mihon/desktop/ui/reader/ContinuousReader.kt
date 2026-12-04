package mihon.desktop.ui.reader

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.distinctUntilChanged
import mihon.reader.model.PageId
import mihon.reader.model.ReaderLayout
import mihon.reader.model.ReaderPan
import mihon.reader.model.ReaderPosition
import mihon.reader.model.ReaderViewport
import mihon.reader.model.ReadingMode
import mihon.reader.model.ScaleMode
import mihon.reader.session.ReaderAction
import mihon.reader.session.ReaderState

/** Active auto-scroll speed in dp/s for continuous modes, or null when auto-scroll is off. */
internal val LocalReaderAutoScrollSpeed = androidx.compose.runtime.compositionLocalOf<Int?> { null }

/** Callback invoked when continuous auto-scroll reaches the bottom of the chapter. */
internal val LocalReaderOnAutoScrollReachedEnd = androidx.compose.runtime.compositionLocalOf<() -> Unit> { {} }

@Composable
internal fun ContinuousReader(
    state: ReaderState,
    viewportWidth: Dp,
    viewportHeight: Dp,
    onAction: (ReaderAction) -> Unit,
    pageContent: ReaderPageContent,
    modifier: Modifier = Modifier,
    webtoonMaxWidth: Int = 800,
    webtoonSidePadding: Int = 0,
    pageSizes: Map<PageId, PageSize> = emptyMap(),
    panProvider: () -> ReaderPan = { state.pan },
    onBoundaryScroll: (ReaderChapterTransitionDirection) -> Unit = {},
) {
    val gap = if (state.mode == ReadingMode.WEBTOON) 0.dp else ReaderLayout.DEFAULT_CONTINUOUS_GAP_PIXELS.dp
    val scaleMode = if (state.mode == ReadingMode.WEBTOON) ScaleMode.FIT_WIDTH else state.scaleMode

    val isWebtoonOrVertical = state.mode == ReadingMode.WEBTOON || state.mode == ReadingMode.VERTICAL
    val maxWidthConstraint = if (isWebtoonOrVertical && webtoonMaxWidth > 0) {
        minOf(viewportWidth, webtoonMaxWidth.dp)
    } else {
        viewportWidth
    }
    val sidePaddingFraction = if (isWebtoonOrVertical && webtoonSidePadding > 0) {
        webtoonSidePadding.coerceIn(0, 30) / 100f
    } else {
        0f
    }
    val contentWidth = maxWidthConstraint * (1f - 2f * sidePaddingFraction)

    val density = LocalDensity.current
    val viewport = with(density) {
        ReaderViewport(
            contentWidth.roundToPx().coerceAtLeast(1),
            viewportHeight.roundToPx().coerceAtLeast(1),
        )
    }
    val gapPixels = with(density) { gap.roundToPx() }
    val initialAnchor = resolveContinuousInitialAnchor(
        state = state,
        viewport = viewport,
        scaleMode = scaleMode,
        gapPixels = gapPixels,
        pageSizes = pageSizes,
    )
    val listState = key(state.chapterId) {
        rememberLazyListState(
            initialFirstVisibleItemIndex = initialAnchor.pageIndex.coerceIn(state.pages.indices),
            initialFirstVisibleItemScrollOffset = initialAnchor.offsetPixels,
        )
    }
    // Initial composition already restores the current anchor. Only subsequent explicit navigation
    // requests move the list; delayed viewport echoes must never cancel a user's scroll or fling.
    var handledRequest by remember(listState) { mutableStateOf(state.navigationRequest) }
    LaunchedEffect(listState, state.navigationRequest) {
        val request = state.navigationRequest
        if (request != handledRequest) {
            handledRequest = request
            if (request != null) {
                listState.scrollToItem(
                    request.position.pageIndex.coerceIn(state.pages.indices),
                    request.position.offsetPixels,
                )
            }
        }
    }

    LaunchedEffect(listState, state.chapterId, state.pages.size) {
        snapshotFlow {
            ReaderPosition(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
        }.distinctUntilChanged().collect { position ->
            onAction(ReaderAction.SetViewportAnchor(position))
        }
    }

    LaunchedEffect(listState, state.chapterId, state.pages) {
        snapshotFlow {
            listState.layoutInfo.visibleItemsInfo.mapNotNull { item -> state.pages.getOrNull(item.index)?.id }
        }.distinctUntilChanged().collect { visiblePages ->
            onAction(ReaderAction.SetVisiblePages(visiblePages))
        }
    }

    val autoScrollSpeed = LocalReaderAutoScrollSpeed.current
    val onReachedEnd = LocalReaderOnAutoScrollReachedEnd.current
    LaunchedEffect(listState, autoScrollSpeed) {
        val speed = autoScrollSpeed ?: return@LaunchedEffect
        val controller = mihon.desktop.reader.AutoScrollController(speed)
        var last = androidx.compose.runtime.withFrameNanos { it }
        while (true) {
            val now = androidx.compose.runtime.withFrameNanos { it }
            val delta = controller.deltaPixels(now - last, density.density)
            last = now
            // A user drag/fling takes priority and cancels this scroll; the next frame resumes.
            if (listState.canScrollForward && !listState.isScrollInProgress) {
                listState.scrollBy(delta)
            } else if (
                listState.layoutInfo.totalItemsCount > 0 &&
                !listState.canScrollForward &&
                !listState.isScrollInProgress
            ) {
                onReachedEnd()
                break
            }
        }
    }

    val boundaryModifier = rememberContinuousBoundaryModifier(
        listState = listState,
        chapterId = state.chapterId,
        onBoundaryScroll = onBoundaryScroll,
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .then(boundaryModifier),
        contentAlignment = Alignment.Center,
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.width(contentWidth).fillMaxHeight(),
        ) {
            itemsIndexed(state.pages, key = { _, page -> page.id }) { pageIndex, page ->
                val intrinsicSize = pageSizes[page.id]
                val effectivePage = page.withIntrinsicSize(intrinsicSize)
                val transform = calculatePageTransform(
                    page = effectivePage,
                    viewport = viewport,
                    scaleMode = scaleMode,
                    zoom = state.zoom,
                    requestedPan = state.pan,
                )
                val itemHeight = with(density) { transform.heightPixels.toDp() }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(itemHeight)
                        .then(if (pageIndex < state.pages.lastIndex) Modifier else Modifier),
                ) {
                    ReaderPageFrame(
                        page = effectivePage,
                        pageIndex = pageIndex,
                        totalPages = state.pages.size,
                        scaleMode = scaleMode,
                        zoom = state.zoom,
                        requestedPan = state.pan,
                        livePan = panProvider,
                        pageContent = pageContent,
                        modifier = Modifier.fillMaxWidth().height(itemHeight),
                        intrinsicSize = intrinsicSize,
                        viewportTiling = false,
                    )
                }
                if (pageIndex < state.pages.lastIndex && gap > 0.dp) {
                    androidx.compose.foundation.layout.Spacer(Modifier.height(gap))
                }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun rememberContinuousBoundaryModifier(
    listState: androidx.compose.foundation.lazy.LazyListState,
    chapterId: Long?,
    onBoundaryScroll: (ReaderChapterTransitionDirection) -> Unit,
): Modifier {
    val currentOnBoundaryScroll by androidx.compose.runtime.rememberUpdatedState(onBoundaryScroll)
    var boundaryTriggered by remember(chapterId) { mutableStateOf(false) }
    var lastWheelDown by remember(chapterId) { mutableStateOf(false) }

    fun trigger(direction: ReaderChapterTransitionDirection) {
        if (boundaryTriggered) return
        boundaryTriggered = true
        currentOnBoundaryScroll(direction)
    }

    LaunchedEffect(listState, chapterId) {
        snapshotFlow { listState.canScrollForward }.distinctUntilChanged().collect { canForward ->
            if (!canForward && lastWheelDown && listState.layoutInfo.totalItemsCount > 0) {
                trigger(ReaderChapterTransitionDirection.NEXT)
            }
        }
    }

    val nestedScroll = remember(listState, chapterId) {
        continuousBoundaryNestedScroll(
            listState = listState,
            isTriggered = { boundaryTriggered },
            onTrigger = ::trigger,
        )
    }

    return Modifier
        .nestedScroll(nestedScroll)
        .then(
            continuousBoundaryWheelModifier(
                listState = listState,
                isTriggered = { boundaryTriggered },
                onWheelDirection = { lastWheelDown = it },
                onTrigger = ::trigger,
            ),
        )
}

@OptIn(ExperimentalComposeUiApi::class)
private fun continuousBoundaryWheelModifier(
    listState: androidx.compose.foundation.lazy.LazyListState,
    isTriggered: () -> Boolean,
    onWheelDirection: (Boolean) -> Unit,
    onTrigger: (ReaderChapterTransitionDirection) -> Unit,
): Modifier = Modifier.onPointerEvent(PointerEventType.Scroll, PointerEventPass.Final) { event ->
    val deltaY = event.changes.firstOrNull()?.scrollDelta?.y ?: return@onPointerEvent
    if (deltaY == 0f || isTriggered() || listState.layoutInfo.totalItemsCount <= 0) return@onPointerEvent
    onWheelDirection(deltaY > 0f)
    if (deltaY > 0f && !listState.canScrollForward) {
        onTrigger(ReaderChapterTransitionDirection.NEXT)
    } else if (deltaY < 0f && !listState.canScrollBackward) {
        onTrigger(ReaderChapterTransitionDirection.PREVIOUS)
    }
}

private fun continuousBoundaryNestedScroll(
    listState: androidx.compose.foundation.lazy.LazyListState,
    isTriggered: () -> Boolean,
    onTrigger: (ReaderChapterTransitionDirection) -> Unit,
): NestedScrollConnection = object : NestedScrollConnection {
    override fun onPostScroll(
        consumed: Offset,
        available: Offset,
        source: NestedScrollSource,
    ): Offset {
        if (isTriggered() || listState.layoutInfo.totalItemsCount <= 0) return Offset.Zero
        val reachedEnd = !listState.canScrollForward && (available.y < 0f || consumed.y < 0f)
        val overscrolledStart = !listState.canScrollBackward &&
            source == NestedScrollSource.UserInput &&
            consumed.y == 0f &&
            available.y > 0f
        when {
            reachedEnd -> onTrigger(ReaderChapterTransitionDirection.NEXT)
            overscrolledStart -> onTrigger(ReaderChapterTransitionDirection.PREVIOUS)
        }
        return Offset.Zero
    }
}

internal fun resolveContinuousInitialAnchor(
    state: ReaderState,
    viewport: ReaderViewport,
    scaleMode: ScaleMode,
    gapPixels: Int,
    pageSizes: Map<PageId, PageSize>,
): ReaderPosition {
    val anchor = state.viewportAnchor
    if (anchor.pageIndex != state.pages.lastIndex || anchor.offsetPixels != 0 || state.pages.size <= 1) {
        return anchor
    }
    var accumulated = 0
    for (index in state.pages.lastIndex downTo 0) {
        val page = state.pages[index].withIntrinsicSize(pageSizes[state.pages[index].id])
        val itemHeight = calculatePageTransform(
            page = page,
            viewport = viewport,
            scaleMode = scaleMode,
            zoom = state.zoom,
            requestedPan = state.pan,
        ).heightPixels
        accumulated += itemHeight + if (index < state.pages.lastIndex) gapPixels else 0
        if (accumulated >= viewport.height) {
            return ReaderPosition(
                pageIndex = index,
                offsetPixels = (accumulated - viewport.height).coerceAtLeast(0),
            )
        }
    }
    return ReaderPosition(0, 0)
}
