package app.arcskip.engine.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader

/**
 * Soft glows and shaded spheres, drawn from gradients that are built once with a radius of 1 and then moved and scaled with the canvas
 * matrix. So drawing a glow or a planet anywhere, at any size, allocates nothing. Pure decoration: nothing here reads or changes the sim.
 */
class Sprites {
    private val glows = Array(GLOW_COLORS.size) { i ->
        val c = GLOW_COLORS[i]
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                0f, 0f, 1f,
                intArrayOf(Color.argb(190, Color.red(c), Color.green(c), Color.blue(c)), Color.argb(70, Color.red(c), Color.green(c), Color.blue(c)), Color.argb(0, Color.red(c), Color.green(c), Color.blue(c))),
                floatArrayOf(0f, 0.38f, 1f), Shader.TileMode.CLAMP,
            )
            xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD) // overlapping glows add up, which is what makes neon look bright
        }
    }

    private val bodies = Array(BODY_COLORS.size) { i ->
        val b = BODY_COLORS[i]
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(-0.35f, -0.4f, 1.6f, intArrayOf(b[0], b[1], b[2]), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        }
    }

    /** Soft light of colour [kind] ([CYAN] ...), [r] is where it fades to nothing. [alpha] is 0..1. */
    fun glow(c: Canvas, kind: Int, x: Float, y: Float, r: Float, alpha: Float) {
        val p = glows[kind]
        p.alpha = (255f * alpha).toInt().coerceIn(0, 255)
        c.save()
        c.translate(x, y)
        c.scale(r, r)
        c.drawCircle(0f, 0f, 1f, p)
        c.restore()
    }

    /** A soft light stretched into an ellipse with radii [rx] and [ry], turned by [deg] degrees: clouds, galaxy cores. */
    fun glowEllipse(c: Canvas, kind: Int, x: Float, y: Float, rx: Float, ry: Float, deg: Float, alpha: Float) {
        val p = glows[kind]
        p.alpha = (255f * alpha).toInt().coerceIn(0, 255)
        c.save()
        c.translate(x, y)
        c.rotate(deg)
        c.scale(rx, ry)
        c.drawCircle(0f, 0f, 1f, p)
        c.restore()
    }

    /** A lit ball in palette [body] ([BODY_HOST] and up), light from the top left. */
    fun sphere(c: Canvas, body: Int, x: Float, y: Float, r: Float, alpha: Float) {
        val p = bodies[body]
        p.alpha = (255f * alpha).toInt().coerceIn(0, 255)
        c.save()
        c.translate(x, y)
        c.scale(r, r)
        c.drawCircle(0f, 0f, 1f, p)
        c.restore()
    }

    companion object {
        const val CYAN = 0
        const val VIOLET = 1
        const val PINK = 2
        const val GOLD = 3
        const val ORANGE = 4
        const val WHITE = 5
        const val RED = 6
        const val BLUE = 7
        private val GLOW_COLORS = intArrayOf(
            Color.rgb(90, 225, 255), Color.rgb(150, 110, 255), Color.rgb(255, 100, 205), Color.rgb(255, 205, 70),
            Color.rgb(255, 130, 40), Color.rgb(235, 240, 255), Color.rgb(255, 60, 70), Color.rgb(70, 110, 255),
        )

        /** Planet palettes cycle with the planet's index; the last two are the host planet and the orb. */
        const val BODY_COUNT = 5
        const val BODY_HOST = 5
        const val BODY_ORB = 6
        private val BODY_COLORS = arrayOf(
            intArrayOf(Color.rgb(175, 245, 255), Color.rgb(40, 150, 205), Color.rgb(8, 28, 70)),
            intArrayOf(Color.rgb(220, 195, 255), Color.rgb(110, 80, 215), Color.rgb(22, 12, 72)),
            intArrayOf(Color.rgb(255, 205, 238), Color.rgb(205, 70, 172), Color.rgb(62, 10, 62)),
            intArrayOf(Color.rgb(255, 238, 175), Color.rgb(222, 142, 52), Color.rgb(72, 30, 10)),
            intArrayOf(Color.rgb(195, 218, 255), Color.rgb(62, 102, 224), Color.rgb(10, 18, 72)),
            intArrayOf(Color.rgb(255, 255, 255), Color.rgb(172, 192, 232), Color.rgb(36, 46, 92)),
            intArrayOf(Color.rgb(255, 255, 255), Color.rgb(190, 215, 255), Color.rgb(34, 48, 96)),
        )
    }
}
