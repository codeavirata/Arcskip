package app.arcskip.engine.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import app.arcskip.adaptive.Logical
import app.arcskip.design.Theme
import app.arcskip.sim.Sim
import app.arcskip.sim.SimSnapshot
import app.arcskip.sim.Tuning

/**
 * The eighteen hazards, drawn as instrument symbols: a dark #0B111E core, a 1.5 to 2 dp rim in the hazard colour (red = solid and lethal, amber = timed or
 * swept, indigo = fields and forces) and no more light than the shape needs. Each one has its own silhouette, so a hazard is told apart at a glance
 * by its outline alone, before colour:
 *
 *   World 1  asteroid field (6 to 8 sided turning rock) - debris ring (gapped band round a planet) - solar flare (closing, then bursting ring) - drift mine (octagon, blinking LED)
 *   World 2  orbital tether (two nodes, one beam) - gravity well (rings falling inwards) - sweeping beacon (18 degree cone) - split gate (two sliding pylons)
 *   World 3  rotor (two or three blades, crimson leading edges) - space pirates (chevron hull, twin thrusters, sweeping aim cone) - EMP disruptor (jagged ring) - ricochet shield (tilted plate)
 *   World 4  twin comets (24 sample ice-blue tails) - ion storm corridor (streaming band) - phase barrier (violet bar and countdown ring) - magnetic repulsor (rings flying outwards)
 *   World 5  black hole (pure black core, gold photon ring, tilted disc) - singularity cascade (three small holes pulsing in turn)
 *
 * Renderer only: it reads the snapshot and the wall clock, never touches the sim, and draws exactly the sim's hit shapes (the shape you see is the shape that kills).
 * Every Paint, Path and RectF is made once. Sizes are in dp, converted with the plan's density.
 */
class HazardArt(private val sprites: Sprites) {
    interface Host { fun fade(x: Float, y: Float): Float }

    private var host: Host? = null
    private var nowS = 0f
    private var dpL = 1f
    private var orbLx = 0f
    private var orbLy = 0f
    private var dash: DashPathEffect = DashPathEffect(floatArrayOf(6f, 6f), 0f)
    private var dashFor = -1f

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val box = RectF()
    private val path = Path()
    private val coneFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private var coneAmber: Shader? = null
    private var coneRed: Shader? = null

    private val rocks = Array(ROCKS) { polygon(6 + it % 3, it, 0.70f, 1.0f) }
    private val octagon = polygon(8, 99, 1f, 1f)
    private val corsair = Path().apply {
        moveTo(0f, 1.0f); lineTo(1.12f, -0.72f); lineTo(0.5f, -0.42f); lineTo(0f, -0.70f); lineTo(-0.5f, -0.42f); lineTo(-1.12f, -0.72f); close()
    }

    private fun lx(v: Int): Float = v * INV
    private fun ly(v: Int): Float = HOST_Y - v * INV
    private fun lerp(a: Int, b: Int, f: Float): Int = a + ((b - a) * f).toInt()
    private fun sinf(a: Float): Float = Math.sin(a.toDouble()).toFloat()
    private fun cosf(a: Float): Float = Math.cos(a.toDouble()).toFloat()
    /** A sim heading in Brad, as radians counter-clockwise on the sim's y-up plane. */
    private fun rad(brad: Int): Float = ((brad.toLong() and 0xFFFFFFFFL).toFloat() / 4294967296f) * TWO_PI
    private fun col(argb: Int, a: Float): Int = Theme.withAlpha(argb, a.coerceIn(0f, 1f))
    private fun dp(v: Float): Float = v * dpL

    /** Call once per corridor draw, before the passes below. [orbX], [orbY] are the orb's logical position (the pirates aim at it). */
    fun begin(host: Host, nowS: Float, dpL: Float, orbLx: Float, orbLy: Float) {
        this.host = host
        this.nowS = nowS
        this.dpL = dpL
        this.orbLx = orbLx
        this.orbLy = orbLy
        if (dpL != dashFor) {
            dashFor = dpL
            dash = DashPathEffect(floatArrayOf(5f * dpL, 5f * dpL), 0f)
        }
        if (coneAmber == null) {
            coneAmber = LinearGradient(0f, 0f, 1f, 0f, intArrayOf(col(Theme.HAZARD_AMBER, 0.50f), col(Theme.HAZARD_AMBER, 0.06f)), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
            coneRed = LinearGradient(0f, 0f, 1f, 0f, intArrayOf(col(Theme.HAZARD_RED, 0.34f), col(Theme.HAZARD_RED, 0.02f)), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
        }
    }

    /** Fields and forces, drawn under the planets: wells, repulsors, black holes, cascades, ion storms, EMP fields. */
    fun drawFields(c: Canvas, s: SimSnapshot, a: Float) {
        for (i in 0 until s.hazardCount) {
            val k = s.hKind[i]
            if (k != Sim.H_WELL && k != Sim.H_REPEL && k != Sim.H_HOLE && k != Sim.H_CASC && k != Sim.H_ION && k != Sim.H_EMP) continue
            val x = lx(lerp(s.hPrevX[i], s.hX[i], a))
            val y = ly(lerp(s.hPrevY[i], s.hY[i], a))
            val f = host!!.fade(x, y)
            if (f <= 0f) continue
            when (k) {
                Sim.H_WELL -> well(c, x, y, s.hR[i] * INV, f)
                Sim.H_REPEL -> repulsor(c, x, y, s.hR[i] * INV, f)
                Sim.H_HOLE -> blackHole(c, i, s, x, y, f)
                Sim.H_CASC -> cascadeHole(c, i, s, x, y, f)
                Sim.H_ION -> ionStorm(c, i, s, x, y, f)
                Sim.H_EMP -> emp(c, i, s, x, y, f)
            }
        }
    }

    /** Solid and swept hazards, drawn over the planets. */
    fun drawSolids(c: Canvas, s: SimSnapshot, a: Float) {
        for (i in 0 until s.hazardCount) {
            val k = s.hKind[i]
            if (k == Sim.H_WELL || k == Sim.H_REPEL || k == Sim.H_HOLE || k == Sim.H_CASC || k == Sim.H_ION || k == Sim.H_EMP) continue
            val x = lx(lerp(s.hPrevX[i], s.hX[i], a))
            val y = ly(lerp(s.hPrevY[i], s.hY[i], a))
            val f = host!!.fade(x, y)
            if (f <= 0f) continue
            val r = s.hR[i] * INV
            when (k) {
                Sim.H_SINGLE, Sim.H_BELT -> asteroid(c, i, x, y, r, f)
                Sim.H_RING -> debrisRing(c, i, s, x, y, f)
                Sim.H_FLARE -> solarFlare(c, i, s, x, y, f)
                Sim.H_MINE -> driftMine(c, i, x, y, r, f)
                Sim.H_TETHER -> tether(c, i, s, x, y, r, f)
                Sim.H_BEACON -> beacon(c, i, s, x, y, r, f)
                Sim.H_GATE -> gatePylon(c, i, s, x, y, r, f)
                Sim.H_PAIR -> rotorBlade(c, i, s, x, y, r, f)
                Sim.H_PIRATE -> pirate(c, i, s, x, y, r, f)
                Sim.H_SHOT -> cannonball(c, i, s, x, y, r, f)
                Sim.H_RICO -> ricochet(c, i, s, x, y, r, f)
                Sim.H_COMET -> comet(c, i, s, x, y, r, f)
                Sim.H_PHASE -> phaseBarrier(c, i, s, x, y, r, f)
            }
        }
    }

    // ---- shared pieces ------------------------------------------------------------------------------------------------------------------

    /** A dark disc with a rim: the basic body of every solid hazard. */
    private fun core(c: Canvas, x: Float, y: Float, r: Float, rim: Int, f: Float, rimDp: Float = 2f) {
        fill.color = col(Theme.VOID_CENTRE, f)
        c.drawCircle(x, y, r, fill)
        line.pathEffect = null
        line.strokeWidth = dp(rimDp)
        line.color = col(rim, 0.95f * f)
        c.drawCircle(x, y, r, line)
    }

    private fun ring(c: Canvas, x: Float, y: Float, r: Float, color: Int, alpha: Float, widthDp: Float, dashed: Boolean = false) {
        if (r <= 0.5f) return
        line.pathEffect = if (dashed) dash else null
        line.strokeWidth = dp(widthDp)
        line.color = col(color, alpha)
        c.drawCircle(x, y, r, line)
        line.pathEffect = null
    }

    private fun arc(c: Canvas, x: Float, y: Float, r: Float, startDeg: Float, sweepDeg: Float, color: Int, alpha: Float, widthDp: Float) {
        box.set(x - r, y - r, x + r, y + r)
        line.pathEffect = null
        line.strokeWidth = dp(widthDp)
        line.color = col(color, alpha)
        c.drawArc(box, startDeg, sweepDeg, false, line)
    }

    // ---- world 1 --------------------------------------------------------------------------------------------------------------------------

    /** An irregular rock of 6 to 8 corners, tumbling; a couple of facet lines. */
    private fun asteroid(c: Canvas, i: Int, x: Float, y: Float, r: Float, f: Float) {
        val shape = rocks[i % ROCKS]
        c.save()
        c.translate(x, y)
        c.rotate(nowS * (14f + (i % 5) * 6f) * (if (i % 2 == 0) 1f else -1f) + i * 37f)
        c.scale(r, r)
        fill.color = col(Theme.VOID_CENTRE, f)
        c.drawPath(shape, fill)
        line.pathEffect = null
        line.strokeJoin = Paint.Join.ROUND
        line.strokeWidth = dp(2f) / r
        line.color = col(Theme.HAZARD_RED, 0.95f * f)
        c.drawPath(shape, line)
        line.strokeWidth = dp(1f) / r
        line.color = col(Theme.HAZARD_RED, 0.30f * f)
        c.drawLine(-0.45f, -0.30f, 0.20f, 0.10f, line)
        c.drawLine(0.20f, 0.10f, 0.05f, 0.55f, line)
        c.restore()
    }

    /** A band of debris round the planet ahead, open in a gap that turns ([Tuning.RING_GAP_HALF] either side of its middle). Lethal on the band, safe in the gap and inside. */
    private fun debrisRing(c: Canvas, i: Int, s: SimSnapshot, x: Float, y: Float, f: Float) {
        val big = s.hExt[i] * INV
        val half = s.hR[i] * INV
        val gapDeg = -rad(s.hAng[i]) * DEG
        val gapHalf = Tuning.RING_GAP_HALF / 4294967296f * 360f
        val start = gapDeg + gapHalf
        val sweep = 360f - 2f * gapHalf
        // the band: a hairline guide, then shards strung along it
        arc(c, x, y, big, start, sweep, Theme.HAZARD_RED, 0.30f * f, 1f)
        val n = 25
        for (k in 0 until n) {
            val ang = start + sweep * (k + 0.5f) / n
            val jit = ((k * 7 + 3) % 5 - 2) * 0.26f * half
            val rr = big + jit
            val ca = cosf(ang * RAD)
            val sa = sinf(ang * RAD)
            val sz = half * (0.80f + 0.35f * (((k * 5) % 4) / 3f))
            val px = x + ca * rr
            val py = y + sa * rr
            c.save()
            c.translate(px, py)
            c.rotate(ang + 40f * ((k % 3) - 1))
            fill.color = col(Theme.VOID_CENTRE, f)
            box.set(-sz * 1.2f, -sz * 0.7f, sz * 1.2f, sz * 0.7f)
            c.drawRect(box, fill)
            line.pathEffect = null
            line.strokeWidth = dp(1.5f)
            line.color = col(Theme.HAZARD_RED, 0.95f * f)
            c.drawRect(box, line)
            c.restore()
        }
        // the open ends of the band are marked, so the way in reads
        for (e in 0 until 2) {
            val ang = (start + (if (e == 0) 0f else sweep)) * RAD
            val ca = cosf(ang)
            val sa = sinf(ang)
            line.strokeWidth = dp(1.5f)
            line.color = col(Theme.HAZARD_AMBER, 0.85f * f)
            c.drawLine(x + ca * (big - half * 2.2f), y + sa * (big - half * 2.2f), x + ca * (big + half * 2.2f), y + sa * (big + half * 2.2f), line)
        }
    }

    /** A solar flare: a ring closes on the planet (the warning), then a lethal ring spreads out from it. */
    private fun solarFlare(c: Canvas, i: Int, s: SimSnapshot, x: Float, y: Float, f: Float) {
        val base = s.hR[i] * INV
        val reach = s.hExt[i] * INV
        val cyc = s.hCycle[i]
        val tel = Tuning.FLARE_TEL
        val bur = Tuning.FLARE_BURST
        val band = Tuning.FLARE_BAND_U.toFloat()
        if (cyc < tel) {
            val q = cyc / tel.toFloat() // 0 to 1: the ring closes in
            val rr = base + reach * (1f - q)
            ring(c, x, y, rr, Theme.HAZARD_AMBER, (0.25f + 0.65f * q) * f, 1.5f, true)
            ring(c, x, y, base + 6f * dpL, Theme.HAZARD_AMBER, 0.20f * q * f, 1f)
        } else if (cyc < tel + bur) {
            val u = (cyc - tel) / bur.toFloat()
            val rr = base + reach * u
            val fade = 1f - u * 0.5f
            // the lethal band: dark core, amber rims, and a white-hot centre line
            line.pathEffect = null
            line.strokeWidth = dp(1f) + band * 2f
            line.color = col(Theme.VOID_CENTRE, 0.85f * fade * f)
            c.drawCircle(x, y, rr, line)
            ring(c, x, y, rr - band, Theme.HAZARD_AMBER, 0.95f * fade * f, 2f)
            ring(c, x, y, rr + band, Theme.HAZARD_AMBER, 0.95f * fade * f, 2f)
            ring(c, x, y, rr, Theme.INK, 0.80f * fade * f, 1f)
        } else {
            // idle: a few small amber ticks at the compass points, breathing
            val br = 0.18f + 0.10f * sinf(nowS * 2.4f + i)
            for (k in 0 until 4) {
                val ang = k * 90f * RAD + 0.785f
                line.strokeWidth = dp(1.5f)
                line.color = col(Theme.HAZARD_AMBER, br * f)
                c.drawLine(x + cosf(ang) * (base + dp(5f)), y + sinf(ang) * (base + dp(5f)), x + cosf(ang) * (base + dp(11f)), y + sinf(ang) * (base + dp(11f)), line)
            }
        }
    }

    /** A drift mine: an octagon with a spike at each corner and a crimson LED that blinks. */
    private fun driftMine(c: Canvas, i: Int, x: Float, y: Float, r: Float, f: Float) {
        c.save()
        c.translate(x, y)
        c.rotate(nowS * 9f * (if (i % 2 == 0) 1f else -1f) + i * 23f)
        c.scale(r * 0.92f, r * 0.92f)
        fill.color = col(Theme.VOID_CENTRE, f)
        c.drawPath(octagon, fill)
        line.pathEffect = null
        line.strokeJoin = Paint.Join.ROUND
        line.strokeWidth = dp(2f) / (r * 0.92f)
        line.color = col(Theme.HAZARD_RED, 0.95f * f)
        c.drawPath(octagon, line)
        line.strokeWidth = dp(1f) / (r * 0.92f)
        line.color = col(Theme.HAZARD_RED, 0.40f * f)
        c.save(); c.scale(0.55f, 0.55f); c.drawPath(octagon, line); c.restore()
        for (k in 0 until 8) { // spikes
            val ang = (k * 45f + 22.5f) * RAD
            line.strokeWidth = dp(1.5f) / (r * 0.92f)
            line.color = col(Theme.HAZARD_RED, 0.85f * f)
            c.drawLine(cosf(ang) * 1.0f, sinf(ang) * 1.0f, cosf(ang) * 1.22f, sinf(ang) * 1.22f, line)
        }
        c.restore()
        val on = (nowS * 1.25f + i * 0.31f) % 1f < 0.22f
        val led = if (on) 1f else 0.18f
        if (on) sprites.glow(c, Sprites.RED, x, y, r * 2.4f, 0.55f * f)
        fill.color = col(Theme.HAZARD_RED, led * f)
        c.drawCircle(x, y, r * 0.2f, fill)
    }

    // ---- world 2 --------------------------------------------------------------------------------------------------------------------------

    /** Two nodes on a turning arm and the laser between them. */
    private fun tether(c: Canvas, i: Int, s: SimSnapshot, x: Float, y: Float, node: Float, f: Float) {
        val half = s.hExt[i] * INV
        val ang = rad(s.hAng[i])
        val dx = cosf(ang) * half
        val dy = -sinf(ang) * half
        val pulse = 0.85f + 0.15f * sinf(nowS * 9f + i)
        // beam: a soft wide line, a red line, a white core
        line.pathEffect = null
        line.strokeWidth = dp(9f)
        line.color = col(Theme.HAZARD_RED, 0.16f * f)
        c.drawLine(x - dx, y - dy, x + dx, y + dy, line)
        line.strokeWidth = dp(2.4f)
        line.color = col(Theme.HAZARD_RED, 0.9f * pulse * f)
        c.drawLine(x - dx, y - dy, x + dx, y + dy, line)
        line.strokeWidth = dp(1f)
        line.color = col(Theme.INK, 0.85f * pulse * f)
        c.drawLine(x - dx, y - dy, x + dx, y + dy, line)
        core(c, x - dx, y - dy, node, Theme.HAZARD_RED, f)
        core(c, x + dx, y + dy, node, Theme.HAZARD_RED, f)
        fill.color = col(Theme.HAZARD_RED, 0.9f * f)
        c.drawCircle(x - dx, y - dy, node * 0.28f, fill)
        c.drawCircle(x + dx, y + dy, node * 0.28f, fill)
        // the axis the arm turns about
        fill.color = col(Theme.INK, 0.35f * f)
        c.drawCircle(x, y, dp(2f), fill)
    }

    /** A lighthouse with an amber cone, 18 degrees wide, that swings across the flight line. */
    private fun beacon(c: Canvas, i: Int, s: SimSnapshot, x: Float, y: Float, node: Float, f: Float) {
        val len = s.hExt[i] * INV
        val ang = rad(s.hAng[i])
        val tanHalf = Tuning.BEACON_TAN_Q16 * INV
        c.save()
        c.translate(x, y)
        c.rotate(-ang * DEG)
        c.scale(len, len)
        path.reset()
        path.moveTo(0f, 0f); path.lineTo(1f, -tanHalf); path.lineTo(1f, tanHalf); path.close()
        coneFill.shader = coneAmber
        coneFill.alpha = (255 * f).toInt()
        c.drawPath(path, coneFill)
        line.pathEffect = null
        line.strokeJoin = Paint.Join.ROUND
        line.strokeWidth = dp(1.5f) / len
        line.color = col(Theme.HAZARD_AMBER, 0.85f * f)
        c.drawLine(0f, 0f, 1f, -tanHalf, line)
        c.drawLine(0f, 0f, 1f, tanHalf, line)
        c.restore()
        // the lamp: a hexagon with a lens
        core(c, x, y, node, Theme.HAZARD_AMBER, f)
        line.strokeWidth = dp(1f)
        line.color = col(Theme.HAZARD_AMBER, 0.6f * f)
        c.drawCircle(x, y, node * 0.5f, line)
        fill.color = col(Theme.HAZARD_AMBER, (0.7f + 0.3f * sinf(nowS * 5f)) * f)
        c.drawCircle(x, y, node * 0.22f, fill)
    }

    /** One pylon of a split gate; the left one also draws the dashed line across the opening. */
    private fun gatePylon(c: Canvas, i: Int, s: SimSnapshot, x: Float, y: Float, r: Float, f: Float) {
        val dir = s.hVar[i]
        val hub = lx(s.hCx[i])
        if (dir < 0) {
            val other = hub + (hub - x)
            line.pathEffect = dash
            line.strokeWidth = dp(1f)
            line.color = col(Theme.HAZARD_AMBER, 0.35f * f)
            c.drawLine(x + r, y, other - r, y, line)
            line.pathEffect = null
        }
        core(c, x, y, r, Theme.HAZARD_RED, f)
        // a chevron on the inner side, pointing across the opening
        val d = if (dir < 0) 1f else -1f
        line.strokeWidth = dp(1.5f)
        line.color = col(Theme.HAZARD_AMBER, 0.9f * f)
        c.drawLine(x + d * r * 0.1f, y - r * 0.45f, x + d * r * 0.55f, y, line)
        c.drawLine(x + d * r * 0.55f, y, x + d * r * 0.1f, y + r * 0.45f, line)
        line.color = col(Theme.HAZARD_RED, 0.5f * f)
        line.strokeWidth = dp(1f)
        c.drawLine(x - d * r * 0.5f, y - r * 0.45f, x - d * r * 0.5f, y + r * 0.45f, line)
    }

    /** A gravity well: indigo rings that keep falling inwards, and a dark centre. */
    private fun well(c: Canvas, x: Float, y: Float, r: Float, f: Float) {
        for (k in 0 until 5) {
            val q = (nowS * 0.45f + k / 5f) % 1f
            val rr = r * (1f - q)
            ring(c, x, y, rr, Theme.HAZARD_INDIGO, (0.12f + 0.62f * q) * f, 1.5f)
        }
        ring(c, x, y, r, Theme.HAZARD_INDIGO, 0.16f * f, 1f, true)
        core(c, x, y, r * 0.07f + dp(5f), Theme.HAZARD_INDIGO, f, 1.5f)
    }

    // ---- world 3 --------------------------------------------------------------------------------------------------------------------------

    /**
     * One arm of a rotor: a thin spoke from the hub out to a blade head, which is the hit shape. The head's leading edge (the side that meets the
     * orb as the arm turns) is a thick crimson arc; the trailing half has only a hairline rim.
     */
    private fun rotorBlade(c: Canvas, i: Int, s: SimSnapshot, tipX: Float, tipY: Float, r: Float, f: Float) {
        val hx = lx(s.hCx[i])
        val hy = ly(s.hCy[i])
        val ccw = (s.hVar[i] and 256) == 0 // the sign of the turn, from the sim; sim y is up, so counter-clockwise on the sim is counter-clockwise on screen
        val armDeg = Math.toDegrees(Math.atan2((tipY - hy).toDouble(), (tipX - hx).toDouble())).toFloat()
        line.pathEffect = null
        line.strokeWidth = dp(1f)
        line.color = col(Theme.HAZARD_RED, 0.38f * f)
        c.drawLine(hx, hy, tipX, tipY, line)
        fill.color = col(Theme.VOID_CENTRE, f)
        c.drawCircle(tipX, tipY, r, fill)
        line.strokeWidth = dp(1f)
        line.color = col(Theme.HAZARD_RED, 0.55f * f)
        c.drawCircle(tipX, tipY, r, line)
        val lead = armDeg + (if (ccw) -90f else 90f)
        arc(c, tipX, tipY, r, lead - 75f, 150f, Theme.HAZARD_RED, 1f * f, 2.6f)
        arc(c, tipX, tipY, r * 0.55f, lead - 55f, 110f, Theme.HAZARD_RED, 0.55f * f, 1f)
        // the hub (drawn with every arm: the same disc each time)
        core(c, hx, hy, dp(9f), Theme.HAZARD_RED, f, 1.5f)
        fill.color = col(Theme.HAZARD_RED, 0.9f * f)
        c.drawCircle(hx, hy, dp(2.5f), fill)
    }

    /** A pirate ship: an angular chevron hull, twin amber thrusters, and a red cone that sweeps for the orb. */
    private fun pirate(c: Canvas, i: Int, s: SimSnapshot, x: Float, y: Float, r: Float, f: Float) {
        val charge = s.hAux[i] / 100f
        // aim: sweeping while it searches, locked on the orb as it charges
        val toOrb = Math.atan2((orbLy - y).toDouble(), (orbLx - x).toDouble()).toFloat()
        val sweep = sinf(nowS * 2.1f + i) * 0.28f
        val aim = toOrb + sweep * (1f - charge)
        val reach = 330f
        c.save()
        c.translate(x, y)
        c.rotate(aim * DEG)
        c.scale(reach, reach)
        val half = 0.12f
        path.reset()
        path.moveTo(0f, 0f); path.lineTo(1f, -half); path.lineTo(1f, half); path.close()
        coneFill.shader = coneRed
        coneFill.alpha = ((0.45f + 0.55f * charge) * 255 * f).toInt()
        c.drawPath(path, coneFill)
        line.pathEffect = null
        line.strokeWidth = dp(1f) / reach
        line.color = col(Theme.HAZARD_RED, (0.30f + 0.55f * charge) * f)
        c.drawLine(0f, 0f, 1f, -half, line)
        c.drawLine(0f, 0f, 1f, half, line)
        c.restore()
        // the hull points at the orb
        c.save()
        c.translate(x, y)
        c.rotate(toOrb * DEG - 90f)
        c.scale(r, r)
        fill.color = col(Theme.VOID_CENTRE, f)
        c.drawPath(corsair, fill)
        line.strokeJoin = Paint.Join.MITER
        line.strokeWidth = dp(2f) / r
        line.color = col(Theme.HAZARD_RED, 0.97f * f)
        c.drawPath(corsair, line)
        line.strokeWidth = dp(1f) / r
        line.color = col(Theme.HAZARD_RED, 0.45f * f)
        c.drawLine(0f, -0.55f, 0f, 0.55f, line)
        // twin thrusters, flickering
        val fl = 0.65f + 0.35f * sinf(nowS * 31f + i)
        for (side in -1..1 step 2) {
            fill.color = col(Theme.HAZARD_AMBER, 0.95f * f)
            c.drawCircle(side * 0.42f, -0.52f, 0.13f, fill)
            line.strokeWidth = dp(2f) / r
            line.color = col(Theme.HAZARD_AMBER, 0.7f * fl * f)
            c.drawLine(side * 0.42f, -0.62f, side * 0.42f, -0.62f - 0.5f * fl, line)
        }
        c.restore()
        line.strokeJoin = Paint.Join.ROUND
        if (charge > 0.05f) {
            arc(c, x, y, r * 1.6f, -90f, 360f * charge, if (charge > 0.8f) Theme.HAZARD_RED else Theme.HAZARD_AMBER, 0.9f * f, 1.5f)
        }
    }

    /** A cannonball: a dark ball with a red rim and a hot centre, trailing a short comet tail. */
    private fun cannonball(c: Canvas, i: Int, s: SimSnapshot, x: Float, y: Float, r: Float, f: Float) {
        var dx = lx(s.hPrevX[i]) - lx(s.hX[i])
        var dy = ly(s.hPrevY[i]) - ly(s.hY[i])
        val len = Math.sqrt((dx * dx + dy * dy).toDouble()).toFloat()
        if (len < 0.01f) { dx = 0f; dy = -1f } else { dx /= len; dy /= len }
        for (k in 1..5) {
            fill.color = col(Theme.HAZARD_RED, 0.40f * (1f - k / 6f) * f)
            c.drawCircle(x + dx * k * r * 1.1f, y + dy * k * r * 1.1f, r * (1f - k * 0.13f), fill)
        }
        core(c, x, y, r, Theme.HAZARD_RED, f)
        fill.color = col(Theme.INK, 0.95f * f)
        c.drawCircle(x, y, r * 0.38f, fill)
    }

    /** An EMP disruptor: a ring of jagged arcs while the field is up (the planets stop pulling), a dim dashed ring while it is down. */
    private fun emp(c: Canvas, i: Int, s: SimSnapshot, x: Float, y: Float, f: Float) {
        val r = s.hR[i] * INV
        val cyc = s.hCycle[i]
        val up = cyc < Tuning.EMP_ACTIVE
        if (up) {
            fill.color = col(Theme.HAZARD_AMBER, 0.06f * f)
            c.drawCircle(x, y, r, fill)
            // a jagged ring: 28 points whose radius jumps with the clock
            val n = 28
            path.reset()
            for (k in 0..n) {
                val ang = k.toFloat() / n * TWO_PI
                val jag = 1f + 0.08f * (((k * 7 + (nowS * 14f).toInt() * 5) % 5) - 2) / 2f
                val px = x + cosf(ang) * r * jag
                val py = y + sinf(ang) * r * jag
                if (k == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            line.pathEffect = null
            line.strokeJoin = Paint.Join.MITER
            line.strokeWidth = dp(1.5f)
            line.color = col(Theme.HAZARD_AMBER, 0.9f * f)
            c.drawPath(path, line)
            line.strokeJoin = Paint.Join.ROUND
            // the emitter: a dark disc with four prongs
            core(c, x, y, dp(11f), Theme.HAZARD_AMBER, f, 1.5f)
            for (k in 0 until 4) {
                val ang = (k * 90f + nowS * 40f) * RAD
                line.strokeWidth = dp(1.5f)
                line.color = col(Theme.HAZARD_AMBER, 0.9f * f)
                c.drawLine(x + cosf(ang) * dp(13f), y + sinf(ang) * dp(13f), x + cosf(ang) * dp(21f), y + sinf(ang) * dp(21f), line)
            }
            // how long it stays up
            arc(c, x, y, r + dp(6f), -90f, 360f * (1f - cyc / Tuning.EMP_ACTIVE.toFloat()), Theme.HAZARD_AMBER, 0.55f * f, 1f)
        } else {
            ring(c, x, y, r, Theme.HAZARD_AMBER, 0.28f * f, 1f, true)
            core(c, x, y, dp(11f), Theme.HAZARD_AMBER, f * 0.45f, 1.5f)
            val left = (4096 - cyc) / (4096f - Tuning.EMP_ACTIVE) // 1 just after it drops, 0 just before it fires again
            arc(c, x, y, r + dp(6f), -90f, 360f * (1f - left), Theme.HAZARD_AMBER, 0.40f * f, 1f)
        }
    }

    /** A ricochet plate: a tilted bar that slides about and bounces the orb. Indigo, with the bounce side marked by a chevron. */
    private fun ricochet(c: Canvas, i: Int, s: SimSnapshot, x: Float, y: Float, half: Float, f: Float) {
        val ang = rad(s.hAng[i])
        val t = Tuning.RICO_T_U.toFloat()
        c.save()
        c.translate(x, y)
        c.rotate(-ang * DEG)
        box.set(-half - t, -t, half + t, t)
        fill.color = col(Theme.VOID_CENTRE, f)
        c.drawRoundRect(box, t, t, fill)
        line.pathEffect = null
        line.strokeWidth = dp(2f)
        line.color = col(Theme.HAZARD_INDIGO, 0.97f * f)
        c.drawRoundRect(box, t, t, line)
        line.strokeWidth = dp(1f)
        line.color = col(Theme.HAZARD_INDIGO, 0.55f * f)
        c.drawLine(-half * 0.8f, 0f, half * 0.8f, 0f, line)
        // chevrons on the bounce side (up in the plate's frame)
        for (k in -1..1) {
            val cx = k * half * 0.62f
            line.strokeWidth = dp(1.5f)
            line.color = col(Theme.HAZARD_INDIGO, 0.8f * f)
            c.drawLine(cx - dp(3.5f), -t - dp(6f), cx, -t - dp(10f), line)
            c.drawLine(cx, -t - dp(10f), cx + dp(3.5f), -t - dp(6f), line)
        }
        c.restore()
    }

    // ---- world 4 --------------------------------------------------------------------------------------------------------------------------

    /** A twin comet: a white head with an ice-blue rim and a 24 sample tail along its path. Riding it is safe. */
    private fun comet(c: Canvas, i: Int, s: SimSnapshot, x: Float, y: Float, r: Float, f: Float) {
        val used = s.hUsed[i] != 0
        val dim = if (used) 0.3f else 1f
        var dx = lx(s.hPrevX[i]) - lx(s.hX[i])
        val dir = if (dx > 0.001f) 1f else if (dx < -0.001f) -1f else (if (i % 2 == 0) 1f else -1f)
        dx = dir
        // the tail: a tapering wedge, then 24 samples along it
        val len = TAIL * r * 0.8f
        path.reset()
        path.moveTo(x, y - r * 0.72f); path.lineTo(x + dx * len, y); path.lineTo(x, y + r * 0.72f); path.close()
        fill.color = col(ICE, 0.20f * f * dim)
        c.drawPath(path, fill)
        for (k in 1..TAIL) {
            val q = k / TAIL.toFloat()
            val wob = sinf(nowS * 6f + k * 0.5f + i) * r * 0.16f * q
            fill.color = col(ICE, 0.85f * (1f - q) * f * dim)
            c.drawCircle(x + dx * k * r * 0.8f, y + wob, r * 0.30f * (1f - 0.7f * q) + dp(0.5f), fill)
        }
        line.pathEffect = null
        line.strokeWidth = dp(1f)
        line.color = col(ICE, 0.30f * f * dim)
        c.drawLine(x, y, x + dx * len, y, line)
        fill.color = col(Theme.VOID_CENTRE, f * dim)
        c.drawCircle(x, y, r * 0.78f, fill)
        line.strokeWidth = dp(1.5f)
        line.color = col(ICE, 0.95f * f * dim)
        c.drawCircle(x, y, r * 0.78f, line)
        fill.color = col(Theme.INK, 0.95f * f * dim)
        c.drawCircle(x, y, r * 0.34f, fill)
        if (!used) ring(c, x, y, r * 1.25f, ICE, 0.35f * f, 1f, true)
    }

    /** An ion storm: a wide dashed-edged band with streaks running the way the gust blows; the streaks quicken as the gust strengthens. */
    private fun ionStorm(c: Canvas, i: Int, s: SimSnapshot, x: Float, y: Float, f: Float) {
        val halfW = s.hExt[i] * INV
        val halfH = s.hR[i] * INV
        val gust = sinf(s.hCycle[i] / 4096f * TWO_PI) // -1 to 1
        box.set(x - halfW, y - halfH, x + halfW, y + halfH)
        fill.color = col(Theme.HAZARD_INDIGO, 0.06f * f)
        c.drawRect(box, fill)
        line.pathEffect = dash
        line.strokeWidth = dp(1f)
        line.color = col(Theme.HAZARD_INDIGO, 0.40f * f)
        c.drawLine(x - halfW, y - halfH, x + halfW, y - halfH, line)
        c.drawLine(x - halfW, y + halfH, x + halfW, y + halfH, line)
        line.pathEffect = null
        // streaks drift with the gust (offset follows the integral of the gust, approximated by the clock and its sign)
        val n = 11
        for (k in 0 until n) {
            val lane = (k * 5 % n) / (n - 1f) * 2f - 1f
            val speed = 40f + 90f * Math.abs(gust)
            val phase = ((nowS * speed * (if (gust >= 0f) 1f else -1f) + k * 97f) % (halfW * 2f) + halfW * 2f) % (halfW * 2f)
            val sx = x - halfW + phase
            val len = dp(26f) + dp(30f) * Math.abs(gust)
            val sy = y + lane * halfH * 0.8f
            val d = if (gust >= 0f) 1f else -1f
            line.strokeWidth = dp(1.5f)
            line.color = col(Theme.HAZARD_INDIGO, (0.25f + 0.5f * Math.abs(gust)) * f * edgeFade(sx - x, halfW))
            val x0 = sx.coerceIn(x - halfW, x + halfW)
            val x1 = (sx - d * len).coerceIn(x - halfW, x + halfW)
            if (x0 != x1) c.drawLine(x0, sy, x1, sy, line)
        }
        // an arrow at each end showing the way it blows
        val d = if (gust >= 0f) 1f else -1f
        for (e in -1..1 step 2) {
            val ax = x + e * (halfW - dp(18f))
            line.strokeWidth = dp(1.5f)
            line.color = col(Theme.HAZARD_INDIGO, (0.3f + 0.6f * Math.abs(gust)) * f)
            c.drawLine(ax - d * dp(7f), y - dp(6f), ax + d * dp(3f), y, line)
            c.drawLine(ax + d * dp(3f), y, ax - d * dp(7f), y + dp(6f), line)
        }
    }

    private fun edgeFade(dx: Float, halfW: Float): Float = (1f - Math.abs(dx) / halfW).coerceIn(0f, 1f).let { Math.min(1f, it * 4f) }

    /** A phase barrier: a violet bar that is solid for just over half of its cycle and a dashed ghost for the rest, with a ring that counts down to the change. */
    private fun phaseBarrier(c: Canvas, i: Int, s: SimSnapshot, x: Float, y: Float, half: Float, f: Float) {
        val cyc = s.hCycle[i]
        val solid = cyc < Tuning.PHASE_SOLID
        val ang = rad(s.hAng[i])
        val t = Tuning.PHASE_W_U.toFloat()
        c.save()
        c.translate(x, y)
        c.rotate(-ang * DEG)
        box.set(-half - t, -t, half + t, t)
        if (solid) {
            fill.color = col(Theme.VOID_CENTRE, f)
            c.drawRoundRect(box, t, t, fill)
            line.pathEffect = null
            line.strokeWidth = dp(2f)
            line.color = col(Theme.HAZARD_INDIGO, 0.97f * f)
            c.drawRoundRect(box, t, t, line)
            line.strokeWidth = dp(1f)
            line.color = col(Theme.INK, 0.5f * f)
            c.drawLine(-half * 0.85f, 0f, half * 0.85f, 0f, line)
        } else {
            line.pathEffect = dash
            line.strokeWidth = dp(1f)
            line.color = col(Theme.HAZARD_INDIGO, 0.45f * f)
            c.drawRoundRect(box, t, t, line)
            line.pathEffect = null
        }
        c.restore()
        // the countdown ring at the middle: how much of the current state is left
        val left = if (solid) 1f - cyc / Tuning.PHASE_SOLID.toFloat() else 1f - (cyc - Tuning.PHASE_SOLID) / (4096f - Tuning.PHASE_SOLID)
        val rr = dp(15f)
        ring(c, x, y, rr, Theme.HAZARD_INDIGO, 0.22f * f, 1f)
        arc(c, x, y, rr, -90f, 360f * left, Theme.HAZARD_INDIGO, (if (solid) 0.95f else 0.6f) * f, 1.5f)
    }

    /** A magnetic repulsor: rings that fly outwards, four chevrons pointing away, a dark core. */
    private fun repulsor(c: Canvas, x: Float, y: Float, r: Float, f: Float) {
        for (k in 0 until 4) {
            val q = (nowS * 0.5f + k / 4f) % 1f
            ring(c, x, y, r * (0.15f + 0.85f * q), Theme.HAZARD_AMBER, (0.80f * (1f - q) + 0.05f) * f, 1.5f)
        }
        ring(c, x, y, r, Theme.HAZARD_AMBER, 0.16f * f, 1f, true)
        for (k in 0 until 4) {
            val ang = (k * 90f + 45f + nowS * 20f) * RAD
            val ca = cosf(ang)
            val sa = sinf(ang)
            val bx = x + ca * dp(24f)
            val by = y + sa * dp(24f)
            line.strokeWidth = dp(1.5f)
            line.color = col(Theme.HAZARD_AMBER, 0.9f * f)
            c.drawLine(bx - sa * dp(5f) - ca * dp(4f), by + ca * dp(5f) - sa * dp(4f), bx + ca * dp(5f), by + sa * dp(5f), line)
            c.drawLine(bx + sa * dp(5f) - ca * dp(4f), by - ca * dp(5f) - sa * dp(4f), bx + ca * dp(5f), by + sa * dp(5f), line)
        }
        core(c, x, y, dp(11f), Theme.HAZARD_AMBER, f, 1.5f)
        fill.color = col(Theme.HAZARD_AMBER, 0.9f * f)
        c.drawCircle(x, y, dp(3f), fill)
    }

    // ---- world 5 --------------------------------------------------------------------------------------------------------------------------

    /**
     * A black hole: a pure black core, a gold photon ring that is warped (a second, lensed arc bends over the top), and a tilted elliptical accretion
     * disc whose near half passes in front of the core. The dashed circle is where the pull starts.
     */
    private fun blackHole(c: Canvas, i: Int, s: SimSnapshot, x: Float, y: Float, f: Float) {
        val pull = s.hR[i] * INV
        val core = s.hAux[i] * INV
        ring(c, x, y, pull, Theme.HAZARD_INDIGO, 0.22f * f, 1f, true)
        c.save()
        c.translate(x, y)
        c.rotate(-18f)
        val rx = core * 3.1f
        val ry = core * 0.95f
        // the disc: three nested ellipses fading outwards, drawn behind the core (the far half is hidden by it anyway)
        for (k in 0 until 3) {
            val q = 1f - k * 0.22f
            box.set(-rx * q, -ry * q, rx * q, ry * q)
            line.pathEffect = null
            line.strokeWidth = dp(if (k == 0) 2f else 1.5f)
            line.color = col(if (k == 0) Theme.GOLD else Theme.HAZARD_AMBER, (0.85f - k * 0.22f) * f)
            c.drawOval(box, line)
        }
        c.restore()
        fill.color = col(0xFF000000.toInt(), f)
        c.drawCircle(x, y, core, fill)
        // the photon ring, warped: a slightly squashed ring and a lensed arc over the top
        c.save()
        c.translate(x, y)
        c.rotate(-18f)
        box.set(-core * 1.14f, -core * 1.06f, core * 1.14f, core * 1.06f)
        line.strokeWidth = dp(2f)
        line.color = col(Theme.GOLD, 0.98f * f)
        c.drawOval(box, line)
        box.set(-core * 1.5f, -core * 1.9f, core * 1.5f, core * 0.3f)
        line.strokeWidth = dp(1.5f)
        line.color = col(Theme.GOLD, 0.55f * f)
        c.drawArc(box, 200f, 140f, false, line)
        // the near half of the disc passes in front of the core
        box.set(-rx, -ry, rx, ry)
        line.strokeWidth = dp(2f)
        line.color = col(Theme.INK, 0.75f * f)
        c.drawArc(box, 20f, 140f, false, line)
        line.strokeWidth = dp(1.5f)
        line.color = col(Theme.GOLD, 0.8f * f)
        box.set(-rx * 0.78f, -ry * 0.78f, rx * 0.78f, ry * 0.78f)
        c.drawArc(box, 25f, 130f, false, line)
        c.restore()
    }

    /** One of a cascade's three holes: a pure black core whose indigo rings swell as its pull swells. */
    private fun cascadeHole(c: Canvas, i: Int, s: SimSnapshot, x: Float, y: Float, f: Float) {
        val pull = s.hR[i] * INV
        val core = s.hAux[i] * INV
        val gain = 0.5f + 0.5f * sinf(s.hCycle[i] / 4096f * TWO_PI)
        ring(c, x, y, pull, Theme.HAZARD_INDIGO, 0.14f * f, 1f, true)
        ring(c, x, y, core * (1.5f + 2.6f * gain), Theme.HAZARD_INDIGO, (0.25f + 0.65f * gain) * f, 1.5f)
        ring(c, x, y, core * (1.3f + 1.3f * gain), Theme.HAZARD_INDIGO, (0.20f + 0.50f * gain) * f, 1f)
        fill.color = col(0xFF000000.toInt(), f)
        c.drawCircle(x, y, core, fill)
        ring(c, x, y, core * 1.08f, Theme.GOLD, 0.95f * f, 1.5f)
    }

    // ---- shapes ---------------------------------------------------------------------------------------------------------------------------

    private companion object {
        const val INV = 1f / 65536f
        const val HOST_Y = Logical.HOST_Y.toFloat()
        const val TWO_PI = 6.2831855f
        const val DEG = 57.29578f
        const val RAD = 0.017453292f
        const val ROCKS = 6
        const val TAIL = 24
        const val ICE = 0xFFBAE6FD.toInt()

        /** A closed polygon of [n] corners on the unit circle, each pulled in by a seeded amount between [lo] and [hi]. */
        fun polygon(n: Int, seed: Int, lo: Float, hi: Float): Path {
            val p = Path()
            var s = 0x9E3779B1.toInt() xor (seed * 7919)
            for (k in 0 until n) {
                s = s * 1664525 + 1013904223
                val rr = lo + (hi - lo) * (((s ushr 8) and 0xFFFF) / 65536f)
                val ang = (k.toFloat() / n + 0.5f / n) * 6.2831855f
                val x = Math.cos(ang.toDouble()).toFloat() * rr
                val y = Math.sin(ang.toDouble()).toFloat() * rr
                if (k == 0) p.moveTo(x, y) else p.lineTo(x, y)
            }
            p.close()
            return p
        }
    }
}
