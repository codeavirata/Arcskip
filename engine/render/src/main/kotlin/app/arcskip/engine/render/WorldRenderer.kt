package app.arcskip.engine.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import app.arcskip.adaptive.Corridor
import app.arcskip.adaptive.Logical
import app.arcskip.adaptive.ViewTransform
import app.arcskip.sim.Sim
import app.arcskip.sim.SimSnapshot

/**
 * Draws one play corridor: the fixed 1080 x 1920 logical window, placed on screen by the plan's ViewTransform.
 * It is the only place sim coordinates become picture coordinates, and it works in two steps so the fairness
 * lock cannot be broken by accident:
 *
 *  1. sim units to logical units: lx = x / 65536, ly = 1248 - y / 65536 (the host planet sits 35% from the bottom);
 *  2. logical units to pixels: one Matrix from [ViewTransform], applied with Canvas.concat, so scale, rotation and
 *     offset are the transform's business and nothing here knows about the device.
 *
 * Nothing outside the logical window can be seen beyond a short fade band, so a taller or wider screen never shows
 * more of the track ahead. Clipped to the corridor's pane, which never crosses a hinge. Allocation-free.
 * Reads only [SimSnapshot].
 */
class WorldRenderer {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val panel = Paint().apply { color = Color.rgb(10, 10, 30); style = Paint.Style.FILL }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(60, 140, 160, 255); style = Paint.Style.STROKE }
    private val matrix = Matrix()
    private val m9 = FloatArray(9)
    private val arc = RectF()
    private var t: ViewTransform = ViewTransform(1f, 0, 0f, 0f)

    /** Draw [s] into [corridor]. [a] is the runner's interpolation fraction. */
    fun draw(c: Canvas, corridor: Corridor, s: SimSnapshot, a: Float) {
        t = corridor.transform
        val p = corridor.pane
        val w = corridor.window
        c.save()
        c.clipRect(p.left.toFloat(), p.top.toFloat(), p.right.toFloat(), p.bottom.toFloat())
        // the corridor's own backdrop, so the fair area reads as a panel on the wider starfield
        c.drawRect(w.left.toFloat(), w.top.toFloat(), w.right.toFloat(), w.bottom.toFloat(), panel)
        edge.strokeWidth = 2f
        c.drawRect(w.left.toFloat(), w.top.toFloat(), w.right.toFloat(), w.bottom.toFloat(), edge)

        t.values(m9)
        matrix.setValues(m9)
        c.concat(matrix)
        drawWells(c, s, a)
        drawPlanets(c, s, a)
        drawHazards(c, s, a)
        drawOrb(c, s, a)
        c.restore()
    }

    private fun lx(fx: Int): Float = fx * INV
    private fun ly(fy: Int): Float = HOST_Y - fy * INV
    private fun lerp(a: Int, b: Int, f: Float): Int = a + ((b - a) * f).toInt()
    private fun r(fx: Int): Float = fx * INV

    private fun faded(argb: Int, f: Float): Int {
        val a = ((argb ushr 24) * f).toInt()
        return (a shl 24) or (argb and 0x00FFFFFF)
    }

    private fun drawWells(c: Canvas, s: SimSnapshot, a: Float) {
        for (i in 0 until s.hazardCount) {
            if (s.hKind[i] != Sim.H_WELL) continue
            val x = lx(lerp(s.hPrevX[i], s.hX[i], a))
            val y = ly(lerp(s.hPrevY[i], s.hY[i], a))
            val f = t.fade(x, y)
            if (f <= 0f) continue
            stroke.color = faded(Color.argb(70, 120, 90, 255), f)
            stroke.strokeWidth = 3f
            c.drawCircle(x, y, r(s.hR[i]), stroke)
            fill.color = faded(Color.argb(40, 120, 90, 255), f)
            c.drawCircle(x, y, r(s.hR[i]) * 0.35f, fill)
        }
    }

    private fun drawPlanets(c: Canvas, s: SimSnapshot, a: Float) {
        for (i in 0 until s.planetCount) {
            val idx = s.pIdx[i]
            if (idx < s.hostIdx) continue
            val x = lx(lerp(s.pPrevX[i], s.pX[i], a))
            val y = ly(lerp(s.pPrevY[i], s.pY[i], a))
            val f = t.fade(x, y)
            if (f <= 0f) continue
            val isHost = idx == s.hostIdx
            val base = if (s.pRev[i] > 0) Color.rgb(255, 80, 200) else Color.rgb(60, 220, 255)
            fill.color = faded(if (isHost) Color.rgb(200, 200, 230) else Color.rgb(90, 90, 130), f)
            c.drawCircle(x, y, r(s.pCore[i]), fill)
            stroke.color = faded(if (isHost) Color.WHITE else base, f)
            stroke.strokeWidth = if (isHost) 4f else 3f
            c.drawCircle(x, y, r(if (isHost) s.ringR else s.pRg[i]), stroke)
            if (isHost) {
                stroke.color = faded(Color.argb(90, 255, 255, 255), f)
                stroke.strokeWidth = 2f
                c.drawCircle(x, y, r(s.ringCore), stroke)
                if (s.sweetOn && s.state == Sim.ORBITING) drawSweetArc(c, x, y, s, f)
            }
        }
    }

    /** The 20 degree Sweet Spot arc. Sim angles run counter-clockwise from 2^32 = one turn; logical space is y-down, so clockwise. */
    private fun drawSweetArc(c: Canvas, x: Float, y: Float, s: SimSnapshot, f: Float) {
        val centreDeg = s.sweetCentre.toLong() * 360.0f / 4294967296.0f
        val rad = r(s.ringR) + 14f
        arc.set(x - rad, y - rad, x + rad, y + rad)
        stroke.color = faded(Color.rgb(255, 210, 60), f)
        stroke.strokeWidth = 8f
        c.drawArc(arc, -centreDeg - 10f, 20f, false, stroke)
    }

    private fun drawHazards(c: Canvas, s: SimSnapshot, a: Float) {
        for (i in 0 until s.hazardCount) {
            val k = s.hKind[i]
            if (k == Sim.H_WELL) continue
            val x = lx(lerp(s.hPrevX[i], s.hX[i], a))
            val y = ly(lerp(s.hPrevY[i], s.hY[i], a))
            val f = t.fade(x, y)
            if (f <= 0f) continue
            if (k == Sim.H_COMET) {
                fill.color = faded(if (s.hUsed[i] != 0) Color.argb(60, 255, 200, 80) else Color.rgb(255, 200, 80), f)
                c.drawCircle(x, y, r(s.hR[i]), fill)
            } else {
                fill.color = faded(Color.rgb(150, 150, 160), f)
                c.drawCircle(x, y, r(s.hR[i]), fill)
                stroke.color = faded(Color.rgb(220, 90, 90), f)
                stroke.strokeWidth = 3f
                c.drawCircle(x, y, r(s.hR[i]), stroke)
            }
        }
    }

    private fun drawOrb(c: Canvas, s: SimSnapshot, a: Float) {
        if (s.state == Sim.DEAD) return
        val x = lx(lerp(s.prevOrbX, s.orbX, a))
        val y = ly(lerp(s.prevOrbY, s.orbY, a))
        val f = t.fade(x, y)
        if (f <= 0f) return
        val rad = r(ORB_R_FX)
        if (s.fever) {
            fill.color = faded(Color.argb(110, 255, 140, 40), f)
            c.drawCircle(x, y, rad * 2.2f, fill)
        }
        fill.color = faded(Color.WHITE, f)
        c.drawCircle(x, y, rad, fill)
        if (s.shield > 0) {
            stroke.color = faded(Color.rgb(90, 255, 255), f)
            stroke.strokeWidth = 4f
            c.drawCircle(x, y, rad * 1.6f, stroke)
        }
    }

    private companion object {
        const val INV = 1f / 65536f
        const val HOST_Y = Logical.HOST_Y.toFloat()
        const val ORB_R_FX = 14 * 65536
    }
}
