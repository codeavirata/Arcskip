package app.arcskip.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import app.arcskip.design.RimPlanet
import app.arcskip.design.Theme

/** The small picture on each How to play card, drawn on a 100 x 100 grid in hairlines: the idea of the step, not a screenshot. */
class HowToArt(ctx: Context, private val scene: Int) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Ui.NUMBERS }
    private val planetArt = RimPlanet()
    private val arc = RectF()
    private val path = Path()

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val s = (84f * d).toInt()
        setMeasuredDimension(s, s)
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

    override fun onDraw(c: Canvas) {
        val s = minOf(width, height) / 100f
        c.save()
        c.scale(s, s)
        val faint = Theme.alpha(Theme.INK, 0.22f)
        when (scene) {
            0 -> { // you orbit a planet
                planet(c, 50f, 50f, 12f)
                ring(c, 50f, 50f, 34f, faint)
                ring(c, 50f, 50f, 26f, Ui.ACCENT, 1.5f)
                orb(c, 50f + 26f * 0.707f, 50f - 26f * 0.707f, 4f)
                line.color = Theme.alpha(Theme.INK, 0.6f); line.strokeWidth = 1.5f
                arc.set(24f, 24f, 76f, 76f)
                c.drawArc(arc, 20f, 50f, false, line)
            }
            1 -> { // tap to leave the ring in a straight line
                planet(c, 28f, 72f, 8f)
                ring(c, 28f, 72f, 18f, Ui.ACCENT, 1.5f)
                planet(c, 74f, 28f, 8f)
                ring(c, 74f, 28f, 18f, faint)
                line.color = Theme.alpha(Theme.INK, 0.8f); line.strokeWidth = 1.5f
                path.reset(); path.moveTo(40f, 60f); path.lineTo(60f, 40f)
                c.drawPath(path, line)
                orb(c, 41f, 59f, 3.6f)
                ring(c, 18f, 88f, 5f, Theme.alpha(Ui.ACCENT, 0.7f), 1.2f)
                ring(c, 18f, 88f, 9f, Theme.alpha(Ui.ACCENT, 0.4f), 1.2f)
            }
            2 -> { // skipping a planet scores more: the skip, in gold
                planet(c, 22f, 76f, 7f); ring(c, 22f, 76f, 14f, faint)
                planet(c, 50f, 52f, 7f); ring(c, 50f, 52f, 14f, faint)
                planet(c, 78f, 28f, 7f); ring(c, 78f, 28f, 14f, Ui.ACCENT, 1.5f)
                line.color = Ui.GOLD; line.strokeWidth = 1.5f
                path.reset(); path.moveTo(26f, 66f); path.cubicTo(36f, 30f, 56f, 22f, 70f, 28f)
                c.drawPath(path, line)
                text.color = Ui.GOLD; text.textSize = 13f
                c.drawText("+3", 34f, 40f, text)
            }
            3 -> { // the release window: let go inside the arc
                planet(c, 50f, 54f, 11f)
                ring(c, 50f, 54f, 30f, faint, 1.4f)
                line.color = Ui.GOLD; line.strokeWidth = 4f
                arc.set(20f, 24f, 80f, 84f)
                c.drawArc(arc, -80f, 40f, false, line)
                val ox = 50f + 30f * Math.cos(-1.05).toFloat()
                val oy = 54f + 30f * Math.sin(-1.05).toFloat()
                orb(c, ox, oy, 4f)
                ring(c, ox, oy, 8.5f, Theme.alpha(Ui.ACCENT, 0.8f), 1.2f)
            }
            else -> { // the three hazards: red asteroid, indigo well, amber comet
                path.reset()
                val pts = floatArrayOf(0f, -9f, 8f, -5f, 9f, 3f, 3f, 9f, -6f, 7f, -9f, -2f)
                for (i in 0 until 6) {
                    val x = 24f + pts[i * 2]
                    val y = 32f + pts[i * 2 + 1]
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()
                line.color = Theme.HAZARD_RED; line.strokeWidth = 1.5f
                c.drawPath(path, line)
                line.color = Theme.HAZARD_INDIGO; line.strokeWidth = 1.5f
                arc.set(62f, 22f, 90f, 50f); c.drawArc(arc, 20f, 240f, false, line)
                arc.set(68f, 28f, 84f, 44f); c.drawArc(arc, 100f, 240f, false, line)
                for (k in 5 downTo 1) {
                    fill.color = Theme.alpha(Theme.HAZARD_AMBER, 0.10f + 0.12f * (6 - k))
                    c.drawCircle(50f - k * 6f, 80f + k * 2.4f, 5f - k * 0.6f, fill)
                }
                fill.color = Theme.HAZARD_AMBER
                c.drawCircle(50f, 78f, 3.6f, fill)
            }
        }
        c.restore()
    }
}
