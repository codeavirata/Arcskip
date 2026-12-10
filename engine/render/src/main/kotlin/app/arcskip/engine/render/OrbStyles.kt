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

    private fun fire(c: Canvas, x: Float, y: Float, r: Float, heading: Float, t: Float, a: Float) {
        val back = heading + Math.PI.toFloat() // flames stream away from the way it is flying
        // three licking tongues, each a teardrop that flickers in length
        for (k in 0 until 3) {
            val off = (k - 1) * 0.42f
            val flick = 0.78f + 0.22f * Math.sin((t * 17f + k * 2.1f).toDouble()).toFloat()
            val len = r * (2.5f + 0.5f * k.coerceAtMost(1)) * flick
            val ang = back + off
            val ca = Math.cos(ang.toDouble()).toFloat(); val sa = Math.sin(ang.toDouble()).toFloat()
            val px = -sa; val py = ca
            path.reset()
            path.moveTo(x + px * r * 0.7f, y + py * r * 0.7f)
            path.quadTo(x + ca * len * 0.55f + px * r * 0.55f, y + sa * len * 0.55f + py * r * 0.55f, x + ca * len, y + sa * len)
            path.quadTo(x + ca * len * 0.55f - px * r * 0.55f, y + sa * len * 0.55f - py * r * 0.55f, x - px * r * 0.7f, y - py * r * 0.7f)
            path.close()
            fill.shader = LinearGradient(x, y, x + ca * len, y + sa * len, Color.argb(al(235, a), 255, 190, 40), Color.argb(0, 255, 60, 0), Shader.TileMode.CLAMP)
            c.drawPath(path, fill)
        }
        fill.shader = RadialGradient(x - r * 0.25f, y - r * 0.3f, r * 1.3f, intArrayOf(Color.argb(al(255, a), 255, 250, 200), Color.argb(al(255, a), 255, 150, 20), Color.argb(al(255, a), 190, 30, 0)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(x, y, r, fill)
        fill.shader = null
        line.strokeWidth = r * 0.12f
        line.color = Color.argb(al(220, a), 255, 220, 120)
        c.drawCircle(x, y, r, line)
    }

    private fun diamond(c: Canvas, x: Float, y: Float, r: Float, t: Float, a: Float) {
        val s = r * 1.15f
        // a brilliant cut seen from above: octagon girdle, a table, and the facets between them
        val gx = FloatArray(8); val gy = FloatArray(8); val tx = FloatArray(8); val ty = FloatArray(8)
        for (i in 0 until 8) {
            val an = (i * 45f - 22.5f) * 0.017453292f
            gx[i] = x + s * Math.cos(an.toDouble()).toFloat(); gy[i] = y + s * Math.sin(an.toDouble()).toFloat()
            tx[i] = x + s * 0.52f * Math.cos(an.toDouble()).toFloat(); ty[i] = y + s * 0.52f * Math.sin(an.toDouble()).toFloat()
        }
        val shades = intArrayOf(0xFFEFFBFF.toInt(), 0xFFA9E4FF.toInt(), 0xFFFFFFFF.toInt(), 0xFF7CCBF2.toInt(), 0xFFD6F3FF.toInt(), 0xFF8FD6F7.toInt(), 0xFFFFFFFF.toInt(), 0xFFB9E9FF.toInt())
        for (i in 0 until 8) {
            val j = (i + 1) % 8
            path.reset(); path.moveTo(gx[i], gy[i]); path.lineTo(gx[j], gy[j]); path.lineTo(tx[j], ty[j]); path.lineTo(tx[i], ty[i]); path.close()
            fill.color = withAlpha(shades[i], al(255, a)); c.drawPath(path, fill)
        }
        path.reset(); for (i in 0 until 8) { if (i == 0) path.moveTo(tx[i], ty[i]) else path.lineTo(tx[i], ty[i]) }; path.close()
        fill.color = Color.argb(al(255, a), 232, 249, 255); c.drawPath(path, fill)
        line.strokeWidth = r * 0.09f; line.color = Color.argb(al(230, a), 255, 255, 255)
        path.reset(); for (i in 0 until 8) { if (i == 0) path.moveTo(gx[i], gy[i]) else path.lineTo(gx[i], gy[i]) }; path.close()
        c.drawPath(path, line)
        // a glint sweeping across now and then
        val g = ((t * 0.9f) % 1.6f)
        if (g < 1f) {
            val gxp = x - s + 2f * s * g
            line.strokeWidth = r * 0.16f; line.color = Color.argb(al(200, a), 255, 255, 255)
            c.drawLine(gxp - r * 0.25f, y + s * 0.5f, gxp + r * 0.25f, y - s * 0.5f, line)
        }
    }

    private fun neutron(c: Canvas, x: Float, y: Float, r: Float, t: Float, a: Float) {
        val rot = t * 5.5f
        // two pulsar beams turning through the core
        for (k in 0 until 2) {
            val an = rot + k * Math.PI.toFloat()
            val ca = Math.cos(an.toDouble()).toFloat(); val sa = Math.sin(an.toDouble()).toFloat()
            val len = r * 3.4f
            path.reset()
            path.moveTo(x - sa * r * 0.22f, y + ca * r * 0.22f); path.lineTo(x + ca * len, y + sa * len); path.lineTo(x + sa * r * 0.22f, y - ca * r * 0.22f); path.close()
            fill.shader = LinearGradient(x, y, x + ca * len, y + sa * len, Color.argb(al(230, a), 200, 235, 255), Color.argb(0, 120, 190, 255), Shader.TileMode.CLAMP)
            c.drawPath(path, fill)
        }
        fill.shader = RadialGradient(x, y, r * 1.5f, intArrayOf(Color.argb(al(255, a), 255, 255, 255), Color.argb(al(255, a), 150, 205, 255), Color.argb(0, 60, 110, 255)), floatArrayOf(0f, 0.35f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(x, y, r * 1.5f, fill)
        fill.shader = null
        fill.color = Color.argb(al(255, a), 255, 255, 255)
        c.drawCircle(x, y, r * 0.5f, fill)
        line.strokeWidth = r * 0.07f
        for (k in 1..2) {
            val ph = ((t * 0.9f + k * 0.5f) % 1f)
            line.color = Color.argb(al((160 * (1f - ph)).toInt(), a), 150, 205, 255)
            c.drawCircle(x, y, r * (0.8f + 1.1f * ph), line)
        }
    }

    private fun starship(c: Canvas, x: Float, y: Float, r: Float, heading: Float, t: Float, a: Float) {
        c.save()
        c.translate(x, y)
        c.rotate(heading * 57.29578f)
        val s = r * 1.35f
        // engine flame at the back (the ship points along +x)
        val fl = 0.7f + 0.3f * Math.sin((t * 30f).toDouble()).toFloat()
        path.reset(); path.moveTo(-s * 0.55f, -s * 0.22f); path.lineTo(-s * (1.2f + 0.9f * fl), 0f); path.lineTo(-s * 0.55f, s * 0.22f); path.close()
        fill.shader = LinearGradient(-s * 0.55f, 0f, -s * 2.1f, 0f, Color.argb(al(240, a), 120, 220, 255), Color.argb(0, 40, 120, 255), Shader.TileMode.CLAMP)
        c.drawPath(path, fill)
        fill.shader = null
        // swept wings
        path.reset(); path.moveTo(s * 0.1f, 0f); path.lineTo(-s * 0.7f, -s * 0.95f); path.lineTo(-s * 0.45f, -s * 0.1f); path.lineTo(-s * 0.45f, s * 0.1f); path.lineTo(-s * 0.7f, s * 0.95f); path.close()
        fill.color = Color.argb(al(255, a), 120, 135, 160); c.drawPath(path, fill)
        // hull
        path.reset(); path.moveTo(s * 1.15f, 0f); path.quadTo(s * 0.5f, -s * 0.42f, -s * 0.6f, -s * 0.3f); path.lineTo(-s * 0.6f, s * 0.3f); path.quadTo(s * 0.5f, s * 0.42f, s * 1.15f, 0f); path.close()
        fill.shader = LinearGradient(0f, -s * 0.4f, 0f, s * 0.4f, Color.argb(al(255, a), 245, 248, 255), Color.argb(al(255, a), 150, 165, 190), Shader.TileMode.CLAMP)
        c.drawPath(path, fill)
        fill.shader = null
        line.strokeWidth = s * 0.07f; line.color = Color.argb(al(230, a), 255, 90, 60)
        c.drawLine(-s * 0.1f, -s * 0.78f, -s * 0.5f, -s * 0.55f, line); c.drawLine(-s * 0.1f, s * 0.78f, -s * 0.5f, s * 0.55f, line)
        fill.color = Color.argb(al(255, a), 80, 200, 255)
        c.drawCircle(s * 0.35f, 0f, s * 0.17f, fill)
        c.restore()
    }

    private fun ruby(c: Canvas, x: Float, y: Float, r: Float, tint: Int, t: Float, a: Float) {
        val s = r * 1.2f
        val dark = mix(tint, Color.BLACK, 0.55f); val light = mix(tint, Color.WHITE, 0.55f)
        path.reset(); path.moveTo(x, y - s); path.lineTo(x + s * 0.95f, y - s * 0.3f); path.lineTo(x + s * 0.6f, y + s * 0.85f); path.lineTo(x, y + s); path.lineTo(x - s * 0.6f, y + s * 0.85f); path.lineTo(x - s * 0.95f, y - s * 0.3f); path.close()
        fill.shader = LinearGradient(x - s, y - s, x + s, y + s, intArrayOf(withAlpha(light, al(255, a)), withAlpha(tint, al(255, a)), withAlpha(dark, al(255, a))), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        c.drawPath(path, fill); fill.shader = null
        line.strokeWidth = r * 0.08f; line.color = Color.argb(al(170, a), 255, 255, 255)
        c.drawPath(path, line)
        path.reset(); path.moveTo(x - s * 0.95f, y - s * 0.3f); path.lineTo(x + s * 0.95f, y - s * 0.3f); path.moveTo(x, y - s); path.lineTo(x - s * 0.35f, y - s * 0.3f); path.lineTo(x, y + s); path.moveTo(x, y - s); path.lineTo(x + s * 0.35f, y - s * 0.3f); path.lineTo(x, y + s)
        line.color = Color.argb(al(110, a), 255, 255, 255); line.strokeWidth = r * 0.05f
        c.drawPath(path, line)
        val g = 0.5f + 0.5f * Math.sin((t * 3f).toDouble()).toFloat()
        fill.color = Color.argb(al((220 * g).toInt(), a), 255, 255, 255); c.drawCircle(x - s * 0.3f, y - s * 0.45f, r * 0.14f, fill)
    }

    private fun prism(c: Canvas, x: Float, y: Float, r: Float, t: Float, a: Float) {
        val hsv = floatArrayOf((t * 90f) % 360f, 0.55f, 1f)
        val col = Color.HSVToColor(al(255, a), hsv)
        hsv[0] = (hsv[0] + 140f) % 360f
        val col2 = Color.HSVToColor(al(255, a), hsv)
        fill.shader = RadialGradient(x - r * 0.3f, y - r * 0.35f, r * 1.4f, intArrayOf(Color.argb(al(255, a), 255, 255, 255), col, col2), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(x, y, r, fill); fill.shader = null
        line.strokeWidth = r * 0.1f; line.color = Color.argb(al(210, a), 255, 255, 255)
        c.drawCircle(x, y, r, line)
    }

    /** The Founder Crown: a gold sphere inside a slowly turning halo of rays, with a small crown on top. Not for sale with Rubies. */
    private fun crown(c: Canvas, x: Float, y: Float, r: Float, t: Float, a: Float) {
        // halo: eight soft rays that turn once every 12 seconds
        val spin = t * 0.52f
        fill.color = Color.argb(al(70, a), 255, 214, 80)
        for (k in 0 until 8) {
            val an = spin + k * 0.7853982f
            val ca = Math.cos(an.toDouble()).toFloat(); val sa = Math.sin(an.toDouble()).toFloat()
            val pa = -sa; val pb = ca
            path.reset()
            path.moveTo(x + ca * r * 1.05f + pa * r * 0.1f, y + sa * r * 1.05f + pb * r * 0.1f)
            path.lineTo(x + ca * r * 1.85f, y + sa * r * 1.85f)
            path.lineTo(x + ca * r * 1.05f - pa * r * 0.1f, y + sa * r * 1.05f - pb * r * 0.1f)
            path.close()
            c.drawPath(path, fill)
        }
        // body
        fill.shader = RadialGradient(x - r * 0.3f, y - r * 0.35f, r * 1.4f, intArrayOf(Color.argb(al(255, a), 255, 250, 205), Color.argb(al(255, a), 255, 205, 40), Color.argb(al(255, a), 160, 95, 0)), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(x, y, r, fill); fill.shader = null
        line.strokeWidth = r * 0.1f; line.color = Color.argb(al(230, a), 255, 236, 150)
        c.drawCircle(x, y, r, line)
        // crown: a band with three points, set on top and a little forward
        val cw = r * 0.9f; val ch = r * 0.62f; val base = y - r * 0.55f
        path.reset()
        path.moveTo(x - cw * 0.5f, base)
        path.lineTo(x - cw * 0.5f, base - ch * 0.6f)
        path.lineTo(x - cw * 0.25f, base - ch * 0.3f)
        path.lineTo(x, base - ch)
        path.lineTo(x + cw * 0.25f, base - ch * 0.3f)
        path.lineTo(x + cw * 0.5f, base - ch * 0.6f)
        path.lineTo(x + cw * 0.5f, base)
        path.close()
        fill.color = Color.argb(al(255, a), 255, 244, 190); c.drawPath(path, fill)
        line.strokeWidth = r * 0.07f; line.color = Color.argb(al(255, a), 150, 90, 0)
        c.drawPath(path, line)
        // a jewel that pulses
        val g = 0.6f + 0.4f * Math.sin((t * 3.2f).toDouble()).toFloat()
        fill.color = Color.argb(al((255 * g).toInt(), a), 255, 60, 80); c.drawCircle(x, base - ch * 0.25f, r * 0.11f, fill)
    }

    private fun withAlpha(c: Int, a: Int) = Color.argb(a, Color.red(c), Color.green(c), Color.blue(c))
    private fun mix(a: Int, b: Int, f: Float) = Color.rgb(
        (Color.red(a) + (Color.red(b) - Color.red(a)) * f).toInt(), (Color.green(a) + (Color.green(b) - Color.green(a)) * f).toInt(), (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * f).toInt(),
    )
}
