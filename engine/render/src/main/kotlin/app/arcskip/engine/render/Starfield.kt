package app.arcskip.engine.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint

/**
 * The only thing that grows with the screen: a three-layer parallax starfield over the whole window. Pure
 * decoration. It is driven by wall-clock time, never by the sim, so it cannot influence play or a replay, and it
 * keeps drifting while the game is paused. Stars are laid out once from a fixed seed. Allocation-free per frame.
 *
 * Stars move "backwards" relative to the player's travel: down the screen when the corridor is upright, to the left
 * when it is rotated 90 degrees (ahead is to the right).
 */
class Starfield {
    private val xs = FloatArray(COUNT)
    private val ys = FloatArray(COUNT)
    private val layer = IntArray(COUNT)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val bg = Paint().apply { color = Color.rgb(6, 6, 18); style = Paint.Style.FILL }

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
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bg)
        val t = (timeNs / 1_000_000L) * 0.001f // seconds
        val wf = w.toFloat()
        val hf = h.toFloat()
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
            paint.color = Color.argb(ALPHA[l], 200, 215, 255)
            c.drawCircle(u * wf, v * hf, SIZE[l] * density, paint)
        }
    }

    private fun frac(x: Float): Float {
        val f = x - Math.floor(x.toDouble()).toFloat()
        return if (f < 0f) 0f else f
    }

    private companion object {
        const val COUNT = 120
        val SPEED = floatArrayOf(0.010f, 0.022f, 0.045f)
        val ALPHA = intArrayOf(70, 120, 190)
        val SIZE = floatArrayOf(0.8f, 1.1f, 1.5f)
    }
}
