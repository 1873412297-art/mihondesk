package android.graphics

import java.awt.RenderingHints
import java.awt.geom.AffineTransform
import java.awt.image.BufferedImage
import java.io.OutputStream
import kotlin.math.ceil
import kotlin.math.max

/** JVM implementation of Android's [Bitmap] used by source image interceptors. */
class Bitmap internal constructor(
    private var image: BufferedImage?,
    private val config: Config = Config.ARGB_8888,
    private val mutable: Boolean = true,
) {
    enum class Config {
        ALPHA_8,
        RGB_565,
        ARGB_4444,
        ARGB_8888,
        RGBA_F16,
        HARDWARE,
    }

    enum class CompressFormat {
        JPEG,
        PNG,
        WEBP,
        WEBP_LOSSY,
        WEBP_LOSSLESS,
    }

    private var density: Int = 0
    private var hasAlphaFlag: Boolean = image?.colorModel?.hasAlpha() ?: (config != Config.RGB_565)

    internal fun bufferedImage(): BufferedImage = checkNotNull(image) { "Bitmap has been recycled" }

    fun getWidth(): Int = bufferedImage().width

    fun getHeight(): Int = bufferedImage().height

    fun getConfig(): Config = config

    fun isMutable(): Boolean = mutable

    fun isRecycled(): Boolean = image == null

    fun hasAlpha(): Boolean = hasAlphaFlag

    fun setHasAlpha(hasAlpha: Boolean) {
        hasAlphaFlag = hasAlpha
    }

    fun getDensity(): Int = density

    fun setDensity(density: Int) {
        this.density = density
    }

    fun getRowBytes(): Int {
        val bytesPerPixel = when (config) {
            Config.ALPHA_8 -> 1
            Config.RGB_565, Config.ARGB_4444 -> 2
            Config.RGBA_F16 -> 8
            Config.ARGB_8888, Config.HARDWARE -> 4
        }
        return getWidth() * bytesPerPixel
    }

    fun getByteCount(): Int = getRowBytes() * getHeight()

    fun getAllocationByteCount(): Int = getByteCount()

    fun getPixel(x: Int, y: Int): Int {
        val img = bufferedImage()
        require(x in 0 until img.width && y in 0 until img.height) {
            "Pixel coordinates ($x, $y) out of bounds for ${img.width}x${img.height}"
        }
        return img.getRGB(x, y)
    }

    fun setPixel(x: Int, y: Int, color: Int) {
        check(mutable) { "Cannot mutate immutable Bitmap" }
        val img = bufferedImage()
        require(x in 0 until img.width && y in 0 until img.height) {
            "Pixel coordinates ($x, $y) out of bounds for ${img.width}x${img.height}"
        }
        img.setRGB(x, y, color)
    }

    fun setPixels(pixels: IntArray, offset: Int, stride: Int, x: Int, y: Int, width: Int, height: Int) {
        check(mutable) { "Cannot mutate immutable Bitmap" }
        bufferedImage().setRGB(x, y, width, height, pixels, offset, stride)
    }

    fun getPixels(pixels: IntArray, offset: Int, stride: Int, x: Int, y: Int, width: Int, height: Int) {
        bufferedImage().getRGB(x, y, width, height, pixels, offset, stride)
    }

    fun eraseColor(c: Int) {
        check(mutable) { "Cannot mutate immutable Bitmap" }
        val img = bufferedImage()
        val g = img.createGraphics()
        try {
            g.composite = java.awt.AlphaComposite.Src
            g.color = java.awt.Color(c, true)
            g.fillRect(0, 0, img.width, img.height)
        } finally {
            g.dispose()
        }
    }

    fun copy(config: Config, isMutable: Boolean): Bitmap {
        val copied = normalizeBufferedImage(bufferedImage(), preferredConfig = config, forceCopy = true)
        return Bitmap(copied, config = config, mutable = isMutable)
    }

    fun recycle() {
        image?.flush()
        image = null
    }

    fun compress(format: CompressFormat, quality: Int, stream: OutputStream): Boolean =
        compressBitmap(bufferedImage(), format, quality, stream)

    companion object {
        @JvmStatic
        fun createBitmap(width: Int, height: Int, config: Config): Bitmap {
            require(width > 0 && height > 0) { "Bitmap width and height must be > 0 ($width x $height)" }
            require(width.toLong() * height <= MAX_BITMAP_PIXELS) { "Bitmap exceeds pixel limit" }
            val imageType = if (config == Config.RGB_565) BufferedImage.TYPE_INT_RGB else BufferedImage.TYPE_INT_ARGB
            return Bitmap(BufferedImage(width, height, imageType), config = config, mutable = true)
        }

        @JvmStatic
        fun createBitmap(src: Bitmap): Bitmap =
            createBitmap(src, 0, 0, src.getWidth(), src.getHeight(), null, false)

        @JvmStatic
        fun createBitmap(source: Bitmap, x: Int, y: Int, width: Int, height: Int): Bitmap =
            createBitmap(source, x, y, width, height, null, false)

        @JvmStatic
        fun createBitmap(
            source: Bitmap,
            x: Int,
            y: Int,
            width: Int,
            height: Int,
            m: Matrix?,
            filter: Boolean,
        ): Bitmap {
            val srcImg = source.bufferedImage()
            require(x >= 0 && y >= 0 && width > 0 && height > 0) {
                "Invalid crop region ($x, $y, $width, $height)"
            }
            require(x + width <= srcImg.width && y + height <= srcImg.height) {
                "Crop region ($x, $y, $width, $height) exceeds bitmap bounds (${srcImg.width}x${srcImg.height})"
            }
            val sub = srcImg.getSubimage(x, y, width, height)
            val cfg = source.config
            if (m == null || m.isIdentity()) {
                val target = normalizeBufferedImage(sub, preferredConfig = cfg, forceCopy = true)
                return Bitmap(target, config = cfg, mutable = true)
            }
            val bounds = RectF(0f, 0f, width.toFloat(), height.toFloat())
            m.mapRect(bounds)
            val dstW = max(1, ceil(bounds.width().toDouble()).toInt())
            val dstH = max(1, ceil(bounds.height().toDouble()).toInt())
            require(dstW.toLong() * dstH <= MAX_BITMAP_PIXELS) { "Transformed bitmap exceeds pixel limit" }
            val imageType = if (cfg == Config.RGB_565) BufferedImage.TYPE_INT_RGB else BufferedImage.TYPE_INT_ARGB
            val target = BufferedImage(dstW, dstH, imageType)
            val g = target.createGraphics()
            try {
                g.setRenderingHint(
                    RenderingHints.KEY_INTERPOLATION,
                    if (filter) {
                        RenderingHints.VALUE_INTERPOLATION_BILINEAR
                    } else {
                        RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR
                    },
                )
                val tx = AffineTransform.getTranslateInstance(-bounds.left.toDouble(), -bounds.top.toDouble())
                tx.concatenate(m.toAffineTransform())
                g.drawImage(sub, tx, null)
            } finally {
                g.dispose()
            }
            return Bitmap(target, config = cfg, mutable = true)
        }

        @JvmStatic
        fun createBitmap(
            colors: IntArray,
            offset: Int,
            stride: Int,
            width: Int,
            height: Int,
            config: Config,
        ): Bitmap {
            val bitmap = createBitmap(width, height, config)
            bitmap.setPixels(colors, offset, stride, 0, 0, width, height)
            return bitmap
        }

        @JvmStatic
        fun createBitmap(colors: IntArray, width: Int, height: Int, config: Config): Bitmap =
            createBitmap(colors, 0, width, width, height, config)

        @JvmStatic
        fun createScaledBitmap(src: Bitmap, dstWidth: Int, dstHeight: Int, filter: Boolean): Bitmap {
            require(dstWidth > 0 && dstHeight > 0) { "Scaled dimensions must be > 0 ($dstWidth x $dstHeight)" }
            require(dstWidth.toLong() * dstHeight <= MAX_BITMAP_PIXELS) { "Scaled bitmap exceeds pixel limit" }
            val cfg = src.config
            val imageType = if (cfg == Config.RGB_565) BufferedImage.TYPE_INT_RGB else BufferedImage.TYPE_INT_ARGB
            val target = BufferedImage(dstWidth, dstHeight, imageType)
            val g = target.createGraphics()
            try {
                g.setRenderingHint(
                    RenderingHints.KEY_INTERPOLATION,
                    if (filter) {
                        RenderingHints.VALUE_INTERPOLATION_BILINEAR
                    } else {
                        RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR
                    },
                )
                g.drawImage(src.bufferedImage(), 0, 0, dstWidth, dstHeight, null)
            } finally {
                g.dispose()
            }
            return Bitmap(target, config = cfg, mutable = true)
        }
    }
}
