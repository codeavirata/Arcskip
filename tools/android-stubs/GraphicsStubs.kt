package android.graphics
class RectF {
    constructor()
    constructor(l: Float, t: Float, r: Float, b: Float)
    @JvmField var left = 0f; @JvmField var top = 0f; @JvmField var right = 0f; @JvmField var bottom = 0f
    fun set(l: Float, t: Float, r: Float, b: Float) {}
    fun width(): Float = right - left
    fun height(): Float = bottom - top
    fun centerX(): Float = (left + right) / 2f
    fun centerY(): Float = (top + bottom) / 2f
    fun set(r: RectF) {}
    fun inset(dx: Float, dy: Float) {}
    fun offset(dx: Float, dy: Float) {}
    fun contains(x: Float, y: Float): Boolean = true
}
class Rect { @JvmField var left = 0; @JvmField var top = 0; @JvmField var right = 0; @JvmField var bottom = 0; fun width(): Int = right - left; fun height(): Int = bottom - top }
class Matrix {
    fun setValues(v: FloatArray) {}
    fun setTranslate(dx: Float, dy: Float) {}
    fun setScale(sx: Float, sy: Float) {}
    fun postRotate(deg: Float, px: Float, py: Float): Boolean = true
    fun postTranslate(dx: Float, dy: Float): Boolean = true
    fun reset() {}
    fun setRotate(deg: Float) {}
    fun postScale(sx: Float, sy: Float): Boolean = true
}
object Color {
    const val BLACK = -16777216
    const val WHITE = -1
    const val TRANSPARENT = 0
    fun rgb(r: Int, g: Int, b: Int): Int = 0
    fun argb(a: Int, r: Int, g: Int, b: Int): Int = 0
    fun alpha(c: Int): Int = c ushr 24
    fun HSVToColor(alpha: Int, hsv: FloatArray): Int = 0
    fun red(c: Int): Int = (c shr 16) and 255
    fun green(c: Int): Int = (c shr 8) and 255
    fun blue(c: Int): Int = c and 255
}
open class Shader {
    enum class TileMode { CLAMP, REPEAT, MIRROR }
    fun setLocalMatrix(m: Matrix) {}
}
class RadialGradient(cx: Float, cy: Float, radius: Float, colors: IntArray, stops: FloatArray?, tile: Shader.TileMode) : Shader() {
    constructor(cx: Float, cy: Float, radius: Float, centerColor: Int, edgeColor: Int, tile: Shader.TileMode) : this(cx, cy, radius, intArrayOf(centerColor, edgeColor), null, tile)
}
class LinearGradient(x0: Float, y0: Float, x1: Float, y1: Float, colors: IntArray, stops: FloatArray?, tile: Shader.TileMode) : Shader() {
    constructor(x0: Float, y0: Float, x1: Float, y1: Float, color0: Int, color1: Int, tile: Shader.TileMode) : this(x0, y0, x1, y1, intArrayOf(color0, color1), null, tile)
}
class SweepGradient(cx: Float, cy: Float, colors: IntArray, stops: FloatArray?) : Shader()
object PorterDuff { enum class Mode { ADD, SRC_OVER, SRC_IN, SCREEN, CLEAR, DST_IN } }
open class Xfermode
class PorterDuffXfermode(mode: PorterDuff.Mode) : Xfermode()
class Typeface {
    companion object {
        @JvmField val DEFAULT = Typeface()
        @JvmField val DEFAULT_BOLD = Typeface()
        const val NORMAL = 0
        const val BOLD = 1
        const val ITALIC = 2
        const val BOLD_ITALIC = 3
        fun create(family: String?, style: Int): Typeface = DEFAULT
        fun create(base: Typeface?, style: Int): Typeface = DEFAULT
        fun create(base: Typeface?, weight: Int, italic: Boolean): Typeface = DEFAULT
    }
}
class Path {
    enum class Direction { CW, CCW }
    fun moveTo(x: Float, y: Float) {}
    fun lineTo(x: Float, y: Float) {}
    fun quadTo(x1: Float, y1: Float, x2: Float, y2: Float) {}
    fun cubicTo(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) {}
    fun arcTo(oval: RectF, start: Float, sweep: Float, forceMoveTo: Boolean) {}
    fun addCircle(x: Float, y: Float, r: Float, d: Direction) {}
    fun addRoundRect(rect: RectF, rx: Float, ry: Float, d: Direction) {}
    fun close() {}
    fun reset() {}
    fun transform(m: Matrix) {}
    fun addRect(l: Float, t: Float, r: Float, b: Float, d: Direction) {}
    fun addArc(oval: RectF, start: Float, sweep: Float) {}
    fun addRoundRect(l: Float, t: Float, r: Float, b: Float, rx: Float, ry: Float, d: Direction) {}
    fun rewind() {}
    fun rLineTo(dx: Float, dy: Float) {}
    fun rMoveTo(dx: Float, dy: Float) {}
}
open class PathEffect
class DashPathEffect(intervals: FloatArray, phase: Float) : PathEffect()
class Paint {
    constructor()
    constructor(flags: Int)
    enum class Style { FILL, STROKE, FILL_AND_STROKE }
    enum class Align { LEFT, CENTER, RIGHT }
    enum class Cap { BUTT, ROUND, SQUARE }
    enum class Join { MITER, ROUND, BEVEL }
    var color: Int = 0
    var alpha: Int = 255
    var style: Style = Style.FILL
    var strokeWidth: Float = 0f
    var colorFilter: ColorFilter? = null
    var strokeCap: Cap = Cap.BUTT
    var strokeJoin: Join = Join.MITER
    var textSize: Float = 0f
    var textAlign: Align = Align.LEFT
    var isFakeBoldText: Boolean = false
    var shader: Shader? = null
    var pathEffect: PathEffect? = null
    var xfermode: Xfermode? = null
    var typeface: Typeface? = null
    var letterSpacing: Float = 0f
    var fontFeatureSettings: String? = null
    var isAntiAlias: Boolean = false
    fun setShadowLayer(radius: Float, dx: Float, dy: Float, color: Int) {}
    fun clearShadowLayer() {}
    fun measureText(text: String): Float = 0f
    fun measureText(text: String, start: Int, end: Int): Float = 0f
    fun ascent(): Float = 0f
    fun descent(): Float = 0f
    var textSkewX: Float = 0f
    fun setARGB(a: Int, r: Int, g: Int, b: Int) {}
    fun measureText(text: CharArray, index: Int, count: Int): Float = 0f
    companion object { const val ANTI_ALIAS_FLAG = 1 }
}
class Canvas {
    fun save(): Int = 0
    fun restore() {}
    fun concat(m: Matrix) {}
    fun translate(dx: Float, dy: Float) {}
    fun scale(sx: Float, sy: Float) {}
    fun rotate(deg: Float) {}
    fun rotate(deg: Float, px: Float, py: Float) {}
    fun clipRect(l: Float, t: Float, r: Float, b: Float): Boolean = true
    fun clipRect(r: RectF): Boolean = true
    fun clipPath(p: Path): Boolean = true
    fun drawRect(r: RectF, p: Paint) {}
    fun drawRoundRect(r: RectF, rx: Float, ry: Float, p: Paint) {}
    fun drawOval(r: RectF, p: Paint) {}
    fun drawColor(color: Int) {}
    fun drawArc(l: Float, t: Float, r: Float, b: Float, start: Float, sweep: Float, useCenter: Boolean, p: Paint) {}
    fun saveLayerAlpha(l: Float, t: Float, r: Float, b: Float, alpha: Int): Int = 0
    fun drawRect(l: Float, t: Float, r: Float, b: Float, p: Paint) {}
    fun drawRoundRect(l: Float, t: Float, r: Float, b: Float, rx: Float, ry: Float, p: Paint) {}
    fun drawLine(x0: Float, y0: Float, x1: Float, y1: Float, p: Paint) {}
    fun drawCircle(cx: Float, cy: Float, radius: Float, p: Paint) {}
    fun drawPoints(pts: FloatArray, offset: Int, count: Int, p: Paint) {}
    fun drawArc(oval: RectF, start: Float, sweep: Float, useCenter: Boolean, p: Paint) {}
    fun drawPath(path: Path, p: Paint) {}
    fun drawText(text: String, x: Float, y: Float, p: Paint) {}
    fun drawText(text: String, start: Int, end: Int, x: Float, y: Float, p: Paint) {}
    fun drawText(text: CharArray, index: Int, count: Int, x: Float, y: Float, p: Paint) {}
}
