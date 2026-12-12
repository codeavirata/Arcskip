package app.arcskip.engine.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader

/**
 * The premium orb designs. One drawing routine shared by the game and the Orbs screen preview, so what you pick is what you fly.
 * Pure drawing: it reads no game state beyond the position, heading and clock it is given, so it can never change the physics.
 * Style 0 is the normal chrome ball, drawn by the caller.
 */
object OrbStyles {
    const val PLAIN = 0
    const val FIRE = 1
    const val DIAMOND = 2
    const val NEUTRON = 3
    const val STARSHIP = 4
    const val RUBY = 5
    const val PRISM = 6
    const val CROWN = 7

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND }
    private val path = Path()

    /**
     * Draws style [style] at ([x], [y]) with body radius [r]. [tint] is the style's main colour, [heading] the flight direction in radians
     * (screen space, y down), [t] a clock in seconds, [a] the overall opacity 0..1 (the fade at the screen edge).
     */
    fun draw(c: Canvas, style: Int, x: Float, y: Float, r: Float, tint: Int, heading: Float, t: Float, a: Float) {
        when (style) {
            PLAIN -> glossy(c, x, y, r, tint, a)
            FIRE -> fire(c, x, y, r, heading, t, a)
            DIAMOND -> diamond(c, x, y, r, t, a)
            NEUTRON -> neutron(c, x, y, r, t, a)
            STARSHIP -> starship(c, x, y, r, heading, t, a)
            RUBY -> ruby(c, x, y, r, tint, t, a)
            PRISM -> prism(c, x, y, r, t, a)
            CROWN -> crown(c, x, y, r, t, a)
            in CosmeticFx.ORB_NEUTRON_STAR..CosmeticFx.ORB_PRISM -> CosmeticFx.orb(c, style, x, y, r, heading, t, a)
        }
    }

    private fun al(alpha: Int, a: Float) = (alpha * a).toInt().coerceIn(0, 255)

    private val oval = android.graphics.RectF()
    private val DEG = 57.29578f
    private const val TAU = 6.2831855f

    private fun cs(rgb: Int, alpha: Float) = Color.argb((alpha * 255f).toInt().coerceIn(0, 255), Color.red(rgb), Color.green(rgb), Color.blue(rgb))
    private fun disc(c: Canvas, x: Float, y: Float, r: Float, rgb: Int, alpha: Float) { fill.shader = null; fill.color = cs(rgb, alpha); c.drawCircle(x, y, r, fill) }

    /** A four-point sparkle: two thin diamonds crossing, [s] long. */
    private fun sparkle(c: Canvas, x: Float, y: Float, s: Float, rgb: Int, alpha: Float) {
        path.reset()
        path.moveTo(x, y - s); path.quadTo(x, y, x + s, y); path.quadTo(x, y, x, y + s); path.quadTo(x, y, x - s, y); path.quadTo(x, y, x, y - s); path.close()
        fill.shader = null; fill.color = cs(rgb, alpha)
        c.drawPath(path, fill)
    }

    /** The plain lit ball, light from the top left: stacked discs for the body, a rim light low on the right and a hard specular dot. */
    private fun glossy(c: Canvas, x: Float, y: Float, r: Float, tint: Int, a: Float) {
        val base = if (tint == 0) 0xFFDDE6FF.toInt() else tint
        disc(c, x, y, r, mix(base, Color.BLACK, 0.7f), a)
        disc(c, x - r * 0.06f, y - r * 0.08f, r * 0.9f, mix(base, Color.BLACK, 0.35f), a)
        disc(c, x - r * 0.12f, y - r * 0.16f, r * 0.7f, base, a)
        disc(c, x - r * 0.2f, y - r * 0.26f, r * 0.42f, mix(base, Color.WHITE, 0.45f), a)
        line.strokeWidth = r * 0.07f; line.color = cs(mix(base, Color.WHITE, 0.5f), 0.35f * a)
        oval.set(x - r * 0.88f, y - r * 0.88f, x + r * 0.88f, y + r * 0.88f)
        c.drawArc(oval, 15f, 85f, false, line)
        disc(c, x - r * 0.36f, y - r * 0.42f, r * 0.16f, Color.WHITE, 0.95f * a)
        disc(c, x + r * 0.3f, y + r * 0.34f, r * 0.05f, Color.WHITE, 0.45f * a)
    }

    /** A flame ball: a smooth molten sphere with pale swirls turning on it and three flame tongues streaming back from the flight direction. */
    private fun fire(c: Canvas, x: Float, y: Float, r: Float, heading: Float, t: Float, a: Float) {
        c.save(); c.translate(x, y); c.rotate(heading * DEG)
        for (j in 0 until 3) {                                          // tongues behind the ball, each guttering on its own beat
            val fl = 0.5f + 0.5f * Math.sin((t * 13f + j * 2.3f).toDouble()).toFloat()
            val len = r * (1.5f + 0.5f * fl - 0.25f * j)
            val sp = (j - 1) * r * 0.42f
            path.reset()
            path.moveTo(-r * 0.4f, sp - r * 0.38f); path.quadTo(-len * 0.7f, sp - r * 0.12f * (1 + fl), -len, sp); path.quadTo(-len * 0.7f, sp + r * 0.12f * (1 + fl), -r * 0.4f, sp + r * 0.38f); path.close()
            fill.shader = null; fill.color = cs(if (j == 1) 0xFFD27A else 0xFF7A1A, (0.75f - 0.15f * j) * a)
            c.drawPath(path, fill)
        }
        c.restore()
        disc(c, x, y, r * 1.04f, 0xB91C1C, a)
        disc(c, x - r * 0.04f, y - r * 0.05f, r * 0.94f, 0xEA580C, a)
        disc(c, x - r * 0.1f, y - r * 0.12f, r * 0.74f, 0xF97316, a)
        line.strokeWidth = r * 0.15f
        line.color = cs(0xFFD166, 0.9f * a)
        oval.set(x - r * 0.58f, y - r * 0.58f, x + r * 0.58f, y + r * 0.58f)
        c.drawArc(oval, t * 150f, 120f, false, line)
        c.drawArc(oval, t * 150f + 180f, 60f, false, line)
        line.strokeWidth = r * 0.11f
        line.color = cs(0xFFE9A0, 0.95f * a)
        oval.set(x - r * 0.36f, y - r * 0.36f, x + r * 0.36f, y + r * 0.36f)
        c.drawArc(oval, -t * 210f, 140f, false, line)
        disc(c, x - r * 0.12f, y - r * 0.14f, r * 0.3f, 0xFFF4C2, a)
        disc(c, x - r * 0.14f, y - r * 0.16f, r * 0.14f, Color.WHITE, 0.95f * a)
        disc(c, x - r * 0.46f, y - r * 0.5f, r * 0.1f, Color.WHITE, 0.55f * a)
    }

    /** A brilliant-cut diamond seen from the side: table, crown, girdle and pavilion, each facet its own shade of ice. */
    private fun diamond(c: Canvas, x: Float, y: Float, r: Float, t: Float, a: Float) {
        val u = r * 1.12f
        // vertices: table L/R, girdle L/R (outer), girdle mid-L/mid-R, pavilion apex
        val tlx = x - u * 0.42f; val trx = x + u * 0.42f; val ty = y - u * 0.7f
        val glx = x - u * 1.0f; val grx = x + u * 1.0f; val gy = y - u * 0.2f
        val gly = y - u * 0.06f
        val ax = x; val ay = y + u * 0.98f
        fun tri(x0: Float, y0: Float, x1: Float, y1: Float, x2: Float, y2: Float, rgb: Int, al: Float) {
            path.reset(); path.moveTo(x0, y0); path.lineTo(x1, y1); path.lineTo(x2, y2); path.close()
            fill.shader = null; fill.color = cs(rgb, al * a); c.drawPath(path, fill)
        }
        val sh = 0.5f + 0.5f * Math.sin((t * 2.2f).toDouble()).toFloat()
        // crown: left, centre table, right
        tri(tlx, ty, glx, gy, x - u * 0.3f, gy, 0xBFE7FF, 1f)
        tri(trx, ty, grx, gy, x + u * 0.3f, gy, 0x8CCBF5, 1f)
        path.reset(); path.moveTo(tlx, ty); path.lineTo(trx, ty); path.lineTo(x + u * 0.3f, gy); path.lineTo(x - u * 0.3f, gy); path.close()
        fill.shader = null; fill.color = cs(mix(0xEAF8FF, 0xFFFFFF, sh), a); c.drawPath(path, fill)
        tri(tlx, ty, x - u * 0.3f, gy, x, gy, 0xD6F0FF, 0.9f)
        // girdle band
        path.reset(); path.moveTo(glx, gy); path.lineTo(grx, gy); path.lineTo(grx, gly + u * 0.14f); path.lineTo(glx, gly + u * 0.14f); path.close()
        fill.color = cs(0x9ED8F7, a); c.drawPath(path, fill)
        val g2 = gy + u * 0.14f
        // pavilion: four facets meeting at the apex
        tri(glx, g2, x - u * 0.34f, g2, ax, ay, 0x6FB9EA, 1f)
        tri(x - u * 0.34f, g2, x + u * 0.34f, g2, ax, ay, mix(0xCFEFFF, 0xFFFFFF, sh), 1f)
        tri(x + u * 0.34f, g2, grx, g2, ax, ay, 0x4A9FD8, 1f)
        line.strokeWidth = r * 0.05f; line.color = cs(0xFFFFFF, 0.8f * a)
        path.reset(); path.moveTo(tlx, ty); path.lineTo(trx, ty); path.lineTo(grx, gy); path.lineTo(grx, g2); path.lineTo(ax, ay); path.lineTo(glx, g2); path.lineTo(glx, gy); path.close()
        c.drawPath(path, line)
        line.strokeWidth = r * 0.035f; line.color = cs(0xFFFFFF, 0.6f * a)
        c.drawLine(glx, gy, grx, gy, line)
        c.drawLine(x - u * 0.3f, gy, tlx, ty, line); c.drawLine(x + u * 0.3f, gy, trx, ty, line)
        c.drawLine(x - u * 0.34f, g2, ax, ay, line); c.drawLine(x + u * 0.34f, g2, ax, ay, line)
        val tw = 0.5f + 0.5f * Math.sin((t * 4.4f).toDouble()).toFloat()
        sparkle(c, x - u * 0.55f, y - u * 0.5f, r * (0.3f + 0.3f * tw), Color.WHITE, (0.6f + 0.4f * tw) * a)
    }

    /** A planet with two tilted orbit rings and an electron running round the first. */
    private fun neutron(c: Canvas, x: Float, y: Float, r: Float, t: Float, a: Float) {
        for (side in 0..1) {
            if (side == 1) glossy(c, x, y, r * 0.64f, 0x2DD4BF, a)
            for (k in 0..1) {
                c.save(); c.translate(x, y); c.rotate(if (k == 0) -32f else 38f)
                line.strokeWidth = r * 0.07f
                line.color = cs(if (k == 0) 0x5EEAD4 else 0x7DD3FC, (if (side == 0) 0.5f else 0.95f) * a)
                oval.set(-r * 1.22f, -r * 0.42f, r * 1.22f, r * 0.42f)
                c.drawArc(oval, if (side == 0) 180f else 0f, 180f, false, line)
                if (k == 0) {                                                // the electron, on the near side half the time
                    val ang = t * 3.2f
                    val ex = r * 1.22f * Math.cos(ang.toDouble()).toFloat(); val ey = r * 0.42f * Math.sin(ang.toDouble()).toFloat()
                    val near = ey >= 0f
                    if ((side == 1) == near) { disc(c, ex, ey, r * 0.3f, 0x7DD3FC, 0.35f * a); disc(c, ex, ey, r * 0.15f, Color.WHITE, a) }
                }
                c.restore()
            }
        }
    }

    /** A glass bead holding a four-point star, with a few sparkles twinkling round it. */
    private fun starship(c: Canvas, x: Float, y: Float, r: Float, heading: Float, t: Float, a: Float) {
        disc(c, x, y, r * 1.02f, 0x08202E, a)
        disc(c, x - r * 0.05f, y - r * 0.07f, r * 0.9f, 0x0F3A52, a)
        disc(c, x - r * 0.1f, y - r * 0.14f, r * 0.64f, 0x16587A, a)
        line.strokeWidth = r * 0.09f; line.color = cs(0xBFE9FF, 0.85f * a)
        c.drawCircle(x, y, r * 0.98f, line)
        line.strokeWidth = r * 0.04f; line.color = cs(Color.WHITE, 0.4f * a)
        oval.set(x - r * 0.8f, y - r * 0.8f, x + r * 0.8f, y + r * 0.8f)
        c.drawArc(oval, 200f, 70f, false, line)
        val pulse = 0.9f + 0.1f * Math.sin((t * 3f).toDouble()).toFloat()
        sparkle(c, x, y, r * 0.78f * pulse, 0xE2E8F0, a)
        sparkle(c, x, y, r * 0.42f * pulse, Color.WHITE, a)
        for (j in 0 until 3) {
            val tw = 0.5f + 0.5f * Math.sin((t * 3.1f + j * 2.1f).toDouble()).toFloat()
            val ang = j * 2.2f + 0.6f
            sparkle(c, x + r * 0.62f * Math.cos(ang.toDouble()).toFloat(), y + r * 0.62f * Math.sin(ang.toDouble()).toFloat(), r * (0.1f + 0.13f * tw), Color.WHITE, (0.5f + 0.5f * tw) * a)
        }
    }

    /** A hexagonal-cut ruby: pale table, ring of red facets whose light runs round it, a bloom of red behind. */
    private fun ruby(c: Canvas, x: Float, y: Float, r: Float, tint: Int, t: Float, a: Float) {
        val big = r * 1.14f
        disc(c, x, y, r * 1.35f, 0xFF3B5C, 0.14f * a)
        for (i in 0 until 6) {
            val a0 = -1.5707964f + i * (TAU / 6f); val a1 = a0 + TAU / 6f
            val lit = 0.5f + 0.5f * Math.sin((t * 2.2f - i * 1.05f).toDouble()).toFloat()
            val ox0 = x + Math.cos(a0.toDouble()).toFloat() * big; val oy0 = y + Math.sin(a0.toDouble()).toFloat() * big
            val ox1 = x + Math.cos(a1.toDouble()).toFloat() * big; val oy1 = y + Math.sin(a1.toDouble()).toFloat() * big
            val ix0 = x + Math.cos(a0.toDouble()).toFloat() * big * 0.52f; val iy0 = y + Math.sin(a0.toDouble()).toFloat() * big * 0.52f
            val ix1 = x + Math.cos(a1.toDouble()).toFloat() * big * 0.52f; val iy1 = y + Math.sin(a1.toDouble()).toFloat() * big * 0.52f
            path.reset(); path.moveTo(ox0, oy0); path.lineTo(ox1, oy1); path.lineTo(ix1, iy1); path.lineTo(ix0, iy0); path.close()
            val topLit = 0.5f - 0.5f * Math.cos((a0 + 0.52f).toDouble()).toFloat()                 // facets facing up and left are the light ones
            fill.shader = null; fill.color = cs(mix(mix(0x9F1239, 0xFF3B5C, topLit), 0xFF9AAE, lit * 0.35f), a)
            c.drawPath(path, fill)
        }
        path.reset()
        for (i in 0 until 6) { val an = -1.5707964f + i * (TAU / 6f); val px = x + Math.cos(an.toDouble()).toFloat() * big * 0.52f; val py = y + Math.sin(an.toDouble()).toFloat() * big * 0.52f; if (i == 0) path.moveTo(px, py) else path.lineTo(px, py) }
        path.close()
        fill.color = cs(0xFF8FA3, a); c.drawPath(path, fill)
        line.strokeWidth = r * 0.045f; line.color = cs(0xFFD6DE, 0.8f * a)
        c.drawPath(path, line)
        path.reset()
        for (i in 0 until 6) { val an = -1.5707964f + i * (TAU / 6f); val px = x + Math.cos(an.toDouble()).toFloat() * big; val py = y + Math.sin(an.toDouble()).toFloat() * big; if (i == 0) path.moveTo(px, py) else path.lineTo(px, py) }
        path.close()
        c.drawPath(path, line)
        disc(c, x - r * 0.22f, y - r * 0.3f, r * 0.13f, Color.WHITE, 0.95f * a)
        val tw = 0.5f + 0.5f * Math.sin((t * 4f).toDouble()).toFloat()
        sparkle(c, x + r * 0.5f, y - r * 0.55f, r * (0.18f + 0.2f * tw), Color.WHITE, (0.5f + 0.5f * tw) * a)
    }

    /** An icosahedron seen face-on: a hexagon of pastel facets whose colours drift round the spectrum, with an inner triangle and white edges. */
    private fun prism(c: Canvas, x: Float, y: Float, r: Float, t: Float, a: Float) {
        val big = r * 1.15f
        disc(c, x, y, r * 1.4f, 0xA8F0FF, 0.13f * a)
        val hue = intArrayOf(0x7DE3FF, 0xC4B5FD, 0xF9A8D4, 0xFDE68A, 0x86EFAC, 0x93C5FD)
        for (i in 0 until 6) {
            val a0 = -1.5707964f + i * (TAU / 6f); val a1 = a0 + TAU / 6f
            path.reset()
            path.moveTo(x, y)
            path.lineTo(x + Math.cos(a0.toDouble()).toFloat() * big, y + Math.sin(a0.toDouble()).toFloat() * big)
            path.lineTo(x + Math.cos(a1.toDouble()).toFloat() * big, y + Math.sin(a1.toDouble()).toFloat() * big)
            path.close()
            val k = ((i + (t * 0.7f).toInt()) % 6)
            val lit = 0.5f + 0.5f * Math.sin((t * 1.6f + i * 1.1f).toDouble()).toFloat()
            fill.shader = null; fill.color = cs(mix(mix(hue[k], 0x3B3F8F, 0.14f * (1f - lit)), Color.WHITE, 0.12f + 0.25f * lit), 0.96f * a)
            c.drawPath(path, fill)
        }
        // the inner triangle that gives the hexagon its depth
        val ri = big * 0.5f
        path.reset()
        for (i in 0 until 3) { val an = 1.5707964f + i * (TAU / 3f); val px = x + Math.cos(an.toDouble()).toFloat() * ri; val py = y + Math.sin(an.toDouble()).toFloat() * ri; if (i == 0) path.moveTo(px, py) else path.lineTo(px, py) }
        path.close()
        fill.color = cs(Color.WHITE, 0.22f * a); c.drawPath(path, fill)
        line.strokeWidth = r * 0.04f; line.color = cs(Color.WHITE, 0.75f * a)
        c.drawPath(path, line)
        path.reset()
        for (i in 0 until 6) { val an = -1.5707964f + i * (TAU / 6f); val px = x + Math.cos(an.toDouble()).toFloat() * big; val py = y + Math.sin(an.toDouble()).toFloat() * big; if (i == 0) path.moveTo(px, py) else path.lineTo(px, py) }
        path.close()
        line.strokeWidth = r * 0.06f; line.color = cs(Color.WHITE, 0.85f * a)
        c.drawPath(path, line)
        for (i in 0 until 3) { val an = 1.5707964f + i * (TAU / 3f); c.drawLine(x + Math.cos(an.toDouble()).toFloat() * ri, y + Math.sin(an.toDouble()).toFloat() * ri, x + Math.cos((an + 1.0471976f).toDouble()).toFloat() * big, y + Math.sin((an + 1.0471976f).toDouble()).toFloat() * big, line) }
        val tw = 0.5f + 0.5f * Math.sin((t * 3.6f).toDouble()).toFloat()
        sparkle(c, x - r * 0.35f, y - r * 0.5f, r * (0.2f + 0.2f * tw), Color.WHITE, (0.6f + 0.4f * tw) * a)
    }

    /** A gold coin of an orb with a crown embossed on it and a violet jewel set in the band. */
    private fun crown(c: Canvas, x: Float, y: Float, r: Float, t: Float, a: Float) {
        disc(c, x, y, r * 1.3f, 0xFFC93C, 0.16f * a)
        disc(c, x, y, r * 1.04f, 0x7A4B00, a)
        disc(c, x - r * 0.05f, y - r * 0.07f, r * 0.94f, 0xC98A00, a)
        disc(c, x - r * 0.1f, y - r * 0.14f, r * 0.76f, 0xFFC93C, a)
        disc(c, x - r * 0.18f, y - r * 0.24f, r * 0.42f, 0xFFE9A0, 0.7f * a)
        line.strokeWidth = r * 0.08f; line.color = cs(0xFFEFB0, 0.9f * a)
        c.drawCircle(x, y, r * 0.98f, line)
        line.strokeWidth = r * 0.035f; line.color = cs(0x8A5A00, 0.6f * a)
        c.drawCircle(x, y, r * 0.78f, line)
        // the crown: a band with three points, balls on the tips
        val cw = r * 0.62f; val ch = r * 0.55f; val by = y + r * 0.3f
        path.reset()
        path.moveTo(x - cw, by); path.lineTo(x - cw, by - ch * 0.55f); path.lineTo(x - cw * 0.5f, by - ch * 0.2f); path.lineTo(x, by - ch)
        path.lineTo(x + cw * 0.5f, by - ch * 0.2f); path.lineTo(x + cw, by - ch * 0.55f); path.lineTo(x + cw, by); path.close()
        fill.shader = null; fill.color = cs(0xFFF3C4, a); c.drawPath(path, fill)
        line.strokeWidth = r * 0.06f; line.color = cs(0x8A5A00, 0.95f * a)
        c.drawPath(path, line)
        disc(c, x - cw, by - ch * 0.6f, r * 0.07f, 0xFFF3C4, a); disc(c, x, by - ch * 1.08f, r * 0.08f, 0xFFF3C4, a); disc(c, x + cw, by - ch * 0.6f, r * 0.07f, 0xFFF3C4, a)
        val g = 0.7f + 0.3f * Math.sin((t * 3.2f).toDouble()).toFloat()
        disc(c, x, by - ch * 0.28f, r * 0.13f, 0x8B5CF6, g * a)
        disc(c, x - r * 0.03f, by - ch * 0.31f, r * 0.05f, Color.WHITE, 0.9f * a)
        disc(c, x - r * 0.4f, y - r * 0.5f, r * 0.12f, Color.WHITE, 0.7f * a)
    }

    private fun withAlpha(c: Int, a: Int) = Color.argb(a, Color.red(c), Color.green(c), Color.blue(c))
    private fun mix(a: Int, b: Int, f: Float) = Color.rgb(
        (Color.red(a) + (Color.red(b) - Color.red(a)) * f).toInt(), (Color.green(a) + (Color.green(b) - Color.green(a)) * f).toInt(), (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * f).toInt(),
    )
}
