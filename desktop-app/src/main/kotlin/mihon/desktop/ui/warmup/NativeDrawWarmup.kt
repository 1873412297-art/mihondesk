package mihon.desktop.ui.warmup

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

const val NATIVE_DRAW_WARMUP_TEST_TAG = "startup-native-draw-warmup"

/** Frames the overlay stays drawn before [NativeDrawWarmup] reports done. */
internal const val NATIVE_WARMUP_FRAMES = 2

/** Not 0: Skia skips a fully transparent layer and would build nothing. */
private const val NATIVE_WARMUP_ALPHA = 0.01f

/** Covers Latin, digits and the CJK glyphs of the page headers and stats labels. */
private const val WARMUP_TEXT = "书架 浏览 统计 历史 更新 下载 设置 已读 章节 0123456789 % Aa"

/**
 * A tiny, invisible (1% alpha), non-interactive overlay that draws once each first-use native path
 * the cold page visits hit: the 24dp Gaussian blur of [mihon.desktop.ui.common.MangaBackdropBanner],
 * regular/bold paragraph shaping and glyph upload, Canvas arcs and the progress indicator of the
 * Stats cards. It calls [onDone] after [NATIVE_WARMUP_FRAMES] frames; the caller then removes it.
 */
@Composable
fun NativeDrawWarmup(onDone: () -> Unit, modifier: Modifier = Modifier) {
    val currentOnDone = rememberUpdatedState(onDone)
    LaunchedEffect(Unit) {
        repeat(NATIVE_WARMUP_FRAMES) { withFrameNanos { } }
        currentOnDone.value()
    }
    val bitmap = remember { warmupBitmap() }
    val typography = MaterialTheme.typography
    Box(
        modifier = modifier
            .wrapContentSize(Alignment.TopStart, unbounded = true)
            .size(48.dp)
            .clipToBounds()
            .graphicsLayer { alpha = NATIVE_WARMUP_ALPHA }
            .clearAndSetSemantics { }
            .focusProperties { canFocus = false }
            .testTag(NATIVE_DRAW_WARMUP_TEST_TAG),
    ) {
        Image(
            bitmap = bitmap,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(48.dp).blur(24.dp),
        )
        Column {
            Text(WARMUP_TEXT, style = typography.headlineMedium, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(WARMUP_TEXT, style = typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(WARMUP_TEXT, style = typography.bodyMedium, maxLines = 1)
            Text(WARMUP_TEXT, style = typography.labelSmall, fontWeight = FontWeight.Medium, maxLines = 1)
            Canvas(Modifier.size(16.dp)) {
                drawArc(Color.Gray, 0f, 360f, useCenter = false, style = Stroke(4f))
                drawArc(Color.Blue, -90f, 220f, useCenter = false, style = Stroke(4f, cap = StrokeCap.Round))
                drawRoundRect(Color.Red, topLeft = Offset(2f, 2f), size = Size(8f, 8f))
            }
            LinearProgressIndicator(progress = { 0.6f }, modifier = Modifier.fillMaxWidth().height(4.dp))
        }
    }
}

internal fun warmupBitmap(): ImageBitmap = ImageBitmap(16, 16).also { bitmap ->
    val canvas = androidx.compose.ui.graphics.Canvas(bitmap)
    canvas.drawRect(0f, 0f, 16f, 16f, Paint().apply { color = Color(0xFF8A6D3B) })
    canvas.drawRect(0f, 0f, 8f, 8f, Paint().apply { color = Color(0xFF2F4F6F) })
}
