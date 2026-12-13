package mihon.desktop.ui.motion

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import mihon.desktop.platform.WindowsReducedMotion

/**
 * Shared motion vocabulary. Durations, easings, and springs are tuned for a responsive desktop
 * reading studio driven by mouse and keyboard. Every helper snaps when the user has turned off
 * Windows animations ("Show animations in Windows"), so motion never stands between the user and
 * the content.
 */
object MotionTokens {
    const val SHORT = 120
    const val MEDIUM = 200
    const val LONG = 300

    /** Things arriving on screen: fast start, gentle landing. */
    val EmphasizedDecelerate: Easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)

    /** Things leaving the screen: gentle start, fast exit. */
    val EmphasizedAccelerate: Easing = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)

    /** Small state changes (hover, press) that should neither lag nor overshoot. */
    val Standard: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    /** Snappy tactile spring for cards, pills, and buttons. */
    const val SPRING_SNAPPY_DAMPING = 0.78f
    const val SPRING_SNAPPY_STIFFNESS = 520f

    /** Fluid studio spring for rails, side panes, and floating HUD islands. */
    const val SPRING_FLUID_DAMPING = 0.86f
    const val SPRING_FLUID_STIFFNESS = 380f
}

/** True when the OS asks for reduced motion. Tests and previews may provide their own value. */
val LocalReducedMotion = staticCompositionLocalOf { WindowsReducedMotion.prefersReducedMotion }

/** [tween] with the given timing, or an immediate [snap] under reduced motion. */
@Composable
@ReadOnlyComposable
fun <T> motionTween(
    durationMillis: Int,
    easing: Easing = MotionTokens.Standard,
    delayMillis: Int = 0,
): FiniteAnimationSpec<T> = if (LocalReducedMotion.current) snap() else tween(durationMillis, delayMillis, easing)

/** Physics-driven [spring], or an immediate [snap] under reduced motion. */
@Composable
@ReadOnlyComposable
fun <T> motionSpring(
    dampingRatio: Float = MotionTokens.SPRING_SNAPPY_DAMPING,
    stiffness: Float = MotionTokens.SPRING_SNAPPY_STIFFNESS,
    visibilityThreshold: T? = null,
): FiniteAnimationSpec<T> = if (LocalReducedMotion.current) {
    snap()
} else {
    spring(
        dampingRatio = dampingRatio,
        stiffness = stiffness,
        visibilityThreshold = visibilityThreshold,
    )
}

/**
 * Short overlapping cross-fade for switching between top-level pages: the outgoing page fades out
 * while the incoming page fades in from the first frame, so there is no empty gap between them.
 * Alpha only: no full-page slide or scale, which would resample the whole page every frame.
 */
fun fadeThrough(reduced: Boolean): ContentTransform {
    if (reduced) return EnterTransition.None togetherWith ExitTransition.None
    val enter = fadeIn(tween(PAGE_CROSSFADE, easing = MotionTokens.EmphasizedDecelerate))
    val exit = fadeOut(tween(PAGE_CROSSFADE, easing = MotionTokens.EmphasizedAccelerate))
    return enter togetherWith exit
}

/** Duration of the shell page cross-fade. */
const val PAGE_CROSSFADE = 140

/** Directional shared-axis transition for hierarchical drill-in / back navigation. */
fun drillInTransition(reduced: Boolean, forward: Boolean): ContentTransform {
    if (reduced) return EnterTransition.None togetherWith ExitTransition.None
    val dir = if (forward) 1 else -1
    val enter = fadeIn(tween(MotionTokens.MEDIUM, delayMillis = 40, easing = MotionTokens.EmphasizedDecelerate)) +
        slideInHorizontally(tween(MotionTokens.LONG, easing = MotionTokens.EmphasizedDecelerate)) { width ->
            dir * (width / 16).coerceIn(24, 64)
        } +
        scaleIn(
            tween(MotionTokens.LONG, easing = MotionTokens.EmphasizedDecelerate),
            initialScale = if (forward) 0.98f else 1.015f,
        )
    val exit = fadeOut(tween(MotionTokens.SHORT, easing = MotionTokens.EmphasizedAccelerate)) +
        slideOutHorizontally(tween(MotionTokens.SHORT, easing = MotionTokens.EmphasizedAccelerate)) { width ->
            -dir * (width / 20).coerceIn(16, 48)
        } +
        scaleOut(
            tween(MotionTokens.SHORT, easing = MotionTokens.EmphasizedAccelerate),
            targetScale = if (forward) 1.01f else 0.985f,
        )
    return enter togetherWith exit
}

/** Same language as [drillInTransition]; shared name for shell hierarchy jumps. */
fun pageHierarchyTransition(reduced: Boolean, forward: Boolean): ContentTransform =
    drillInTransition(reduced, forward)

fun pageHierarchyTransitionLight(reduced: Boolean, forward: Boolean): ContentTransform {
    if (reduced) return EnterTransition.None togetherWith ExitTransition.None
    val dir = if (forward) 1 else -1
    val enter = fadeIn(tween(MotionTokens.MEDIUM, delayMillis = 40, easing = MotionTokens.EmphasizedDecelerate)) +
        slideInHorizontally(tween(MotionTokens.LONG, easing = MotionTokens.EmphasizedDecelerate)) { width ->
            dir * (width / 16).coerceIn(24, 64)
        }
    val exit = fadeOut(tween(MotionTokens.SHORT, easing = MotionTokens.EmphasizedAccelerate)) +
        slideOutHorizontally(tween(MotionTokens.SHORT, easing = MotionTokens.EmphasizedAccelerate)) { width ->
            -dir * (width / 20).coerceIn(16, 48)
        }
    return enter togetherWith exit
}

/** A plain cross-fade for small in-place swaps that should not imply hierarchy. */
fun crossFade(reduced: Boolean, durationMillis: Int = MotionTokens.MEDIUM): ContentTransform =
    if (reduced) {
        EnterTransition.None togetherWith ExitTransition.None
    } else {
        fadeIn(tween(durationMillis, easing = MotionTokens.EmphasizedDecelerate)) togetherWith
            fadeOut(tween(durationMillis, easing = MotionTokens.EmphasizedAccelerate))
    }
