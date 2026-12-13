package mihon.desktop.ui.motion

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally

/** Enter matching [drillInTransition] for light pages (Browse drill-in, Upcoming). */
fun hierarchyEnter(reduced: Boolean, forward: Boolean, withScale: Boolean = true): EnterTransition {
    if (reduced) return EnterTransition.None
    val dir = if (forward) 1 else -1
    var enter = fadeIn(tween(MotionTokens.MEDIUM, delayMillis = 40, easing = MotionTokens.EmphasizedDecelerate)) +
        slideInHorizontally(tween(MotionTokens.LONG, easing = MotionTokens.EmphasizedDecelerate)) { width ->
            dir * (width / 16).coerceIn(24, 64)
        }
    if (withScale) {
        enter += scaleIn(
            tween(MotionTokens.LONG, easing = MotionTokens.EmphasizedDecelerate),
            initialScale = if (forward) 0.98f else 1.015f,
        )
    }
    return enter
}

/** Exit matching [drillInTransition]. */
fun hierarchyExit(reduced: Boolean, forward: Boolean, withScale: Boolean = true): ExitTransition {
    if (reduced) return ExitTransition.None
    val dir = if (forward) 1 else -1
    var exit = fadeOut(tween(MotionTokens.SHORT, easing = MotionTokens.EmphasizedAccelerate)) +
        slideOutHorizontally(tween(MotionTokens.SHORT, easing = MotionTokens.EmphasizedAccelerate)) { width ->
            -dir * (width / 20).coerceIn(16, 48)
        }
    if (withScale) {
        exit += scaleOut(
            tween(MotionTokens.SHORT, easing = MotionTokens.EmphasizedAccelerate),
            targetScale = if (forward) 1.01f else 0.985f,
        )
    }
    return exit
}

/** Fade + small slide only — for full-page detail / reader where scale would resample heavy trees. */
fun hierarchyEnterLight(reduced: Boolean, forward: Boolean): EnterTransition =
    hierarchyEnter(reduced, forward, withScale = false)

fun hierarchyExitLight(reduced: Boolean, forward: Boolean): ExitTransition =
    hierarchyExit(reduced, forward, withScale = false)
