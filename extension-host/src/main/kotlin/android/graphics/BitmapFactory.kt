package android.graphics

import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileDescriptor
import java.io.FileInputStream
import java.io.InputStream
import javax.imageio.ImageIO
import javax.imageio.ImageReader

internal const val MAX_BITMAP_PIXELS = 64_000_000L
internal const val MAX_STREAM_BYTES = 64 * 1024 * 1024

object BitmapFactory {
    class Options {
        @JvmField
        var inMutable: Boolean = false

        @JvmField
        var inJustDecodeBounds: Boolean = false

        @JvmField
        var inPreferredConfig: Bitmap.Config? = Bitmap.Config.ARGB_8888

        @JvmField
        var inSampleSize: Int = 1

        @JvmField
        var inScaled: Boolean = true

        @JvmField
        var inDither: Boolean = false

        @JvmField
        var inPremultiplied: Boolean = true

        @JvmField
        var inDensity: Int = 0

        @JvmField
        var inTargetDensity: Int = 0

        @JvmField
        var inScreenDensity: Int = 0

        @JvmField
        var inBitmap: Bitmap? = null

        @JvmField
        var outWidth: Int = -1

        @JvmField
        var outHeight: Int = -1

        @JvmField
        var outMimeType: String? = null

        @JvmField
        var outConfig: Bitmap.Config? = null
    }

    @JvmStatic
    @JvmOverloads
    fun decodeByteArray(data: ByteArray, offset: Int, length: Int, opts: Options? = null): Bitmap? {
        require(offset >= 0 && length >= 0 && offset.toLong() + length <= data.size) {
            "Invalid decodeByteArray slice: offset=$offset length=$length size=${data.size}"
        }
        if (length == 0) return null
        return decodeSlice(data, offset, length, opts)
    }

    @JvmStatic
    fun decodeStream(input: InputStream?): Bitmap? = decodeStream(input, null, null)

    @JvmStatic
    fun decodeStream(input: InputStream?, outPadding: Rect?, opts: Options?): Bitmap? {
        outPadding?.set(-1, -1, -1, -1)
        if (input == null) return null
        val bytes = readBoundedBytes(input)
        if (bytes.isEmpty()) return null
        return decodeSlice(bytes, 0, bytes.size, opts)
    }

    @JvmStatic
    @JvmOverloads
    fun decodeFile(pathName: String?, opts: Options? = null): Bitmap? {
        if (pathName.isNullOrBlank()) return null
        val file = File(pathName)
        if (!file.isFile) return null
        return file.inputStream().use { stream -> decodeStream(stream, null, opts) }
    }

    @JvmStatic
    fun decodeFileDescriptor(fd: FileDescriptor?): Bitmap? = decodeFileDescriptor(fd, null, null)

    @JvmStatic
    fun decodeFileDescriptor(fd: FileDescriptor?, outPadding: Rect?, opts: Options?): Bitmap? {
        if (fd == null || !fd.valid()) return null
        return FileInputStream(fd).use { stream -> decodeStream(stream, outPadding, opts) }
    }

    private fun decodeSlice(data: ByteArray, offset: Int, length: Int, opts: Options?): Bitmap? {
        val decoded = decodeWithImageIo(data, offset, length, opts)
        if (decoded != null || opts?.inJustDecodeBounds == true) return decoded
        val slice = if (offset == 0 && length == data.size) data else data.copyOfRange(offset, offset + length)
        val fallback = decodeWithExternalCodec(slice) ?: return null
        return finalizeBitmap(fallback, mimeType = null, opts = opts)
    }

    private fun decodeWithImageIo(data: ByteArray, offset: Int, length: Int, opts: Options?): Bitmap? {
        ImageIO.createImageInputStream(ByteArrayInputStream(data, offset, length)).use { input ->
            val readers = ImageIO.getImageReaders(input)
            if (!readers.hasNext()) return null
            val reader = readers.next()
            try {
                return readWithReader(reader, input, opts)
            } finally {
                reader.dispose()
            }
        }
    }

    private fun readWithReader(
        reader: ImageReader,
        input: javax.imageio.stream.ImageInputStream,
        opts: Options?,
    ): Bitmap? {
        reader.input = input
        val width = reader.getWidth(0)
        val height = reader.getHeight(0)
        val mimeType = formatToMimeType(reader.formatName)
        val sample = effectiveSampleSize(opts?.inSampleSize ?: 1)
        val outW = (width + sample - 1) / sample
        val outH = (height + sample - 1) / sample
        opts?.outWidth = outW
        opts?.outHeight = outH
        opts?.outMimeType = mimeType
        if (opts?.inJustDecodeBounds == true) return null
        require(width > 0 && height > 0 && outW.toLong() * outH <= MAX_BITMAP_PIXELS) {
            "Bitmap exceeds pixel limit"
        }
        val param = reader.defaultReadParam
        if (sample > 1) {
            param.setSourceSubsampling(sample, sample, 0, 0)
        }
        val image = reader.read(0, param) ?: return null
        return finalizeBitmap(image, mimeType = mimeType, opts = opts)
    }

    private fun finalizeBitmap(image: BufferedImage, mimeType: String?, opts: Options?): Bitmap {
        val preferredConfig = opts?.inPreferredConfig ?: Bitmap.Config.ARGB_8888
        val resolvedConfig = if (preferredConfig == Bitmap.Config.RGB_565) {
            Bitmap.Config.RGB_565
        } else {
            Bitmap.Config.ARGB_8888
        }
        val normalized = normalizeBufferedImage(
            image = image,
            preferredConfig = resolvedConfig,
            forceCopy = opts?.inMutable == true,
        )
        opts?.outWidth = normalized.width
        opts?.outHeight = normalized.height
        if (mimeType != null) opts?.outMimeType = mimeType
        opts?.outConfig = resolvedConfig
        return Bitmap(normalized, config = resolvedConfig, mutable = true)
    }

    private fun effectiveSampleSize(requested: Int): Int {
        if (requested <= 1) return 1
        var power = 1
        while (power * 2 <= requested) {
            power *= 2
        }
        return power
    }

    private fun formatToMimeType(formatName: String?): String? = when (formatName?.lowercase()) {
        "jpeg", "jpg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "bmp" -> "image/bmp"
        else -> formatName?.lowercase()?.let { "image/$it" }
    }

    internal fun readBoundedBytes(input: InputStream): ByteArray {
        val bytes = input.readNBytes(MAX_STREAM_BYTES + 1)
        require(bytes.size <= MAX_STREAM_BYTES) { "Bitmap stream exceeds ${MAX_STREAM_BYTES / (1024 * 1024)} MiB" }
        return bytes
    }
}
