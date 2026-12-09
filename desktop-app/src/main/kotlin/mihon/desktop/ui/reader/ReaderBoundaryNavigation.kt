package mihon.desktop.ui.reader

import mihon.desktop.i18n.UiText
import mihon.desktop.i18n.text
import mihon.reader.model.ReaderPosition
import mihon.reader.model.ReadingMode
import mihon.reader.session.ReaderAction
import mihon.reader.session.ReaderLoadState
import mihon.reader.session.ReaderState

internal fun ReaderScreenState.handleChapterBoundaryAction(
    current: ReaderState,
    action: ReaderAction,
): Boolean {
    val direction = isAtChapterBoundary(current, action) ?: return false
    if (hasAdjacentChapter(current, direction)) {
        if (direction == ReaderChapterTransitionDirection.NEXT) {
            markChapterEndProgress(current)
        }
        navigateExternalChapter(direction)
    } else {
        // Preserve the core no-op boundary action for input/progress observers.
        session.dispatch(action)
        showBoundaryToast(direction)
    }
    return true
}

internal fun ReaderScreenState.handleContinuousBoundary(direction: ReaderChapterTransitionDirection) {
    val current = session.state.value
    if (current.loadState !is ReaderLoadState.Ready || hasInteractiveOverlay) return
    if (hasAdjacentChapter(current, direction)) {
        if (direction == ReaderChapterTransitionDirection.NEXT) {
            markChapterEndProgress(current)
        }
        navigateExternalChapter(direction)
    } else {
        showBoundaryToast(direction)
    }
}

private fun ReaderScreenState.hasAdjacentChapter(
    current: ReaderState,
    direction: ReaderChapterTransitionDirection,
): Boolean = when (direction) {
    ReaderChapterTransitionDirection.PREVIOUS -> current.hasPreviousChapter || hasPreviousChapter
    ReaderChapterTransitionDirection.NEXT -> current.hasNextChapter || hasNextChapter
}

private fun ReaderScreenState.isAtChapterBoundary(
    current: ReaderState,
    action: ReaderAction,
): ReaderChapterTransitionDirection? {
    if (current.pages.isEmpty()) return null
    return when (action) {
        ReaderAction.Next -> if (isAtLastPageOrSpread(current)) ReaderChapterTransitionDirection.NEXT else null
        ReaderAction.Previous -> if (isAtFirstPageOrSpread(current)) ReaderChapterTransitionDirection.PREVIOUS else null
        else -> null
    }
}

private fun ReaderScreenState.isAtLastPageOrSpread(current: ReaderState): Boolean {
    if (current.selectedIndex >= current.pages.lastIndex) return true
    if (!current.mode.isDualPage && current.temporarySpread == null) return false
    return current.visibleSpread(effectivePageSizes).pageIndices.contains(current.pages.lastIndex)
}

private fun ReaderScreenState.isAtFirstPageOrSpread(current: ReaderState): Boolean {
    if (current.selectedIndex <= 0) return true
    if (!current.mode.isDualPage && current.temporarySpread == null) return false
    return current.visibleSpread(effectivePageSizes).pageIndices.contains(0)
}

private fun ReaderScreenState.markChapterEndProgress(current: ReaderState) {
    if (current.loadState is ReaderLoadState.Ready &&
        current.pages.isNotEmpty() &&
        current.selectedIndex < current.pages.lastIndex
    ) {
        val lastIndex = current.pages.lastIndex
        val action = if (current.mode == ReadingMode.VERTICAL || current.mode == ReadingMode.WEBTOON) {
            ReaderAction.SetViewportAnchor(ReaderPosition(lastIndex, current.viewportAnchor.offsetPixels))
        } else {
            ReaderAction.SelectPage(lastIndex)
        }
        session.dispatch(action)
    }
}

private fun ReaderScreenState.showBoundaryToast(direction: ReaderChapterTransitionDirection) {
    pageActionMessage = when (direction) {
        ReaderChapterTransitionDirection.NEXT -> strings.text(UiText.NoNextChapter)
        ReaderChapterTransitionDirection.PREVIOUS -> strings.text(UiText.NoPreviousChapter)
    }
}
