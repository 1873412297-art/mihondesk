package mihon.reader.session

import mihon.reader.cache.CacheMetrics
import mihon.reader.layout.PageGrouping
import mihon.reader.model.PageDescriptor
import mihon.reader.model.PageId
import mihon.reader.model.ReaderErrorCode
import mihon.reader.model.ReaderLayout
import mihon.reader.model.ReaderPan
import mihon.reader.model.ReaderPosition
import mihon.reader.model.ReaderViewport
import mihon.reader.model.ReadingMode
import mihon.reader.model.ScaleMode
import mihon.reader.model.TemporarySpread

sealed interface ReaderLoadState {
    data object Idle : ReaderLoadState
    data class Loading(val generation: Long) : ReaderLoadState {
        init {
            require(generation >= 0L) { "generation must not be negative" }
        }
    }
    data object Ready : ReaderLoadState
    data class Failed(val error: ReaderSessionError) : ReaderLoadState
    data object Closed : ReaderLoadState
}

data class ReaderSessionError(
    val code: ReaderErrorCode,
    val cause: Throwable? = null,
)

/** A navigation command, distinct from viewport observations reported by a scrolling UI. */
data class ReaderNavigationRequest(val sequence: Long, val position: ReaderPosition)

data class ReaderState(
    val loadState: ReaderLoadState = ReaderLoadState.Idle,
    val chapterId: Long? = null,
    val pages: List<PageDescriptor> = emptyList(),
    val selectedIndex: Int = 0,
    val viewportAnchor: ReaderPosition = ReaderPosition(0),
    val mode: ReadingMode = ReadingMode.SINGLE_LTR,
    val coverOffset: Boolean = false,
    val scaleMode: ScaleMode = ScaleMode.FIT_WIDTH,
    val zoom: Float = 1f,
    val pan: ReaderPan = ReaderPan(0f, 0f),
    val viewport: ReaderViewport? = null,
    val visiblePages: List<PageId> = emptyList(),
    val visibleTileLeases: List<AutoCloseable> = emptyList(),
    val error: ReaderSessionError? = null,
    val hasPreviousChapter: Boolean = false,
    val hasNextChapter: Boolean = false,
    val cacheMetrics: CacheMetrics = EMPTY_CACHE_METRICS,
    val foreground: Boolean = true,
    val contentVisible: Boolean = true,
    val dualPageSplit: mihon.reader.layout.DualPageSplit = mihon.reader.layout.DualPageSplit.WIDE,
    val dualPageRotateToFit: Boolean = false,
    val shiftedSpreadRunStarts: Set<PageId> = emptySet(),
    val temporarySpread: TemporarySpread? = null,
    val navigationRequest: ReaderNavigationRequest? = null,
) {
    init {
        require(selectedIndex >= 0) { "selectedIndex must not be negative" }
        require(selectedIndex < pages.size || pages.isEmpty()) { "selectedIndex must address an open page" }
        require(zoom.isFinite()) { "zoom must be finite" }
        require(zoom in ReaderLayout.MIN_ZOOM..ReaderLayout.MAX_ZOOM) { "zoom must be in reader bounds" }
        require(visiblePages.all { page -> pages.any { it.id == page } }) { "visible page is not in the chapter" }
        require(shiftedSpreadRunStarts.all { page -> pages.any { it.id == page } }) {
            "shifted spread run start is not in the chapter"
        }
        require(temporarySpread == null || temporarySpread.secondIndex < pages.size) {
            "temporary spread must address open pages"
        }
    }

    val canToggleTemporarySpread: Boolean
        get() = mode.supportsTemporarySpread() && pages.size >= 2

    fun isCurrentRunShifted(): Boolean {
        if (!mode.isDualPage || pages.isEmpty()) return false
        val runStart = PageGrouping.portraitRunStart(
            pages = pages,
            targetPageId = pages[selectedIndex].id,
            split = dualPageSplit,
            rotateToFit = dualPageRotateToFit,
            isRightToLeft = mode.isRightToLeft,
        ) ?: return false
        return runStart in shiftedSpreadRunStarts
    }

    fun reduce(action: ReaderAction): ReaderState = when (action) {
        is ReaderAction.ChangeMode -> copy(mode = action.mode, temporarySpread = null)
        is ReaderAction.SetCoverOffset -> copy(
            coverOffset = action.enabled,
            shiftedSpreadRunStarts = pages.firstOrNull()?.id?.let { shiftedSpreadRunStarts - it }
                ?: shiftedSpreadRunStarts,
        )
        is ReaderAction.SetScaleMode -> copy(scaleMode = action.scaleMode)
        is ReaderAction.SetZoom -> copy(zoom = ReaderLayout.clampZoom(action.zoom))
        is ReaderAction.SetPan -> copy(pan = action.pan)
        is ReaderAction.SetViewport -> copy(viewport = action.viewport)
        is ReaderAction.SelectPage -> reduceSelectPage(action.index)
        is ReaderAction.SetViewportAnchor -> reduceViewportAnchor(action.position)
        is ReaderAction.SetVisiblePages -> copy(visiblePages = action.pageIds.toList())
        is ReaderAction.SetPageIntrinsicSize -> reduceIntrinsicSize(action.pageId, action.width, action.height)
        is ReaderAction.SetForeground -> copy(foreground = action.foreground)
        is ReaderAction.SetContentVisible -> copy(contentVisible = action.visible)
        is ReaderAction.SetDualPageSplit -> copy(dualPageSplit = action.split)
        is ReaderAction.SetDualPageRotateToFit -> copy(dualPageRotateToFit = action.enabled)
        ReaderAction.ToggleSpreadShift -> reduceToggleSpreadShift()
        ReaderAction.ToggleTemporarySpread -> reduceToggleTemporarySpread()
        ReaderAction.Next,
        ReaderAction.Previous,
        -> this
    }

    private fun reduceSelectPage(index: Int): ReaderState {
        require(index in pages.indices) { "selected index $index is outside ${pages.size} pages" }
        return copy(
            selectedIndex = index,
            viewportAnchor = ReaderPosition(index),
            visiblePages = listOf(pages[index].id),
            pan = if (index == selectedIndex) pan else ReaderPan(0f, 0f),
            temporarySpread = null,
            navigationRequest = ReaderNavigationRequest(
                sequence = (navigationRequest?.sequence ?: 0L) + 1L,
                position = ReaderPosition(index),
            ),
        )
    }

    private fun reduceViewportAnchor(position: ReaderPosition): ReaderState {
        require(position.pageIndex in pages.indices) { "anchor is outside ${pages.size} pages" }
        return copy(
            selectedIndex = position.pageIndex,
            viewportAnchor = position,
            visiblePages = listOf(pages[position.pageIndex].id),
            pan = if (position.pageIndex == selectedIndex) pan else ReaderPan(0f, 0f),
            temporarySpread = if (position.pageIndex == selectedIndex) temporarySpread else null,
        )
    }

    private fun reduceIntrinsicSize(pageId: PageId, width: Int, height: Int): ReaderState {
        require(width > 0 && height > 0) { "intrinsic size must be positive" }
        val index = pages.indexOfFirst { it.id == pageId }
        if (index < 0 || (pages[index].width == width && pages[index].height == height)) {
            return this
        }
        return copy(
            pages = pages.toMutableList().also {
                it[index] = it[index].copy(width = width, height = height)
            },
        )
    }

    private fun reduceToggleSpreadShift(): ReaderState {
        if (pages.isEmpty()) return this
        if (mode.isDualPage) {
            val targetId = pages[selectedIndex].id
            val runStart = PageGrouping.portraitRunStart(
                pages = pages,
                targetPageId = targetId,
                split = dualPageSplit,
                rotateToFit = dualPageRotateToFit,
                isRightToLeft = mode.isRightToLeft,
            ) ?: return this
            val updated = if (runStart in shiftedSpreadRunStarts) {
                shiftedSpreadRunStarts - runStart
            } else {
                shiftedSpreadRunStarts + runStart
            }
            return copy(shiftedSpreadRunStarts = updated)
        }
        val active = temporarySpread ?: return this
        if (!mode.supportsTemporarySpread()) return this
        val withNext = if (selectedIndex + 1 < pages.size) TemporarySpread(selectedIndex, selectedIndex + 1) else null
        val withPrev = if (selectedIndex - 1 >= 0) TemporarySpread(selectedIndex - 1, selectedIndex) else null
        val flipped = when {
            active == withNext && withPrev != null -> withPrev
            active == withPrev && withNext != null -> withNext
            else -> return this
        }
        return copy(temporarySpread = flipped)
    }

    private fun reduceToggleTemporarySpread(): ReaderState {
        if (!mode.supportsTemporarySpread() || pages.size < 2) return this
        if (temporarySpread != null) return copy(temporarySpread = null)
        val spread = if (selectedIndex + 1 < pages.size) {
            TemporarySpread(selectedIndex, selectedIndex + 1)
        } else {
            TemporarySpread(selectedIndex - 1, selectedIndex)
        }
        return copy(temporarySpread = spread)
    }

    companion object {
        fun ready(
            chapterId: Long,
            pages: List<PageDescriptor>,
            selectedIndex: Int,
            viewport: ReaderViewport? = null,
        ): ReaderState {
            require(chapterId >= 0L) { "chapterId must not be negative" }
            require(pages.isNotEmpty()) { "pages must not be empty" }
            return ReaderState(
                loadState = ReaderLoadState.Ready,
                chapterId = chapterId,
                pages = pages.toList(),
                selectedIndex = selectedIndex,
                viewportAnchor = ReaderPosition(selectedIndex),
                viewport = viewport,
                visiblePages = listOf(pages[selectedIndex].id),
            )
        }
    }
}

private val EMPTY_CACHE_METRICS = CacheMetrics(0L, 0L, 0, 0L, 0L, 0L, 0L, 0L)

private fun ReadingMode.supportsTemporarySpread(): Boolean =
    this == ReadingMode.SINGLE_LTR || this == ReadingMode.SINGLE_RTL
