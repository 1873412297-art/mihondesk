package mihon.desktop.ui.reader

import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import java.awt.image.BufferedImage
import java.awt.image.ComponentSampleModel
import java.awt.image.DataBufferByte
import java.awt.image.DataBufferInt
import java.awt.image.SinglePixelPackedSampleModel

internal object DefaultComposeImageConverter : ComposeImageConverter {
    override suspend fun convert(image: BufferedImage): ComposeBridgeImage = withContext(Dispatchers.Default) {
        currentCoroutineContext().ensureActive()
        convertFast(image) ?: convertFallback(image)
    }
}

private fun convertFast(image: BufferedImage): ComposeBridgeImage? {
    val width = image.width
    val height = image.height
    val rowBytes = Math.multiplyExact(width, 4)
    val totalPixels = Math.multiplyExact(width, height)
    val buffer = image.raster.dataBuffer
    if (buffer.numBanks != 1 || buffer.offset != 0) return null

    return when (image.type) {
        BufferedImage.TYPE_INT_ARGB,
        BufferedImage.TYPE_INT_ARGB_PRE,
        BufferedImage.TYPE_INT_RGB,
        -> convertIntBuffer(image, buffer as? DataBufferInt, width, height, totalPixels, rowBytes)
        BufferedImage.TYPE_3BYTE_BGR,
        BufferedImage.TYPE_4BYTE_ABGR,
        -> convertByteBuffer(image, buffer as? DataBufferByte, width, height, totalPixels, rowBytes)
        else -> null
    }
}

private fun convertIntBuffer(
    image: BufferedImage,
    buffer: DataBufferInt?,
    width: Int,
    height: Int,
    totalPixels: Int,
    rowBytes: Int,
): ComposeBridgeImage? {
    val src = buffer?.data ?: return null
    val sm = image.raster.sampleModel as? SinglePixelPackedSampleModel ?: return null
    if (sm.scanlineStride != width || src.size < totalPixels) return null

    val opaque = image.type == BufferedImage.TYPE_INT_RGB
    val alphaType = if (image.type == BufferedImage.TYPE_INT_ARGB_PRE) {
        ColorAlphaType.PREMUL
    } else {
        ColorAlphaType.UNPREMUL
    }
    val pixels = ByteArray(Math.multiplyExact(rowBytes, height))
    var dst = 0
    for (i in 0 until totalPixels) {
        val argb = src[i]
        pixels[dst] = (argb and 0xff).toByte()
        pixels[dst + 1] = (argb ushr 8 and 0xff).toByte()
        pixels[dst + 2] = (argb ushr 16 and 0xff).toByte()
        pixels[dst + 3] = if (opaque) 0xff.toByte() else (argb ushr 24 and 0xff).toByte()
        dst += 4
    }
    return makeBridgeImage(width, height, rowBytes, pixels, alphaType)
}

private fun convertByteBuffer(
    image: BufferedImage,
    buffer: DataBufferByte?,
    width: Int,
    height: Int,
    totalPixels: Int,
    rowBytes: Int,
): ComposeBridgeImage? {
    val src = buffer?.data ?: return null
    val sm = image.raster.sampleModel as? ComponentSampleModel ?: return null
    val channels = if (image.type == BufferedImage.TYPE_3BYTE_BGR) 3 else 4
    if (sm.pixelStride != channels || sm.scanlineStride != width * channels) return null
    if (src.size < totalPixels * channels) return null

    val pixels = ByteArray(Math.multiplyExact(rowBytes, height))
    var srcIdx = 0
    var dstIdx = 0
    if (channels == 3) {
        while (dstIdx < pixels.size) {
            pixels[dstIdx] = src[srcIdx]
            pixels[dstIdx + 1] = src[srcIdx + 1]
            pixels[dstIdx + 2] = src[srcIdx + 2]
            pixels[dstIdx + 3] = 0xff.toByte()
            srcIdx += 3
            dstIdx += 4
        }
    } else {
        while (dstIdx < pixels.size) {
            pixels[dstIdx] = src[srcIdx + 1]
            pixels[dstIdx + 1] = src[srcIdx + 2]
            pixels[dstIdx + 2] = src[srcIdx + 3]
            pixels[dstIdx + 3] = src[srcIdx]
            srcIdx += 4
            dstIdx += 4
        }
    }
    return makeBridgeImage(width, height, rowBytes, pixels, ColorAlphaType.UNPREMUL)
}

private fun convertFallback(image: BufferedImage): ComposeBridgeImage {
    val width = image.width
    val height = image.height
    val rowBytes = Math.multiplyExact(width, 4)
    val pixels = ByteArray(Math.multiplyExact(rowBytes, height))
    val row = IntArray(width)
    repeat(height) { y ->
        image.getRGB(0, y, width, 1, row, 0, width)
        repeat(width) { x ->
            val argb = row[x]
            val offset = y * rowBytes + x * 4
            pixels[offset] = (argb and 0xff).toByte()
            pixels[offset + 1] = (argb ushr 8 and 0xff).toByte()
            pixels[offset + 2] = (argb ushr 16 and 0xff).toByte()
            pixels[offset + 3] = (argb ushr 24 and 0xff).toByte()
        }
    }
    return makeBridgeImage(width, height, rowBytes, pixels, ColorAlphaType.UNPREMUL)
}

private fun makeBridgeImage(
    width: Int,
    height: Int,
    rowBytes: Int,
    pixels: ByteArray,
    alphaType: ColorAlphaType,
): ComposeBridgeImage {
    val info = ImageInfo(width, height, ColorType.BGRA_8888, alphaType)
    val skiaImage = Image.makeRaster(info, pixels, rowBytes)
    return ComposeBridgeImage(skiaImage.toComposeImageBitmap()) { skiaImage.close() }
}
