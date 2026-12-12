package app.arcskip.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import app.arcskip.design.GlassDrawable
import app.arcskip.design.RimPlanet
import app.arcskip.design.Theme
import app.arcskip.engine.render.CosmeticFx
import app.arcskip.engine.render.OrbStyles
import app.arcskip.engine.render.Sprites

/** The ArcSkip name as a tracked wordmark: ARCSKIP in the bone ink, wide-set, a hairline under it. Fits whatever width it is given. */
class Wordmark(ctx: Context) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Ui.SEMI
        letterSpacing = 0.26f
        color = Ui.TEXT
        textAlign = Paint.Align.LEFT
    }

    init { contentDescription = "ArcSkip" }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        setMeasuredDimension(resolveSize(suggestedMinimumWidth, wSpec), resolveSize(suggestedMinimumHeight, hSpec))
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        p.textSize = 100f
        val full = p.measureText("ARCSKIP")
        val size = minOf(100f * (w * 0.86f) / full, h * 0.62f, 34f * d)
        p.textSize = size
        val tw = p.measureText("ARCSKIP") - p.letterSpacing * size // the tracking after the last letter is not ink
        val x = (w - tw) / 2f
        val y = h / 2f - (p.descent() + p.ascent()) / 2f
        c.drawText("ARCSKIP", x, y, p)
    }
}

/** The emblem above the wordmark: a hairline orbit with a bone orb on it, trailing an accent arc. It turns slowly; with animations off it rests. */
class HomeArt(ctx: Context) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val arc = RectF()
    private var angle = -62f
    private var anim: ValueAnimator? = null

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        setMeasuredDimension(resolveSize(suggestedMinimumWidth, wSpec), resolveSize(suggestedMinimumHeight, hSpec))
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        anim = ValueAnimator.ofFloat(0f, 360f).apply {
            duration = 22000
            repeatCount = ValueAnimator.INFINITE
            interpolator = android.view.animation.LinearInterpolator()
            addUpdateListener { angle = -62f + it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        anim?.cancel()
        anim = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f
        val cy = h / 2f
        val r = minOf(w, h) / 2f - 14f * d
        if (r <= 8f * d) return
        // the orbit: a hairline, with a few tick marks like a dial
        line.strokeWidth = 1f * d
        line.color = Theme.alpha(Theme.INK, 0.20f)
        c.drawCircle(cx, cy, r, line)
        line.color = Theme.alpha(Theme.INK, 0.30f)
        for (i in 0 until 12) {
            val a = Math.toRadians(i * 30.0)
            val ca = Math.cos(a).toFloat()
            val sa = Math.sin(a).toFloat()
            c.drawLine(cx + ca * (r + 3f * d), cy + sa * (r + 3f * d), cx + ca * (r + (if (i % 3 == 0) 9f else 6f) * d), cy + sa * (r + (if (i % 3 == 0) 9f else 6f) * d), line)
        }
        // the inner ring and the core
        line.color = Theme.alpha(Theme.INK, 0.10f)
        c.drawCircle(cx, cy, r * 0.55f, line)
        fill.color = Theme.alpha(Ui.ACCENT, 0.10f)
        c.drawCircle(cx, cy, r * 0.12f, fill)
        line.color = Theme.alpha(Ui.ACCENT, 0.65f)
        c.drawCircle(cx, cy, r * 0.12f, line)
        // the trail and the orb
        arc.set(cx - r, cy - r, cx + r, cy + r)
        line.strokeWidth = 2f * d
        line.color = Theme.alpha(Ui.ACCENT, 0.85f)
        c.drawArc(arc, angle - 70f, 70f, false, line)
        val ox = cx + r * Math.cos(Math.toRadians(angle.toDouble())).toFloat()
        val oy = cy + r * Math.sin(Math.toRadians(angle.toDouble())).toFloat()
        fill.color = Theme.alpha(Ui.ACCENT, 0.16f)
        c.drawCircle(ox, oy, 11f * d, fill)
        fill.color = Theme.alpha(Ui.ACCENT, 0.28f)
        c.drawCircle(ox, oy, 7f * d, fill)
        fill.color = Ui.BONE
        c.drawCircle(ox, oy, 4.2f * d, fill)
    }
}

/** The medals of a sector: held as gold, silver or bronze rings with a centre; none is a faint empty ring. */
object Medal {
    fun color(m: Int): Int = when (m) { 3 -> Ui.GOLD; 2 -> Ui.SILVER; 1 -> Ui.BRONZE; else -> Theme.alpha(Theme.INK, 0.22f) }
    fun name(m: Int): String = when (m) { 3 -> "gold"; 2 -> "silver"; 1 -> "bronze"; else -> "no medal" }

    fun draw(c: Canvas, cx: Float, cy: Float, r: Float, m: Int, fill: Paint, line: Paint) {
        line.shader = null
        line.pathEffect = null
        line.strokeWidth = maxOf(1f, r * 0.2f)
        line.color = color(m)
        c.drawCircle(cx, cy, r * 0.82f, line)
        if (m > 0) {
            fill.shader = null
            fill.color = Theme.alpha(color(m), 0.9f)
            c.drawCircle(cx, cy, r * 0.38f, fill)
        }
    }
}

/**
 * The 10-node track of one world: finished sectors are accent nodes joined by an accent hairline, the sector you are in is a ringed node,
 * the ones ahead are hollow with a dotted line. [current] is the node index (0..9) in this world, or -1 when none has been reached
 * and 10 when the whole world is done; [frac] (0..1) is how far you are towards the next node.
 */
class SectorTrack(ctx: Context, private val current: Int, private val frac: Float, private val heightDp: Float = 26f) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        setMeasuredDimension(resolveSize(suggestedMinimumWidth, wSpec), (heightDp * d).toInt())
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val n = 10
        val x0 = 10f * d
        val step = (w - 2f * x0) / (n - 1)
        val y = height / 2f
        val dash = DashPathEffect(floatArrayOf(2f * d, 4f * d), 0f)
        val quiet = Theme.alpha(Theme.INK, 0.28f)
        for (i in 0 until n - 1) {
            val xa = x0 + i * step
            val xb = xa + step
            line.strokeWidth = 1.5f * d
            when {
                i < current -> { line.pathEffect = null; line.color = Ui.ACCENT; c.drawLine(xa, y, xb, y, line) }
                i == current -> {
                    val xm = xa + step * frac.coerceIn(0f, 1f)
                    line.pathEffect = null; line.color = Ui.ACCENT; c.drawLine(xa, y, xm, y, line)
                    line.pathEffect = dash; line.color = quiet; c.drawLine(xm, y, xb, y, line)
                }
                else -> { line.pathEffect = dash; line.color = Theme.alpha(Theme.INK, 0.14f); c.drawLine(xa, y, xb, y, line) }
            }
        }
        line.pathEffect = null
        for (i in 0 until n) {
            val x = x0 + i * step
            when {
                i < current -> { fill.color = Ui.ACCENT; c.drawCircle(x, y, 3.8f * d, fill) }
                i == current -> {
                    fill.color = Theme.alpha(Ui.ACCENT, 0.18f); c.drawCircle(x, y, 10f * d, fill)
                    fill.color = Ui.VOID; c.drawCircle(x, y, 6.5f * d, fill)
                    line.strokeWidth = 1.5f * d; line.color = Ui.ACCENT; c.drawCircle(x, y, 6.5f * d, line)
                    fill.color = Ui.BONE; c.drawCircle(x, y, 2.4f * d, fill)
                }
                else -> {
                    fill.color = Ui.VOID; c.drawCircle(x, y, 3.8f * d, fill)
                    line.strokeWidth = 1f * d; line.color = quiet; c.drawCircle(x, y, 3.8f * d, line)
                }
            }
        }
    }
}

/**
 * One sector in the Sectors list: its number on a diamond, "SECTOR 01" with what it adds in full underneath (it wraps rather than being cut),
 * the score it starts at and the medal held. [state]: AHEAD (not reached), REACHED, BEST (the deepest so far, in gold) or LOCKED (its world is
 * closed). [medal] is 0..3.
 */
class SectorRow(ctx: Context, number: String, what: String, from: Int, state: Int, medal: Int = 0) : LinearLayout(ctx) {
    companion object { const val AHEAD = 0; const val REACHED = 1; const val BEST = 2; const val LOCKED = 3 }

    init {
        val d = ctx.resources.displayMetrics.density
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding((12f * d).toInt(), (11f * d).toInt(), (14f * d).toInt(), (11f * d).toInt())
        background = Ui.glass(ctx, if (state == BEST) GlassDrawable.Border.GOLD else GlassDrawable.Border.DEFAULT)
        contentDescription = "Sector $number, from $from points, " + Medal.name(medal) + (if (state == BEST) ", your deepest" else if (state == LOCKED) ", locked" else if (state == AHEAD) ", not reached yet" else "")
        val dim = state == AHEAD || state == LOCKED
        val col = when (state) { BEST -> Ui.GOLD; REACHED -> Ui.TEXT; else -> Theme.alpha(Ui.TEXT, 0.88f) }
        addView(DiamondBadge(ctx, number, if (state == BEST) Ui.GOLD else if (dim) Theme.alpha(Ui.TEXT, 0.8f) else Ui.ACCENT, state == BEST || state == REACHED), LayoutParams((38f * d).toInt(), (38f * d).toInt()))
        val words = LinearLayout(ctx).apply { orientation = VERTICAL }
        words.addView(Ui.label(ctx, "Sector $number", col, 11.5f).also { it.gravity = Gravity.START; it.typeface = Ui.NUMBERS })
        words.addView(Ui.text(ctx, what, 12f, if (dim) Ui.DIM else Theme.alpha(Ui.TEXT, 0.78f), gravity = Gravity.START).also { it.setLineSpacing(0f, 1.12f); it.setPadding(0, (3f * d).toInt(), 0, 0) })
        addView(words, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).also { it.leftMargin = (12f * d).toInt(); it.rightMargin = (8f * d).toInt() })
        if (state == BEST) addView(PillTag(ctx, "Best", Ui.GOLD, sizeSp = 8.5f), LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.rightMargin = (8f * d).toInt() })
        addView(Ui.num(ctx, "$from+", 13f, if (dim) Ui.DIM else col, Gravity.END))
        if (state == LOCKED) addView(IconView(ctx, Icon.LOCK, Ui.FAINT), LayoutParams((16f * d).toInt(), (16f * d).toInt()).also { it.leftMargin = (8f * d).toInt() })
        else addView(MedalDot(ctx, medal, 16f), LayoutParams((16f * d).toInt(), (16f * d).toInt()).also { it.leftMargin = (8f * d).toInt() })
    }
}

/**
 * The live preview in the Locker. It runs the same cosmetic code the game draws with: the orb on a hairline orbit, with the chosen trail
 * (via [CosmeticFx.trail]) and glow (via [CosmeticFx.glow]) and the orb design (via [OrbStyles]) on it, so what you pick is exactly what flies.
 * [kind] is the Locker tab (ORB, TRAIL, GLOW or PALETTE), [style] the chosen item's design number, [argb] its colour. [centreFrac] is how far
 * down the view the orbit's centre sits, so the stage can fill the whole screen and show above the drawer. [setStyle] (1..6) is the loadout the item
 * belongs to: the stage then shows that whole loadout, its orb, trail and glow together over its own sky, exactly as it flies.
 */
class LockerStage(ctx: Context, private val kind: String, private val style: Int, private val argb: Int, private val centreFrac: Float = 0.5f, private val setStyle: Int = 0, private val kit: Int = 0) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val sprites = Sprites()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val planet = RimPlanet()
    private val n = 36
    private val hx = FloatArray(n)
    private val hy = FloatArray(n)
    private val xs = FloatArray(n)
    private val ys = FloatArray(n)
    private var head = 0
    private var count = 0
    private var last = 0L
    private var started = 0L

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        sprites.trailStyle = if (setStyle in 1..6) setStyle else if (kind == "TRAIL") style else 0
        sprites.glowStyle = if (setStyle in 1..6) setStyle else if (kind == "GLOW") style else 0
        sprites.orbStyle = if (setStyle in 1..6) 7 + setStyle else if (kind == "ORB") style else 0
        sprites.setTints(if (kind == "ORB" || kind == "PALETTE") argb else Ui.BONE, 0, 0)
    }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        setMeasuredDimension(resolveSize(suggestedMinimumWidth, wSpec), resolveSize(suggestedMinimumHeight, hSpec))
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val now = SystemClock.uptimeMillis()
        if (started == 0L) started = now
        val t = (now - started) * 0.001f
        val cx = w / 2f
        val cy = h * centreFrac
        val r = minOf(w * 0.32f, h * 0.36f)
        if (r <= 6f * d) return
        // a palette is a new sky: a soft wash of its colour behind the stage
        if (kind == "PALETTE") {
            fill.shader = RadialGradient(cx, cy, maxOf(w, h) * 0.6f, Theme.alpha(Theme.withAlpha(argb, 1f), 0.30f), Color.TRANSPARENT, Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, w, h, fill)
            fill.shader = null
        }
        val whole = setStyle in 1..6
        if (!whole && kit != 0 && kind == "ORB") {                    // an older coloured orb brings its colour to the sky
            fill.shader = RadialGradient(cx, cy, maxOf(w, h) * 0.6f, Theme.alpha(Theme.withAlpha(kit, 1f), 0.20f), Color.TRANSPARENT, Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, w, h, fill)
            fill.shader = null
        }
        if (whole) {                                                // a loadout brings its own sky
            fill.shader = RadialGradient(cx, cy, maxOf(w, h) * 0.6f, Theme.alpha(Theme.withAlpha(argb, 1f), 0.22f), Color.TRANSPARENT, Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, w, h, fill)
            fill.shader = null
        }
        // the planet the orb circles, rim-lit, and the orbit round it
        val pr = r * 0.62f
        fill.shader = RadialGradient(cx, cy, pr * 2.3f, Theme.alpha(Ui.ACCENT, 0.34f), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, pr * 2.3f, fill)
        planet.draw(c, cx, cy, pr, 2.2f * d, 1f)
        // light from the upper left, so the planet reads as a sphere and not a hole
        fill.shader = RadialGradient(cx - pr * 0.4f, cy - pr * 0.45f, pr * 1.3f, Theme.alpha(Ui.ACCENT, 0.30f), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, pr * 0.97f, fill)
        fill.shader = null
        line.strokeWidth = 1f * d
        line.color = Theme.alpha(Theme.INK, Theme.ORBIT_RING_ALPHA)
        c.drawCircle(cx, cy, r, line)
        val ang = t * 1.15f
        val ox = cx + r * Math.cos(ang.toDouble()).toFloat()
        val oy = cy + r * Math.sin(ang.toDouble()).toFloat()
        val heading = ang + 1.5707964f
        // keep the last positions, newest first, for the trail
        if (now - last >= 16L) {
            last = now
            head = (head + 1) % n
            hx[head] = ox
            hy[head] = oy
            count = minOf(count + 1, n)
        }
        for (k in 0 until count) {
            xs[k] = hx[(head - k + n) % n]
            ys[k] = hy[(head - k + n) % n]
        }
        val rad = (if (whole) 22f else if (kind == "ORB") 17f else 12f) * d
        if (whole) {
            CosmeticFx.trail(c, sprites, setStyle, xs, ys, minOf(count, Theme.RIBBON_SAMPLES), rad, 1f, false, t)
        } else if (kind == "TRAIL" && style in 1..6) {
            CosmeticFx.trail(c, sprites, style, xs, ys, count, rad, 1f, false, t)
        } else if (count > 1) {
            // the plain ribbon: an accent hairline fading from the head
            for (k in count - 1 downTo 1) {
                val q = 1f - k / count.toFloat()
                line.strokeWidth = (0.6f + 3.4f * q) * d
                line.color = Theme.alpha(if (kind == "ORB" && kit != 0) kit else if (kind == "ORB") Ui.TEXT else Ui.ACCENT, 0.7f * q * q)
                c.drawLine(xs[k], ys[k], xs[k - 1], ys[k - 1], line)
            }
        }
        if (whole) CosmeticFx.glow(c, sprites, setStyle, ox, oy, rad, 1f, false, true, heading, t)
        else if (kind == "GLOW" && style in 1..6) CosmeticFx.glow(c, sprites, style, ox, oy, rad, 1f, false, true, heading, t)
        if (whole) {
            OrbStyles.draw(c, 7 + setStyle, ox, oy, rad, argb, heading, t, 1f)
        } else if (kind == "ORB") {
            OrbStyles.draw(c, style, ox, oy, rad * 1.25f, argb, heading, t, 1f)
        } else {
            val body = if (kind == "ORB" || kind == "PALETTE") argb else Ui.BONE
            fill.shader = RadialGradient(ox - rad * 0.34f, oy - rad * 0.4f, rad * 1.5f, intArrayOf(Color.WHITE, body, Theme.mix(body, Ui.VOID, 0.75f)), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
            c.drawCircle(ox, oy, rad, fill)
            fill.shader = null
        }
        postInvalidateOnAnimation()
    }
}

/** One swatch of the Locker grid: a rounded square with the orb, trail or glow on it. Selected is a 2 dp cyan ring, Legacy a gold one, locked a faint lock. */
class OrbThumb(ctx: Context, private val color: Int, private val selected: Boolean, private val locked: Boolean, desc: String, private val style: Int = 0, private val legacy: Boolean = false, private val kind: String = "ORB", private val setStyle: Int = 0) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val box = RectF()
    private val sprites by lazy { Sprites() }
    private val sx = FloatArray(16)
    private val sy = FloatArray(16)

    init {
        contentDescription = desc
        isClickable = true
        isFocusable = true
    }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val w = resolveSize(suggestedMinimumWidth, wSpec)
        setMeasuredDimension(w, w) // a square
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w < 1f || h < 1f) return
        val rad = 14f * d
        fill.color = Theme.alpha(Theme.SLATE, 0.92f)
        box.set(0f, 0f, w, h)
        c.drawRoundRect(box, rad, rad, fill)
        line.strokeWidth = if (selected) 2f * d else 1f * d
        line.color = if (selected) Ui.ACCENT else if (legacy) Theme.HAIR_GOLD else Theme.HAIR_DEFAULT
        box.inset(line.strokeWidth / 2f, line.strokeWidth / 2f)
        c.drawRoundRect(box, rad, rad, line)
        val cx = w / 2f
        val cy = h / 2f
        val r = w * 0.2f
        val a = if (locked) 0.45f else 1f
        if (setStyle in 1..6) {
            // a loadout piece shows its whole loadout in miniature: trail, glow and orb, as they fly
            val rr = w * 0.085f
            val hx = cx + w * 0.16f
            val hy = cy - w * 0.12f
            for (k in 0 until 16) { sx[k] = hx - k * w * 0.024f; sy[k] = hy + k * w * 0.008f + k * k * w * 0.0011f }
            CosmeticFx.trail(c, sprites, setStyle, sx, sy, 16, rr, a, false, 0.6f)
            CosmeticFx.glow(c, sprites, setStyle, hx, hy, rr, a, false, true, 0.7f, 0.6f)
            OrbStyles.draw(c, 7 + setStyle, hx, hy, rr, color, 0.7f, 0.6f, a)
            if (locked) IconView.drawAt(c, Icon.LOCK, w - 14f * d, 14f * d, 14f * d, d, Ui.FAINT, line)
            if (legacy) IconView.drawAt(c, Icon.CROWN, 14f * d, 14f * d, 14f * d, d, Ui.GOLD, line)
            return
        }
        if (kind == "TRAIL" || kind == "GLOW") {
            // a small swatch of the effect: a tapered stroke for a trail, a soft halo for a glow
            val col = if (color != 0) color else Ui.ACCENT
            if (kind == "TRAIL") {
                for (i in 0 until 8) {
                    val q = 1f - i / 8f
                    line.strokeWidth = (1f + 4f * q) * d
                    line.color = Theme.alpha(col, 0.8f * q * a)
                    c.drawLine(cx - 17f * d + i * 3.3f * d, cy + 5f * d - i * 1.2f * d, cx - 17f * d + (i + 1) * 3.3f * d, cy + 5f * d - (i + 1) * 1.2f * d, line)
                }
                fill.color = Theme.alpha(Ui.BONE, a)
                c.drawCircle(cx + 12f * d, cy - 3f * d, 4.5f * d, fill)
            } else {
                for (i in 3 downTo 1) { fill.color = Theme.alpha(col, a * 0.10f * (4 - i)); c.drawCircle(cx, cy, r + i * 4f * d, fill) }
                fill.color = Theme.alpha(Ui.BONE, a)
                c.drawCircle(cx, cy, 5f * d, fill)
            }
            if (locked) IconView.drawAt(c, Icon.LOCK, w - 14f * d, 14f * d, 14f * d, d, Ui.FAINT, line)
            return
        }
        if (style != 0 || kind == "ORB") {
            c.save(); c.translate(cx, cy)
            OrbStyles.draw(c, style, 0f, 0f, r * 0.95f, color, -0.5f, 0.6f, a)
            c.restore()
        } else {
            val col = if (locked) Theme.alpha(color, 0.45f) else color
            fill.shader = RadialGradient(cx - r * 0.35f, cy - r * 0.4f, r * 1.5f, intArrayOf(Color.WHITE, col, Theme.mix(col, Ui.VOID, 0.75f)), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
            c.drawCircle(cx, cy, r, fill)
            fill.shader = null
        }
        if (locked) IconView.drawAt(c, Icon.LOCK, w - 14f * d, 14f * d, 14f * d, d, Ui.FAINT, line)
        if (legacy) IconView.drawAt(c, Icon.CROWN, 14f * d, 14f * d, 14f * d, d, Ui.GOLD, line)
    }
}
