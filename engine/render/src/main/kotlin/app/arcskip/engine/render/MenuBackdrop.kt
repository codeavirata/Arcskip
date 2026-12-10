package app.arcskip.engine.render

import android.graphics.Canvas
import app.arcskip.adaptive.LayoutPlan
import app.arcskip.engine.render.design.RimPlanet
import app.arcskip.engine.render.design.Theme

/**
 * What is drawn behind the menu screens: the void with its three star layers, and one large rim-lit planet rising from the bottom edge.
 * Wall-clock animation only; the sim is not running and is not read.
 */
class MenuBackdrop(private val stars: Starfield) {
    private val planet = RimPlanet()

    fun draw(c: Canvas, plan: LayoutPlan, nowNs: Long) {
        val w = plan.windowW
        val h = plan.windowH
        stars.draw(c, w, h, nowNs, 0, plan.density, (nowNs / 1_000_000L) * 0.045f)
        val wf = w.toFloat()
        val hf = h.toFloat()
        val radius = minOf(wf * 1.15f, hf * 0.95f).coerceAtLeast(wf * 0.8f)
        planet.draw(c, wf * 0.58f, hf + radius * 0.55f, radius, Theme.RIM_DP * plan.density, 1f)
    }
}
