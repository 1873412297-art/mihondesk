package mihon.desktop.ui.reader

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import mihon.reader.model.SplitSide
import kotlin.math.roundToInt

internal class SplitImagePainter(
    private val image: ImageBitmap,
    private val splitSide: SplitSide? = null,
    private val rotated: Boolean = false,
) : Painter() {
    private var alpha: Float = 1.0f
    private var colorFilter: ColorFilter? = null

    private val srcOffset: IntOffset
    private val srcSize: IntSize

    init {
        val imgWidth = image.width
        val imgHeight = image.height
        when (splitSide) {
            SplitSide.LEFT -> {
                val halfWidth = imgWidth / 2
                srcOffset = IntOffset.Zero
                srcSize = IntSize(halfWidth, imgHeight)
            }
            SplitSide.RIGHT -> {
                val halfWidth = imgWidth / 2
                val remaining = imgWidth - halfWidth
                srcOffset = IntOffset(halfWidth, 0)
                srcSize = IntSize(remaining, imgHeight)
            }
            null -> {
                srcOffset = IntOffset.Zero
                srcSize = IntSize(imgWidth, imgHeight)
            }
        }
    }

    override val intrinsicSize: Size = if (rotated) {
        Size(srcSize.height.toFloat(), srcSize.width.toFloat())
    } else {
        Size(srcSize.width.toFloat(), srcSize.height.toFloat())
    }

    override fun applyAlpha(alpha: Float): Boolean {
        this.alpha = alpha
        return true
    }

    override fun applyColorFilter(colorFilter: ColorFilter?): Boolean {
        this.colorFilter = colorFilter
        return true
    }

    override fun DrawScope.onDraw() {
        if (rotated) {
            rotate(90f, pivot = center) {
                val dstOffset = IntOffset(
                    ((size.width - size.height) / 2f).roundToInt(),
                    ((size.height - size.width) / 2f).roundToInt(),
                )
                val dstSize = IntSize(size.height.roundToInt(), size.width.roundToInt())
                drawImage(
                    image = image,
                    srcOffset = srcOffset,
                    srcSize = srcSize,
                    dstOffset = dstOffset,
                    dstSize = dstSize,
                    alpha = alpha,
                    colorFilter = colorFilter,
                )
            }
        } else {
            drawImage(
                image = image,
                srcOffset = srcOffset,
                srcSize = srcSize,
                dstOffset = IntOffset.Zero,
                dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                alpha = alpha,
                colorFilter = colorFilter,
            )
        }
    }
}
