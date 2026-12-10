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

    private fun prism(c: Canvas, x: Float, y: Float, r: Float, t: Float, a: Float) {
        // two counter-rotating plasma rings round a faceted octahedral core
        line.strokeWidth = r * 0.11f
        c.save(); c.translate(x, y); c.rotate(t * 70f)
        line.color = col(CYAN, 0.85f * a)
        ring(c, 0f, 0f, r * 1.6f, r * 0.6f, line)
        c.restore()
        c.save(); c.translate(x, y); c.rotate(-t * 70f + 90f)
        line.color = col(INDIGO, 0.85f * a)
        ring(c, 0f, 0f, r * 1.6f, r * 0.6f, line)
        c.restore()
        path.reset()
        path.moveTo(x, y - r); path.lineTo(x + r * 0.85f, y); path.lineTo(x, y + r); path.lineTo(x - r * 0.85f, y); path.close()
        fill.color = col(NIGHT, a)
        c.drawPath(path, fill)
        line.strokeWidth = r * 0.07f
        line.color = col(INDIGO, a)
        c.drawPath(path, line)
        c.drawLine(x, y - r, x, y + r, line)
        c.drawLine(x - r * 0.85f, y, x + r * 0.85f, y, line)
    }

    // ---- trails -------------------------------------------------------------------------------------------------------------------

    /**
     * Draws trail [style] (1..6) over the newest [n] samples in [xs]/[ys] (index 0 is the head), tapered in width and opacity from head to tail.
     * [rad] is the orb radius, [f] the screen-edge fade, [t] the clock in seconds. Samples are drawn tail first so the head ends on top.
     */
    fun trail(c: Canvas, sprites: Sprites, style: Int, xs: FloatArray, ys: FloatArray, n: Int, rad: Float, f: Float, fever: Boolean, t: Float) {
        if (n < 2) return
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
                6 -> { // double helix: two strands swaying out of phase, with sparkling ion motes
                    val sw = sin(k * 0.55f - t * 9f) * rad * 0.55f * (0.4f + 0.6f * tp)
                    fill.color = col(CYAN, al)
                    c.drawCircle(x + nx * sw, y + ny * sw, w * 0.9f, fill)
                    fill.color = col(INDIGO, al)
                    c.drawCircle(x - nx * sw, y - ny * sw, w * 0.9f, fill)
                    if (k % 7 == 0) {
                        fill.color = col(BONE, 0.7f * tp * f * (0.5f + 0.5f * sin(t * 15f + k)))
                        c.drawCircle(x + nx * sw * 1.6f, y + ny * sw * 1.6f, 1.3f, fill)
                    }
                }
            }
        }
        // the head of a bright trail gets a little bloom so it joins the orb
        if (style != 0) sprites.glow(c, if (fever) Sprites.GOLD else Sprites.CYAN, xs[0], ys[0], rad * 1.4f, 0.25f * f)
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
            6 -> { // prism refraction: the halo drifts between cyan and indigo
                val m = 0.5f + 0.5f * sin(t * 2.2f)
                sprites.glow(c, if (fever) Sprites.GOLD else Sprites.CYAN, x, y, rad * 3.2f * k, 0.5f * (1f - m) * f)
                sprites.glow(c, Sprites.BLUE, x, y, rad * 3.2f * k, 0.55f * m * f)
            }
        }
    }
}
