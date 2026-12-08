package android.graphics

import java.io.File
import java.io.FileDescriptor
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream

class BitmapRegionDecoder private constructor(private var bitmap: Bitmap?) {

    fun getWidth(): Int = requireBitmap().getWidth()

    fun getHeight(): Int = requireBitmap().getHeight()

    fun isRecycled(): Boolean = bitmap == null

    fun recycle() {
        bitmap?.recycle()
        bitmap = null
    }

    fun decodeRegion(rect: Rect, options: BitmapFactory.Options?): Bitmap {
        val source = requireBitmap()
        val x = rect.left.coerceIn(0, source.getWidth())
        val y = rect.top.coerceIn(0, source.getHeight())
        val right = rect.right.coerceIn(x, source.getWidth())
        val bottom = rect.bottom.coerceIn(y, source.getHeight())
        val width = right - x
        val height = bottom - y
        require(width > 0 && height > 0) { "Region $rect does not intersect bitmap bounds" }
        val cropped = Bitmap.createBitmap(source, x, y, width, height)
        val sample = options?.inSampleSize?.takeIf { it > 1 } ?: 1
        val result = if (sample > 1) {
            val scaledW = ((width + sample - 1) / sample).coerceAtLeast(1)
            val scaledH = ((height + sample - 1) / sample).coerceAtLeast(1)
            Bitmap.createScaledBitmap(cropped, scaledW, scaledH, true).also { cropped.recycle() }
        } else {
            cropped
        }
        options?.outWidth = result.getWidth()
        options?.outHeight = result.getHeight()
        options?.outConfig = result.getConfig()
        return result
    }

    private fun requireBitmap(): Bitmap = checkNotNull(bitmap) { "BitmapRegionDecoder has been recycled" }

    companion object {
        @JvmStatic
        fun newInstance(data: ByteArray, offset: Int, length: Int, isShareable: Boolean): BitmapRegionDecoder {
            val decoded = BitmapFactory.decodeByteArray(data, offset, length)
                ?: throw IOException("Unable to decode image for BitmapRegionDecoder")
            return BitmapRegionDecoder(decoded)
        }

        @JvmStatic
        fun newInstance(data: ByteArray, offset: Int, length: Int): BitmapRegionDecoder =
            newInstance(data, offset, length, false)

        @JvmStatic
        fun newInstance(input: InputStream, isShareable: Boolean): BitmapRegionDecoder {
            val decoded = BitmapFactory.decodeStream(input)
                ?: throw IOException("Unable to decode image stream for BitmapRegionDecoder")
            return BitmapRegionDecoder(decoded)
        }

        @JvmStatic
        fun newInstance(input: InputStream): BitmapRegionDecoder = newInstance(input, false)

        @JvmStatic
        fun newInstance(pathName: String, isShareable: Boolean): BitmapRegionDecoder {
            val file = File(pathName)
            if (!file.isFile) throw IOException("Image file not found: $pathName")
            val decoded = BitmapFactory.decodeFile(pathName)
                ?: throw IOException("Unable to decode image file: $pathName")
            return BitmapRegionDecoder(decoded)
        }

        @JvmStatic
        fun newInstance(pathName: String): BitmapRegionDecoder = newInstance(pathName, false)

        @JvmStatic
        fun newInstance(fd: FileDescriptor, isShareable: Boolean): BitmapRegionDecoder =
            FileInputStream(fd).use { stream -> newInstance(stream, isShareable) }

        @JvmStatic
        fun newInstance(fd: FileDescriptor): BitmapRegionDecoder = newInstance(fd, false)
    }
}
