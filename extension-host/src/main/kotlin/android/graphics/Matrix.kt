package android.graphics

import java.awt.geom.AffineTransform
import java.awt.geom.NoninvertibleTransformException
import java.awt.geom.Point2D

open class Matrix() {
    private val transform = AffineTransform()

    constructor(src: Matrix?) : this() {
        if (src != null) transform.setTransform(src.transform)
    }

    fun isIdentity(): Boolean = transform.isIdentity

    fun reset() {
        transform.setToIdentity()
    }

    fun set(src: Matrix?) {
        if (src == null) reset() else transform.setTransform(src.transform)
    }

    fun setTranslate(dx: Float, dy: Float) {
        transform.setToTranslation(dx.toDouble(), dy.toDouble())
    }

    fun preTranslate(dx: Float, dy: Float): Boolean {
        transform.translate(dx.toDouble(), dy.toDouble())
        return true
    }

    fun postTranslate(dx: Float, dy: Float): Boolean {
        val post = AffineTransform.getTranslateInstance(dx.toDouble(), dy.toDouble())
        post.concatenate(transform)
        transform.setTransform(post)
        return true
    }

    fun setScale(sx: Float, sy: Float) {
        transform.setToScale(sx.toDouble(), sy.toDouble())
    }

    fun setScale(sx: Float, sy: Float, px: Float, py: Float) {
        transform.setTransform(scaleAround(sx, sy, px, py))
    }

    fun preScale(sx: Float, sy: Float): Boolean {
        transform.scale(sx.toDouble(), sy.toDouble())
        return true
    }

    fun preScale(sx: Float, sy: Float, px: Float, py: Float): Boolean {
        transform.concatenate(scaleAround(sx, sy, px, py))
        return true
    }

    fun postScale(sx: Float, sy: Float): Boolean {
        val post = AffineTransform.getScaleInstance(sx.toDouble(), sy.toDouble())
        post.concatenate(transform)
        transform.setTransform(post)
        return true
    }

    fun postScale(sx: Float, sy: Float, px: Float, py: Float): Boolean {
        val post = scaleAround(sx, sy, px, py)
        post.concatenate(transform)
        transform.setTransform(post)
        return true
    }

    fun setRotate(degrees: Float) {
        transform.setToRotation(Math.toRadians(degrees.toDouble()))
    }

    fun setRotate(degrees: Float, px: Float, py: Float) {
        transform.setToRotation(Math.toRadians(degrees.toDouble()), px.toDouble(), py.toDouble())
    }

    fun preRotate(degrees: Float): Boolean {
        transform.rotate(Math.toRadians(degrees.toDouble()))
        return true
    }

    fun preRotate(degrees: Float, px: Float, py: Float): Boolean {
        transform.rotate(Math.toRadians(degrees.toDouble()), px.toDouble(), py.toDouble())
        return true
    }

    fun postRotate(degrees: Float): Boolean {
        val post = AffineTransform.getRotateInstance(Math.toRadians(degrees.toDouble()))
        post.concatenate(transform)
        transform.setTransform(post)
        return true
    }

    fun postRotate(degrees: Float, px: Float, py: Float): Boolean {
        val post = AffineTransform.getRotateInstance(
            Math.toRadians(degrees.toDouble()),
            px.toDouble(),
            py.toDouble(),
        )
        post.concatenate(transform)
        transform.setTransform(post)
        return true
    }

    fun setConcat(a: Matrix, b: Matrix): Boolean {
        val combined = AffineTransform(a.transform)
        combined.concatenate(b.transform)
        transform.setTransform(combined)
        return true
    }

    fun preConcat(other: Matrix): Boolean {
        transform.concatenate(other.transform)
        return true
    }

    fun postConcat(other: Matrix): Boolean {
        val post = AffineTransform(other.transform)
        post.concatenate(transform)
        transform.setTransform(post)
        return true
    }

    fun invert(inverse: Matrix): Boolean = try {
        inverse.transform.setTransform(transform.createInverse())
        true
    } catch (_: NoninvertibleTransformException) {
        false
    }

    fun getValues(values: FloatArray) {
        require(values.size >= 9) { "Matrix values array must have length >= 9" }
        values[MSCALE_X] = transform.scaleX.toFloat()
        values[MSKEW_X] = transform.shearX.toFloat()
        values[MTRANS_X] = transform.translateX.toFloat()
        values[MSKEW_Y] = transform.shearY.toFloat()
        values[MSCALE_Y] = transform.scaleY.toFloat()
        values[MTRANS_Y] = transform.translateY.toFloat()
        values[MPERSP_0] = 0f
        values[MPERSP_1] = 0f
        values[MPERSP_2] = 1f
    }

    fun setValues(values: FloatArray) {
        require(values.size >= 9) { "Matrix values array must have length >= 9" }
        transform.setTransform(
            values[MSCALE_X].toDouble(),
            values[MSKEW_Y].toDouble(),
            values[MSKEW_X].toDouble(),
            values[MSCALE_Y].toDouble(),
            values[MTRANS_X].toDouble(),
            values[MTRANS_Y].toDouble(),
        )
    }

    fun mapPoints(pts: FloatArray) {
        mapPoints(pts, 0, pts, 0, pts.size / 2)
    }

    fun mapPoints(dst: FloatArray, dstIndex: Int, src: FloatArray, srcIndex: Int, pointCount: Int) {
        for (i in 0 until pointCount) {
            val s = srcIndex + i * 2
            val d = dstIndex + i * 2
            val pt = transform.transform(Point2D.Double(src[s].toDouble(), src[s + 1].toDouble()), null)
            dst[d] = pt.x.toFloat()
            dst[d + 1] = pt.y.toFloat()
        }
    }

    fun mapRect(rect: RectF): Boolean = mapRect(rect, rect)

    fun mapRect(dst: RectF, src: RectF): Boolean {
        val corners = floatArrayOf(
            src.left,
            src.top,
            src.right,
            src.top,
            src.right,
            src.bottom,
            src.left,
            src.bottom,
        )
        mapPoints(corners)
        var minX = corners[0]
        var maxX = corners[0]
        var minY = corners[1]
        var maxY = corners[1]
        for (i in 2 until corners.size step 2) {
            minX = minOf(minX, corners[i])
            maxX = maxOf(maxX, corners[i])
            minY = minOf(minY, corners[i + 1])
            maxY = maxOf(maxY, corners[i + 1])
        }
        dst.set(minX, minY, maxX, maxY)
        return transform.shearX == 0.0 && transform.shearY == 0.0
    }

    internal fun toAffineTransform(): AffineTransform = AffineTransform(transform)

    private fun scaleAround(sx: Float, sy: Float, px: Float, py: Float): AffineTransform =
        AffineTransform.getTranslateInstance(px.toDouble(), py.toDouble()).apply {
            scale(sx.toDouble(), sy.toDouble())
            translate(-px.toDouble(), -py.toDouble())
        }

    companion object {
        const val MSCALE_X = 0
        const val MSKEW_X = 1
        const val MTRANS_X = 2
        const val MSKEW_Y = 3
        const val MSCALE_Y = 4
        const val MTRANS_Y = 5
        const val MPERSP_0 = 6
        const val MPERSP_1 = 7
        const val MPERSP_2 = 8
    }
}
