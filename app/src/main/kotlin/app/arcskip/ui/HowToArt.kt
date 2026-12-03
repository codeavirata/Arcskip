package app.arcskip.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View

/** The small picture on each How to play card, drawn on a 100 x 100 grid: the idea of the step, not a screenshot. */
class HowToArt(ctx: Context, private val scene: Int) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val body = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        shader = RadialGradient(-0.35f, -0.4f, 1.6f, intArrayOf(Color.rgb(190, 235, 255), Color.rgb(70, 130, 220), Color.rgb(14, 22, 70)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
    }
    private val orb = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        shader = RadialGradient(-0.3f, -0.35f, 1.3f, intArrayOf(Color.WHITE, Color.rgb(160, 215, 255), Color.rgb(40, 70, 150)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif-medium", Typeface.BOLD) }
    private val arc = RectF()
    private val path = Path()

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val s = (84f * d).toInt()
        setMeasuredDimension(s, s)
    }

    private fun planet(c: Canvas, x: Float, y: Float, r: Float) {
        c.save(); c.translate(x, y); c.scale(r, r); c.drawCircle(0f, 0f, 1f, body); c.restore()
    }

    private fun orb(c: Canvas, x: Float, y: Float, r: Float) {
        fill.color = 0x4478E6FF
        c.drawCircle(x, y, r * 2.2f, fill)
        c.save(); c.translate(x, y); c.scale(r, r); c.drawCircle(0f, 0f, 1f, orb); c.restore()
    }

    private fun ring(c: Canvas, x: Float, y: Float, r: Float, color: Int, w: Float = 2.2f) {
        line.color = color
        line.strokeWidth = w
        c.drawCircle(x, y, r, line)
    }

    override fun onDraw(c: Canvas) {
        val s = minOf(width, height) / 100f
        c.save()
        c.scale(s, s)
        // card well
        fill.color = 0x180B1A44
        c.drawRoundRect(0f, 0f, 100f, 100f, 18f, 18f, fill)
        when (scene) {
            0 -> { // you orbit a planet; the ring shrinks
                planet(c, 50f, 50f, 12f)
                ring(c, 50f, 50f, 34f, 0x556FE7FF, 1.6f)
                ring(c, 50f, 50f, 26f, Ui.CYAN)
                orb(c, 50f + 26f * 0.707f, 50f - 26f * 0.707f, 4.2f)
                line.color = 0x99FFFFFF.toInt(); line.strokeWidth = 1.6f
                arc.set(24f, 24f, 76f, 76f)
                c.drawArc(arc, 20f, 50f, false, line)
            }
            1 -> { // tap to leave the ring in a straight line
                planet(c, 28f, 72f, 8f)
                ring(c, 28f, 72f, 18f, Ui.CYAN)
                planet(c, 74f, 28f, 8f)
                ring(c, 74f, 28f, 18f, 0x886FE7FF.toInt())
                line.color = 0xCCFFFFFF.toInt(); line.strokeWidth = 1.8f
                path.reset(); path.moveTo(40f, 60f); path.lineTo(60f, 40f)
                c.drawPath(path, line)
                orb(c, 41f, 59f, 3.8f)
                line.color = 0x886FE7FF.toInt(); line.strokeWidth = 1.4f
                c.drawCircle(18f, 88f, 5f, line)
                c.drawCircle(18f, 88f, 9f, line)
            }
            2 -> { // skipping a planet scores more
                planet(c, 22f, 76f, 7f); ring(c, 22f, 76f, 14f, 0x666FE7FF)
                planet(c, 50f, 52f, 7f); ring(c, 50f, 52f, 14f, 0x666FE7FF)
                planet(c, 78f, 28f, 7f); ring(c, 78f, 28f, 14f, Ui.CYAN)
                line.color = Ui.GOLD; line.strokeWidth = 2.2f
                arc.set(8f, 8f, 92f, 92f)
                path.reset(); path.moveTo(26f, 66f); path.cubicTo(36f, 30f, 56f, 22f, 70f, 28f)
                c.drawPath(path, line)
                text.color = Ui.GOLD; text.textSize = 15f
                c.drawText("+3", 36f, 40f, text)
            }
            3 -> { // the gold arc: release inside it
                planet(c, 50f, 54f, 11f)
                ring(c, 50f, 54f, 30f, 0x666FE7FF, 1.8f)
                line.color = Ui.GOLD; line.strokeWidth = 6f
                arc.set(20f, 24f, 80f, 84f)
                c.drawArc(arc, -80f, 40f, false, line)
                orb(c, 50f + 30f * Math.cos(-1.05).toFloat(), 54f + 30f * Math.sin(-1.05).toFloat(), 4f)
                ring(c, 50f + 30f * Math.cos(-1.05).toFloat(), 54f + 30f * Math.sin(-1.05).toFloat(), 8.5f, 0xAA6FFFFF.toInt(), 1.6f)
            }
            else -> { // dangers and helpers: asteroid, well, comet
                // asteroid
                fill.color = Color.rgb(120, 112, 134)
                path.reset()
                val pts = floatArrayOf(0f, -9f, 8f, -5f, 9f, 3f, 3f, 9f, -6f, 7f, -9f, -2f)
                for (i in 0 until 6) {
                    val x = 24f + pts[i * 2]
                    val y = 32f + pts[i * 2 + 1]
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()
                c.drawPath(path, fill)
                line.color = Color.rgb(255, 96, 96); line.strokeWidth = 1.8f
                c.drawPath(path, line)
                // well
                line.color = 0xFF9B7BFF.toInt(); line.strokeWidth = 2f
                arc.set(62f, 22f, 90f, 50f); c.drawArc(arc, 20f, 240f, false, line)
                arc.set(68f, 28f, 84f, 44f); c.drawArc(arc, 100f, 240f, false, line)
                fill.color = 0xFF140A3C.toInt(); c.drawCircle(76f, 36f, 3.4f, fill)
                // comet
                for (k in 5 downTo 1) {
                    fill.color = (0x30 * (6 - k) / 5 shl 24) or 0x00FFD23C
                    c.drawCircle(50f - k * 6f, 80f + k * 2.4f, 5f - k * 0.6f, fill)
                }
                fill.color = 0xFFFFF8DC.toInt(); c.drawCircle(50f, 78f, 4.4f, fill)
            }
        }
        c.restore()
    }
}
