package app.arcskip.engine.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import app.arcskip.adaptive.LayoutPlan

/**
 * What is drawn behind the menu screens: the starfield, a large planet rising from the bottom with a glowing rim, and the orb gliding
 * round it on an orbit ring. Wall-clock animation only; the sim is not running and is not read.
 */
class MenuBackdrop(private val stars: Starfield, private val sprites: Sprites) {
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Color.WHITE }

    fun draw(c: Canvas, plan: LayoutPlan, nowNs: Long) {
        val w = plan.windowW
        val h = plan.windowH
        stars.draw(c, w, h, nowNs, 0, plan.density, (nowNs / 1_000_000L) * 0.045f)
        val t = (nowNs / 1_000_000L) * 0.001f
        val wf = w.toFloat()
        val hf = h.toFloat()
        val radius = minOf(wf * 1.15f, hf * 0.95f).coerceAtLeast(wf * 0.8f)
        val cx = wf * 0.58f
        val cy = hf + radius * 0.55f

        sprites.glow(c, Sprites.CYAN, cx, hf - radius * 0.2f, radius * 1.25f, 0.20f)
        sprites.sphere(c, 4, cx, cy, radius, 0.95f)
        // the thin bright edge of the atmosphere, brightest at the top
        for (k in 0 until 6) {
            ring.strokeWidth = (3 + (5 - k) * 3) * plan.density
            ring.color = Color.argb(14 + k * 8, 110, 220, 255)
            c.drawCircle(cx, cy, radius + (5 - k) * 2f * plan.density, ring)
        }
        ring.strokeWidth = 2.2f * plan.density
        ring.color = Color.argb(200, 190, 245, 255)
        c.drawCircle(cx, cy, radius, ring)

        // the orbit and the orb on it
        val orbitR = radius * 1.16f
        ring.strokeWidth = 1.6f * plan.density
        ring.color = Color.argb(110, 160, 140, 255)
        c.drawCircle(cx, cy, orbitR, ring)
        // the orb sweeps along the visible top of the orbit every ten seconds, fading in at one end and out at the other
        val u = (t * 0.1f) % 1f
        val env = Math.sin(Math.PI * u).toFloat()
        val head = -1.5708f + (u - 0.5f) * 1.5f
        for (k in 12 downTo 0) {
            val ang = head - k * 0.02f
            val x = cx + Math.cos(ang.toDouble()).toFloat() * orbitR
            val y = cy + Math.sin(ang.toDouble()).toFloat() * orbitR
            val q = 1f - k / 13f
            sprites.glow(c, Sprites.CYAN, x, y, (10f + 26f * q) * plan.density, 0.5f * q * q * env)
            if (k == 0) {
                fill.alpha = (255 * env).toInt()
                sprites.glow(c, Sprites.WHITE, x, y, 40f * plan.density, 0.45f * env)
                sprites.sphere(c, Sprites.BODY_ORB, x, y, 11f * plan.density, env)
            }
        }
    }
}
