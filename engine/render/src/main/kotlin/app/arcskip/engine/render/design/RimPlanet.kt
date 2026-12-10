package app.arcskip.engine.render.design

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader

/**
 * A rim-lit planet. The body is a radial gradient whose centre sits at (-0.35 r, -0.35 r), from 1E293B through 0F172A to 05070B, so the
 * light comes from the top left. A 1.5dp rim runs round the edge, bright accent blue at the top left and gone by the far side.
 *
 * Both gradients are built once at radius 1 and the canvas is scaled to the planet's radius, so drawing any planet, anywhere, at any size,
 * allocates nothing. Pure decoration.
 */
class RimPlanet {
    private val body = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        shader = RadialGradient(-0.35f, -0.35f, 1.5f, intArrayOf(Theme.SLATE_LIFT, Theme.SLATE, Theme.VOID_EDGE), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
    }
    private val rimBlue = rimPaint(Theme.ACCENT)
    private val rimGold = rimPaint(Theme.GOLD)

    private fun rimPaint(argb: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        shader = LinearGradient(-0.7071f, -0.7071f, 0.7071f, 0.7071f, intArrayOf(Theme.withAlpha(argb, 1f), Theme.withAlpha(argb, 0f)), floatArrayOf(0f, 0.75f), Shader.TileMode.CLAMP)
    }

    /** Draws a planet of radius [r] at ([x], [y]). [rimPx] is the rim's width in canvas units; [alpha] is 0..1; [gold] tints the rim for Legacy. */
    fun draw(c: Canvas, x: Float, y: Float, r: Float, rimPx: Float, alpha: Float, gold: Boolean = false) {
        if (alpha <= 0f || r <= 0f) return
        val a = (255f * alpha).toInt().coerceIn(0, 255)
        val rim = if (gold) rimGold else rimBlue
        body.alpha = a
        rim.alpha = a
        c.save()
        c.translate(x, y)
        c.scale(r, r)
        c.drawCircle(0f, 0f, 1f, body)
        val w = rimPx / r // the canvas is scaled by r, so the stroke is too
        rim.strokeWidth = w
        c.drawCircle(0f, 0f, 1f - w / 2f, rim)
        c.restore()
    }
}
