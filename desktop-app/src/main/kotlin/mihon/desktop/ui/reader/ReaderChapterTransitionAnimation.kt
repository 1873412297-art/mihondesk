package mihon.desktop.ui.reader

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import mihon.reader.model.ReadingMode

internal const val CHAPTER_SWITCH_DURATION_MILLIS = 200
internal const val CHAPTER_LOADING_SPINNER_DELAY_MILLIS = 280L

internal fun chapterSwitchTransition(
    mode: ReadingMode,
    direction: ReaderChapterTransitionDirection,
    reduced: Boolean,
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
    val forward = direction == ReaderChapterTransitionDirection.NEXT
    val continuous = mode == ReadingMode.WEBTOON || mode == ReadingMode.VERTICAL
    if (continuous) {
        val enterSign = if (forward) 1 else -1
        return (fadeIn(fadeSpec) + slideInVertically(spec) { enterSign * (it / 8) }) togetherWith
            (fadeOut(fadeSpec) + slideOutVertically(spec) { -enterSign * (it / 8) })
    }
    val enterSign = if (forward) (if (mode.isRightToLeft) -1 else 1) else (if (mode.isRightToLeft) 1 else -1)
    return (fadeIn(fadeSpec) + slideInHorizontally(spec) { enterSign * (it / 6) }) togetherWith
        (fadeOut(fadeSpec) + slideOutHorizontally(spec) { -enterSign * (it / 6) })
}
