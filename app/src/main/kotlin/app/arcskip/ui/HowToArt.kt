package app.arcskip.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import app.arcskip.design.RimPlanet
import app.arcskip.design.Theme

/**
 * The picture on each How to play card: a 64 dp void tile with a hairline edge, and on it the idea of the step in motion (a ring shrinking, a
 * leap, a skip worth +3, the sweet-spot arc, the hazards), drawn on a 100 x 100 grid. One loop every 3.2 seconds while the view is on screen.
 */
class HowToArt(ctx: Context, private val scene: Int) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Ui.NUMBERS }
    private val planetArt = RimPlanet()
    private val arc = RectF()
    private val path = Path()
    private val tile = RectF()
    private val clip = Path()
    private var anim: ValueAnimator? = null

    /** Where the loop is, 0..1. The dev renderer sets it by hand; on a phone the animator below drives it. */
    var phase = 0.3f
        set(v) { field = v; invalidate() }

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val s = (64f * d).toInt()
        setMeasuredDimension(s, s)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 3200
            repeatCount = ValueAnimator.INFINITE
            interpolator = android.view.animation.LinearInterpolator()
            addUpdateListener { phase = it.animatedValue as Float }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        anim?.cancel()
        anim = null
        super.onDetachedFromWindow()
    }

    private fun planet(c: Canvas, x: Float, y: Float, r: Float) = planetArt.draw(c, x, y, r, 1.2f, 1f)

    private fun orb(c: Canvas, x: Float, y: Float, r: Float) {
        fill.color = Theme.alpha(Ui.ACCENT, 0.20f)
        c.drawCircle(x, y, r * 2.2f, fill)
        fill.color = Ui.BONE
        c.drawCircle(x, y, r, fill)
    }

    private fun ring(c: Canvas, x: Float, y: Float, r: Float, color: Int, w: Float = 1.2f) {
        line.color = color
        line.strokeWidth = w
        c.drawCircle(x, y, r, line)
    }

    private fun ease(t: Float): Float = t * t * (3f - 2f * t)

    /** A point of the cubic from (x0,y0) to (x3,y3) with controls (x1,y1) and (x2,y2) at t. */
    private fun bez(a: Float, b: Float, c: Float, e: Float, t: Float): Float { val u = 1f - t; return u * u * u * a + 3f * u * u * t * b + 3f * u * t * t * c + t * t * t * e }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val rad = 12f * d
        // the tile: void with a hairline
        fill.color = Ui.VOID
        tile.set(0f, 0f, w, h)
        c.drawRoundRect(tile, rad, rad, fill)
        c.save()
        clip.reset()
        clip.addRoundRect(tile, rad, rad, Path.Direction.CW)
        c.clipPath(clip)
        val s = minOf(w, h) / 100f
        c.scale(s, s)
        val p = phase
        val faint = Theme.alpha(Theme.INK, 0.22f)
        when (scene) {
            0 -> { // you orbit a planet while its ring shrinks
                planet(c, 50f, 50f, 12f)
                ring(c, 50f, 50f, 36f, faint)
                val r = 34f - 10f * p
                ring(c, 50f, 50f, r, Ui.ACCENT, 1.8f)
                val a = -0.8f + p * 6.2832f
                orb(c, 50f + r * Math.cos(a.toDouble()).toFloat(), 50f + r * Math.sin(a.toDouble()).toFloat(), 4f)
            }
            1 -> { // tap to leave the ring in a straight line
                planet(c, 26f, 74f, 8f)
                ring(c, 26f, 74f, 18f, Theme.alpha(Ui.ACCENT, 0.6f), 1.4f)
                planet(c, 76f, 26f, 8f)
                ring(c, 76f, 26f, 18f, faint)
                val q = ease(((p - 0.15f) / 0.7f).coerceIn(0f, 1f))
                val ox = 38f + 26f * q
                val oy = 62f - 26f * q
                line.color = Theme.alpha(Theme.INK, 0.55f); line.strokeWidth = 1.4f
                line.pathEffect = DashPathEffect(floatArrayOf(3f, 3f), 0f)
                path.reset(); path.moveTo(38f, 62f); path.lineTo(ox, oy)
                c.drawPath(path, line)
                line.pathEffect = null
                orb(c, ox, oy, 3.6f)
            }
            2 -> { // skipping a planet scores more: the skip, in gold
                planet(c, 22f, 76f, 7f); ring(c, 22f, 76f, 14f, faint)
                planet(c, 50f, 52f, 7f); ring(c, 50f, 52f, 14f, faint)
                planet(c, 78f, 28f, 7f); ring(c, 78f, 28f, 14f, Ui.ACCENT, 1.5f)
                val q = ease(((p - 0.1f) / 0.7f).coerceIn(0f, 1f))
                line.color = Ui.GOLD; line.strokeWidth = 1.5f
                path.reset(); path.moveTo(26f, 66f)
                val steps = 24
                for (i in 1..(steps * q).toInt()) { val t = i.toFloat() / steps; path.lineTo(bez(26f, 36f, 56f, 70f, t), bez(66f, 30f, 22f, 28f, t)) }
                c.drawPath(path, line)
                orb(c, bez(26f, 36f, 56f, 70f, q), bez(66f, 30f, 22f, 28f, q), 3.2f)
                text.color = Theme.alpha(Ui.GOLD, (0.4f + 0.6f * ease(((q - 0.4f) / 0.4f).coerceIn(0f, 1f)))); text.textSize = 14f
                c.drawText("+3", 36f, 40f, text)
            }
            3 -> { // the release window: let go inside the arc
                planet(c, 50f, 54f, 11f)
                ring(c, 50f, 54f, 30f, faint, 1.4f)
                line.color = Ui.GOLD; line.strokeWidth = 4f
                arc.set(20f, 24f, 80f, 84f)
                c.drawArc(arc, -80f, 40f, false, line)
                val a = -2.1f + p * 6.2832f
                val ox = 50f + 30f * Math.cos(a.toDouble()).toFloat()
                val oy = 54f + 30f * Math.sin(a.toDouble()).toFloat()
                orb(c, ox, oy, 4f)
                val deg = ((Math.toDegrees(a.toDouble()) % 360.0) + 360.0) % 360.0
                if (deg in 280.0..320.0) ring(c, ox, oy, 8.5f, Theme.alpha(Ui.GOLD, 0.9f), 1.4f)
            }
            else -> { // the hazards: red asteroid, indigo well, amber comet
                path.reset()
                val pts = floatArrayOf(0f, -9f, 8f, -5f, 9f, 3f, 3f, 9f, -6f, 7f, -9f, -2f)
                c.save()
                c.rotate(p * 360f, 24f, 32f)
                for (i in 0 until 6) {
                    val x = 24f + pts[i * 2]
                    val y = 32f + pts[i * 2 + 1]
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()
                line.color = Theme.HAZARD_RED; line.strokeWidth = 1.6f
                c.drawPath(path, line)
                c.restore()
                line.color = Theme.HAZARD_INDIGO; line.strokeWidth = 1.5f
                c.save(); c.rotate(-p * 360f, 76f, 36f)
                arc.set(62f, 22f, 90f, 50f); c.drawArc(arc, 20f, 240f, false, line)
                arc.set(68f, 28f, 84f, 44f); c.drawArc(arc, 100f, 240f, false, line)
                c.restore()
                val cxm = 22f + 56f * p
                for (k in 5 downTo 1) {
                    fill.color = Theme.alpha(Theme.HAZARD_AMBER, 0.10f + 0.12f * (6 - k))
                    c.drawCircle(cxm - k * 6f, 80f + k * 1.2f, 5f - k * 0.6f, fill)
                }
                fill.color = Theme.HAZARD_AMBER
                c.drawCircle(cxm, 80f, 3.6f, fill)
            }
        }
        c.restore()
        line.strokeWidth = 1f * d
        line.color = Theme.HAIR_DEFAULT
        tile.inset(0.5f * d, 0.5f * d)
        c.drawRoundRect(tile, rad, rad, line)
    }
}
