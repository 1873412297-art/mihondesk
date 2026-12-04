package mihon.desktop.ui.reader

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import mihon.reader.model.ReadingMode

internal const val CHAPTER_SWITCH_DURATION_MILLIS = 220
internal const val CHAPTER_LOADING_SPINNER_DELAY_MILLIS = 280L

internal fun chapterSwitchTransition(
    mode: ReadingMode,
    direction: ReaderChapterTransitionDirection,
    reduced: Boolean,
    targetZIndex: Float = 1f,
): ContentTransform {
    if (reduced) return EnterTransition.None togetherWith ExitTransition.None
    val spec = tween<androidx.compose.ui.unit.IntOffset>(
        durationMillis = CHAPTER_SWITCH_DURATION_MILLIS,
        easing = FastOutSlowInEasing,
    )
    val enterSign = chapterSlideDirectionSign(mode, direction)
    val transform = if (mode == ReadingMode.WEBTOON || mode == ReadingMode.VERTICAL) {
        slideInVertically(spec) { enterSign * it } togetherWith
            slideOutVertically(spec) { -enterSign * it }
    } else {
        slideInHorizontally(spec) { enterSign * it } togetherWith
            slideOutHorizontally(spec) { -enterSign * it }
    }
    return ContentTransform(
        targetContentEnter = transform.targetContentEnter,
        initialContentExit = transform.initialContentExit,
        targetContentZIndex = targetZIndex,
    )
}

private fun chapterSlideDirectionSign(
    mode: ReadingMode,
    direction: ReaderChapterTransitionDirection,
): Int {
    val forward = direction == ReaderChapterTransitionDirection.NEXT
    val flipForRtl = mode != ReadingMode.WEBTOON && mode != ReadingMode.VERTICAL && mode.isRightToLeft
    return if (forward != flipForRtl) 1 else -1
}
