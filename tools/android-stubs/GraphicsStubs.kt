package android.graphics
class RectF { fun set(l: Float, t: Float, r: Float, b: Float) {} }
class Rect { @JvmField var left = 0; @JvmField var top = 0; @JvmField var right = 0; @JvmField var bottom = 0 }
class Matrix { fun setValues(v: FloatArray) {} }
object Color {
    const val BLACK = -16777216
    const val WHITE = -1
    fun rgb(r: Int, g: Int, b: Int): Int = 0
    fun argb(a: Int, r: Int, g: Int, b: Int): Int = 0
}
class Paint {
    constructor()
    constructor(flags: Int)
    enum class Style { FILL, STROKE, FILL_AND_STROKE }
    enum class Align { LEFT, CENTER, RIGHT }
    enum class Cap { BUTT, ROUND, SQUARE }
    var color: Int = 0
    var alpha: Int = 255
    var style: Style = Style.FILL
    var strokeWidth: Float = 0f
    var strokeCap: Cap = Cap.BUTT
    var textSize: Float = 0f
    var textAlign: Align = Align.LEFT
    var isFakeBoldText: Boolean = false
    companion object { const val ANTI_ALIAS_FLAG = 1 }
}
class Canvas {
    fun save(): Int = 0
    fun restore() {}
    fun concat(m: Matrix) {}
    fun clipRect(l: Float, t: Float, r: Float, b: Float): Boolean = true
    fun drawRect(l: Float, t: Float, r: Float, b: Float, p: Paint) {}
    fun drawRoundRect(l: Float, t: Float, r: Float, b: Float, rx: Float, ry: Float, p: Paint) {}
    fun drawLine(x0: Float, y0: Float, x1: Float, y1: Float, p: Paint) {}
    fun drawCircle(cx: Float, cy: Float, radius: Float, p: Paint) {}
    fun drawArc(oval: RectF, start: Float, sweep: Float, useCenter: Boolean, p: Paint) {}
    fun drawText(text: String, start: Int, end: Int, x: Float, y: Float, p: Paint) {}
    fun drawText(text: CharArray, index: Int, count: Int, x: Float, y: Float, p: Paint) {}
}
