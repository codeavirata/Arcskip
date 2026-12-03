package app.arcskip.engine.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import app.arcskip.adaptive.LayoutPlan

/**
 * What is drawn behind the menu screens: the starfield and a large black planet rising from the bottom with a thin yellow rim. Wall-clock animation only; the sim is not running and is not read.
 */
class MenuBackdrop(private val stars: Starfield, private val sprites: Sprites) {
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Color.WHITE }

    fun draw(c: Canvas, plan: LayoutPlan, nowNs: Long) {
        val w = plan.windowW
        val h = plan.windowH
        stars.draw(c, w, h, nowNs, 0, plan.density, (nowNs / 1_000_000L) * 0.045f)
        val wf = w.toFloat()
        val hf = h.toFloat()
        val radius = minOf(wf * 1.15f, hf * 0.95f).coerceAtLeast(wf * 0.8f)
        val cx = wf * 0.58f
        val cy = hf + radius * 0.55f

        // arcade black: a black planet rising from the bottom, lit only by a thin yellow rim (the Home screen draws its own hero planet above it)
        fill.color = Color.BLACK
        c.drawCircle(cx, cy, radius, fill)
        for (k in 0 until 5) {
            ring.strokeWidth = (2f + k * 3f) * plan.density
            ring.color = Color.argb(150 - k * 28, 255, 208, 0)
            c.drawCircle(cx, cy, radius - ring.strokeWidth / 2f, ring)
        }
        ring.strokeWidth = 1.4f * plan.density
        ring.color = Color.argb(220, 255, 255, 255)
        c.drawCircle(cx, cy, radius - plan.density, ring)
    }
}
