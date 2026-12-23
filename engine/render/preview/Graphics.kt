package android.graphics

import java.awt.AlphaComposite
import java.awt.BasicStroke
import java.awt.Font
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.geom.AffineTransform
import java.awt.geom.Arc2D
import java.awt.geom.Ellipse2D
import java.awt.geom.Line2D
import java.awt.geom.Path2D
import java.awt.geom.RoundRectangle2D

/** A Java2D stand-in for the handful of android.graphics classes the renderer uses. For rendering previews only, not shipped. */
class RectF {
    constructor()
    constructor(l: Float, t: Float, r: Float, b: Float) { set(l, t, r, b) }
    @JvmField var left = 0f; @JvmField var top = 0f; @JvmField var right = 0f; @JvmField var bottom = 0f
    fun set(l: Float, t: Float, r: Float, b: Float) { left = l; top = t; right = r; bottom = b }
    fun width(): Float = right - left
    fun height(): Float = bottom - top
    fun centerX(): Float = (left + right) / 2f
    fun centerY(): Float = (top + bottom) / 2f
    fun set(r: RectF) { set(r.left, r.top, r.right, r.bottom) }
    fun inset(dx: Float, dy: Float) { left += dx; top += dy; right -= dx; bottom -= dy }
    fun offset(dx: Float, dy: Float) { left += dx; right += dx; top += dy; bottom += dy }
    fun contains(x: Float, y: Float): Boolean = x >= left && x < right && y >= top && y < bottom
}
class Rect { @JvmField var left = 0; @JvmField var top = 0; @JvmField var right = 0; @JvmField var bottom = 0; fun width(): Int = right - left; fun height(): Int = bottom - top }
class Matrix {
    val at = AffineTransform()
    fun setValues(v: FloatArray) { at.setTransform(v[0].toDouble(), v[3].toDouble(), v[1].toDouble(), v[4].toDouble(), v[2].toDouble(), v[5].toDouble()) }
    fun setTranslate(dx: Float, dy: Float) { at.setToTranslation(dx.toDouble(), dy.toDouble()) }
    fun setScale(sx: Float, sy: Float) { at.setToScale(sx.toDouble(), sy.toDouble()) }
    fun postRotate(deg: Float, px: Float, py: Float): Boolean { at.preConcatenate(AffineTransform.getRotateInstance(Math.toRadians(deg.toDouble()), px.toDouble(), py.toDouble())); return true }
    fun postTranslate(dx: Float, dy: Float): Boolean { at.preConcatenate(AffineTransform.getTranslateInstance(dx.toDouble(), dy.toDouble())); return true }
}
object Color {
    const val BLACK = -16777216
    const val WHITE = -1
    const val TRANSPARENT = 0
    fun rgb(r: Int, g: Int, b: Int): Int = (255 shl 24) or ((r and 255) shl 16) or ((g and 255) shl 8) or (b and 255)
    fun argb(a: Int, r: Int, g: Int, b: Int): Int = ((a and 255) shl 24) or ((r and 255) shl 16) or ((g and 255) shl 8) or (b and 255)
    fun alpha(c: Int): Int = c ushr 24
    fun HSVToColor(alpha: Int, hsv: FloatArray): Int = (alpha shl 24) or (java.awt.Color.HSBtoRGB(hsv[0] / 360f, hsv[1], hsv[2]) and 0xFFFFFF)
    fun red(c: Int): Int = (c shr 16) and 255
    fun green(c: Int): Int = (c shr 8) and 255
    fun blue(c: Int): Int = c and 255
}
abstract class Shader {
    enum class TileMode { CLAMP, REPEAT, MIRROR }
    fun setLocalMatrix(m: Matrix) {}
    abstract fun make(): java.awt.Paint
}
private fun awt(c: Int) = java.awt.Color((c shr 16) and 255, (c shr 8) and 255, c and 255, (c ushr 24) and 255)
private fun stopsOf(colors: IntArray, stops: FloatArray?): FloatArray {
    val f = stops?.copyOf() ?: FloatArray(colors.size) { it.toFloat() / (colors.size - 1) }
    for (i in 1 until f.size) if (f[i] <= f[i - 1]) f[i] = f[i - 1] + 1e-4f
    return f
}
class RadialGradient(val cx: Float, val cy: Float, val radius: Float, val colors: IntArray, val stops: FloatArray?, val tile: TileMode) : Shader() {
    constructor(cx: Float, cy: Float, radius: Float, centerColor: Int, edgeColor: Int, tile: TileMode) : this(cx, cy, radius, intArrayOf(centerColor, edgeColor), null, tile)
    override fun make(): java.awt.Paint = java.awt.RadialGradientPaint(cx, cy, radius, stopsOf(colors, stops), Array(colors.size) { awt(colors[it]) })
}
class LinearGradient(val x0: Float, val y0: Float, val x1: Float, val y1: Float, val colors: IntArray, val stops: FloatArray?, val tile: TileMode) : Shader() {
    constructor(x0: Float, y0: Float, x1: Float, y1: Float, c0: Int, c1: Int, tile: TileMode) : this(x0, y0, x1, y1, intArrayOf(c0, c1), null, tile)
    override fun make(): java.awt.Paint = if (x0 == x1 && y0 == y1) awt(colors.last()) else java.awt.LinearGradientPaint(x0, y0, x1, y1, stopsOf(colors, stops), Array(colors.size) { awt(colors[it]) })
}
class SweepGradient(cx: Float, cy: Float, colors: IntArray, stops: FloatArray?) : Shader() { override fun make(): java.awt.Paint = java.awt.Color(0, 0, 0, 0) }
object PorterDuff { enum class Mode { ADD, SRC_OVER, SRC_IN, SCREEN, CLEAR, DST_IN } }
open class Xfermode
class PorterDuffXfermode(val mode: PorterDuff.Mode) : Xfermode()
class Typeface(val family: String = "SansSerif", val bold: Boolean = false, val face: Font? = null) {
    companion object {
        /** Dev-only: a face from one of the app's own font files. */
        fun ofFile(path: String): Typeface = Typeface(face = Font.createFont(Font.TRUETYPE_FONT, java.io.File(path)))
        /** Dev-only: what ArcSkipApp does at start-up, from the files in app/src/main/res/font. */
        fun installAppFonts(dir: String = "app/src/main/res/font") = app.arcskip.design.Theme.installFonts(ofFile("$dir/unbounded_semibold.ttf"), ofFile("$dir/figtree_medium.ttf"), ofFile("$dir/figtree_bold.ttf"))

        @JvmField val DEFAULT = Typeface()
        @JvmField val DEFAULT_BOLD = Typeface("SansSerif", true)
        const val NORMAL = 0
        const val BOLD = 1
        const val ITALIC = 2
        const val BOLD_ITALIC = 3
        fun create(family: String?, style: Int): Typeface = Typeface(if (family != null && family.contains("mono")) "Monospaced" else "SansSerif", style and 1 != 0)
        fun create(base: Typeface?, style: Int): Typeface = Typeface(base?.family ?: "SansSerif", style and 1 != 0)
        fun create(base: Typeface?, weight: Int, italic: Boolean): Typeface = Typeface(base?.family ?: "SansSerif", weight >= 600)
    }
}
class Path {
    enum class Direction { CW, CCW }
    val p = Path2D.Float()
    fun moveTo(x: Float, y: Float) { p.moveTo(x.toDouble(), y.toDouble()) }
    fun lineTo(x: Float, y: Float) { if (p.currentPoint == null) p.moveTo(x.toDouble(), y.toDouble()) else p.lineTo(x.toDouble(), y.toDouble()) }
    fun quadTo(x1: Float, y1: Float, x2: Float, y2: Float) { p.quadTo(x1.toDouble(), y1.toDouble(), x2.toDouble(), y2.toDouble()) }
    fun cubicTo(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) { p.curveTo(x1.toDouble(), y1.toDouble(), x2.toDouble(), y2.toDouble(), x3.toDouble(), y3.toDouble()) }
    fun arcTo(oval: RectF, start: Float, sweep: Float, forceMoveTo: Boolean) {
        val a = Arc2D.Float(oval.left, oval.top, oval.width(), oval.height(), -start, -sweep, Arc2D.OPEN)
        p.append(a, !forceMoveTo)
    }
    fun addCircle(x: Float, y: Float, r: Float, d: Direction) { p.append(Ellipse2D.Float(x - r, y - r, 2 * r, 2 * r), false) }
    fun addRoundRect(rect: RectF, rx: Float, ry: Float, d: Direction) { p.append(RoundRectangle2D.Float(rect.left, rect.top, rect.width(), rect.height(), rx * 2, ry * 2), false) }
    fun close() { p.closePath() }
    fun reset() { p.reset() }
    fun transform(m: Matrix) { p.transform(m.at) }
}
open class PathEffect
class DashPathEffect(val intervals: FloatArray, val phase: Float) : PathEffect()
private val measureG: Graphics2D = java.awt.image.BufferedImage(1, 1, 2).createGraphics()
private val fontNames: Set<String> = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().availableFontFamilyNames.toSet()
/** The phone's faces are Inter-like sans and a JetBrains-like mono: use the closest installed ones so a preview wraps text about as the phone will. */
private fun familyOf(f: String): String = when (f) {
    "SansSerif" -> if ("Inter" in fontNames) "Inter" else "SansSerif"
    "Monospaced" -> if ("DejaVu Sans Mono" in fontNames) "DejaVu Sans Mono" else "Monospaced"
    else -> f
}
class Paint {
    constructor()
    constructor(flags: Int)
    enum class Style { FILL, STROKE, FILL_AND_STROKE }
    enum class Align { LEFT, CENTER, RIGHT }
    enum class Cap { BUTT, ROUND, SQUARE }
    enum class Join { MITER, ROUND, BEVEL }
    var argb = -16777216
    var color: Int
        get() = (argb and 0x00FFFFFF) or (alpha shl 24)
        set(v) { argb = v; alpha = v ushr 24 }
    var alpha: Int = 255
    var style: Style = Style.FILL
    var strokeWidth: Float = 0f
    var colorFilter: ColorFilter? = null
    var strokeCap: Cap = Cap.BUTT
    var strokeJoin: Join = Join.MITER
    var textSize: Float = 12f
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
    fun font(): Font = typeface?.face?.deriveFont(textSize) ?: Font(familyOf(typeface?.family ?: "SansSerif"), if (isFakeBoldText || typeface?.bold == true) Font.BOLD else Font.PLAIN, 1).deriveFont(textSize)
    fun measureText(text: String): Float {
        return measureG.getFontMetrics(font()).stringWidth(text).toFloat() + letterSpacing * textSize * text.length
    }
    fun measureText(text: CharArray, index: Int, count: Int): Float = measureText(String(text, index, count))
    fun ascent(): Float = -textSize * 0.93f
    fun descent(): Float = textSize * 0.24f
    companion object { const val ANTI_ALIAS_FLAG = 1 }
}
class Canvas(val g: Graphics2D? = null) {
    private val stack = ArrayList<Pair<AffineTransform, java.awt.Shape?>>()
    fun save(): Int { g?.let { stack.add(Pair(it.transform, it.clip)) }; return stack.size }
    fun restore() { g?.let { if (stack.isNotEmpty()) { val s = stack.removeAt(stack.size - 1); it.transform = s.first; it.clip = s.second } } }
    fun concat(m: Matrix) { g?.transform(m.at) }
    fun translate(dx: Float, dy: Float) { g?.translate(dx.toDouble(), dy.toDouble()) }
    fun scale(sx: Float, sy: Float) { g?.scale(sx.toDouble(), sy.toDouble()) }
    fun rotate(deg: Float) { g?.rotate(Math.toRadians(deg.toDouble())) }
    fun rotate(deg: Float, px: Float, py: Float) { g?.rotate(Math.toRadians(deg.toDouble()), px.toDouble(), py.toDouble()) }
    fun clipRect(l: Float, t: Float, r: Float, b: Float): Boolean { g?.clipRect(l.toInt(), t.toInt(), (r - l).toInt(), (b - t).toInt()); return true }

    private fun setup(p: Paint, fillMode: Boolean) {
        val g = g ?: return
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        val sh = p.shader
        if (sh != null) {
            g.paint = sh.make()
            g.composite = AlphaComposite.getInstance(AlphaComposite.SRC_OVER, (p.alpha / 255f).coerceIn(0f, 1f))
        } else {
            g.paint = java.awt.Color((p.argb shr 16) and 255, (p.argb shr 8) and 255, p.argb and 255, p.alpha.coerceIn(0, 255))
            g.composite = AlphaComposite.SrcOver
        }
        if (!fillMode) {
            val cap = when (p.strokeCap) { Paint.Cap.ROUND -> BasicStroke.CAP_ROUND; Paint.Cap.SQUARE -> BasicStroke.CAP_SQUARE; else -> BasicStroke.CAP_BUTT }
            val join = when (p.strokeJoin) { Paint.Join.ROUND -> BasicStroke.JOIN_ROUND; Paint.Join.BEVEL -> BasicStroke.JOIN_BEVEL; else -> BasicStroke.JOIN_MITER }
            val dash = (p.pathEffect as? DashPathEffect)
            val w = if (p.strokeWidth <= 0f) 0.001f else p.strokeWidth
            g.stroke = if (dash != null) BasicStroke(w, cap, join, 4f, dash.intervals, dash.phase) else BasicStroke(w, cap, join, 4f)
        }
    }
    private fun draw(s: java.awt.Shape, p: Paint) {
        val g = g ?: return
        if (p.style == Paint.Style.FILL || p.style == Paint.Style.FILL_AND_STROKE) { setup(p, true); g.fill(s) }
        if (p.style == Paint.Style.STROKE || p.style == Paint.Style.FILL_AND_STROKE) { setup(p, false); g.draw(s) }
    }
    fun drawRect(l: Float, t: Float, r: Float, b: Float, p: Paint) = draw(java.awt.geom.Rectangle2D.Float(l, t, r - l, b - t), p)
    fun drawRect(r: RectF, p: Paint) = drawRect(r.left, r.top, r.right, r.bottom, p)
    fun drawRoundRect(r: RectF, rx: Float, ry: Float, p: Paint) = drawRoundRect(r.left, r.top, r.right, r.bottom, rx, ry, p)
    fun drawOval(r: RectF, p: Paint) = draw(Ellipse2D.Float(r.left, r.top, r.width(), r.height()), p)
    fun clipRect(r: RectF): Boolean = clipRect(r.left, r.top, r.right, r.bottom)
    fun clipPath(p: Path): Boolean { g?.clip(p.p); return true }
    fun drawColor(color: Int) {}
    fun drawArc(l: Float, t: Float, r: Float, b: Float, start: Float, sweep: Float, useCenter: Boolean, p: Paint) { val o = RectF(l, t, r, b); drawArc(o, start, sweep, useCenter, p) }
    fun saveLayerAlpha(l: Float, t: Float, r: Float, b: Float, alpha: Int): Int = save()
    fun drawRoundRect(l: Float, t: Float, r: Float, b: Float, rx: Float, ry: Float, p: Paint) = draw(RoundRectangle2D.Float(l, t, r - l, b - t, rx * 2, ry * 2), p)
    fun drawLine(x0: Float, y0: Float, x1: Float, y1: Float, p: Paint) { val g = g ?: return; setup(p, false); g.draw(Line2D.Float(x0, y0, x1, y1)) }
    fun drawCircle(cx: Float, cy: Float, radius: Float, p: Paint) = draw(Ellipse2D.Float(cx - radius, cy - radius, radius * 2, radius * 2), p)
    fun drawPoints(pts: FloatArray, offset: Int, count: Int, p: Paint) {}
    fun drawArc(oval: RectF, start: Float, sweep: Float, useCenter: Boolean, p: Paint) = draw(Arc2D.Float(oval.left, oval.top, oval.width(), oval.height(), -start, -sweep, if (useCenter) Arc2D.PIE else Arc2D.OPEN), p)
    fun drawPath(path: Path, p: Paint) = draw(path.p, p)
    fun drawText(text: String, x: Float, y: Float, p: Paint) {
        val g = g ?: return
        setup(p, true)
        g.font = p.font()
        val fm = g.fontMetrics
        // letter spacing: draw glyph by glyph
        val sp = p.letterSpacing * p.textSize
        val total = fm.stringWidth(text) + sp * text.length
        var cx = when (p.textAlign) { Paint.Align.CENTER -> x - total / 2f; Paint.Align.RIGHT -> x - total; else -> x }
        for (ch in text) { g.drawString(ch.toString(), cx, y); cx += fm.charWidth(ch) + sp }
    }
    fun drawText(text: String, start: Int, end: Int, x: Float, y: Float, p: Paint) = drawText(text.substring(start, end), x, y, p)
    fun drawText(text: CharArray, index: Int, count: Int, x: Float, y: Float, p: Paint) = drawText(String(text, index, count), x, y, p)
}
