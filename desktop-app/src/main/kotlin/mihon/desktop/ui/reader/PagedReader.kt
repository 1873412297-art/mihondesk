package mihon.desktop.ui.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import mihon.desktop.reader.ReaderPageTransition
import mihon.reader.layout.PageGrouping
import mihon.reader.model.PageDescriptor
import mihon.reader.model.PageId
import mihon.reader.model.ReaderPan
import mihon.reader.model.ReadingMode
import mihon.reader.model.SplitSide
import mihon.reader.session.ReaderAction
import mihon.reader.session.ReaderState

data class ReaderSpread(
    val pageIndices: List<Int>,
    val pages: List<PageDescriptor> = emptyList(),
)

val LocalReaderPageTransition = staticCompositionLocalOf { ReaderPageTransition.NONE }
val LocalReaderDualPageSeamless = staticCompositionLocalOf { true }

const val PAGE_TRANSITION_DURATION_MILLIS = 200

fun ReaderState.visibleSpread(pageSizes: Map<PageId, PageSize> = emptyMap()): ReaderSpread {
    if (pages.isEmpty()) return ReaderSpread(emptyList(), emptyList())
    temporaryVisibleSpread(pageSizes)?.let { return it }
    val effectivePages = pages.map { it.withIntrinsicSize(pageSizes[it.id]) }
    val groups = PageGrouping.forMode(
        pages = effectivePages,
        mode = mode,
        reserveCover = coverOffset,
        split = dualPageSplit,
        rotateToFit = dualPageRotateToFit,
        shiftedRunStarts = shiftedSpreadRunStarts,
    )
    val selected = pages[selectedIndex].id
    val group = groups.firstOrNull { pagesInGroup -> pagesInGroup.any { it.id == selected } }
        ?: groups.first()
    val indices = group.map { page -> pages.indexOfFirst { it.id == page.id } }
    return ReaderSpread(pageIndices = indices, pages = group)
}

private fun ReaderState.temporaryVisibleSpread(pageSizes: Map<PageId, PageSize>): ReaderSpread? {
    val temporary = temporarySpread ?: return null
    if (mode.isDualPage) return null
    if (temporary.firstIndex !in pages.indices || temporary.secondIndex !in pages.indices) return null
    val rawIndices = listOf(temporary.firstIndex, temporary.secondIndex)
    val orderedIndices = if (mode.isRightToLeft) rawIndices.reversed() else rawIndices
    val orderedPages = orderedIndices.map { pages[it].withIntrinsicSize(pageSizes[pages[it].id]) }
    return ReaderSpread(pageIndices = orderedIndices, pages = orderedPages)
}

fun calculateSlideDirection(fromIndex: Int, toIndex: Int, isRtl: Boolean): Float {
    val forward = toIndex >= fromIndex
    val ltrDirection = if (forward) 1f else -1f
    return if (isRtl) -ltrDirection else ltrDirection
}

private data class SpreadSlotKey(
    val id: PageId,
    val splitSide: SplitSide?,
    val rotated: Boolean,
)

private fun ReaderSpread.slotKey(): Any {
    return if (pages.isNotEmpty()) {
        pages.map { SpreadSlotKey(it.id, it.splitSide, it.rotated) }
    } else {
        pageIndices
    }
}

@Composable
internal fun PagedReader(
    state: ReaderState,
    viewportWidth: Dp,
    onAction: (ReaderAction) -> Unit,
    pageContent: ReaderPageContent,
    modifier: Modifier = Modifier,
    pageSizes: Map<PageId, PageSize> = emptyMap(),
    pageTransition: ReaderPageTransition = LocalReaderPageTransition.current,
    panProvider: () -> ReaderPan = { state.pan },
) {
    val targetSpread = remember(
        state.pages,
        state.selectedIndex,
        state.mode,
        state.coverOffset,
        state.dualPageSplit,
        state.dualPageRotateToFit,
        state.shiftedSpreadRunStarts,
        state.temporarySpread,
        pageSizes,
    ) {
        state.visibleSpread(pageSizes)
    }
    val visiblePageIds = targetSpread.pages.map { it.id }.distinct().ifEmpty {
        targetSpread.pageIndices.mapNotNull { index -> state.pages.getOrNull(index)?.id }
    }
    LaunchedEffect(state.chapterId, visiblePageIds) {
        onAction(ReaderAction.SetVisiblePages(visiblePageIds))
    }

    val isRtl = state.mode == ReadingMode.SINGLE_RTL || state.mode == ReadingMode.DUAL_RTL
    val spreadLayoutKey = Triple(state.coverOffset, state.shiftedSpreadRunStarts, state.temporarySpread != null)
    val controller = remember {
        PageTransitionController(targetSpread, state.chapterId, state.mode, spreadLayoutKey)
    }
    // Observe settledGeneration so clearing the transition container recomposes once on settle.
    controller.settledGeneration
    val renderState = controller.resolveForComposition(
        targetSpread = targetSpread,
        chapterId = state.chapterId,
        mode = state.mode,
        transition = pageTransition,
        isRtl = isRtl,
        validPageIndices = state.pages.indices,
        spreadLayoutKey = spreadLayoutKey,
    )

    LaunchedEffect(renderState.generation) {
        controller.runTransition(renderState.generation)
    }

    PagedSpreadStage(
        renderState = renderState,
        pageTransition = pageTransition,
        progressProvider = controller::currentProgress,
        state = state,
        viewportWidth = viewportWidth,
        pageSizes = pageSizes,
        pageContent = pageContent,
        panProvider = panProvider,
        modifier = modifier,
    )
}

private data class SpreadLayer(
    val key: Any,
    val spread: ReaderSpread,
    val modifier: Modifier,
)

@Composable
private fun PagedSpreadStage(
    renderState: PageTransitionRenderState,
    pageTransition: ReaderPageTransition,
    progressProvider: () -> Float,
    state: ReaderState,
    viewportWidth: Dp,
    pageSizes: Map<PageId, PageSize>,
    pageContent: ReaderPageContent,
    panProvider: () -> ReaderPan,
    modifier: Modifier = Modifier,
) {
    val currentTransition = renderState.activeTransition
    val isTransitioning = currentTransition != null && pageTransition != ReaderPageTransition.NONE
    val containerModifier = modifier
        .fillMaxSize()
        .clipToBounds()
        .let { base ->
            if (isTransitioning) base.testTag("reader-paged-transition-container") else base
        }

    val layers = if (currentTransition != null && pageTransition != ReaderPageTransition.NONE) {
        val outgoingKey = currentTransition.outgoingSpread.slotKey()
        val incomingKey = currentTransition.incomingSpread.slotKey()
        val incomingLayer = SpreadLayer(
            key = incomingKey,
            spread = currentTransition.incomingSpread,
            modifier = Modifier
                .fillMaxSize()
                .testTag("reader-transition-incoming")
                .pageTransitionIncoming(
                    transition = currentTransition.transition,
                    direction = currentTransition.direction,
                    progressProvider = progressProvider,
                ),
        )
        if (outgoingKey == incomingKey) {
            listOf(incomingLayer)
        } else {
            val outgoingLayer = SpreadLayer(
                key = outgoingKey,
                spread = currentTransition.outgoingSpread,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("reader-transition-outgoing")
                    .pageTransitionOutgoing(
                        transition = currentTransition.transition,
                        direction = currentTransition.direction,
                        progressProvider = progressProvider,
                    ),
            )
            listOf(outgoingLayer, incomingLayer)
        }
    } else {
        val settled = renderState.settledSpread
        listOf(
            SpreadLayer(
                key = settled.slotKey(),
                spread = settled,
                modifier = Modifier.fillMaxSize(),
            ),
        )
    }

    Box(modifier = containerModifier) {
        for (layer in layers) {
            key(layer.key) {
                ReaderSpreadView(
                    spread = layer.spread,
                    state = state,
                    viewportWidth = viewportWidth,
                    pageSizes = pageSizes,
                    pageContent = pageContent,
                    modifier = layer.modifier,
                    panProvider = panProvider,
                )
            }
        }
    }
}

@Composable
private fun ReaderSpreadView(
    spread: ReaderSpread,
    state: ReaderState,
    viewportWidth: Dp,
    pageSizes: Map<PageId, PageSize>,
    pageContent: ReaderPageContent,
    modifier: Modifier = Modifier,
    panProvider: () -> ReaderPan = { state.pan },
) {
    val displayPages = if (spread.pages.isNotEmpty()) {
        spread.pages
    } else {
        spread.pageIndices.mapNotNull { state.pages.getOrNull(it) }
    }
    when (displayPages.size) {
        2 -> {
            val seamless = LocalReaderDualPageSeamless.current
            Row(
                modifier = modifier.fillMaxSize(),
                horizontalArrangement = if (seamless) Arrangement.Start else Arrangement.spacedBy(12.dp),
            ) {
                displayPages.forEachIndexed { i, page ->
                    val pageIndex = spread.pageIndices.getOrNull(i)
                        ?: state.pages.indexOfFirst { it.id == page.id }.coerceAtLeast(0)
                    val intrinsicSize = pageSizes[page.id]
                    val alignment = when {
                        !seamless -> Alignment.Center
                        i == 0 -> Alignment.CenterEnd
                        else -> Alignment.CenterStart
                    }
                    ReaderPageFrame(
                        page = page.withIntrinsicSize(intrinsicSize),
                        pageIndex = pageIndex,
                        totalPages = state.pages.size,
                        scaleMode = state.scaleMode,
                        zoom = state.zoom,
                        requestedPan = state.pan,
                        livePan = panProvider,
                        pageContent = pageContent,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        intrinsicSize = intrinsicSize,
                        contentAlignment = alignment,
                    )
                }
            }
        }
        1 -> Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val page = displayPages.single()
            val pageIndex = spread.pageIndices.firstOrNull()
                ?: state.pages.indexOfFirst { it.id == page.id }.coerceAtLeast(0)
            val intrinsicSize = pageSizes[page.id]
            val effectivePage = page.withIntrinsicSize(intrinsicSize)
            ReaderPageFrame(
                page = effectivePage,
                pageIndex = pageIndex,
                totalPages = state.pages.size,
                scaleMode = state.scaleMode,
                zoom = state.zoom,
                requestedPan = state.pan,
                livePan = panProvider,
                pageContent = pageContent,
                modifier = singlePageSlotModifier(state.mode.isDualPage, effectivePage, viewportWidth),
                intrinsicSize = intrinsicSize,
            )
        }
    }
}

private fun singlePageSlotModifier(
    isDualPage: Boolean,
    page: PageDescriptor,
    viewportWidth: Dp,
): Modifier = if (isDualPage && (!page.isWide || page.rotated)) {
    Modifier.width(viewportWidth / 2).fillMaxHeight()
} else {
    Modifier.fillMaxSize()
}
