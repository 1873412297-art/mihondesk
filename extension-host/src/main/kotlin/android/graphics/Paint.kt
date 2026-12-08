package android.graphics

object Color {
    const val BLACK: Int = 0xFF000000.toInt()
    const val DKGRAY: Int = 0xFF444444.toInt()
    const val GRAY: Int = 0xFF888888.toInt()
    const val LTGRAY: Int = 0xFFCCCCCC.toInt()
    const val WHITE: Int = 0xFFFFFFFF.toInt()
    const val RED: Int = 0xFFFF0000.toInt()
    const val GREEN: Int = 0xFF00FF00.toInt()
    const val BLUE: Int = 0xFF0000FF.toInt()
    const val YELLOW: Int = 0xFFFFFF00.toInt()
    const val CYAN: Int = 0xFF00FFFF.toInt()
    const val MAGENTA: Int = 0xFFFF00FF.toInt()
    const val TRANSPARENT: Int = 0

    @JvmStatic
    fun alpha(color: Int): Int = color ushr 24

    @JvmStatic
    fun red(color: Int): Int = (color shr 16) and 0xFF

    @JvmStatic
    fun green(color: Int): Int = (color shr 8) and 0xFF

    @JvmStatic
    fun blue(color: Int): Int = color and 0xFF

    @JvmStatic
    fun rgb(red: Int, green: Int, blue: Int): Int =
        (0xFF shl 24) or ((red and 0xFF) shl 16) or ((green and 0xFF) shl 8) or (blue and 0xFF)

    @JvmStatic
    fun argb(alpha: Int, red: Int, green: Int, blue: Int): Int =
        ((alpha and 0xFF) shl 24) or ((red and 0xFF) shl 16) or ((green and 0xFF) shl 8) or (blue and 0xFF)

    @JvmStatic
    fun parseColor(colorString: String): Int {
        if (colorString.startsWith("#")) {
            val hex = colorString.substring(1)
            val parsed = hex.toLong(16)
            return when (hex.length) {
                6 -> (parsed or 0x00000000FF000000L).toInt()
                8 -> parsed.toInt()
                else -> throw IllegalArgumentException("Unknown color: $colorString")
            }
        }
        return when (colorString.lowercase()) {
            "black" -> BLACK
            "darkgray", "darkgrey" -> DKGRAY
            "gray", "grey" -> GRAY
            "lightgray", "lightgrey" -> LTGRAY
            "white" -> WHITE
            "red" -> RED
            "green" -> GREEN
            "blue" -> BLUE
            "yellow" -> YELLOW
            "cyan", "aqua" -> CYAN
            "magenta", "fuchsia" -> MAGENTA
            "transparent" -> TRANSPARENT
            else -> throw IllegalArgumentException("Unknown color: $colorString")
        }
    }
}

open class Xfermode

object PorterDuff {
    enum class Mode {
        CLEAR,
        SRC,
        DST,
        SRC_OVER,
        DST_OVER,
        SRC_IN,
        DST_IN,
        SRC_OUT,
        DST_OUT,
        SRC_ATOP,
        DST_ATOP,
        XOR,
        DARKEN,
        LIGHTEN,
        MULTIPLY,
        SCREEN,
        ADD,
        OVERLAY,
    }
}

class PorterDuffXfermode(val mode: PorterDuff.Mode) : Xfermode()

open class ColorFilter

class ColorMatrix() {
    private val array = FloatArray(20)

    init {
        reset()
    }

    constructor(src: FloatArray) : this() {
        require(src.size >= 20) { "ColorMatrix array must have length >= 20" }
        src.copyInto(array, endIndex = 20)
    }

    constructor(src: ColorMatrix) : this(src.array)

    fun getArray(): FloatArray = array

    fun reset() {
        array.fill(0f)
        array[0] = 1f
        array[6] = 1f
        array[12] = 1f
        array[18] = 1f
    }

    fun set(src: FloatArray) {
        require(src.size >= 20) { "ColorMatrix array must have length >= 20" }
        src.copyInto(array, endIndex = 20)
    }

    fun set(src: ColorMatrix) = set(src.array)
}

class ColorMatrixColorFilter : ColorFilter {
    internal val matrix: ColorMatrix

    constructor(matrix: ColorMatrix) : super() {
        this.matrix = ColorMatrix(matrix)
    }

    constructor(array: FloatArray) : super() {
        this.matrix = ColorMatrix(array)
    }
}

open class Paint() {
    enum class Style {
        FILL,
        STROKE,
        FILL_AND_STROKE,
    }

    private var flags: Int = 0
    private var color: Int = Color.BLACK
    private var style: Style = Style.FILL
    private var strokeWidth: Float = 0f
    private var xfermode: Xfermode? = null
    private var colorFilter: ColorFilter? = null

    constructor(flags: Int) : this() {
        this.flags = flags
    }

    constructor(paint: Paint?) : this() {
        if (paint != null) {
            flags = paint.flags
            color = paint.color
            style = paint.style
            strokeWidth = paint.strokeWidth
            xfermode = paint.xfermode
            colorFilter = paint.colorFilter
        }
    }

    fun reset() {
        flags = 0
        color = Color.BLACK
        style = Style.FILL
        strokeWidth = 0f
        xfermode = null
        colorFilter = null
    }

    fun getFlags(): Int = flags

    fun setFlags(flags: Int) {
        this.flags = flags
    }

    fun isAntiAlias(): Boolean = (flags and ANTI_ALIAS_FLAG) != 0

    fun setAntiAlias(aa: Boolean) {
        flags = if (aa) flags or ANTI_ALIAS_FLAG else flags and ANTI_ALIAS_FLAG.inv()
    }

    fun isFilterBitmap(): Boolean = (flags and FILTER_BITMAP_FLAG) != 0

    fun setFilterBitmap(filter: Boolean) {
        flags = if (filter) flags or FILTER_BITMAP_FLAG else flags and FILTER_BITMAP_FLAG.inv()
    }

    fun isDither(): Boolean = (flags and DITHER_FLAG) != 0

    fun setDither(dither: Boolean) {
        flags = if (dither) flags or DITHER_FLAG else flags and DITHER_FLAG.inv()
    }

    fun getColor(): Int = color

    fun setColor(color: Int) {
        this.color = color
    }

    fun getAlpha(): Int = Color.alpha(color)

    fun setAlpha(a: Int) {
        color = ((a and 0xFF) shl 24) or (color and 0x00FFFFFF)
    }

    fun setARGB(a: Int, r: Int, g: Int, b: Int) {
        color = Color.argb(a, r, g, b)
    }

    fun getStyle(): Style = style

    fun setStyle(style: Style) {
        this.style = style
    }

    fun getStrokeWidth(): Float = strokeWidth

    fun setStrokeWidth(width: Float) {
        strokeWidth = width
    }

    fun getXfermode(): Xfermode? = xfermode

    fun setXfermode(xfermode: Xfermode?): Xfermode? {
        this.xfermode = xfermode
        return xfermode
    }

    fun getColorFilter(): ColorFilter? = colorFilter

    fun setColorFilter(filter: ColorFilter?): ColorFilter? {
        this.colorFilter = filter
        return filter
    }

    companion object {
        const val ANTI_ALIAS_FLAG = 0x01
        const val FILTER_BITMAP_FLAG = 0x02
        const val DITHER_FLAG = 0x04
    }
}
