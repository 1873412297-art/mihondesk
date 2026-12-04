package mihon.desktop.ui.reader

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import mihon.desktop.logging.DesktopLogger
import mihon.reader.model.PageDescriptor
import mihon.reader.model.PageId
import mihon.reader.model.ReaderViewport
import mihon.reader.model.ReadingMode
import mihon.reader.model.ScaleMode
import mihon.reader.session.ReaderLoadState
import mihon.reader.session.ReaderState

internal const val WEBTOON_PREDECODE_MIN_PAGES = 4
internal const val WEBTOON_PREDECODE_MAX_PAGES = 12
internal const val WEBTOON_PREDECODE_FALLBACK_PAGES = 6
private const val WEBTOON_VIEWPORT_COVERAGE_FACTOR = 1.25f

internal suspend fun ReaderScreenState.predecodeAndSwapChapterIfNeeded(
    state: ReaderState,
    predecodePageFrame: (suspend (PageId, Boolean) -> PredecodedPageFrame?)?,
) {
    if (predecodePageFrame == null || state.loadState !is ReaderLoadState.Ready || state.pages.isEmpty()) return
    val previousChapter = lastReadyState?.chapterId ?: return
    if (previousChapter == state.chapterId) return

    val cropBorders = if (state.mode == ReadingMode.WEBTOON) settings.cropBordersWebtoon else settings.cropBorders
    val decoded = mutableListOf<Pair<PageId, PredecodedPageFrame>>()
    try {
        if (state.mode == ReadingMode.WEBTOON || state.mode == ReadingMode.VERTICAL) {
            predecodeContinuousPages(state, cropBorders, predecodePageFrame, decoded)
        } else {
            val pages = initialPagedPages(state)
            decodeBatch(pages, cropBorders, predecodePageFrame, decoded)
        }
        decoded.forEach { (pageId, frame) ->
            frame.size?.let { decodedPageSizes[pageId] = it }
        }
        val latestState = session.state.value.takeIf {
            it.loadState is ReaderLoadState.Ready && it.chapterId == state.chapterId && it.pages.isNotEmpty()
        } ?: state
        chapterTransitionZIndex += 1f
        lastReadyState = latestState
        showDelayedLoading = false
        // Keep temporary leases alive across composition and the transition animation so
        // LazyColumn subcomposition pins every visible page before they close.
        delay(CHAPTER_SWITCH_DURATION_MILLIS + 100L)
    } finally {
        decoded.forEach { (_, frame) ->
            runCatching { frame.close() }
                .onFailure { DesktopLogger.debug("Reader", "Failed to close predecode lease", it) }
        }
    }
}

private suspend fun ReaderScreenState.predecodeContinuousPages(
    state: ReaderState,
    cropBorders: Boolean,
    predecodePageFrame: suspend (PageId, Boolean) -> PredecodedPageFrame?,
    decoded: MutableList<Pair<PageId, PredecodedPageFrame>>,
) {
    val ordered = orderedContinuousPages(state)
    val viewport = state.viewport?.takeIf { it.height > 0 && it.width > 0 }
    val initialCount = if (viewport == null) WEBTOON_PREDECODE_FALLBACK_PAGES else WEBTOON_PREDECODE_MIN_PAGES
    val firstBatch = ordered.take(initialCount)
    decodeBatch(firstBatch.map { it.id }, cropBorders, predecodePageFrame, decoded)
    if (viewport == null || ordered.size <= firstBatch.size) return

    val targetHeight = viewport.height * WEBTOON_VIEWPORT_COVERAGE_FACTOR
    var covered = measurePagesHeight(firstBatch, viewport, state, decoded)
    var index = firstBatch.size
    while (covered < targetHeight && index < ordered.size) {
        val nextBatch = ordered.subList(index, (index + WEBTOON_PREDECODE_MIN_PAGES).coerceAtMost(ordered.size))
        decodeBatch(nextBatch.map { it.id }, cropBorders, predecodePageFrame, decoded)
        covered += measurePagesHeight(nextBatch, viewport, state, decoded)
        index += nextBatch.size
    }
}

internal fun orderedContinuousPages(state: ReaderState): List<PageDescriptor> {
    val fromEnd = state.selectedIndex == state.pages.lastIndex && state.pages.size > 1
    return if (fromEnd) {
        val start = (state.pages.lastIndex - WEBTOON_PREDECODE_MAX_PAGES + 1).coerceAtLeast(0)
        (state.pages.lastIndex downTo start).map { state.pages[it] }
    } else {
        val end = (state.selectedIndex + WEBTOON_PREDECODE_MAX_PAGES - 1).coerceAtMost(state.pages.lastIndex)
        (state.selectedIndex..end).map { state.pages[it] }
    }
}

private fun ReaderScreenState.measurePagesHeight(
    pages: List<PageDescriptor>,
    viewport: ReaderViewport,
    state: ReaderState,
    decoded: List<Pair<PageId, PredecodedPageFrame>>,
): Int {
    val scaleMode = if (state.mode == ReadingMode.WEBTOON) ScaleMode.FIT_WIDTH else state.scaleMode
    val sizeById = decoded.mapNotNull { (id, frame) -> frame.size?.let { id to it } }.toMap()
    return pages.sumOf { page ->
        val effective = page.withIntrinsicSize(sizeById[page.id] ?: effectivePageSizes[page.id])
        calculatePageTransform(effective, viewport, scaleMode, state.zoom, state.pan).heightPixels
    }
}

private suspend fun decodeBatch(
    pageIds: List<PageId>,
    cropBorders: Boolean,
    predecodePageFrame: suspend (PageId, Boolean) -> PredecodedPageFrame?,
    decoded: MutableList<Pair<PageId, PredecodedPageFrame>>,
) {
    val results = coroutineScope {
        pageIds.map { pageId ->
            async { decodeSinglePredecodeFrame(pageId, cropBorders, predecodePageFrame) }
        }.awaitAll()
    }
    decoded += results.filterNotNull()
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

private fun ReaderScreenState.initialPagedPages(state: ReaderState): List<PageId> {
    if (state.mode.isDualPage) {
        val spreadPages = state.visibleSpread(effectivePageSizes).pages.map { it.id }.distinct()
        if (spreadPages.isNotEmpty()) return spreadPages
    }
    return listOfNotNull(state.pages.getOrNull(state.selectedIndex)?.id)
}
