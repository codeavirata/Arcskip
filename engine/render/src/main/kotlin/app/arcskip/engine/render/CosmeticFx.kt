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
        // two long, thin polar beams crossing through the star and turning slowly; each fades out along its length
        c.save()
        c.translate(x, y)
        c.rotate(-62f + t * 2.0f * DEG * 0.35f)
        for (side in 0..1) {
            val sg = if (side == 0) 1f else -1f
            for (j in 0 until 5) {
                val f0 = 0.55f + j * 0.62f; val f1 = f0 + 0.66f
                val fade = 1f - j * 0.2f
                line.strokeWidth = r * 0.22f; line.color = col(CYAN, 0.10f * fade * a)
                c.drawLine(sg * r * f0, 0f, sg * r * f1, 0f, line)
                line.strokeWidth = r * 0.07f; line.color = col(0xE0F7FF, 0.75f * fade * a)
                c.drawLine(sg * r * f0, 0f, sg * r * f1, 0f, line)
            }
        }
        c.restore()
        // the tilted magnetic ring: far half behind the star, near half in front
        for (side in 0..1) {
            if (side == 1) {
                fill.color = col(CYAN, 0.30f * a)
                c.drawCircle(x, y, r * 1.0f, fill)
                fill.color = col(BONE, a)
                c.drawCircle(x, y, r * 0.78f, fill)
                fill.color = col(0xFFFFFF, a)
                c.drawCircle(x, y, r * 0.55f, fill)
            }
            c.save(); c.translate(x, y); c.rotate(-28f + 14f * sin(t * 0.9f))
            line.strokeWidth = r * 0.07f
            line.color = col(CYAN, (if (side == 0) 0.45f else 0.95f) * a)
            oval.set(-r * 1.4f, -r * 0.5f, r * 1.4f, r * 0.5f)
            c.drawArc(oval, if (side == 0) 180f else 0f, 180f, false, line)
            c.restore()
        }
    }

    private fun firewall(c: Canvas, x: Float, y: Float, r: Float, t: Float, a: Float) {
        // flame tongues round the rim: a dark-red outer set, then a brighter orange set, each licking on its own beat
        for (layer in 0..1) {
            for (j in 0 until 9) {
                val flick = 0.5f + 0.5f * sin(t * 11f + j * 2.1f + layer)
                val an = t * 1.2f * (1f - 0.4f * layer) + j * (TWO_PI / 9f) + layer * 0.2f
                val len = r * (if (layer == 0) 0.62f else 0.38f) * (0.55f + 0.45f * flick)
                val lean = 0.32f + 0.12f * flick
                val c0 = cos(an - 0.24f); val s0 = sin(an - 0.24f)
                val c1 = cos(an + lean); val s1 = sin(an + lean)
                val c2 = cos(an + 0.24f); val s2 = sin(an + 0.24f)
                path.reset()
                path.moveTo(x + c0 * r * 0.9f, y + s0 * r * 0.9f)
                path.lineTo(x + c1 * (r + len), y + s1 * (r + len))
                path.lineTo(x + c2 * r * 0.9f, y + s2 * r * 0.9f)
                path.close()
                fill.color = col(if (layer == 0) CRIMSON else ORANGE, (if (layer == 0) 0.85f else 0.95f) * a)
                c.drawPath(path, fill)
            }
        }
        fill.color = col(mixRgb(CRIMSON, ORANGE, 0.45f), a)
        c.drawCircle(x, y, r * 1.0f, fill)
        fill.color = col(ORANGE, a)
        c.drawCircle(x, y, r * 0.82f, fill)
        // swirling plasma: pale-gold arcs turning at different rates round the hot core
        line.strokeWidth = r * 0.17f
        oval.set(x - r * 0.62f, y - r * 0.62f, x + r * 0.62f, y + r * 0.62f)
        line.color = col(0xFFC247, 0.9f * a)
        c.drawArc(oval, t * 160f, 130f, false, line)
        c.drawArc(oval, t * 160f + 190f, 70f, false, line)
        oval.set(x - r * 0.4f, y - r * 0.4f, x + r * 0.4f, y + r * 0.4f)
        line.color = col(0xFFE08A, 0.9f * a)
        c.drawArc(oval, -t * 210f, 150f, false, line)
        fill.color = col(0xFFF1B8, a)
        c.drawCircle(x - r * 0.06f, y - r * 0.06f, r * 0.42f, fill)
        fill.color = col(0xFFFBEB, a)
        c.drawCircle(x - r * 0.08f, y - r * 0.08f, r * 0.24f, fill)
    }

    private fun valkyrie(c: Canvas, x: Float, y: Float, r: Float, heading: Float, a: Float) {
        // a swept-wing interceptor, nose along the instantaneous velocity: pale hull, blue canopy, twin lit nozzles
        c.save()
        c.translate(x, y)
        c.rotate(heading * DEG)
        c.scale(r, r)
        for (sd in 0..1) {                                     // the two swept wings, then their darker leading edges
            val sg = if (sd == 0) 1f else -1f
            path.reset()
            path.moveTo(0.55f, sg * 0.24f); path.lineTo(-0.55f, sg * 1.62f); path.lineTo(-0.98f, sg * 1.58f); path.lineTo(-0.82f, sg * 0.3f)
            path.close()
            fill.color = col(0xCBD5E1, a)
            c.drawPath(path, fill)
            line.strokeWidth = 0.07f; line.color = col(0x64748B, a)
            c.drawPath(path, line)
            path.reset()                                       // tail fin
            path.moveTo(-0.7f, sg * 0.28f); path.lineTo(-1.25f, sg * 0.62f); path.lineTo(-1.3f, sg * 0.42f); path.lineTo(-1.1f, sg * 0.22f)
            path.close()
            fill.color = col(0xB6C2D2, a)
            c.drawPath(path, fill)
            c.drawPath(path, line)
        }
        path.reset()                                           // fuselage
        path.moveTo(1.95f, 0f); path.lineTo(0.7f, 0.3f); path.lineTo(-0.9f, 0.4f); path.lineTo(-1.2f, 0.3f)
        path.lineTo(-1.2f, -0.3f); path.lineTo(-0.9f, -0.4f); path.lineTo(0.7f, -0.3f); path.close()
        fill.color = col(0xE2E8F0, a)
        c.drawPath(path, fill)
        line.strokeWidth = 0.07f; line.color = col(0x64748B, a)
        c.drawPath(path, line)
        path.reset()                                           // canopy
        path.moveTo(0.95f, 0f); path.lineTo(0.45f, 0.2f); path.lineTo(-0.1f, 0.16f); path.lineTo(-0.1f, -0.16f); path.lineTo(0.45f, -0.2f)
        path.close()
        fill.color = col(0x38BDF8, a)
        c.drawPath(path, fill)
        fill.color = col(0xE0F7FF, 0.8f * a)
        c.drawCircle(0.52f, -0.07f, 0.06f, fill)
        for (sd in 0..1) {                                     // twin engine flames
            val sg = if (sd == 0) 1f else -1f
            fill.color = col(CYAN, 0.55f * a); c.drawCircle(-1.3f, sg * 0.2f, 0.26f, fill)
            fill.color = col(0xE0F7FF, 0.95f * a); c.drawCircle(-1.28f, sg * 0.2f, 0.12f, fill)
        }
        c.restore()
    }

    private fun crown(c: Canvas, x: Float, y: Float, r: Float, t: Float, a: Float) {
        fill.color = col(GOLD, 0.14f * a)
        c.drawCircle(x, y, r * 1.5f, fill)
        line.strokeWidth = r * 0.03f
        line.color = col(GOLD, 0.3f * a)
        c.drawCircle(x, y, r * 1.5f, line)
        // a gilded ring tilted round the orb: far half behind, near half in front
        for (side in 0..1) {
            if (side == 1) {
                fill.color = col(0xFFE9A8, a)
                c.drawCircle(x, y, r * 0.82f, fill)
                fill.color = col(0xFFFBEB, a)
                c.drawCircle(x, y, r * 0.62f, fill)
                fill.color = col(0xFFFFFF, 0.9f * a)
                c.drawCircle(x - r * 0.1f, y - r * 0.1f, r * 0.34f, fill)
            }
            c.save(); c.translate(x, y); c.rotate(-36f + 5f * sin(t * 0.8f))
            oval.set(-r * 1.25f, -r * 0.78f, r * 1.25f, r * 0.78f)
            line.strokeWidth = r * 0.17f; line.color = col(GOLD, (if (side == 0) 0.6f else 1f) * a)
            c.drawArc(oval, if (side == 0) 180f else 0f, 180f, false, line)
            line.strokeWidth = r * 0.05f; line.color = col(0xFFF3C4, (if (side == 0) 0.5f else 0.95f) * a)
            c.drawArc(oval, if (side == 0) 180f else 0f, 180f, false, line)
            c.restore()
        }
        // a small gold crown riding the upper right of the orb
        c.save()
        c.translate(x + r * 0.78f, y - r * 0.95f + sin(t * 2.2f) * r * 0.05f)
        c.rotate(24f)
        path.reset()
        path.moveTo(-0.55f * r, 0.32f * r); path.lineTo(-0.58f * r, -0.42f * r); path.lineTo(-0.28f * r, -0.08f * r); path.lineTo(0f, -0.72f * r)
        path.lineTo(0.28f * r, -0.08f * r); path.lineTo(0.58f * r, -0.42f * r); path.lineTo(0.55f * r, 0.32f * r); path.close()
        fill.color = col(GOLD, a)
        c.drawPath(path, fill)
        line.strokeWidth = r * 0.06f; line.color = col(0xFFF3C4, 0.9f * a)
        c.drawPath(path, line)
        c.restore()
    }

    private fun eclipse(c: Canvas, x: Float, y: Float, r: Float, t: Float, a: Float) {
        val tilt = -18f + 6f * sin(t * 0.8f)
        // far half of the double accretion ring, behind the disc
        for (side in 0..1) {
            if (side == 1) {
                // the corona: stacked gold rings that glow outward from the black disc
                line.color = col(GOLD, 0.08f * a); line.strokeWidth = r * 0.55f; c.drawCircle(x, y, r * 1.18f, line)
                line.color = col(GOLD, 0.16f * a); line.strokeWidth = r * 0.3f; c.drawCircle(x, y, r * 1.08f, line)
                fill.color = col(OBSIDIAN, a)
                c.drawCircle(x, y, r * 0.98f, fill)
                line.strokeWidth = r * 0.12f
                line.color = col(mixRgb(0xFFF3C4, GOLD, 0.5f + 0.5f * sin(t * 2f)), a)
                c.drawCircle(x, y, r * 1.0f, line)
            }
            c.save(); c.translate(x, y); c.rotate(tilt)
            val sw = if (side == 0) 0.55f else 1f
            oval.set(-r * 1.9f, -r * 0.52f, r * 1.9f, r * 0.52f)
            line.strokeWidth = r * 0.13f; line.color = col(GOLD, 0.9f * sw * a)
            c.drawArc(oval, if (side == 0) 180f else 0f, 180f, false, line)
            oval.set(-r * 1.65f, -r * 0.42f, r * 1.65f, r * 0.42f)
            line.strokeWidth = r * 0.05f; line.color = col(0xFFF3C4, 0.8f * sw * a)
            c.drawArc(oval, if (side == 0) 180f else 0f, 180f, false, line)
            c.restore()
        }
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
    fun trail(c: Canvas, sprites: Sprites, style: Int, xs0: FloatArray, ys0: FloatArray, n0: Int, rad: Float, f: Float, fever: Boolean, t: Float) {
        if (n0 < 2) return
        if (style == 6) {
            helix(c, xs0, ys0, minOf(n0, HELIX_MAX), rad, f, t)
            sprites.glow(c, Sprites.VIOLET, xs0[0], ys0[0], rad * 1.4f, 0.25f * f)
            return
        }
        // stamp twice as densely: a midpoint between every pair of samples, so the ribbon reads as one smooth stroke and not a string of beads
        val m = minOf(n0, TRAIL_MAX / 2)
        for (i in 0 until m) {
            tx[2 * i] = xs0[i]; ty[2 * i] = ys0[i]
            if (i + 1 < m) { tx[2 * i + 1] = (xs0[i] + xs0[i + 1]) * 0.5f; ty[2 * i + 1] = (ys0[i] + ys0[i + 1]) * 0.5f }
        }
        val n = 2 * m - 1
        val xs = tx; val ys = ty
        val count = n.toFloat()
        for (k in n - 1 downTo 1) {
            val q = k / count
            val tp = 1f - q
            val al = f * tp
            val ab = al * 0.6f                                    // stamps overlap twice as often now, so each is fainter
            // local direction (toward the head) and its normal, for the styles that sway or run in pairs
            val dx = xs[k - 1] - xs[minOf(k + 1, n - 1)]
            val dy = ys[k - 1] - ys[minOf(k + 1, n - 1)]
            val len = Math.sqrt((dx * dx + dy * dy).toDouble()).toFloat()
            val nx = if (len > 0.001f) -dy / len else 0f
            val ny = if (len > 0.001f) dx / len else 0f
            val x = xs[k]; val y = ys[k]
            when (style) {
                1 -> { // neutron stream: a wide cyan-to-white plasma ribbon, bright streaks, and tilted hoops spun off along it
                    val hw = rad * (0.08f + 0.7f * tp * tp)
                    fill.color = col(CYAN, 0.07f * ab)
                    c.drawCircle(x, y, hw * 2.2f, fill)
                    fill.color = col(mixRgb(0xE0F7FF, CYAN, q), 0.34f * ab + 0.06f * f * tp)
                    c.drawCircle(x, y, hw, fill)
                    fill.color = col(BONE, 0.6f * ab)
                    c.drawCircle(x, y, hw * 0.32f, fill)
                    if (k % 4 == 0) {
                        line.strokeWidth = 1f
                        line.color = col(0xE0F7FF, 0.4f * al)
                        c.drawLine(x + nx * hw * 0.5f, y + ny * hw * 0.5f, xs[k - 1] + nx * hw * 0.5f, ys[k - 1] + ny * hw * 0.5f, line)
                    }
                    if (k % 14 == 6 && tp > 0.12f) {
                        c.save(); c.translate(x, y); c.rotate(Math.atan2(dy.toDouble(), dx.toDouble()).toFloat() * DEG + 90f + 22f)
                        line.strokeWidth = 1.2f
                        line.color = col(CYAN, 0.6f * al)
                        ring(c, 0f, 0f, rad * (0.45f + 0.85f * tp), rad * 0.24f, line)
                        c.restore()
                    }
                }
                2 -> { // firewall: a broad flame ribbon, white-gold at the head to crimson at the tail, with lashing tongues and embers
                    val lick = 1f + 0.2f * sin(t * 20f + k * 1.3f)
                    val hw = rad * (0.12f + 0.8f * Math.pow(tp.toDouble(), 1.2).toFloat()) * lick
                    val body = if (q < 0.45f) mixRgb(0xFFD27A, ORANGE, q / 0.45f) else mixRgb(ORANGE, CRIMSON, ((q - 0.45f) / 0.55f).coerceIn(0f, 1f))
                    fill.color = col(CRIMSON, 0.10f * ab)
                    c.drawCircle(x, y, hw * 1.9f, fill)
                    fill.color = col(body, 0.5f * ab + 0.08f * f * tp)
                    c.drawCircle(x, y, hw, fill)
                    if (tp > 0.35f) { fill.color = col(0xFFF1B8, 0.5f * al); c.drawCircle(x, y, hw * 0.42f, fill) }
                    if (k % 6 == 0) {
                        val sway = sin(t * 17f + k * 0.9f) * hw * 0.95f
                        fill.color = col(mixRgb(ORANGE, CRIMSON, q), 0.4f * al)
                        c.drawCircle(x + nx * sway, y + ny * sway, hw * 0.5f, fill)
                    }
                    if (k % 8 == 0) {
                        val away = sin(k * 2.3f) * rad * (0.7f + 1.3f * q)
                        fill.color = col(0xFFB347, 0.85f * al)
                        c.drawCircle(x + nx * away, y + ny * away, 1.1f + 0.8f * tp, fill)
                    }
                }
                3 -> { // twin afterburner: two slender ion streams from the nozzles, white at the nozzle fading to cyan, with ion motes
                    val off = rad * 0.4f * (1f + 0.35f * q)
                    val hw = rad * (0.06f + 0.13f * tp)
                    for (sd in 0..1) {
                        val sg = if (sd == 0) 1f else -1f
                        val px = x + nx * off * sg; val py = y + ny * off * sg
                        fill.color = col(CYAN, 0.10f * ab)
                        c.drawCircle(px, py, hw * 3.2f, fill)
                        fill.color = col(mixRgb(0xE0F7FF, CYAN, q), 0.75f * ab)
                        c.drawCircle(px, py, hw, fill)
                        fill.color = col(0xFFFFFF, 0.9f * ab)
                        c.drawCircle(px, py, hw * 0.4f, fill)
                    }
                    if (k % 12 == 4) {
                        val side = sin(k * 3.1f) * off * 1.9f
                        fill.color = col(CYAN, 0.8f * al)
                        c.drawCircle(x + nx * side, y + ny * side, 1.3f, fill)
                    }
                }
                4 -> { // gilded flame: a wide champagne-to-amber ribbon scattered with gold-leaf dust and slow diamonds
                    val hw = rad * (0.10f + 0.7f * Math.pow(tp.toDouble(), 1.3).toFloat())
                    fill.color = col(GOLD, 0.09f * ab)
                    c.drawCircle(x, y, hw * 2.0f, fill)
                    fill.color = col(mixRgb(0xFFF0C0, if (q > 0.6f) AMBER else GOLD, q), 0.5f * ab + 0.06f * f * tp)
                    c.drawCircle(x, y, hw, fill)
                    fill.color = col(0xFFFBEB, 0.65f * ab)
                    c.drawCircle(x, y, hw * 0.34f, fill)
                    if (k % 3 != 1) {
                        val side = sin(k * 1.9f + 3.1f) * hw * 1.7f
                        val tw = 0.5f + 0.5f * sin(t * 9f + k * 2.1f)
                        fill.color = col(GOLD, 0.9f * al * tw)
                        c.drawCircle(x + nx * side, y + ny * side, 0.9f + 1.2f * tp, fill)
                    }
                    if (k % 18 == 8) {
                        val side = sin(k * 1.7f) * rad * (0.5f + 0.9f * q)
                        val px = x + nx * side; val py = y + ny * side
                        val sz = 1.6f + 2.2f * tp
                        path.reset()
                        path.moveTo(px, py - sz); path.lineTo(px + sz, py); path.lineTo(px, py + sz); path.lineTo(px - sz, py); path.close()
                        fill.color = col(0xFFF3C4, 0.8f * al)
                        c.drawPath(path, fill)
                    }
                }
                5 -> { // accretion warp: a golden swirl that thins to a long amber tail, with nested gravitational ripples across it
                    val hw = rad * (0.10f + 0.75f * Math.pow(tp.toDouble(), 1.2).toFloat())
                    fill.color = col(GOLD, 0.08f * ab)
                    c.drawCircle(x, y, hw * 2.2f, fill)
                    fill.color = col(mixRgb(0xFCE7A8, AMBER, q), 0.4f * ab + 0.05f * f * tp)
                    c.drawCircle(x, y, hw, fill)
                    fill.color = col(0xFFF3C4, 0.55f * ab)
                    c.drawCircle(x, y, hw * 0.3f, fill)
                    if (k % 20 == 10 && tp > 0.1f) {
                        c.save(); c.translate(x, y); c.rotate(Math.atan2(dy.toDouble(), dx.toDouble()).toFloat() * DEG + 90f + 16f)
                        line.strokeWidth = 1.3f
                        for (j in 0..1) {
                            line.color = col(GOLD, (0.5f - 0.2f * j) * al)
                            val sc = 1f - 0.3f * j
                            ring(c, 0f, 0f, rad * (0.7f + 1.1f * q) * sc, rad * (0.28f + 0.4f * q) * sc, line)
                        }
                        c.restore()
                    }
                }
            }
        }
        // the head of a bright trail gets a little bloom so it joins the orb
        if (style != 0) sprites.glow(c, if (fever || style == 4 || style == 5) Sprites.GOLD else if (style == 2) Sprites.ORANGE else Sprites.CYAN, xs[0], ys[0], rad * 1.4f, 0.25f * f)
    }

    private const val HELIX_MAX = 96
    private const val TRAIL_MAX = 192
    private val tx = FloatArray(TRAIL_MAX)
    private val ty = FloatArray(TRAIL_MAX)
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
                line.color = col(if (fever) GOLD else CYAN, 0.12f * f)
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
