package app.arcskip.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Shader
import android.graphics.drawable.Drawable

/**
 * The cut-corner outline every plate in the game shares (the "A3" look): the top-left and bottom-right corners are cut off at 45 degrees,
 * the other two stay square, like the panels of a game console menu. [Slant] is kept as the name callers know and now draws this shape.
 */
object Chamfer {
    fun path(p: Path, l: Float, t: Float, r: Float, b: Float, cut: Float) {
        val c = minOf(cut, (r - l) / 2f, (b - t) / 2f).coerceAtLeast(0f)
        p.reset()
        p.moveTo(l + c, t); p.lineTo(r, t); p.lineTo(r, b - c); p.lineTo(r - c, b); p.lineTo(l, b); p.lineTo(l, t + c); p.close()
    }

    /** The mirror: top-right and bottom-left corners cut. */
    fun pathBack(p: Path, l: Float, t: Float, r: Float, b: Float, cut: Float) {
        val c = minOf(cut, (r - l) / 2f, (b - t) / 2f).coerceAtLeast(0f)
        p.reset()
        p.moveTo(l, t); p.lineTo(r - c, t); p.lineTo(r, t + c); p.lineTo(r, b); p.lineTo(l + c, b); p.lineTo(l, b - c); p.close()
    }
}

/**
 * A panel background: a navy gradient inside a cut-corner outline whose 1 dp edge fades from cyan (top left) through violet to a faint
 * cyan (bottom right). [accent] (when not 0) replaces the edge with one flat colour, for a highlighted card.
 */
class ChamferDrawable(
    ctx: Context,
    private val cutDp: Float,
    private val top: Int = Ui.PANEL_TOP,
    private val bottom: Int = Ui.PANEL_BOTTOM,
    private val accent: Int = 0,
    private val strokeDp: Float = 1.2f,
) : Drawable() {
    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.MITER }
    private val path = Path()
    private var lastW = -1
    private var lastH = -1

    override fun draw(c: Canvas) {
        val b = bounds
        val w = b.width()
        val h = b.height()
        if (w <= 0 || h <= 0) return
        if (w != lastW || h != lastH) {
            lastW = w; lastH = h
            fill.shader = LinearGradient(0f, b.top.toFloat(), 0f, b.bottom.toFloat(), top, bottom, Shader.TileMode.CLAMP)
            edge.shader = if (accent != 0) null else LinearGradient(
                b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(),
                intArrayOf(Ui.EDGE_A, Ui.EDGE_B, Ui.EDGE_C), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP,
            )
        }
        val s = strokeDp * d
        edge.strokeWidth = s
        if (accent != 0) edge.color = accent
        Chamfer.path(path, b.left + s / 2f, b.top + s / 2f, b.right - s / 2f, b.bottom - s / 2f, cutDp * d)
        c.drawPath(path, fill)
        c.drawPath(path, edge)
    }

    override fun setAlpha(alpha: Int) { fill.alpha = alpha; edge.alpha = alpha }
    override fun setColorFilter(cf: ColorFilter?) { fill.colorFilter = cf; edge.colorFilter = cf }
    @Deprecated("Deprecated in Java") override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
