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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import mihon.desktop.image.DesktopImageLoader
import mihon.desktop.image.ImageRequest
import mihon.desktop.image.LocalImageLoader
import mihon.desktop.ui.motion.MotionTokens
import mihon.desktop.ui.motion.motionTween
import java.nio.file.Path

private const val BACKDROP_ALPHA = 0.36f

/** A memory hit is drawn at full backdrop alpha on frame 1; an async load fades in. */
@Composable
internal fun BackdropImage(bitmap: ImageBitmap, instant: Boolean, fadingAlpha: () -> Float) {
    Image(
        bitmap = bitmap,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = Modifier
            .fillMaxSize()
            .testTag(if (instant) "manga-backdrop-image" else "manga-backdrop-image-fading")
            .blur(24.dp)
            .graphicsLayer { alpha = if (instant) BACKDROP_ALPHA else fadingAlpha() },
    )
}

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
    imageLoader: DesktopImageLoader? = LocalImageLoader.current,
) {
    // A 24dp blur never needs the full-size cover: reuse the grid thumbnail (same cache key as MangaCover).
    val request = remember(thumbnailUrl, mangaId, localMangaPath) {
        ImageRequest(
            uri = thumbnailUrl,
            mangaId = mangaId,
            localMangaPath = localMangaPath,
            maxThumbnailSize = DEFAULT_COVER_THUMBNAIL_SIZE,
        )
    }
    // Synchronous memory hit (no I/O): the warm cover thumbnail is drawn on the first frame without a fade.
    val memoryHit = remember(request, imageLoader) { imageLoader?.peekMemory(request) }
    var bitmap by remember(request, imageLoader) { mutableStateOf<ImageBitmap?>(memoryHit) }

    LaunchedEffect(request, imageLoader) {
        if (memoryHit != null || imageLoader == null) return@LaunchedEffect
        bitmap = imageLoader.load(request)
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
            targetValue = if (current != null) BACKDROP_ALPHA else 0f,
            animationSpec = motionTween(MotionTokens.LONG, easing = MotionTokens.EmphasizedDecelerate),
            label = "backdrop-fade",
        )
        if (current != null) {
            BackdropImage(current, instant = current === memoryHit, fadingAlpha = { backdropAlpha })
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
