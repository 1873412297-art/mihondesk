package mihon.desktop.ui.reader

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import mihon.reader.model.ReadingMode

internal const val CHAPTER_SWITCH_DURATION_MILLIS = 200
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
    val fadeSpec = tween<Float>(
        durationMillis = CHAPTER_SWITCH_DURATION_MILLIS,
        easing = FastOutSlowInEasing,
    )
    val enterSign = chapterSlideDirectionSign(mode, direction)
    val enter = if (mode == ReadingMode.WEBTOON || mode == ReadingMode.VERTICAL) {
        fadeIn(fadeSpec) + slideInVertically(spec) { enterSign * (it / 16) }
    } else {
        fadeIn(fadeSpec) + slideInHorizontally(spec) { enterSign * (it / 6) }
    }
    // Hold the outgoing chapter at full opacity underneath for the entire enter duration so
    // the empty reader background is never exposed mid-transition.
    val holdExit = fadeOut(
        tween(
            durationMillis = 1,
            delayMillis = CHAPTER_SWITCH_DURATION_MILLIS,
            easing = LinearEasing,
        ),
    )
    return ContentTransform(
        targetContentEnter = enter,
        initialContentExit = holdExit,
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
