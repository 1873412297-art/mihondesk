package mihon.desktop.ui.common

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import mihon.desktop.image.ImageRequest
import mihon.desktop.image.LocalImageLoader
import mihon.desktop.ui.motion.MotionTokens
import mihon.desktop.ui.motion.motionTween
import java.nio.file.Path

/**
 * Pixel-level recreation of Mihon Android's signature Manga backdrop banner.
 * Uses the manga cover with Skia hardware Gaussian blur and a multi-stop vertical gradient scrim
 * that fades smoothly into the active Material 3 surface/background color.
 */
@Composable
fun MangaBackdropBanner(
    thumbnailUrl: String?,
    modifier: Modifier = Modifier,
    mangaId: Long? = null,
    localMangaPath: Path? = null,
    bannerHeight: Dp = 280.dp,
) {
    val imageLoader = LocalImageLoader.current
    var bitmap by remember(thumbnailUrl, mangaId, localMangaPath) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(thumbnailUrl, mangaId, localMangaPath, imageLoader) {
        if (imageLoader != null) {
            bitmap = imageLoader.load(
                ImageRequest(
                    uri = thumbnailUrl,
                    mangaId = mangaId,
                    localMangaPath = localMangaPath,
                ),
            )
        }
    }

    val surfaceColor = MaterialTheme.colorScheme.surface
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(bannerHeight)
            .clipToBounds(),
    ) {
        val current = bitmap
        val backdropAlpha by animateFloatAsState(
            targetValue = if (current != null) 0.36f else 0f,
            animationSpec = motionTween(MotionTokens.LONG, easing = MotionTokens.EmphasizedDecelerate),
            label = "backdrop-fade",
        )
        if (current != null) {
            Image(
                bitmap = current,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .blur(24.dp)
                    .graphicsLayer { alpha = backdropAlpha },
            )
        }
        // Multi-stop gradient scrim to blend seamlessly into the theme surface
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            surfaceColor.copy(alpha = 0.08f),
                            surfaceColor.copy(alpha = 0.45f),
                            surfaceColor.copy(alpha = 0.88f),
                            surfaceColor,
                        ),
                    ),
                ),
        )
    }
}
