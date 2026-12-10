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
import android.view.View
import app.arcskip.design.GlassDrawable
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
 * One sector in the Sectors list: its number in a ring, its name and what it adds, the score it starts at, the medal held and a marker.
 * [state]: AHEAD (not reached), REACHED, BEST (the deepest so far, in gold) or LOCKED (its world is closed). [medal] is 0..3.
 */
class SectorRow(ctx: Context, private val number: String, private val what: String, private val from: Int, private val state: Int, private val medal: Int = 0) : View(ctx) {
    companion object { const val AHEAD = 0; const val REACHED = 1; const val BEST = 2; const val LOCKED = 3 }

    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val head = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Ui.SEMI }
    private val num = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Ui.NUMBERS; fontFeatureSettings = "tnum" }
    private val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Ui.REGULAR }
    private val glass = Ui.glass(ctx)

    init {
        contentDescription = "Sector $number, from $from points, " + Medal.name(medal) + (if (state == BEST) ", your deepest" else if (state == LOCKED) ", locked" else if (state == AHEAD) ", not reached yet" else "")
    }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        setMeasuredDimension(resolveSize(suggestedMinimumWidth, wSpec), (58f * d).toInt())
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val dim = state == AHEAD || state == LOCKED
        val col = when (state) { BEST -> Ui.GOLD; REACHED -> Ui.TEXT; else -> Theme.alpha(Ui.DIM, 0.8f) }
        glass.border = if (state == BEST) GlassDrawable.Border.GOLD else GlassDrawable.Border.DEFAULT
        glass.setBounds(0, 0, width, height)
        glass.draw(c)
        // the number in its ring
        val cx = 34f * d
        val cy = h / 2f
        line.strokeWidth = 1f * d
        line.color = if (state == BEST) Theme.HAIR_GOLD else Theme.alpha(Theme.INK, if (dim) 0.18f else 0.34f)
        c.drawCircle(cx, cy, 15f * d, line)
        num.textAlign = Paint.Align.CENTER
        num.textSize = 13f * d
        num.color = col
        c.drawText(number, cx, cy - (num.descent() + num.ascent()) / 2f, num)
        // name and what it adds
        head.textAlign = Paint.Align.LEFT
        head.textSize = 14f * d
        head.letterSpacing = 0.08f
        head.color = col
        c.drawText("SECTOR $number", 62f * d, cy - 3f * d, head)
        body.textSize = 11.5f * d
        body.color = if (dim) Theme.alpha(Ui.DIM, 0.75f) else Ui.DIM
        val maxW = w - 62f * d - 172f * d
        var t = what
        while (t.length > 3 && body.measureText(t) > maxW) t = t.dropLast(2)
        if (t.length < what.length) t = t.trimEnd() + "…"
        c.drawText(t, 62f * d, cy + 14f * d, body)
        // the score it starts at
        num.textAlign = Paint.Align.RIGHT
        num.textSize = 14f * d
        num.color = col
        c.drawText("$from+", w - 92f * d, cy - (num.descent() + num.ascent()) / 2f, num)
        // the medal, then the marker
        if (state != LOCKED) Medal.draw(c, w - 72f * d, cy, 8f * d, medal, fill, line)
        when (state) {
            BEST -> {
                num.textAlign = Paint.Align.CENTER
                num.textSize = 9.5f * d
                num.letterSpacing = 0.12f
                num.color = Ui.GOLD
                val bw = num.measureText("BEST") + 14f * d
                val bx = w - 14f * d - bw
                val box = RectF(bx, cy - 10f * d, bx + bw, cy + 10f * d)
                fill.color = Theme.alpha(Ui.GOLD, 0.10f)
                c.drawRoundRect(box, 10f * d, 10f * d, fill)
                line.strokeWidth = 1f * d
                line.color = Theme.HAIR_GOLD
                box.inset(0.5f * d, 0.5f * d)
                c.drawRoundRect(box, 10f * d, 10f * d, line)
                c.drawText("BEST", bx + bw / 2f, cy - (num.descent() + num.ascent()) / 2f, num)
                num.letterSpacing = 0f
            }
            REACHED, LOCKED -> IconView.drawAt(c, if (state == LOCKED) Icon.LOCK else Icon.CHECK, w - 26f * d, cy, 18f * d, d, if (state == LOCKED) Ui.FAINT else Ui.ACCENT, line)
        }
    }
}

/**
 * The live preview in the Locker. It runs the same cosmetic code the game draws with: the orb on a hairline orbit, with the chosen trail
 * (via [CosmeticFx.trail]) and glow (via [CosmeticFx.glow]) and the orb design (via [OrbStyles]) on it, so what you pick is exactly what flies.
 * [kind] is the Locker tab (ORB, TRAIL, GLOW or PALETTE), [style] the chosen item's design number, [argb] its colour. [centreFrac] is how far
 * down the view the orbit's centre sits, so the stage can fill the whole screen and show above the drawer.
 */
class LockerStage(ctx: Context, private val kind: String, private val style: Int, private val argb: Int, private val centreFrac: Float = 0.5f) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val sprites = Sprites()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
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
        sprites.trailStyle = if (kind == "TRAIL") style else 0
        sprites.glowStyle = if (kind == "GLOW") style else 0
        sprites.orbStyle = if (kind == "ORB") style else 0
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
        val r = minOf(w * 0.30f, h * 0.30f)
        if (r <= 6f * d) return
        // a palette is a new sky: a soft wash of its colour behind the stage
        if (kind == "PALETTE") {
            fill.shader = RadialGradient(cx, cy, maxOf(w, h) * 0.6f, Theme.alpha(Theme.withAlpha(argb, 1f), 0.30f), Color.TRANSPARENT, Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, w, h, fill)
            fill.shader = null
        }
        // the orbit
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
        val rad = 12f * d
        if (kind == "TRAIL" && style in 1..6) {
            CosmeticFx.trail(c, sprites, style, xs, ys, count, rad, 1f, false, t)
        } else if (count > 1) {
            // the plain ribbon: an accent hairline fading from the head
            for (k in count - 1 downTo 1) {
                val q = 1f - k / count.toFloat()
                line.strokeWidth = (0.6f + 3.4f * q) * d
                line.color = Theme.alpha(if (kind == "ORB") Ui.TEXT else Ui.ACCENT, 0.7f * q * q)
                c.drawLine(xs[k], ys[k], xs[k - 1], ys[k - 1], line)
            }
        }
        if (kind == "GLOW" && style in 1..6) CosmeticFx.glow(c, sprites, style, ox, oy, rad, 1f, false, true, heading, t)
        if (kind == "ORB" && style != 0) {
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

/** One cell of the Locker grid: a glass card with the orb, trail or glow on it. Selected is the cyan hairline, Legacy the gold one, locked a faint lock. */
class OrbThumb(ctx: Context, private val color: Int, private val selected: Boolean, private val locked: Boolean, desc: String, private val style: Int = 0, private val legacy: Boolean = false, private val kind: String = "ORB") : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val glass = Ui.glass(ctx)

    init {
        contentDescription = desc
        isClickable = true
        isFocusable = true
    }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        setMeasuredDimension(resolveSize(suggestedMinimumWidth, wSpec), (72f * d).toInt())
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        glass.border = if (selected) GlassDrawable.Border.ACTIVE else if (legacy) GlassDrawable.Border.GOLD else GlassDrawable.Border.DEFAULT
        glass.setBounds(0, 0, width, height)
        glass.draw(c)
        val cx = w / 2f
        val cy = h / 2f
        val r = 13f * d
        val a = if (locked) 0.45f else 1f
        if (kind == "TRAIL" || kind == "GLOW") {
            // a small swatch of the effect: a tapered stroke for a trail, a soft halo for a glow
            val col = if (color != 0) color else Ui.ACCENT
            if (kind == "TRAIL") {
                for (i in 0 until 8) {
                    val q = 1f - i / 8f
                    line.strokeWidth = (1f + 4f * q) * d
                    line.color = Theme.alpha(col, 0.8f * q * a)
                    c.drawLine(cx - 18f * d + i * 3.5f * d, cy + 5f * d - i * 1.2f * d, cx - 18f * d + (i + 1) * 3.5f * d, cy + 5f * d - (i + 1) * 1.2f * d, line)
                }
                fill.color = Theme.alpha(Ui.BONE, a)
                c.drawCircle(cx + 14f * d, cy - 3f * d, 4.5f * d, fill)
            } else {
                for (i in 3 downTo 1) { fill.color = Theme.alpha(col, a * 0.10f * (4 - i)); c.drawCircle(cx, cy, r + i * 4f * d, fill) }
                fill.color = Theme.alpha(Ui.BONE, a)
                c.drawCircle(cx, cy, 5f * d, fill)
            }
            if (locked) IconView.drawAt(c, Icon.LOCK, w - 14f * d, 14f * d, 14f * d, d, Ui.FAINT, line)
            return
        }
        if (style != 0) {
            c.save(); c.translate(cx, cy)
            OrbStyles.draw(c, style, 0f, 0f, r * 0.85f, color, -0.5f, 0.6f, a)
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

/** The Founder's Pack banner in the Shop: a gold-foil glass card with a hairline gold border, three orbs, a crown and the name. */
class FoilBanner(ctx: Context, private val title: String, private val caption: String, private val tag: String) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val head = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Ui.SEMI }
    private val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Ui.NUMBERS; letterSpacing = 0.14f }
    private val glass = Ui.glass(ctx, GlassDrawable.Border.GOLD)
    private val box = RectF()

    init { contentDescription = "$title. $caption" }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        setMeasuredDimension(resolveSize(suggestedMinimumWidth, wSpec), (150f * d).toInt())
    }

    private fun orb(c: Canvas, x: Float, y: Float, r: Float, col: Int) {
        fill.color = Theme.alpha(col, 0.20f)
        c.drawCircle(x, y, r * 1.5f, fill)
        fill.shader = RadialGradient(x - r * 0.35f, y - r * 0.4f, r * 1.5f, intArrayOf(Color.WHITE, col, Theme.mix(col, Ui.VOID, 0.75f)), floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(x, y, r, fill)
        fill.shader = null
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        glass.setBounds(0, 0, width, height)
        glass.draw(c)
        // the foil: a gold wash from the top left, fading to the void
        fill.shader = LinearGradient(0f, 0f, w, h, intArrayOf(Theme.alpha(Ui.GOLD, 0.20f), Theme.alpha(Ui.GOLD, 0.04f), Color.TRANSPARENT), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        box.set(1f * d, 1f * d, w - 1f * d, h - 1f * d)
        c.drawRoundRect(box, Theme.CARD_RADIUS_DP * d, Theme.CARD_RADIUS_DP * d, fill)
        fill.shader = null
        orb(c, w - 78f * d, h * 0.38f, 17f * d, Ui.GOLD)
        orb(c, w - 40f * d, h * 0.30f, 11f * d, Ui.ACCENT)
        orb(c, w - 54f * d, h * 0.66f, 8f * d, Theme.HAZARD_INDIGO)
        IconView.drawAt(c, Icon.CROWN, 28f * d, 30f * d, 20f * d, d, Ui.GOLD, line)
        body.textSize = 10f * d
        body.color = Ui.GOLD
        c.drawText(tag.uppercase(), 46f * d, 30f * d - (body.descent() + body.ascent()) / 2f, body)
        head.textSize = 26f * d
        head.letterSpacing = 0.04f
        head.color = Ui.TEXT
        c.drawText(title, 20f * d, h - 54f * d, head)
        body.textSize = 10.5f * d
        body.color = Ui.DIM
        val cap = caption.uppercase()
        val room = w - 40f * d
        val need = body.measureText(cap)
        if (need > room && room > 0f) body.textSize = body.textSize * room / need // a long caption shrinks to fit rather than running off the card
        c.drawText(cap, 20f * d, h - 24f * d, body)
    }
}
