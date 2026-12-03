package app.arcskip.engine.render

import android.graphics.Canvas
import app.arcskip.adaptive.LayoutPlan

/**
 * What is drawn behind the menu screens: the black star field and nothing else (the Home screen draws its own hero planet). Wall-clock animation only; the sim is not running and is not read.
 */
class MenuBackdrop(private val stars: Starfield, private val sprites: Sprites) {
    fun draw(c: Canvas, plan: LayoutPlan, nowNs: Long) {
        val w = plan.windowW
        val h = plan.windowH
        stars.draw(c, w, h, nowNs, 0, plan.density, (nowNs / 1_000_000L) * 0.045f, withPlanets = false)
    }
}
