package app.arcskip.engine.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader

/**
 * The only thing that grows with the screen: a deep-space background over the whole window, made of a vertical gradient, three slow
 * nebula glows and a three-layer parallax of twinkling stars. Pure decoration. It is driven by wall-clock time, never by the sim, so it
 * cannot influence play or a replay, and it keeps drifting while the game is paused. Stars are laid out once from a fixed seed.
 * Allocation-free per frame (the gradient is rebuilt only when the window size changes).
 *
 * Stars move "backwards" relative to the player's travel: down the screen when the corridor is upright, to the left
 * when it is rotated 90 degrees (ahead is to the right).
 */
class Starfield(private val sprites: Sprites) {
    private val xs = FloatArray(COUNT)
    private val ys = FloatArray(COUNT)
    private val layer = IntArray(COUNT)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val bg = Paint().apply { style = Paint.Style.FILL }
    private var bgW = -1
    private var bgH = -1

    init {
        var s = 0x2545F491 // fixed seed; decorative only
        for (i in 0 until COUNT) {
            s = s * 1664525 + 1013904223
            xs[i] = ((s ushr 8) and 0xFFFF) / 65536f
            s = s * 1664525 + 1013904223
            ys[i] = ((s ushr 8) and 0xFFFF) / 65536f
            layer[i] = i % 3
        }
    }

    /** [timeNs] is any monotonic clock; [rotation] is the main corridor's rotation (0 or 90); [density] scales star size. */
    fun draw(c: Canvas, w: Int, h: Int, timeNs: Long, rotation: Int, density: Float) {
        if (w != bgW || h != bgH) {
            bgW = w
            bgH = h
            bg.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), intArrayOf(Color.rgb(11, 15, 46), Color.rgb(7, 10, 30), Color.rgb(4, 6, 18)), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        }
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bg)
        val t = (timeNs / 1_000_000L) * 0.001f // seconds
        val wf = w.toFloat()
        val hf = h.toFloat()
        val big = maxOf(wf, hf)
        // slow nebula glows
        sprites.glow(c, Sprites.VIOLET, wf * (0.18f + 0.03f * sin(t * 0.05f)), hf * 0.22f, big * 0.55f, 0.20f)
        sprites.glow(c, Sprites.BLUE, wf * 0.85f, hf * (0.62f + 0.03f * sin(t * 0.04f + 1f)), big * 0.5f, 0.16f)
        sprites.glow(c, Sprites.PINK, wf * 0.35f, hf * 0.95f, big * 0.4f, 0.08f)
        for (i in 0 until COUNT) {
            val l = layer[i]
            val speed = SPEED[l] // fraction of the screen per second
            val u: Float
            val v: Float
            if (rotation == 90) {
                u = frac(xs[i] - t * speed)
                v = ys[i]
            } else {
                u = xs[i]
                v = frac(ys[i] + t * speed)
            }
            val twinkle = 0.65f + 0.35f * sin(t * (0.8f + l * 0.5f) + i * 1.7f)
            paint.color = Color.argb((ALPHA[l] * twinkle).toInt(), 200, 215, 255)
            c.drawCircle(u * wf, v * hf, SIZE[l] * density, paint)
        }
    }

    private fun sin(x: Float): Float = Math.sin(x.toDouble()).toFloat()

    private fun frac(x: Float): Float {
        val f = x - Math.floor(x.toDouble()).toFloat()
        return if (f < 0f) 0f else f
    }

    private companion object {
        const val COUNT = 150
        val SPEED = floatArrayOf(0.010f, 0.022f, 0.045f)
        val ALPHA = intArrayOf(80, 130, 210)
        val SIZE = floatArrayOf(0.9f, 1.2f, 1.7f)
    }
}
