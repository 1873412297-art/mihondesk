package mihon.desktop.ui.reader

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import mihon.desktop.i18n.LocalStrings
import mihon.desktop.i18n.UiText
import mihon.desktop.i18n.text
import mihon.desktop.reader.DesktopReaderContent
import mihon.desktop.reader.DesktopReaderPageFrame
import mihon.desktop.reader.ReaderColorFilter
import mihon.reader.model.PageDescriptor
import mihon.reader.model.PageId

val LocalReaderColorFilter = staticCompositionLocalOf { ReaderColorFilter.NONE }
val LocalReaderComposeColorFilter = staticCompositionLocalOf<ColorFilter?> { null }
val LocalReaderCropBorders = staticCompositionLocalOf { false }
val LocalReaderForeground = staticCompositionLocalOf { true }
val LocalReaderSelectedPage = staticCompositionLocalOf<PageId?> { null }

/** Each composed page owns its display lease; leaving a spread/list releases that lease. */
@Composable
fun DecodedReaderPage(
    content: DesktopReaderContent,
    page: PageDescriptor,
    modifier: Modifier,
    colorFilter: ReaderColorFilter = LocalReaderColorFilter.current,
    cropBorders: Boolean = LocalReaderCropBorders.current,
) {
    val strings = LocalStrings.current
    val pageSizeSink = LocalReaderPageSizeSink.current
    val imageStore = LocalReaderPageImageStore.current
    val readerForeground = LocalReaderForeground.current
    val selectedPage = LocalReaderSelectedPage.current
    val renderContext = LocalReaderPageRenderContext.current
    // The animated frame renderer has no split/rotation transform. Keep the first decoded
    // frame for these pages so both halves retain their correct crop and reading order.
    val shouldAnimate = readerForeground && selectedPage == page.id && page.splitSide == null && !page.rotated
    val selectedAnimationFrame = if (shouldAnimate) {
        content.selectedAnimationFrame.collectAsState().value
    } else {
        null
    }
    // Bumped by the inline Retry button to re-run the decode for just this page.
    var attempt by remember(page.id) { mutableStateOf(0) }
    val initialCropBorders = remember(content, page.id) { cropBorders }
    val initialLease = remember(content, page.id) {
        RememberedFrameLease(content.tryPeekCachedFrame(page.id, initialCropBorders))
    }
    var frame by remember(content, page.id) {
        mutableStateOf(initialLease.frame)
    }
    var ownedFrame by remember(content, page.id) {
        mutableStateOf<DesktopReaderPageFrame?>(null)
    }
    var failure by remember(page.id) { mutableStateOf<String?>(null) }
    // Only show a spinner when decoding is actually slow; cache hits resolve well under this
    // threshold, so fast page turns no longer flash a spinner on the reader background.
    var showSpinner by remember(page.id, attempt) { mutableStateOf(false) }
    var spinnerWasShown by remember(page.id) { mutableStateOf(false) }
    val revealAlpha = remember(page.id) { Animatable(1f) }

    DisposableEffect(content, page.id) {
        onDispose {
            frame = null
            ownedFrame?.tile?.close()
            ownedFrame = null
        }
    }

    LaunchedEffect(frame, imageStore) {
        val image = frame?.tile?.image
        if (image != null) {
            imageStore?.put(page.id, image)
        } else {
            imageStore?.remove(page.id)
        }
    }
    DisposableEffect(page.id, imageStore) {
        onDispose { imageStore?.remove(page.id) }
    }

    // Promote probed intrinsic dimensions into reader layout even before the full frame decodes,
    // except when cropBorders is enabled or a frame is already loaded (to avoid aspect-ratio jump).
    val shouldForwardProbedSize = frame == null && !cropBorders
    LaunchedEffect(content, page.id, pageSizeSink, shouldForwardProbedSize) {
        val sink = pageSizeSink ?: return@LaunchedEffect
        if (!shouldForwardProbedSize) return@LaunchedEffect
        content.pageSizes.sizes
            .map { it[page.id] }
            .filterNotNull()
            .distinctUntilChanged()
            .collect { size -> sink.onPageSize(page.id, size) }
    }

    LaunchedEffect(page.id, cropBorders, attempt, frame == null) {
        if (frame != null) {
            showSpinner = false
            return@LaunchedEffect
        }
        delay(SPINNER_DELAY_MS)
        showSpinner = true
        spinnerWasShown = true
    }

    LaunchedEffect(content, page.id, cropBorders, attempt) {
        failure = null
        val isInitialHit = attempt == 0 &&
            frame != null &&
            frame === initialLease.frame &&
            cropBorders == initialCropBorders
        if (isInitialHit) {
            val current = requireNotNull(frame)
            pageSizeSink?.onPageSize(
                page.id,
                PageSize(current.metadata.width, current.metadata.height),
            )
            return@LaunchedEffect
        }
        try {
            val replacement = content.loadFrame(page.id, frameIndex = 0, cropBorders)
            pageSizeSink?.onPageSize(
                page.id,
                PageSize(replacement.metadata.width, replacement.metadata.height),
            )
            val previousOwned = ownedFrame
            ownedFrame = replacement
            val hadNoFrame = frame == null
            if (hadNoFrame && spinnerWasShown) revealAlpha.snapTo(0f)
            frame = replacement
            showSpinner = false
            previousOwned?.tile?.close()
            if (hadNoFrame && spinnerWasShown) {
                revealAlpha.animateTo(1f, tween(REVEAL_FADE_MS))
            }
            spinnerWasShown = false
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            failure = error.message ?: "Unable to decode page"
        }
    }

    val metadata = frame?.metadata
    LaunchedEffect(content, page.id, shouldAnimate, metadata) {
        if (shouldAnimate && metadata?.isAnimated == true) {
            content.startAnimation(page.id, metadata)
            try {
                kotlinx.coroutines.awaitCancellation()
            } finally {
                content.stopAnimation(page.id)
            }
        } else {
            content.stopAnimation(page.id)
        }
    }
    Box(
        modifier.graphicsLayer {
            alpha = if (frame != null) revealAlpha.value else 1f
        },
        contentAlignment = Alignment.Center,
    ) {
        val current = frame
        val animatedFrame = selectedAnimationFrame?.takeIf { it.pageId == page.id && shouldAnimate }
        val effectiveColorFilter = LocalReaderComposeColorFilter.current ?: colorFilter.toComposeColorFilter()
        when {
            animatedFrame != null -> AnimatedPage(
                selectedFrame = animatedFrame,
                loadFrame = content::loadAnimatedFrame,
                bridge = content.bridge,
                contentVisible = true,
                foreground = readerForeground,
                visibilityReporter = content,
                modifier = Modifier.matchParentSize(),
            )
            current != null && renderContext != null &&
                current.tile.key.sampleSize > renderContext.sampleSize &&
                !current.metadata.isAnimated && !cropBorders &&
                page.splitSide == null && !page.rotated -> TiledReaderPage(
                content = content,
                pageId = page.id,
                fallback = current,
                context = renderContext,
                colorFilter = effectiveColorFilter,
                modifier = Modifier.matchParentSize().testTag("reader-decoded-${page.id.entryName}"),
            )
            current != null -> {
                val splitSide = page.splitSide
                val rotated = page.rotated
                val tag = if (splitSide != null) {
                    "reader-decoded-${page.id.entryName}-${splitSide.name.lowercase()}"
                } else {
                    "reader-decoded-${page.id.entryName}"
                }
                if (splitSide != null || rotated) {
                    Image(
                        painter = remember(current.tile.image, splitSide, rotated) {
                            SplitImagePainter(current.tile.image, splitSide, rotated)
                        },
                        contentDescription = strings.text(UiText.DecodedPage, page.id.entryName),
                        modifier = Modifier.matchParentSize().testTag(tag),
                        contentScale = ContentScale.Fit,
                        colorFilter = effectiveColorFilter,
                    )
                } else {
                    Image(
                        bitmap = current.tile.image,
                        contentDescription = strings.text(UiText.DecodedPage, page.id.entryName),
                        modifier = Modifier.matchParentSize().testTag(tag),
                        contentScale = ContentScale.Fit,
                        colorFilter = effectiveColorFilter,
                    )
                }
            }
            failure != null -> Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.testTag("reader-page-error-${page.id.entryName}"),
            ) {
                Text(strings.text(UiText.PageLoadFailed), style = MaterialTheme.typography.titleSmall)
                Text(
                    requireNotNull(failure),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FilledTonalButton(
                    onClick = { attempt++ },
                    modifier = Modifier.testTag("reader-page-retry-${page.id.entryName}"),
                ) { Text(strings.downloadsRetry) }
            }
            showSpinner -> Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.testTag("reader-page-loading-${page.id.entryName}"),
            ) {
                CircularProgressIndicator(modifier = Modifier.size(32.dp), strokeWidth = 3.dp)
                Text(
                    strings.text(UiText.PageLoading),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            else -> Unit
        }
    }
}

private const val SPINNER_DELAY_MS = 250L
private const val REVEAL_FADE_MS = 160

private class RememberedFrameLease(
    val frame: DesktopReaderPageFrame?,
) : RememberObserver {
    override fun onRemembered() = Unit

    override fun onForgotten() {
        frame?.tile?.close()
    }

    override fun onAbandoned() {
        frame?.tile?.close()
    }
}
