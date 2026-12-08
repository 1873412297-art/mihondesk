package android.graphics

import java.awt.AlphaComposite
import java.awt.BasicStroke
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.Shape
import java.awt.geom.AffineTransform
import java.awt.geom.Rectangle2D
import java.awt.image.BufferedImage
import java.awt.Color as AwtColor

open class Canvas() {
    private data class SavedState(
        val transform: AffineTransform,
        val clip: Shape?,
    )

    private var targetBitmap: Bitmap? = null
    private var graphics: Graphics2D? = null
    private val savedStates = ArrayDeque<SavedState>()

    constructor(bitmap: Bitmap) : this() {
        setBitmap(bitmap)
    }

    fun setBitmap(bitmap: Bitmap?) {
        graphics?.dispose()
        graphics = null
        savedStates.clear()
        if (bitmap == null) {
            targetBitmap = null
            return
        }
        check(bitmap.isMutable()) { "Immutable bitmap passed to Canvas constructor" }
        targetBitmap = bitmap
        graphics = bitmap.bufferedImage().createGraphics()
    }

    fun getWidth(): Int = targetBitmap?.getWidth() ?: 0

    fun getHeight(): Int = targetBitmap?.getHeight() ?: 0

    fun save(): Int {
        val g = requireGraphics()
        val count = savedStates.size + 1
        savedStates.addLast(SavedState(AffineTransform(g.transform), g.clip))
        return count
    }

    fun restore() {
        check(savedStates.isNotEmpty()) { "Canvas underflow in restore()" }
        val g = requireGraphics()
        val state = savedStates.removeLast()
        g.transform = state.transform
        g.clip = state.clip
    }

    fun restoreToCount(saveCount: Int) {
        require(saveCount >= 1) { "saveCount must be >= 1" }
        while (savedStates.size >= saveCount) {
            restore()
        }
    }

    fun translate(dx: Float, dy: Float) {
        requireGraphics().translate(dx.toDouble(), dy.toDouble())
    }

    fun scale(sx: Float, sy: Float) {
        requireGraphics().scale(sx.toDouble(), sy.toDouble())
    }

    fun scale(sx: Float, sy: Float, px: Float, py: Float) {
        translate(px, py)
        scale(sx, sy)
        translate(-px, -py)
    }

    fun rotate(degrees: Float) {
        requireGraphics().rotate(Math.toRadians(degrees.toDouble()))
    }

    fun rotate(degrees: Float, px: Float, py: Float) {
        requireGraphics().rotate(Math.toRadians(degrees.toDouble()), px.toDouble(), py.toDouble())
    }

    fun concat(matrix: Matrix?) {
        if (matrix != null) requireGraphics().transform(matrix.toAffineTransform())
    }

    fun setMatrix(matrix: Matrix?) {
        requireGraphics().transform = matrix?.toAffineTransform() ?: AffineTransform()
    }

    fun clipRect(left: Int, top: Int, right: Int, bottom: Int): Boolean {
        val g = requireGraphics()
        g.clipRect(left, top, right - left, bottom - top)
        return g.clipBounds?.let { !it.isEmpty } ?: true
    }

    fun clipRect(rect: Rect): Boolean = clipRect(rect.left, rect.top, rect.right, rect.bottom)

    fun clipRect(left: Float, top: Float, right: Float, bottom: Float): Boolean {
        val g = requireGraphics()
        g.clip(Rectangle2D.Float(left, top, right - left, bottom - top))
        return g.clipBounds?.let { !it.isEmpty } ?: true
    }

    fun clipRect(rect: RectF): Boolean = clipRect(rect.left, rect.top, rect.right, rect.bottom)

    fun drawColor(color: Int) {
        val g = requireGraphics()
        val prevComposite = g.composite
        val prevColor = g.color
        try {
            g.composite = AlphaComposite.SrcOver
            g.color = AwtColor(color, true)
            g.fillRect(0, 0, getWidth(), getHeight())
        } finally {
            g.composite = prevComposite
            g.color = prevColor
        }
    }

    fun drawRGB(r: Int, g: Int, b: Int) = drawColor(Color.rgb(r, g, b))

    fun drawARGB(a: Int, r: Int, g: Int, b: Int) = drawColor(Color.argb(a, r, g, b))

    fun drawBitmap(bitmap: Bitmap, left: Float, top: Float, paint: Paint?) {
        val g = requireGraphics()
        val img = applyColorFilter(bitmap.bufferedImage(), paint)
        withPaint(g, paint) {
            g.drawImage(img, AffineTransform.getTranslateInstance(left.toDouble(), top.toDouble()), null)
        }
    }

    fun drawBitmap(bitmap: Bitmap, src: Rect?, dst: Rect, paint: Paint?) {
        if (dst.isEmpty()) return
        val sourceImg = bitmap.bufferedImage()
        val sx1 = src?.left ?: 0
        val sy1 = src?.top ?: 0
        val sx2 = src?.right ?: sourceImg.width
        val sy2 = src?.bottom ?: sourceImg.height
        if (sx1 >= sx2 || sy1 >= sy2) return
        val g = requireGraphics()
        val img = applyColorFilter(sourceImg, paint)
        withPaint(g, paint) {
            g.drawImage(img, dst.left, dst.top, dst.right, dst.bottom, sx1, sy1, sx2, sy2, null)
        }
    }

    fun drawBitmap(bitmap: Bitmap, src: Rect?, dst: RectF, paint: Paint?) {
        if (dst.isEmpty()) return
        val dstRect = Rect()
        dst.round(dstRect)
        drawBitmap(bitmap, src, dstRect, paint)
    }

    fun drawBitmap(bitmap: Bitmap, matrix: Matrix, paint: Paint?) {
        val g = requireGraphics()
        val img = applyColorFilter(bitmap.bufferedImage(), paint)
        withPaint(g, paint) {
            g.drawImage(img, matrix.toAffineTransform(), null)
        }
    }

    fun drawRect(left: Float, top: Float, right: Float, bottom: Float, paint: Paint) {
        val g = requireGraphics()
        val shape = Rectangle2D.Float(left, top, right - left, bottom - top)
        withPaint(g, paint) {
            g.color = AwtColor(paint.getColor(), true)
            when (paint.getStyle()) {
                Paint.Style.FILL -> g.fill(shape)
                Paint.Style.STROKE -> {
                    g.stroke = BasicStroke(paint.getStrokeWidth().coerceAtLeast(1f))
                    g.draw(shape)
                }
                Paint.Style.FILL_AND_STROKE -> {
                    g.fill(shape)
                    g.stroke = BasicStroke(paint.getStrokeWidth().coerceAtLeast(1f))
                    g.draw(shape)
                }
            }
        }
    }

    fun drawRect(r: Rect, paint: Paint) =
        drawRect(r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat(), paint)

    fun drawRect(r: RectF, paint: Paint) = drawRect(r.left, r.top, r.right, r.bottom, paint)

    fun drawLine(startX: Float, startY: Float, stopX: Float, stopY: Float, paint: Paint) {
        val g = requireGraphics()
        withPaint(g, paint) {
            g.color = AwtColor(paint.getColor(), true)
            g.stroke = BasicStroke(paint.getStrokeWidth().coerceAtLeast(1f))
            g.draw(java.awt.geom.Line2D.Float(startX, startY, stopX, stopY))
        }
    }

    private fun requireGraphics(): Graphics2D =
        checkNotNull(graphics) { "Canvas has no target Bitmap" }

    private fun withPaint(g: Graphics2D, paint: Paint?, block: () -> Unit) {
        val prevComposite = g.composite
        val prevInterp = g.getRenderingHint(RenderingHints.KEY_INTERPOLATION)
        val prevAa = g.getRenderingHint(RenderingHints.KEY_ANTIALIASING)
        try {
            val alpha = (paint?.getAlpha() ?: 255).coerceIn(0, 255) / 255f
            val rule = mapPorterDuffRule((paint?.getXfermode() as? PorterDuffXfermode)?.mode)
            g.composite = AlphaComposite.getInstance(rule, alpha)
            g.setRenderingHint(
                RenderingHints.KEY_INTERPOLATION,
                if (paint?.isFilterBitmap() == true) {
                    RenderingHints.VALUE_INTERPOLATION_BILINEAR
                } else {
                    RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR
                },
            )
            g.setRenderingHint(
                RenderingHints.KEY_ANTIALIASING,
                if (paint?.isAntiAlias() == true) {
                    RenderingHints.VALUE_ANTIALIAS_ON
                } else {
                    RenderingHints.VALUE_ANTIALIAS_OFF
                },
            )
            block()
        } finally {
            g.composite = prevComposite
            if (prevInterp != null) g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, prevInterp)
            if (prevAa != null) g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, prevAa)
        }
    }

    private fun mapPorterDuffRule(mode: PorterDuff.Mode?): Int = when (mode) {
        PorterDuff.Mode.CLEAR -> AlphaComposite.CLEAR
        PorterDuff.Mode.SRC -> AlphaComposite.SRC
        PorterDuff.Mode.DST -> AlphaComposite.DST
        PorterDuff.Mode.DST_OVER -> AlphaComposite.DST_OVER
        PorterDuff.Mode.SRC_IN -> AlphaComposite.SRC_IN
        PorterDuff.Mode.DST_IN -> AlphaComposite.DST_IN
        PorterDuff.Mode.SRC_OUT -> AlphaComposite.SRC_OUT
        PorterDuff.Mode.DST_OUT -> AlphaComposite.DST_OUT
        PorterDuff.Mode.SRC_ATOP -> AlphaComposite.SRC_ATOP
        PorterDuff.Mode.DST_ATOP -> AlphaComposite.DST_ATOP
        PorterDuff.Mode.XOR -> AlphaComposite.XOR
        else -> AlphaComposite.SRC_OVER
    }

    private fun applyColorFilter(source: BufferedImage, paint: Paint?): BufferedImage {
        val filter = paint?.getColorFilter() as? ColorMatrixColorFilter ?: return source
        val m = filter.matrix.getArray()
        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getRGB(0, 0, w, h, pixels, 0, w)
        for (i in pixels.indices) {
            val argb = pixels[i]
            val a = (argb ushr 24) and 0xFF
            val r = (argb shr 16) and 0xFF
            val g = (argb shr 8) and 0xFF
            val b = argb and 0xFF
            val nr = (m[0] * r + m[1] * g + m[2] * b + m[3] * a + m[4]).toInt().coerceIn(0, 255)
            val ng = (m[5] * r + m[6] * g + m[7] * b + m[8] * a + m[9]).toInt().coerceIn(0, 255)
            val nb = (m[10] * r + m[11] * g + m[12] * b + m[13] * a + m[14]).toInt().coerceIn(0, 255)
            val na = (m[15] * r + m[16] * g + m[17] * b + m[18] * a + m[19]).toInt().coerceIn(0, 255)
            pixels[i] = (na shl 24) or (nr shl 16) or (ng shl 8) or nb
        }
        return BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB).apply {
            setRGB(0, 0, w, h, pixels, 0, w)
        }
    }
}
