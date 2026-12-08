package android.graphics

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class Rect() {
    @JvmField
    var left: Int = 0

    @JvmField
    var top: Int = 0

    @JvmField
    var right: Int = 0

    @JvmField
    var bottom: Int = 0

    constructor(left: Int, top: Int, right: Int, bottom: Int) : this() {
        this.left = left
        this.top = top
        this.right = right
        this.bottom = bottom
    }

    constructor(r: Rect?) : this() {
        if (r != null) {
            left = r.left
            top = r.top
            right = r.right
            bottom = r.bottom
        }
    }

    fun isEmpty(): Boolean = left >= right || top >= bottom

    fun width(): Int = right - left

    fun height(): Int = bottom - top

    fun centerX(): Int = (left + right) ushr 1

    fun centerY(): Int = (top + bottom) ushr 1

    fun exactCenterX(): Float = (left + right) * 0.5f

    fun exactCenterY(): Float = (top + bottom) * 0.5f

    fun setEmpty() {
        left = 0
        top = 0
        right = 0
        bottom = 0
    }

    fun set(left: Int, top: Int, right: Int, bottom: Int) {
        this.left = left
        this.top = top
        this.right = right
        this.bottom = bottom
    }

    fun set(src: Rect) {
        left = src.left
        top = src.top
        right = src.right
        bottom = src.bottom
    }

    fun offset(dx: Int, dy: Int) {
        left += dx
        top += dy
        right += dx
        bottom += dy
    }

    fun offsetTo(newLeft: Int, newTop: Int) {
        right += newLeft - left
        bottom += newTop - top
        left = newLeft
        top = newTop
    }

    fun inset(dx: Int, dy: Int) {
        left += dx
        top += dy
        right -= dx
        bottom -= dy
    }

    fun contains(x: Int, y: Int): Boolean =
        left < right && top < bottom && x in left until right && y in top until bottom

    fun contains(left: Int, top: Int, right: Int, bottom: Int): Boolean =
        this.left < this.right && this.top < this.bottom &&
            this.left <= left && this.top <= top && this.right >= right && this.bottom >= bottom

    fun contains(r: Rect): Boolean = contains(r.left, r.top, r.right, r.bottom)

    fun intersect(left: Int, top: Int, right: Int, bottom: Int): Boolean {
        if (this.left < right && left < this.right && this.top < bottom && top < this.bottom) {
            if (this.left < left) this.left = left
            if (this.top < top) this.top = top
            if (this.right > right) this.right = right
            if (this.bottom > bottom) this.bottom = bottom
            return true
        }
        return false
    }

    fun intersect(r: Rect): Boolean = intersect(r.left, r.top, r.right, r.bottom)

    fun union(left: Int, top: Int, right: Int, bottom: Int) {
        if (left < right && top < bottom) {
            if (this.left < this.right && this.top < this.bottom) {
                this.left = min(this.left, left)
                this.top = min(this.top, top)
                this.right = max(this.right, right)
                this.bottom = max(this.bottom, bottom)
            } else {
                set(left, top, right, bottom)
            }
        }
    }

    fun union(r: Rect) = union(r.left, r.top, r.right, r.bottom)

    fun sort() {
        if (left > right) {
            val tmp = left
            left = right
            right = tmp
        }
        if (top > bottom) {
            val tmp = top
            top = bottom
            bottom = tmp
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Rect) return false
        return left == other.left && top == other.top && right == other.right && bottom == other.bottom
    }

    override fun hashCode(): Int {
        var result = left
        result = 31 * result + top
        result = 31 * result + right
        result = 31 * result + bottom
        return result
    }

    override fun toString(): String = "Rect($left, $top - $right, $bottom)"
}

class RectF() {
    @JvmField
    var left: Float = 0f

    @JvmField
    var top: Float = 0f

    @JvmField
    var right: Float = 0f

    @JvmField
    var bottom: Float = 0f

    constructor(left: Float, top: Float, right: Float, bottom: Float) : this() {
        this.left = left
        this.top = top
        this.right = right
        this.bottom = bottom
    }

    constructor(r: RectF?) : this() {
        if (r != null) {
            left = r.left
            top = r.top
            right = r.right
            bottom = r.bottom
        }
    }

    constructor(r: Rect?) : this() {
        if (r != null) {
            left = r.left.toFloat()
            top = r.top.toFloat()
            right = r.right.toFloat()
            bottom = r.bottom.toFloat()
        }
    }

    fun isEmpty(): Boolean = left >= right || top >= bottom

    fun width(): Float = right - left

    fun height(): Float = bottom - top

    fun centerX(): Float = (left + right) * 0.5f

    fun centerY(): Float = (top + bottom) * 0.5f

    fun setEmpty() {
        left = 0f
        top = 0f
        right = 0f
        bottom = 0f
    }

    fun set(left: Float, top: Float, right: Float, bottom: Float) {
        this.left = left
        this.top = top
        this.right = right
        this.bottom = bottom
    }

    fun set(src: RectF) = set(src.left, src.top, src.right, src.bottom)

    fun set(src: Rect) = set(src.left.toFloat(), src.top.toFloat(), src.right.toFloat(), src.bottom.toFloat())

    fun offset(dx: Float, dy: Float) {
        left += dx
        top += dy
        right += dx
        bottom += dy
    }

    fun offsetTo(newLeft: Float, newTop: Float) {
        right += newLeft - left
        bottom += newTop - top
        left = newLeft
        top = newTop
    }

    fun inset(dx: Float, dy: Float) {
        left += dx
        top += dy
        right -= dx
        bottom -= dy
    }

    fun round(dst: Rect) {
        dst.set(left.roundToInt(), top.roundToInt(), right.roundToInt(), bottom.roundToInt())
    }

    fun roundOut(dst: Rect) {
        dst.set(floor(left).toInt(), floor(top).toInt(), ceil(right).toInt(), ceil(bottom).toInt())
    }

    fun sort() {
        if (left > right) {
            val tmp = left
            left = right
            right = tmp
        }
        if (top > bottom) {
            val tmp = top
            top = bottom
            bottom = tmp
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RectF) return false
        return left == other.left && top == other.top && right == other.right && bottom == other.bottom
    }

    override fun hashCode(): Int {
        var result = left.hashCode()
        result = 31 * result + top.hashCode()
        result = 31 * result + right.hashCode()
        result = 31 * result + bottom.hashCode()
        return result
    }

    override fun toString(): String = "RectF($left, $top, $right, $bottom)"
}

class Point() {
    @JvmField
    var x: Int = 0

    @JvmField
    var y: Int = 0

    constructor(x: Int, y: Int) : this() {
        this.x = x
        this.y = y
    }

    constructor(src: Point) : this(src.x, src.y)

    fun set(x: Int, y: Int) {
        this.x = x
        this.y = y
    }

    fun negate() {
        x = -x
        y = -y
    }

    fun offset(dx: Int, dy: Int) {
        x += dx
        y += dy
    }

    override fun equals(other: Any?): Boolean = other is Point && x == other.x && y == other.y

    override fun hashCode(): Int = 31 * x + y

    override fun toString(): String = "Point($x, $y)"
}

class PointF() {
    @JvmField
    var x: Float = 0f

    @JvmField
    var y: Float = 0f

    constructor(x: Float, y: Float) : this() {
        this.x = x
        this.y = y
    }

    constructor(p: Point) : this(p.x.toFloat(), p.y.toFloat())

    constructor(p: PointF) : this(p.x, p.y)

    fun set(x: Float, y: Float) {
        this.x = x
        this.y = y
    }

    fun set(p: PointF) = set(p.x, p.y)

    fun negate() {
        x = -x
        y = -y
    }

    fun offset(dx: Float, dy: Float) {
        x += dx
        y += dy
    }

    override fun equals(other: Any?): Boolean = other is PointF && x == other.x && y == other.y

    override fun hashCode(): Int = 31 * x.hashCode() + y.hashCode()

    override fun toString(): String = "PointF($x, $y)"
}
