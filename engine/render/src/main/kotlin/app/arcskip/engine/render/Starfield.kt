package app.arcskip.engine.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader

/**
 * The space behind the game: pure black, a realistic star field (hundreds of faint stars, a denser faint band like the Milky Way seen from
 * a dark site, mid stars in real spectral colours that twinkle, a few bright stars with a halo and diffraction spikes), big dark planets
 * with a thin rim light, a slow asteroid belt, small moons near the screen edges and warp dust that stretches
 * into streaks while the camera is travelling. Every layer scrolls at its own speed from one number, the world's scroll distance, so the
 * background parallaxes against the planets in front and the whole thing reads as flying through space instead of a flat picture.
 *
 * Pure decoration. It is driven by the scroll value and the wall clock, never reads the sim, so it cannot influence play or a replay, and
 * it keeps drifting while the game is paused. Everything is laid out once from fixed seeds; drawing allocates nothing.
 *
 * Travel runs "backwards" across the screen: down when the corridor is upright, to the left when it is rotated 90 degrees.
 */
class Starfield(private val sprites: Sprites) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val bg = Paint().apply { style = Paint.Style.FILL }
    private var bgW = -1
    private var bgH = -1

    // stars: tiny (batched points), the faint band (batched points), mid (twinkling discs) and bright (halo and spikes)
    private val tFrac = FloatArray(TINY)
    private val tCross = FloatArray(TINY)
    private val bandFrac = FloatArray(BAND)
    private val bandCross = FloatArray(BAND)
    private val mFrac = FloatArray(MID)
    private val mCross = FloatArray(MID)
    private val mMag = FloatArray(MID)
    private val mTint = IntArray(MID)
    private val mPhase = FloatArray(MID)
    private val mFreq = FloatArray(MID)
    private val kFrac = FloatArray(BRIGHT)
    private val kCross = FloatArray(BRIGHT)
    private val kTint = IntArray(BRIGHT)
    private val kPhase = FloatArray(BRIGHT)
    private val pts = FloatArray(2 * maxOf(TINY, BAND))
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    // nebula blobs (clusters of four)
    private val nFrac = FloatArray(NEBS)
    private val nCross = FloatArray(NEBS)
    private val nSize = FloatArray(NEBS)
    private val nFam = IntArray(NEBS)
    private val nRot = FloatArray(NEBS)
    private val nAsp = FloatArray(NEBS)
    // galaxy template (two arms), one shared set of unit-space dots
    private val gdx = FloatArray(GDOTS)
    private val gdy = FloatArray(GDOTS)
    private val gdr = FloatArray(GDOTS)
    private val gda = FloatArray(GDOTS)
    private val gdw = FloatArray(GDOTS)
    // planets
    private val pFrac = FloatArray(PLANETS)
    private val pCross = FloatArray(PLANETS)
    private val pSize = FloatArray(PLANETS)
    private val pBody = IntArray(PLANETS)
    private val pTilt = FloatArray(PLANETS)
    private val pRing = BooleanArray(PLANETS)
    // asteroid belt and dust
    private val rFrac = FloatArray(ROCKS)
    private val rCross = FloatArray(ROCKS)
    private val rSize = FloatArray(ROCKS)
    private val dFrac = FloatArray(DUST)
    private val dCross = FloatArray(DUST)

    // geometry of the current frame: "along" is the axis the world travels down, "across" is the other one
    private var alongLen = 0f
    private var acrossLen = 0f
    private var rot90 = false
    private var gx = 0f
    private var gy = 0f

    private var lastScroll = 0f
    private var lastNs = 0L
    private var vel = 0f // smoothed travel speed in scroll units per second

    init {
        val r = Lcg(0x2545F491)
        for (i in 0 until TINY) { tFrac[i] = r.next(); tCross[i] = r.next() }
        // the faint band: a diagonal strip of many very dim stars, thicker toward its middle (sum of uniforms is close to a bell curve)
        for (i in 0 until BAND) {
            val u = r.next()
            val off = (r.next() + r.next() + r.next() - 1.5f) * 0.16f
            bandFrac[i] = u
            bandCross[i] = (0.95f - 0.9f * u + off).coerceIn(0f, 1f)
        }
        for (i in 0 until MID) {
            mFrac[i] = r.next(); mCross[i] = r.next()
            val q = r.next()
            mMag[i] = q * q
            mTint[i] = pickTemp(r.next())
            mPhase[i] = r.next() * 6.2831855f
            mFreq[i] = 0.7f + 2.3f * r.next()
        }
        for (i in 0 until BRIGHT) {
            kFrac[i] = (i + r.next()) / BRIGHT; kCross[i] = 0.06f + 0.88f * r.next()
            kTint[i] = pickTemp(r.next()); kPhase[i] = r.next() * 6.2831855f
        }
        for (i in 0 until NEBS) {
            nFrac[i] = r.next(); nCross[i] = r.next(); nSize[i] = 0.35f + 0.5f * r.next()
            nFam[i] = i % 4; nRot[i] = r.next() * 180f; nAsp[i] = 0.45f + 0.35f * r.next()
        }
        for (k in 0 until GDOTS) {
            val arm = k % 2
            val u = (k / 2).toFloat() / (GDOTS / 2)
            val ang = arm * 3.14159f + u * 4.2f
            val rad = 0.08f + 0.92f * u
            val jx = (r.next() - 0.5f) * 0.12f * (0.4f + u)
            val jy = (r.next() - 0.5f) * 0.12f * (0.4f + u)
            gdx[k] = Math.cos(ang.toDouble()).toFloat() * rad + jx
            gdy[k] = Math.sin(ang.toDouble()).toFloat() * rad + jy
            gdr[k] = 0.9f + 1.8f * (1f - u) + r.next()
            gda[k] = 60f + 120f * (1f - u * 0.7f)
            gdw[k] = u
        }
        for (i in 0 until PLANETS) {
            pFrac[i] = (i + r.next()) / PLANETS; pCross[i] = if (i % 2 == 0) 0.05f + 0.3f * r.next() else 0.65f + 0.3f * r.next()
            pSize[i] = 0.10f + 0.14f * r.next(); pBody[i] = (i * 2 + 1) % Sprites.BODY_COUNT; pTilt[i] = -35f + 70f * r.next(); pRing[i] = i % 3 == 1
        }
        for (i in 0 until ROCKS) { rFrac[i] = r.next(); rCross[i] = 0.18f + 0.5f * r.next() + (rFrac[i] - 0.5f) * 0.4f; rSize[i] = 1.2f + 3.4f * r.next() }
        for (i in 0 until DUST) { dFrac[i] = r.next(); dCross[i] = r.next() }
    }

    /**
     * [timeNs] is any monotonic clock; [rotation] is the main corridor's rotation (0 or 90); [density] scales sizes;
     * [scroll] is how far the world has scrolled in logical units (see WorldRenderer.scroll), 0 in the menus.
     */
    fun draw(c: Canvas, w: Int, h: Int, timeNs: Long, rotation: Int, density: Float, scroll: Float = 0f, withPlanets: Boolean = true) {
        if (w != bgW || h != bgH) {
            bgW = w
            bgH = h
            // pure black space
            bg.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), intArrayOf(Color.BLACK, Color.BLACK, Color.BLACK), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        }
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bg)
        val t = (timeNs / 1_000_000L) * 0.001f
        rot90 = rotation == 90
        alongLen = if (rot90) w.toFloat() else h.toFloat()
        acrossLen = if (rot90) h.toFloat() else w.toFloat()
        val unit = minOf(w, h).toFloat()
        val px = alongLen / 1920f // screen pixels per logical unit of travel

        // how fast are we travelling right now (for the dust streaks)
        if (lastNs != 0L) {
            val d = ((timeNs - lastNs) / 1e9f).coerceIn(0.001f, 0.1f)
            val v = ((scroll - lastScroll) / d).coerceIn(-4000f, 4000f)
            vel += (v - vel) * 0.18f
        }
        lastNs = timeNs
        lastScroll = scroll

        val zone = scroll / ZONE_LEN
        if (NEBULAE) nebulae(c, unit, px, t, scroll, zone)
        if (NEBULAE) galaxies(c, unit, px, t, scroll)
        if (withPlanets) planets(c, unit, px, t, scroll, density)
        stars(c, px, t, scroll, density)
        belt(c, px, t, scroll, density)
        dust(c, px, t, scroll, density)
        comet(c, unit, t)
    }

    private fun wrap(frac: Float, period: Float, off: Float): Float {
        var q = (frac * period + off) % period
        if (q < 0f) q += period
        return q
    }

    /** Put (gx, gy) at [frac] along and [cross] across, for an object of screen radius [rad] that wraps with a margin of its radius. */
    private fun place(frac: Float, cross: Float, rad: Float, off: Float) {
        val a = wrap(frac, alongLen + 2f * rad, off) - rad
        val cr = cross * acrossLen
        if (rot90) { gx = alongLen - a; gy = cr } else { gx = cr; gy = a }
    }

    private fun nebulae(c: Canvas, unit: Float, px: Float, t: Float, scroll: Float, zone: Float) {
        for (i in 0 until NEBS) {
            val size = nSize[i] * unit
            val off = scroll * px * 0.035f + t * 1.6f
            place(nFrac[i], nCross[i], size * 1.2f, off + i * 37f)
            // each colour family swells and fades as the zones go by, so the sky changes colour on a long trip
            val fam = nFam[i]
            val swell = 0.5f + 0.5f * Math.cos(((zone - fam * 0.25f) * 6.2831855f).toDouble()).toFloat()
            val kind = FAM_KIND[fam]
            val alpha = 0.05f + 0.15f * swell
            sprites.glowEllipse(c, kind, gx, gy, size, size * nAsp[i], nRot[i], alpha)
            sprites.glowEllipse(c, kind, gx + size * 0.35f, gy - size * 0.2f, size * 0.6f, size * 0.38f, nRot[i] + 40f, alpha * 0.8f)
            sprites.glowEllipse(c, Sprites.WHITE, gx - size * 0.2f, gy + size * 0.1f, size * 0.25f, size * 0.12f, nRot[i] - 20f, alpha * 0.25f)
        }
    }

    private fun galaxies(c: Canvas, unit: Float, px: Float, t: Float, scroll: Float) {
        for (g in 0 until 2) {
            val rad = unit * (if (g == 0) 0.2f else 0.14f)
            val off = scroll * px * 0.05f + t * 2.2f
            place(if (g == 0) 0.3f else 0.85f, if (g == 0) 0.78f else 0.16f, rad * 1.1f, off)
            val spin = t * (if (g == 0) 0.02f else -0.03f) + g * 1.3f
            val ca = Math.cos(spin.toDouble()).toFloat()
            val sa = Math.sin(spin.toDouble()).toFloat()
            val tilt = if (g == 0) 0.45f else 0.6f
            val cx = gx
            val cy = gy
            sprites.glowEllipse(c, Sprites.GOLD, cx, cy, rad * 0.28f, rad * 0.2f, 0f, 0.28f)
            sprites.glowEllipse(c, Sprites.VIOLET, cx, cy, rad * 1.1f, rad * 0.7f, spin * 57.3f, 0.12f)
            for (k in 0 until GDOTS) {
                val x = gdx[k] * ca - gdy[k] * sa
                val y = (gdx[k] * sa + gdy[k] * ca) * tilt
                val u = gdw[k]
                paint.color = Color.argb((gda[k] * 0.55f).toInt(), (255 - 70 * u).toInt(), (235 - 40 * u).toInt(), (200 + 55 * u).toInt())
                c.drawCircle(cx + x * rad, cy + y * rad, gdr[k] * (0.55f + unit / 2400f), paint)
            }
        }
    }

    private fun planets(c: Canvas, unit: Float, px: Float, t: Float, scroll: Float, density: Float) {
        for (i in 0 until PLANETS) {
            val rad = pSize[i] * unit
            val layer = 0.07f + 0.05f * (i % 3)
            place(pFrac[i], pCross[i], rad * 2.6f, scroll * px * layer + t * (3f + i))
            // arcade black: a planet is a black sphere lit only by a thin warm rim on its upper left edge
            if (pRing[i]) ring(c, gx, gy, rad, pTilt[i], density, 0, false)
            paint.color = Color.BLACK
            c.drawCircle(gx, gy, rad, paint)
            val rimColor = if (i % 3 == 0) Color.rgb(255, 208, 0) else if (i % 3 == 1) Color.rgb(0, 229, 255) else Color.rgb(235, 235, 235)
            for (k in 0 until 4) {
                val sw = (1.5f + k * 2.2f) * density
                line.strokeWidth = sw
                line.color = Color.argb(150 - k * 34, Color.red(rimColor), Color.green(rimColor), Color.blue(rimColor))
                val rr = rad - sw / 2f
                arcRect.set(gx - rr, gy - rr, gx + rr, gy + rr)
                c.drawArc(arcRect, 170f, 100f, false, line)
            }
            if (pRing[i]) ring(c, gx, gy, rad, pTilt[i], density, 0, true)
        }
    }

    /** A planetary ring seen at a slant: the far half behind the planet, the near half in front. */
    private fun ring(c: Canvas, x: Float, y: Float, rad: Float, tilt: Float, density: Float, kind: Int, front: Boolean) {
        c.save()
        c.translate(x, y)
        c.rotate(tilt)
        c.scale(1f, 0.28f)
        line.color = Color.argb(if (front) 120 else 70, 225, 215, 255)
        line.strokeWidth = rad * 0.1f
        // a half circle: the front half is the lower one once squashed
        arcRect.set(-rad * 1.75f, -rad * 1.75f, rad * 1.75f, rad * 1.75f)
        c.drawArc(arcRect, if (front) 0f else 180f, 180f, false, line)
        line.strokeWidth = rad * 0.035f
        line.color = Color.argb(if (front) 90 else 50, 255, 255, 255)
        arcRect.set(-rad * 1.95f, -rad * 1.95f, rad * 1.95f, rad * 1.95f)
        c.drawArc(arcRect, if (front) 0f else 180f, 180f, false, line)
        c.restore()
    }
    private val arcRect = android.graphics.RectF()

    /** A real star is picked by temperature: mostly white and yellow-white, some blue-white, a few orange. */
    private fun pickTemp(q: Float): Int = when {
        q < 0.08f -> 0
        q < 0.25f -> 1
        q < 0.55f -> 2
        q < 0.80f -> 3
        q < 0.94f -> 4
        else -> 5
    }

    /** Draw [n] points held in [fr]/[cr] as one batch. */
    private fun batch(c: Canvas, fr: FloatArray, cr: FloatArray, n: Int, off: Float, rad: Float, width: Float, color: Int, from: Int, step: Int) {
        var k = 0
        var i = from
        while (i < n) {
            place(fr[i], cr[i], rad, off)
            pts[k++] = gx
            pts[k++] = gy
            i += step
        }
        dot.strokeWidth = width
        dot.color = color
        c.drawPoints(pts, 0, k, dot)
    }

    private fun stars(c: Canvas, px: Float, t: Float, scroll: Float, density: Float) {
        // the faint band and the tiny stars: three brightness buckets each, which breathe slowly out of step so the field shimmers
        val bandOff = scroll * px * PARALLAX[0] * 0.6f + t * IDLE[0] * 0.5f
        for (b in 0 until 2) {
            val a = (34 + 26 * b) * (0.8f + 0.2f * Math.sin((t * 0.35f + b * 2.1f).toDouble()).toFloat())
            batch(c, bandFrac, bandCross, BAND, bandOff, 4f, (0.9f + 0.4f * b) * density, Color.argb(a.toInt(), 215, 225, 255), b, 2)
        }
        val tinyOff = scroll * px * PARALLAX[0] + t * IDLE[0]
        for (b in 0 until 3) {
            val breathe = 0.78f + 0.22f * Math.sin((t * (0.5f + 0.17f * b) + b * 2.3f).toDouble()).toFloat()
            val a = (52 + 34 * b) * breathe
            batch(c, tFrac, tCross, TINY, tinyOff, 4f, (0.8f + 0.28f * b) * density, Color.argb(a.toInt(), 225, 232, 255), b, 3)
        }
        // mid stars: individual size, brightness and colour, each twinkling at its own rate
        val midOff = scroll * px * PARALLAX[1] + t * IDLE[1]
        for (i in 0 until MID) {
            place(mFrac[i], mCross[i], 4f, midOff)
            val m = mMag[i]
            val tw = 1f - (0.2f + 0.35f * m) * (0.5f + 0.5f * Math.sin((t * mFreq[i] + mPhase[i]).toDouble()).toFloat())
            val col = TEMP[mTint[i]]
            paint.color = Color.argb(((70f + 170f * m) * tw).toInt(), Color.red(col), Color.green(col), Color.blue(col))
            c.drawCircle(gx, gy, (0.7f + 1.2f * m) * density, paint)
        }
        // bright stars: a soft halo, a hot core and a small four-point spike
        val brightOff = scroll * px * PARALLAX[2] + t * IDLE[2]
        for (i in 0 until BRIGHT) {
            place(kFrac[i], kCross[i], 14f * density, brightOff)
            val tw = 0.78f + 0.22f * Math.sin((t * 1.3f + kPhase[i]).toDouble()).toFloat()
            val col = TEMP[kTint[i]]
            sprites.glow(c, Sprites.WHITE, gx, gy, 9f * density, 0.22f * tw)
            paint.color = Color.argb((235 * tw).toInt(), Color.red(col), Color.green(col), Color.blue(col))
            c.drawCircle(gx, gy, 2.1f * density, paint)
            paint.color = Color.argb((255 * tw).toInt(), 255, 255, 255)
            c.drawCircle(gx, gy, 1.0f * density, paint)
            line.strokeWidth = 1f * density
            line.color = Color.argb((95 * tw).toInt(), Color.red(col), Color.green(col), Color.blue(col))
            c.drawLine(gx - 13f * density, gy, gx + 13f * density, gy, line)
            c.drawLine(gx, gy - 13f * density, gx, gy + 13f * density, line)
        }
    }

    private fun belt(c: Canvas, px: Float, t: Float, scroll: Float, density: Float) {
        for (i in 0 until ROCKS) {
            place(rFrac[i], rCross[i], 6f, scroll * px * 0.22f + t * 9f)
            val rr = rSize[i] * density
            paint.color = Color.argb(70 + (i % 4) * 14, 150 + (i % 3) * 18, 140 + (i % 5) * 10, 170)
            c.drawCircle(gx, gy, rr, paint)
            paint.color = Color.argb(60, 20, 20, 36)
            c.drawCircle(gx + rr * 0.35f, gy + rr * 0.35f, rr * 0.7f, paint)
        }
    }

    private fun dust(c: Canvas, px: Float, t: Float, scroll: Float, density: Float) {
        val streak = (vel * px * 0.035f).coerceIn(-acrossLen * 0.3f, acrossLen * 0.3f)
        val moving = Math.abs(streak) > 3f
        for (i in 0 until DUST) {
            place(dFrac[i], dCross[i], 2f + Math.abs(streak), scroll * px * 0.9f + t * 30f)
            val a = (40 + (i % 4) * 14)
            if (moving) {
                line.strokeWidth = 1.4f * density
                line.color = Color.argb(a, 190, 215, 255)
                if (rot90) c.drawLine(gx, gy, gx - streak, gy, line) else c.drawLine(gx, gy, gx, gy - streak, line)
            } else {
                paint.color = Color.argb(a, 190, 215, 255)
                c.drawCircle(gx, gy, 1.1f * density, paint)
            }
        }
    }

    /** A shooting star every so often, with a short bright head and a fading tail. */
    private fun comet(c: Canvas, unit: Float, t: Float) {
        val period = 9.5f
        val u = (t % period) / period
        if (u > 0.12f) return
        val q = u / 0.12f
        val x0 = acrossLen * 0.15f + (Math.floor((t / period).toDouble()).toFloat() * 0.37f % 0.6f) * acrossLen
        val y0 = alongLen * 0.1f
        val dx = unit * 0.35f
        val dy = unit * 0.5f
        val hx = x0 + dx * q
        val hy = y0 + dy * q
        val env = Math.sin(Math.PI * q).toFloat()
        for (k in 0 until 10) {
            val f = k / 10f
            val tx = hx - dx * 0.25f * f
            val ty = hy - dy * 0.25f * f
            val sx = if (rot90) ty else tx
            val sy = if (rot90) tx else ty
            sprites.glow(c, Sprites.WHITE, sx, sy, unit * (0.012f - 0.008f * f), 0.7f * (1f - f) * env)
        }
    }

    private class Lcg(private var s: Int) {
        fun next(): Float {
            s = s * 1664525 + 1013904223
            return ((s ushr 8) and 0xFFFF) / 65536f
        }
    }

    private companion object {
        /** The coloured nebula clouds are off: the universe is pure black. */
        const val NEBULAE = false
        const val TINY = 330
        const val BAND = 300
        const val MID = 130
        const val BRIGHT = 9
        const val NEBS = 8
        const val GDOTS = 90
        const val PLANETS = 5
        const val ROCKS = 34
        const val DUST = 36
        const val ZONE_LEN = 9000f
        val PARALLAX = floatArrayOf(0.10f, 0.20f, 0.42f)
        val IDLE = floatArrayOf(4f, 9f, 18f) // pixels per second of slow drift when nothing scrolls
        val ALPHA = intArrayOf(80, 130, 210)
        val SIZE = floatArrayOf(0.9f, 1.2f, 1.7f)
        val FAM_KIND = intArrayOf(Sprites.VIOLET, Sprites.PAL, Sprites.PINK, Sprites.CYAN)
        /** Star colours by temperature: blue-white, white-blue, white, yellow-white, yellow-orange, orange. */
        val TEMP = intArrayOf(Color.rgb(155, 176, 255), Color.rgb(202, 215, 255), Color.rgb(248, 247, 255), Color.rgb(255, 244, 234), Color.rgb(255, 210, 161), Color.rgb(255, 177, 128))
        val GLOW_OF_BODY = intArrayOf(Sprites.CYAN, Sprites.VIOLET, Sprites.PINK, Sprites.GOLD, Sprites.BLUE)
    }
}
