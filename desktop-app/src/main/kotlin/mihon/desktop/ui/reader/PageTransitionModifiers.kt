package mihon.desktop.ui.reader

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import mihon.desktop.reader.ReaderPageTransition

private const val OUTGOING_PARALLAX_FACTOR = 0.30f
private const val OUTGOING_SCALE_DROP = 0.035f
private const val OUTGOING_MAX_DIM_ALPHA = 0.22f
private const val INCOMING_LIFT_SCALE = 0.012f
private const val INCOMING_SHADOW_MAX_ALPHA = 0.28f
private val INCOMING_SHADOW_WIDTH = 28.dp

internal fun Modifier.pageTransitionOutgoing(
    transition: ReaderPageTransition,
    direction: Float,
    progressProvider: () -> Float,
): Modifier = when (transition) {
    ReaderPageTransition.NONE -> this
    ReaderPageTransition.FADE -> graphicsLayer {
        alpha = 1f
        compositingStrategy = CompositingStrategy.Offscreen
    }
    ReaderPageTransition.SLIDE ->
        this
            .graphicsLayer {
                val p = progressProvider().coerceIn(0f, 1f)
                val scale = 1f - OUTGOING_SCALE_DROP * p
                translationX = -direction * size.width * OUTGOING_PARALLAX_FACTOR * p
                scaleX = scale
                scaleY = scale
                compositingStrategy = CompositingStrategy.Offscreen
            }
            .drawWithContent {
                drawContent()
                val p = progressProvider().coerceIn(0f, 1f)
                val dimAlpha = OUTGOING_MAX_DIM_ALPHA * p
                if (dimAlpha > 0.001f) {
                    drawRect(color = Color.Black, alpha = dimAlpha)
                }
            }
}

internal fun Modifier.pageTransitionIncoming(
    transition: ReaderPageTransition,
    direction: Float,
    progressProvider: () -> Float,
): Modifier = when (transition) {
    ReaderPageTransition.NONE -> this
    ReaderPageTransition.FADE -> graphicsLayer {
        alpha = progressProvider().coerceIn(0f, 1f)
        compositingStrategy = CompositingStrategy.Offscreen
    }
    ReaderPageTransition.SLIDE ->
        this
            .graphicsLayer {
                val p = progressProvider().coerceIn(0f, 1f)
                val scale = 1f - INCOMING_LIFT_SCALE * (1f - p)
                translationX = direction * size.width * (1f - p)
                scaleX = scale
                scaleY = scale
                compositingStrategy = CompositingStrategy.Offscreen
            }
            .drawWithCache {
                val shadowWidth = INCOMING_SHADOW_WIDTH.toPx()
                val leadingBrush = if (direction >= 0f) {
                    Brush.horizontalGradient(
                        colors = listOf(Color.Transparent, Color.Black),
                        startX = -shadowWidth,
                        endX = 0f,
                    )
                } else {
                    Brush.horizontalGradient(
                        colors = listOf(Color.Black, Color.Transparent),
                        startX = size.width,
                        endX = size.width + shadowWidth,
                    )
                }
                onDrawWithContent {
                    drawContent()
                    val p = progressProvider().coerceIn(0f, 1f)
                    val shadowAlpha = INCOMING_SHADOW_MAX_ALPHA * (1f - p)
                    if (shadowAlpha > 0.001f) {
                        val left = if (direction >= 0f) -shadowWidth else size.width
                        drawRect(
                            brush = leadingBrush,
                            topLeft = Offset(left, 0f),
                            size = Size(shadowWidth, size.height),
                            alpha = shadowAlpha,
                        )
                    }
                }
            }
}
