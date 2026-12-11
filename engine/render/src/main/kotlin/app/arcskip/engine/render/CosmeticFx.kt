package app.arcskip.engine.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF

/**
 * The six selectable loadouts: orb designs 8..13, trail styles 1..6 and glow styles 1..6, in this order:
 * Neutron Star, Glowing Firewall, Valkyrie Interceptor, Sovereign Crown, Solar Eclipse, Quantum Prism.
 *
 * Renderer only. Everything here reads a position, a heading and a clock and draws; it never touches the sim, a hitbox, the orbit radius or the score.
 * Every Paint, Path and RectF is made once (no allocation per frame), and the soft light comes from [Sprites.glow], which only moves a prebuilt gradient.
 * Fever widens every bloom by 25 percent and pulls the secondary accents toward Champagne Gold.
 */
object CosmeticFx {
    const val ORB_NEUTRON_STAR = 8
    const val ORB_FIREWALL = 9
    const val ORB_VALKYRIE = 10
    const val ORB_CROWN = 11
    const val ORB_ECLIPSE = 12
    const val ORB_PRISM = 13

    private const val BONE = 0xF1F5F9
    private const val CYAN = 0x38BDF8
    private const val GOLD = 0xE5C17B
    private const val AMBER = 0xD97706
    private const val OBSIDIAN = 0x05070B
    private const val SLATE = 0x1E293B
    private const val NIGHT = 0x0F172A
    private const val INDIGO = 0x818CF8
    private const val ORANGE = 0xF97316
    private const val CRIMSON = 0xEF4444
    private const val EMBER_DARK = 0x7C2D12
    private const val TWO_PI = 6.2831855f
    private const val DEG = 57.29578f

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND }
    private val dashed = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; pathEffect = DashPathEffect(floatArrayOf(9f, 7f), 0f) }
    private val path = Path()
    private val oval = RectF()

    // ---- small helpers (no allocation) -------------------------------------------------------------------------------------------

    private fun col(rgb: Int, alpha: Float): Int = Color.argb((alpha * 255f).toInt().coerceIn(0, 255), (rgb shr 16) and 0xFF, (rgb shr 8) and 0xFF, rgb and 0xFF)
    private fun mixRgb(a: Int, b: Int, t: Float): Int {
        val q = t.coerceIn(0f, 1f)
        fun ch(s: Int) = (((a shr s) and 0xFF) + ((((b shr s) and 0xFF) - ((a shr s) and 0xFF)) * q)).toInt().coerceIn(0, 255)
        return (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }
    private fun sin(x: Float): Float = Math.sin(x.toDouble()).toFloat()
    private fun cos(x: Float): Float = Math.cos(x.toDouble()).toFloat()
    private fun ring(c: Canvas, x: Float, y: Float, rx: Float, ry: Float, p: Paint) {
        oval.set(x - rx, y - ry, x + rx, y + ry)
        c.drawArc(oval, 0f, 360f, false, p)
    }

    // ---- orbs ---------------------------------------------------------------------------------------------------------------------

    /** Draws orb design [style] (8..13) at ([x], [y]) with body radius [r]; [heading] is the flight direction in radians, [t] seconds, [a] overall opacity. */
    fun orb(c: Canvas, style: Int, x: Float, y: Float, r: Float, heading: Float, t: Float, a: Float) {
        when (style) {
            ORB_NEUTRON_STAR -> neutron(c, x, y, r, t, a)
            ORB_FIREWALL -> firewall(c, x, y, r, t, a)
            ORB_VALKYRIE -> valkyrie(c, x, y, r, heading, a)
            ORB_CROWN -> crown(c, x, y, r, t, a)
            ORB_ECLIPSE -> eclipse(c, x, y, r, t, a)
            ORB_PRISM -> prism(c, x, y, r, t, a)
        }
    }

    private fun neutron(c: Canvas, x: Float, y: Float, r: Float, t: Float, a: Float) {
        // two opposing polar pulsar beams, turning at 6 rad/s
        c.save()
        c.translate(x, y)
        c.rotate(t * 6f * DEG)
        line.strokeWidth = r * 0.16f
        line.color = col(CYAN, 0.8f * a)
        c.drawLine(-r * 3.0f, 0f, -r * 0.7f, 0f, line)
        c.drawLine(r * 0.7f, 0f, r * 3.0f, 0f, line)
        c.restore()
        // the magnetic dipole ring, spinning: two bright arcs on a thin circle
        line.strokeWidth = r * 0.13f
        line.color = col(CYAN, 0.9f * a)
        oval.set(x - r * 1.05f, y - r * 1.05f, x + r * 1.05f, y + r * 1.05f)
        val sp = t * 360f
        c.drawArc(oval, sp, 110f, false, line)
        c.drawArc(oval, sp + 180f, 110f, false, line)
        fill.color = col(BONE, a)
        c.drawCircle(x, y, r * 0.58f, fill)
    }

    private fun firewall(c: Canvas, x: Float, y: Float, r: Float, t: Float, a: Float) {
        fill.color = col(CRIMSON, a)
        c.drawCircle(x, y, r, fill)
        fill.color = col(ORANGE, a)
        c.drawCircle(x, y, r * 0.86f, fill)
        fill.color = col(0xFFF7ED, a)
        c.drawCircle(x - r * 0.08f, y - r * 0.08f, r * 0.6f, fill)
        // six micro-flares licking round the rim, each flickering on its own beat
        line.strokeWidth = r * 0.14f
        for (k in 0 until 6) {
            val flick = 0.55f + 0.45f * sin(t * 13f + k * 1.9f)
            line.color = col(mixRgb(ORANGE, 0xFFD27A, flick), (0.5f + 0.5f * flick) * a)
            oval.set(x - r * 1.12f, y - r * 1.12f, x + r * 1.12f, y + r * 1.12f)
            c.drawArc(oval, t * 90f + k * 60f, 26f + 14f * flick, false, line)
        }
    }

    private fun valkyrie(c: Canvas, x: Float, y: Float, r: Float, heading: Float, a: Float) {
        // a delta-wing fighter whose nose points along the instantaneous velocity
        c.save()
        c.translate(x, y)
        c.rotate(heading * DEG)
        path.reset()
        path.moveTo(r * 1.5f, 0f)
        path.lineTo(-r * 0.95f, r * 1.0f)
        path.lineTo(-r * 0.5f, 0f)
        path.lineTo(-r * 0.95f, -r * 1.0f)
        path.close()
        fill.color = col(SLATE, a)
        c.drawPath(path, fill)
        line.strokeWidth = r * 0.1f
        line.color = col(BONE, a)
        c.drawPath(path, line)
        fill.color = col(CYAN, a)
        c.drawCircle(r * 0.35f, 0f, r * 0.2f, fill)
        fill.color = col(BONE, 0.9f * a)
        c.drawCircle(r * 0.28f, -r * 0.06f, r * 0.07f, fill)
        c.restore()
    }

    private fun crown(c: Canvas, x: Float, y: Float, r: Float, t: Float, a: Float) {
        fill.color = col(BONE, a)
        c.drawCircle(x, y, r * 0.66f, fill)
        line.strokeWidth = r * 0.08f
        line.color = col(GOLD, 0.7f * a)
        c.drawCircle(x, y, r * 0.88f, line)
        // a rotating three-point crown halo
        line.strokeWidth = r * 0.1f
        line.color = col(GOLD, a)
        val base = t * 1.4f
        path.reset()
        for (j in 0 until 6) { // alternating peaks and valleys: three points
            val an = base + j * (TWO_PI / 6f)
            val rr = if (j % 2 == 0) r * 1.55f else r * 1.08f
            val px = x + cos(an) * rr; val py = y + sin(an) * rr
            if (j == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()
        c.drawPath(path, line)
    }

    private fun eclipse(c: Canvas, x: Float, y: Float, r: Float, t: Float, a: Float) {
        // the tilted accretion ring behind the disc, the disc, then the photon rim and the near half of the ring
        c.save()
        c.translate(x, y)
        c.rotate(-18f + 6f * sin(t * 0.8f))
        line.strokeWidth = r * 0.12f
        line.color = col(GOLD, 0.65f * a)
        ring(c, 0f, 0f, r * 1.75f, r * 0.5f, line)
        c.restore()
        fill.color = col(OBSIDIAN, a)
        c.drawCircle(x, y, r * 1.0f, fill)
        line.strokeWidth = r * 0.1f
        line.color = col(mixRgb(BONE, GOLD, 0.5f + 0.5f * sin(t * 2f)), a)
        c.drawCircle(x, y, r * 1.0f, line)
        // the near half of the accretion ring passes in front of the disc
        c.save()
        c.translate(x, y)
        c.rotate(-18f + 6f * sin(t * 0.8f))
        line.strokeWidth = r * 0.12f
        line.color = col(GOLD, 0.95f * a)
        oval.set(-r * 1.75f, -r * 0.5f, r * 1.75f, r * 0.5f)
        c.drawArc(oval, 10f, 160f, false, line)
        c.restore()
    }

    // Quantum Prism crystal: an octahedron tumbling in 3D, flat-shaded per facet; vertex order +X -X +Y -Y +Z -Z, faces by sign triple.
    private val pvx = FloatArray(6)
    private val pvy = FloatArray(6)
    private val pvz = FloatArray(6)
    private const val VIOLET = 0xA78BFA
    private const val LAVENDER = 0xDDD6FE
    private const val ICE = 0xE0F7FF
    private const val DEEP = 0x3B2F8F
    private val FACET_TINT = intArrayOf(0xA78BFA, 0x38BDF8, 0xDDD6FE, 0x6366F1, 0x7DD3FC, 0xC4B5FD, 0x22D3EE, 0x818CF8)

    /** Rotates the local point (px, py, pz) by yaw, pitch and roll and returns x in [rotX], y in [rotY], z in [rotZ]. */
    private var rotX = 0f
    private var rotY = 0f
    private var rotZ = 0f
    private fun rotate3(px: Float, py: Float, pz: Float, cy: Float, sy: Float, cp: Float, sp: Float, cr: Float, sr: Float) {
        val x1 = px * cy + pz * sy
        val z1 = -px * sy + pz * cy
        val y2 = py * cp - z1 * sp
        val z2 = py * sp + z1 * cp
        rotX = x1 * cr - y2 * sr
        rotY = x1 * sr + y2 * cr
        rotZ = z2
    }

    private fun prism(c: Canvas, x: Float, y: Float, r: Float, t: Float, a: Float) {
        // halo: a violet ring round a faint violet disc, and a wider whisper of a ring beyond it
        fill.color = col(VIOLET, 0.13f * a)
        c.drawCircle(x, y, r * 1.45f, fill)
        line.strokeWidth = r * 0.07f
        line.color = col(VIOLET, 0.85f * a)
        c.drawCircle(x, y, r * 1.45f, line)
        line.strokeWidth = r * 0.04f
        line.color = col(0x7DD3FC, 0.22f * a)
        c.drawCircle(x, y, r * 1.9f, line)
        // two thin orbit rings; the far half goes behind the crystal, the near half in front
        for (side in 0..1) {
            if (side == 1) prismCrystal(c, x, y, r, t, a)
            for (k in 0..1) {
                c.save(); c.translate(x, y); c.rotate(if (k == 0) t * 40f - 20f else -t * 32f + 62f)
                line.strokeWidth = r * 0.045f
                line.color = col(if (k == 0) ICE else LAVENDER, (if (side == 0) 0.4f else 0.8f) * a)
                oval.set(-r * 1.7f, -r * 0.5f, r * 1.7f, r * 0.5f)
                c.drawArc(oval, if (side == 0) 180f else 0f, 180f, false, line)
                c.restore()
            }
        }
    }

    private fun prismCrystal(c: Canvas, x: Float, y: Float, r: Float, t: Float, a: Float) {
        val big = r * 1.18f
        val yaw = t * 1.9f
        val pitch = 0.95f + 0.25f * sin(t * 0.9f)
        val roll = -0.5f
        val cy = cos(yaw); val sy = sin(yaw); val cp = cos(pitch); val sp = sin(pitch); val cr = cos(roll); val sr = sin(roll)
        for (i in 0 until 6) {
            val lx = if (i == 0) 1f else if (i == 1) -1f else 0f
            val ly = if (i == 2) 1f else if (i == 3) -1f else 0f
            val lz = if (i == 4) 1f else if (i == 5) -1f else 0f
            rotate3(lx, ly, lz, cy, sy, cp, sp, cr, sr)
            pvx[i] = x + rotX * big; pvy[i] = y + rotY * big; pvz[i] = rotZ
        }
        var bestLam = 0f; var gx = x; var gy = y
        line.strokeWidth = r * 0.05f
        for (fy in 0..1) for (fx in 0..1) for (fz in 0..1) {
            val ix = fx; val iy = 2 + fy; val iz = 4 + fz
            // facet normal (±1, ±1, ±1) / sqrt(3), rotated
            rotate3(if (fx == 0) 0.577f else -0.577f, if (fy == 0) 0.577f else -0.577f, if (fz == 0) 0.577f else -0.577f, cy, sy, cp, sp, cr, sr)
            if (rotZ <= 0.02f) continue                                   // back-facing: hidden
            val lam = Math.pow((rotX * -0.35f + rotY * -0.55f + rotZ * 0.76f).coerceIn(0f, 1f).toDouble(), 0.7).toFloat()
            val shimmer = 0.5f + 0.5f * sin(t * 2.4f + (fx + fy * 2 + fz * 4) * 1.3f)
            var body = if (lam < 0.5f) mixRgb(DEEP, 0x38BDF8, lam * 2f) else mixRgb(0x38BDF8, ICE, (lam - 0.5f) * 2f)
            body = mixRgb(body, FACET_TINT[fx + fy * 2 + fz * 4], 0.25f + 0.3f * shimmer)
            path.reset()
            path.moveTo(pvx[ix], pvy[ix]); path.lineTo(pvx[iy], pvy[iy]); path.lineTo(pvx[iz], pvy[iz]); path.close()
            fill.color = col(body, 0.94f * a)
            c.drawPath(path, fill)
            line.color = col(ICE, 0.75f * a)
            c.drawPath(path, line)
            if (lam > bestLam) { bestLam = lam; gx = (pvx[ix] + pvx[iy] + pvx[iz]) / 3f; gy = (pvy[ix] + pvy[iy] + pvy[iz]) / 3f }
        }
        // a specular glint on the brightest facet, with a four-point sparkle that breathes
        val tw = 0.55f + 0.45f * sin(t * 5.2f)
        fill.color = col(0xFFFFFF, 0.9f * a)
        c.drawCircle(gx, gy, r * 0.16f, fill)
        line.strokeWidth = r * 0.05f
        line.color = col(0xFFFFFF, 0.8f * tw * a)
        val s = r * (0.35f + 0.25f * tw)
        c.drawLine(gx - s, gy, gx + s, gy, line)
        c.drawLine(gx, gy - s, gx, gy + s, line)
    }

    // ---- trails -------------------------------------------------------------------------------------------------------------------

    /**
     * Draws trail [style] (1..6) over the newest [n] samples in [xs]/[ys] (index 0 is the head), tapered in width and opacity from head to tail.
     * [rad] is the orb radius, [f] the screen-edge fade, [t] the clock in seconds. Samples are drawn tail first so the head ends on top.
     */
    fun trail(c: Canvas, sprites: Sprites, style: Int, xs: FloatArray, ys: FloatArray, n: Int, rad: Float, f: Float, fever: Boolean, t: Float) {
        if (n < 2) return
        if (style == 6) {
            helix(c, xs, ys, minOf(n, HELIX_MAX), rad, f, t)
            sprites.glow(c, Sprites.VIOLET, xs[0], ys[0], rad * 1.4f, 0.25f * f)
            return
        }
        val count = n.toFloat()
        for (k in n - 1 downTo 1) {
            val q = k / count
            val tp = 1f - q
            val w = rad * (0.30f * tp * tp + 0.03f)           // quadratic taper, head to tail
            val al = 0.75f * tp * f
            // local direction (toward the head) and its normal, for the styles that sway sideways
            val dx = xs[k - 1] - xs[minOf(k + 1, n - 1)]
            val dy = ys[k - 1] - ys[minOf(k + 1, n - 1)]
            val len = Math.sqrt((dx * dx + dy * dy).toDouble()).toFloat()
            val nx = if (len > 0.001f) -dy / len else 0f
            val ny = if (len > 0.001f) dx / len else 0f
            val x = xs[k]; val y = ys[k]
            when (style) {
                1 -> { // pulsar beam: cyan to white plasma, a pulse tick every 8 samples
                    fill.color = col(mixRgb(BONE, CYAN, q), al)
                    c.drawCircle(x, y, w * 1.15f, fill)
                    if (k % 8 == 0) {
                        line.strokeWidth = w * 0.5f + 0.8f
                        line.color = col(BONE, al)
                        c.drawLine(x + nx * w * 2.2f, y + ny * w * 2.2f, x - nx * w * 2.2f, y - ny * w * 2.2f, line)
                    }
                }
                2 -> { // solar firewall: wide turbulent flame, shedding embers
                    val sway = sin(t * 22f + k * 1.3f) * rad * 0.16f * q
                    fill.color = col(if (q < 0.5f) mixRgb(ORANGE, CRIMSON, q * 2f) else mixRgb(CRIMSON, EMBER_DARK, (q - 0.5f) * 2f), al)
                    c.drawCircle(x + nx * sway, y + ny * sway, w * 1.7f, fill)
                    if (k % 5 == 0) {
                        val away = sin(k * 2.3f) * rad * (0.5f + 1.1f * q)
                        fill.color = col(ORANGE, 0.8f * tp * f)
                        c.drawCircle(x + nx * away, y + ny * away, 1.5f, fill)
                    }
                }
                3 -> { // twin afterburner: two ion streams from the rear nozzles, amber at the ignition tips
                    val off = rad * 0.36f
                    val tip = if (k < 5) 1f - k / 5f else 0f
                    val cc = col(mixRgb(CYAN, 0xF59E0B, tip), al)
                    fill.color = cc
                    c.drawCircle(x + nx * off, y + ny * off, w * 0.8f, fill)
                    c.drawCircle(x - nx * off, y - ny * off, w * 0.8f, fill)
                }
                4 -> { // gilded flame: champagne gold to amber, with slow gold-leaf diamonds
                    fill.color = col(mixRgb(GOLD, AMBER, q), al)
                    c.drawCircle(x, y, w * 1.25f, fill)
                    if (k % 6 == 0) {
                        val side = sin(k * 1.7f) * rad * (0.5f + 0.9f * q)
                        val px = x + nx * side; val py = y + ny * side
                        val s = 1.4f + 2.2f * tp
                        path.reset()
                        path.moveTo(px, py - s); path.lineTo(px + s, py); path.lineTo(px, py + s); path.lineTo(px - s, py); path.close()
                        fill.color = col(GOLD, 0.7f * tp * f)
                        c.drawPath(path, fill)
                    }
                }
                5 -> { // accretion warp: golden edges round a dark centre channel, with faint gravitational ripples
                    fill.color = col(GOLD, al)
                    c.drawCircle(x, y, w * 1.5f, fill)
                    fill.color = col(OBSIDIAN, 0.85f * tp * f)
                    c.drawCircle(x, y, w * 0.8f, fill)
                    if (k % 18 == 9) {
                        line.strokeWidth = 1.2f
                        line.color = col(GOLD, 0.35f * tp * f)
                        c.drawCircle(x, y, rad * (0.7f + 1.4f * q), line)
                    }
                }
            }
        }
        // the head of a bright trail gets a little bloom so it joins the orb
        if (style != 0) sprites.glow(c, if (fever) Sprites.GOLD else Sprites.CYAN, xs[0], ys[0], rad * 1.4f, 0.25f * f)
    }

    private const val HELIX_MAX = 96
    private val hax = FloatArray(HELIX_MAX)
    private val hay = FloatArray(HELIX_MAX)
    private val hbx = FloatArray(HELIX_MAX)
    private val hby = FloatArray(HELIX_MAX)
    private val hph = FloatArray(HELIX_MAX)

    /**
     * Quantum Prism trail: two glowing strands, cyan and violet, twisting round the flight path. Where a strand passes in front it is drawn
     * thick and bright over the other; where it passes behind it is thinner and dimmer, so the weave reads as a real double helix.
     */
    private fun helix(c: Canvas, xs: FloatArray, ys: FloatArray, n: Int, rad: Float, f: Float, t: Float) {
        val count = n.toFloat()
        for (k in 0 until n) {
            val tp = 1f - k / count
            val dx = xs[maxOf(k - 1, 0)] - xs[minOf(k + 1, n - 1)]
            val dy = ys[maxOf(k - 1, 0)] - ys[minOf(k + 1, n - 1)]
            val len = Math.sqrt((dx * dx + dy * dy).toDouble()).toFloat()
            val nx = if (len > 0.001f) -dy / len else 0f
            val ny = if (len > 0.001f) dx / len else 0f
            val ph = k * 0.5f - t * 7f
            val amp = rad * (0.25f + 0.8f * tp)                 // the weave opens out near the orb and tightens toward the tail
            val s = sin(ph) * amp
            hax[k] = xs[k] + nx * s; hay[k] = ys[k] + ny * s
            hbx[k] = xs[k] - nx * s; hby[k] = ys[k] - ny * s
            hph[k] = ph
        }
        for (pass in 0..1) {                                        // pass 0: the strands behind; pass 1: the strands in front
            for (layer in 0..2) {                                   // halo, body, bright core: each layer over the whole pass, so a later segment never covers an earlier core
                for (k in n - 2 downTo 0) {
                    val tp = 1f - (k + 0.5f) / count
                    val depth = cos(hph[k] * 0.5f + hph[k + 1] * 0.5f)   // > 0: strand A is in front, B behind
                    val al = (f * (0.15f + 0.85f * tp)).coerceIn(0f, 1f)
                    for (strand in 0..1) {
                        val front = if (strand == 0) depth > 0f else depth <= 0f
                        if (front != (pass == 1)) continue
                        val w = rad * (0.09f + 0.34f * tp) * (if (front) 1f else 0.7f)
                        val dim = if (front) 1f else 0.5f
                        val x0 = if (strand == 0) hax[k] else hbx[k]; val y0 = if (strand == 0) hay[k] else hby[k]
                        val x1 = if (strand == 0) hax[k + 1] else hbx[k + 1]; val y1 = if (strand == 0) hay[k + 1] else hby[k + 1]
                        val body = if (strand == 0) CYAN else VIOLET
                        val core = if (strand == 0) ICE else LAVENDER
                        when (layer) {
                            0 -> { line.strokeCap = Paint.Cap.ROUND; line.strokeWidth = w * 2.4f; line.color = col(body, 0.07f * al * dim) }
                            1 -> { line.strokeCap = Paint.Cap.ROUND; line.strokeWidth = w; line.color = col(mixRgb(0x0B1020, body, al * dim), 1f) }
                            else -> { line.strokeCap = Paint.Cap.ROUND; line.strokeWidth = w * 0.4f; line.color = col(mixRgb(0x0B1020, core, al * dim), 1f) }
                        }
                        c.drawLine(x0, y0, x1, y1, line)
                    }
                }
            }
        }
        line.strokeCap = Paint.Cap.ROUND
        // ion motes drifting off the weave, each twinkling on its own beat
        for (k in 3 until n step 4) {
            val tp = 1f - k / count
            val m = 1.5f + 0.9f * sin(k * 2.7f)
            val tw = 0.5f + 0.5f * sin(t * 11f + k * 1.7f)
            fill.color = col(if (k % 8 == 3) ICE else CYAN, 0.8f * tp * f * tw)
            c.drawCircle(xs[k] + (hax[k] - xs[k]) * m, ys[k] + (hay[k] - ys[k]) * m, 1.2f + 1.0f * tp, fill)
        }
    }

    // ---- glows --------------------------------------------------------------------------------------------------------------------

    /**
     * The halo round the orb for glow [style] (1..6). [heading] is the flight direction, [free] is true in free flight (the thruster glow
     * strengthens), [fever] widens the bloom by 25 percent and shifts the accent toward Champagne Gold.
     */
    fun glow(c: Canvas, sprites: Sprites, style: Int, x: Float, y: Float, rad: Float, f: Float, fever: Boolean, free: Boolean, heading: Float, t: Float) {
        val k = if (fever) 1.25f else 1f
        when (style) {
            1 -> { // magnetar corona: a 4 Hz pulsing bloom and a faint outer field halo
                val pulse = 0.5f + 0.5f * sin(t * 4f * TWO_PI)
                sprites.glow(c, if (fever) Sprites.GOLD else Sprites.CYAN, x, y, rad * (3.1f + 0.7f * pulse) * k, (0.55f + 0.2f * pulse) * f)
                line.strokeWidth = 1f
                line.color = col(if (fever) GOLD else CYAN, 0.22f * f)
                c.drawCircle(x, y, rad * 4.4f * k, line)
            }
            2 -> { // thermal bloom: a warm heat halo with a shimmering ring
                sprites.glow(c, Sprites.ORANGE, x, y, rad * 3.4f * k, 0.5f * f)
                sprites.glow(c, Sprites.RED, x, y, rad * 4.0f * k, 0.17f * f)
                line.strokeWidth = 1.2f
                line.color = col(ORANGE, 0.2f * f)
                c.drawCircle(x, y, rad * (3.0f + 0.35f * sin(t * 7f)) * k, line)
            }
            3 -> { // vector thruster halo: a nose-cone sheen ahead, a stronger bloom behind in free flight
                val hx = cos(heading); val hy = sin(heading)
                sprites.glowEllipse(c, if (fever) Sprites.GOLD else Sprites.CYAN, x + hx * rad * 1.5f, y + hy * rad * 1.5f, rad * 2.6f * k, rad * 1.3f * k, heading * DEG, 0.32f * f)
                sprites.glow(c, if (fever) Sprites.GOLD else Sprites.CYAN, x - hx * rad * 1.1f, y - hy * rad * 1.1f, rad * (if (free) 3.4f else 2.2f) * k, (if (free) 0.5f else 0.28f) * f)
            }
            4 -> { // sovereign aura: soft gold, a slowly turning dashed prestige ring
                sprites.glow(c, Sprites.GOLD, x, y, rad * 3.5f * k, 0.42f * f)
                c.save()
                c.translate(x, y)
                c.rotate(t * 24f)
                dashed.strokeWidth = 1.2f
                dashed.color = col(GOLD, 0.55f * f)
                c.drawCircle(0f, 0f, rad * 1.9f, dashed)
                c.restore()
            }
            5 -> { // eclipse corona: a dramatic gold-to-amber bloom against the black core
                sprites.glow(c, Sprites.GOLD, x, y, rad * 3.8f * k, 0.55f * f)
                sprites.glow(c, Sprites.ORANGE, x, y, rad * 4.6f * k, 0.16f * f)
            }
            6 -> { // prism refraction: the halo drifts between cyan and violet
                val m = 0.5f + 0.5f * sin(t * 2.2f)
                sprites.glow(c, if (fever) Sprites.GOLD else Sprites.CYAN, x, y, rad * 3.2f * k, 0.5f * (1f - m) * f)
                sprites.glow(c, Sprites.VIOLET, x, y, rad * 3.2f * k, 0.55f * m * f)
            }
        }
    }
}
