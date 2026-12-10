package app.arcskip.engine.render

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import app.arcskip.engine.render.design.Theme

/**
 * The space behind the game: a deep-blue void and three layers of stars that follow the camera at different rates.
 *
 * The void is a radial gradient centred at half the window width and 35 % of its height, from 0B111E to 05070B. The stars are far
 * (70 of them, 0.8dp, alpha 0.25, 12 % of the camera's travel), mid (35, 1.3dp, 0.50, 30 %) and near (12, 1.8dp, 0.80, 55 %), tinted a
 * little towards the accent blue. Nothing else is drawn: no nebulae, no planets, no comets, so the planets in front carry the scene.
 *
 * Pure decoration. It is driven by the scroll value (the spring camera's travel, see WorldRenderer.scroll), never reads the sim, so it
 * cannot influence play or a replay. Everything is laid out once from a fixed seed; drawing allocates nothing.
 *
 * Travel runs "backwards" across the screen: down when the corridor is upright, to the left when it is rotated 90 degrees.
 */
class Starfield {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val bg = Paint().apply { style = Paint.Style.FILL }
    private var bgW = -1
    private var bgH = -1

    private val total = Theme.STAR_COUNT.sum()
    private val sAlong = FloatArray(total)
    private val sAcross = FloatArray(total)
    private val sLayer = IntArray(total)
    private val sColor = IntArray(total)

    private var alongLen = 0f
    private var acrossLen = 0f
    private var rot90 = false

    init {
        var s = 0x2545F491
        fun next(): Float { s = s * 1664525 + 1013904223; return ((s ushr 8) and 0xFFFF) / 65536f }
        var k = 0
        for (layer in 0 until 3) {
            for (j in 0 until Theme.STAR_COUNT[layer]) {
                sAlong[k] = next()
                sAcross[k] = next()
                sLayer[k] = layer
                // mostly ink, a few leaning towards the accent; the layer's alpha is baked in so drawing only reads an int
                val lean = if (next() < 0.3f) 0.25f + 0.25f * next() else 0.04f * next()
                sColor[k] = Theme.withAlpha(Theme.mix(Theme.INK, Theme.ACCENT, lean), Theme.STAR_ALPHA[layer])
                k++
            }
        }
    }

    /**
     * [timeNs] is unused except to keep the signature the menus and the game share; [rotation] is the main corridor's rotation (0 or 90);
     * [density] is pixels per dp; [scroll] is how far the camera has travelled in logical units (0 in the menus, which pass a slow drift).
     */
    @Suppress("UNUSED_PARAMETER")
    fun draw(c: Canvas, w: Int, h: Int, timeNs: Long, rotation: Int, density: Float, scroll: Float = 0f) {
        if (w != bgW || h != bgH) {
            bgW = w
            bgH = h
            bg.shader = RadialGradient(w * 0.5f, h * Theme.VOID_CENTRE_Y, maxOf(w, h) * 0.8f, intArrayOf(Theme.VOID_CENTRE, Theme.VOID_EDGE), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
        }
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bg)
        rot90 = rotation == 90
        alongLen = if (rot90) w.toFloat() else h.toFloat()
        acrossLen = if (rot90) h.toFloat() else w.toFloat()
        val px = alongLen / 1920f // screen pixels per logical unit of travel
        for (i in 0 until total) {
            val l = sLayer[i]
            var a = (sAlong[i] * alongLen + scroll * px * Theme.STAR_PARALLAX[l]) % alongLen
            if (a < 0f) a += alongLen
            val b = sAcross[i] * acrossLen
            val x = if (rot90) alongLen - a else b
            val y = if (rot90) b else a
            paint.color = sColor[i]
            c.drawCircle(x, y, Theme.STAR_RADIUS_DP[l] * density, paint)
        }
    }
}
