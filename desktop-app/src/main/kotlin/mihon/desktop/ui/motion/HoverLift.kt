package mihon.desktop.ui.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Lifts a card smoothly with physics-based scale and elevation translation while hovered, and
 * settles it back when pressed. Runs purely in [graphicsLayer] with zero recomposition.
 */
@Composable
fun Modifier.hoverLift(
    interactionSource: MutableInteractionSource,
    hoverScale: Float = 1.022f,
    pressScale: Float = 0.985f,
    hoverElevationY: Dp = (-3).dp,
): Modifier {
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    val targetScale = when {
        pressed -> pressScale
        hovered -> hoverScale
        else -> 1f
    }
    val targetY = if (hovered && !pressed) hoverElevationY else 0.dp
    val scale by animateFloatAsState(
        targetScale,
        motionSpring(MotionTokens.SPRING_SNAPPY_DAMPING, MotionTokens.SPRING_SNAPPY_STIFFNESS),
        label = "hoverLiftScale",
    )
    val liftY by animateDpAsState(
        targetY,
        motionSpring(MotionTokens.SPRING_SNAPPY_DAMPING, MotionTokens.SPRING_SNAPPY_STIFFNESS),
        label = "hoverLiftY",
    )
    return this
        .hoverable(interactionSource)
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
            translationY = liftY.toPx()
        }
}

/** One-shot spring reveal for contextual controls (e.g. hover action buttons). */
@Composable
fun Modifier.entranceReveal(
    reduced: Boolean = LocalReducedMotion.current,
    initialScale: Float = 0.9f,
): Modifier {
    val progress = remember { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(reduced) {
        if (reduced) {
            progress.snapTo(1f)
        } else {
            progress.animateTo(1f, tween(MotionTokens.SHORT, easing = MotionTokens.EmphasizedDecelerate))
        }
    }
    return graphicsLayer {
        val t = progress.value
        alpha = t
        val s = initialScale + (1f - initialScale) * t
        scaleX = s
        scaleY = s
    }
}

/** `clickable` for cards: the usual ripple plus [hoverLift], driven by one interaction source. */
@Composable
fun Modifier.liftingClickable(role: Role? = Role.Button, onClick: () -> Unit): Modifier {
    val interactionSource = remember { MutableInteractionSource() }
    return this
        .hoverLift(interactionSource)
        .clickable(
            interactionSource = interactionSource,
            indication = LocalIndication.current,
            role = role,
            onClick = onClick,
        )
}
