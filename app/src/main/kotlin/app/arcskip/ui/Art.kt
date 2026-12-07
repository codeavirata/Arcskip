package app.arcskip.ui

import android.animation.ValueAnimator
import android.content.Context
import app.arcskip.engine.render.OrbStyles
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View

/** The ArcSkip name as a heavy italic wordmark: ARC in white, SKIP in yellow, a hard red shadow behind both. */
class Wordmark(ctx: Context) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-black", Typeface.BOLD_ITALIC)
        textSkewX = -0.18f
        letterSpacing = 0.02f
    }

    init { contentDescription = "ArcSkip" }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        setMeasuredDimension(resolveSize(suggestedMinimumWidth, wSpec), resolveSize(suggestedMinimumHeight, hSpec))
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        p.textSize = 100f
        val arc = "ARC"
        val skip = "SKIP"
        val full = p.measureText(arc + skip)
        val size = minOf(100f * (w * 0.92f) / full, h * 0.86f)
        p.textSize = size
        val wa = p.measureText(arc)
        val total = p.measureText(arc + skip)
        val x = (w - total) / 2f
        val y = h / 2f - (p.descent() + p.ascent()) / 2f - 3f * d
        val off = maxOf(2f * d, size * 0.06f)
        p.color = Ui.RED
        c.drawText(arc + skip, x + off, y + off, p)
        p.color = Ui.TEXT
        c.drawText(arc, x, y, p)
        p.color = Ui.GOLD
        c.drawText(skip, x + wa, y, p)
    }
}

/**
 * The picture in the middle of Home: a black planet lit by a yellow rim, a cyan ring, a dashed orbit and the orb on it, trailing a yellow
 * streak. It fills whatever room the screen has left and draws itself inside it, so a short or large-text screen only makes it smaller.
 */
class HomeArt(ctx: Context) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val arc = RectF()
    private val oval = RectF()
    private var angle = -62f
    private var anim: ValueAnimator? = null

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        setMeasuredDimension(resolveSize(suggestedMinimumWidth, wSpec), resolveSize(suggestedMinimumHeight, hSpec))
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        anim = ValueAnimator.ofFloat(0f, 360f).apply {
            duration = 16000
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
        val r = minOf(w, h) / 2f / 1.42f
        // the planet: black, with a faint lit side
        fill.shader = RadialGradient(cx - r * 0.4f, cy - r * 0.44f, r * 1.6f, intArrayOf(Color.rgb(44, 44, 44), Color.rgb(5, 5, 5), Color.BLACK), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r, fill)
        fill.shader = null
        // the yellow rim light on its upper left edge, as stacked arcs that fade inwards
        for (i in 0 until 7) {
            val sw = (2f + i * 2.6f) * d
            line.strokeWidth = sw
            line.color = Color.argb(maxOf(24, 235 - i * 34), 255, 208, 0)
            val rr = r - sw / 2f
            arc.set(cx - rr, cy - rr, cx + rr, cy + rr)
            c.drawArc(arc, 168f, 104f, false, line)
        }
        line.strokeWidth = 1.4f * d
        line.color = Color.argb(200, 255, 255, 255)
        arc.set(cx - r + d, cy - r + d, cx + r - d, cy + r - d)
        c.drawArc(arc, 190f, 60f, false, line)
        // the ring
        c.save()
        c.rotate(-18f, cx, cy + r * 0.04f)
        val rx = minOf(r * 1.78f, w / 2f - 4f * d)
        val ry = r * 0.38f
        oval.set(cx - rx, cy + r * 0.04f - ry, cx + rx, cy + r * 0.04f + ry)
        line.strokeWidth = 1.6f * d
        line.color = Ui.CYAN
        c.drawOval(oval, line)
        c.restore()
        // the dashed orbit
        val orR = r * 1.3f
        line.strokeWidth = 1f * d
        line.color = Color.argb(110, 255, 255, 255)
        line.pathEffect = android.graphics.DashPathEffect(floatArrayOf(2f * d, 6f * d), 0f)
        c.drawCircle(cx, cy, orR, line)
        line.pathEffect = null
        // the trail and the orb
        arc.set(cx - orR, cy - orR, cx + orR, cy + orR)
        line.strokeWidth = 3.2f * d
        line.color = Ui.GOLD
        c.drawArc(arc, angle - 88f, 88f, false, line)
        val ox = cx + orR * Math.cos(Math.toRadians(angle.toDouble())).toFloat()
        val oy = cy + orR * Math.sin(Math.toRadians(angle.toDouble())).toFloat()
        fill.color = Color.argb(60, 255, 208, 0)
        c.drawCircle(ox, oy, 11f * d, fill)
        fill.color = Color.argb(110, 255, 208, 0)
        c.drawCircle(ox, oy, 7.5f * d, fill)
        fill.color = Color.WHITE
        c.drawCircle(ox, oy, 4.6f * d, fill)
    }
}

/** A leaning tag with text in it: BEST, NEW RECORD, a sector number. [shade] draws a hard offset shadow behind it when it is not 0. */
class SlantTag(ctx: Context, private val text: String, private val face: Int, private val ink: Int, private val shade: Int = 0, private val sizeSp: Float = 16f) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD_ITALIC)
        letterSpacing = 0.14f
    }
    private val shape = Path()

    init { contentDescription = text }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        p.textSize = sizeSp * d
        val w = (p.measureText(text) + 40f * d + (if (shade != 0) 4f * d else 0f)).toInt()
        val h = (sizeSp * 1.9f * d + (if (shade != 0) 4f * d else 0f)).toInt()
        setMeasuredDimension(w, h)
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val off = if (shade != 0) 4f * d else 0f
        val cut = minOf(10f * d, h * 0.3f)
        if (shade != 0) {
            Slant.path(shape, off, off, w, h, cut)
            fill.color = shade
            c.drawPath(shape, fill)
        }
        Slant.path(shape, 0f, 0f, w - off, h - off, cut)
        fill.color = face
        c.drawPath(shape, fill)
        p.textSize = sizeSp * d
        p.color = ink
        val tw = p.measureText(text)
        c.drawText(text, (w - off - tw) / 2f + cut * 0.1f, (h - off) / 2f - (p.descent() + p.ascent()) / 2f, p)
    }
}

/** The rank plate on the result screen: a big yellow leaning plate with the letter, a red shadow behind. */
class RankPlate(ctx: Context, private val letter: String) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD_ITALIC); textAlign = Paint.Align.CENTER }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif-medium", Typeface.BOLD); textAlign = Paint.Align.CENTER; letterSpacing = 0.3f }
    private val shape = Path()

    init { contentDescription = "Rank $letter" }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        setMeasuredDimension((112f * d).toInt(), (140f * d).toInt())
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val off = 6f * d
        Slant.path(shape, off, off, w, h, 14f * d)
        fill.color = Ui.RED
        c.drawPath(shape, fill)
        Slant.path(shape, 0f, 0f, w - off, h - off, 14f * d)
        fill.color = Ui.GOLD
        c.drawPath(shape, fill)
        small.color = Ui.BLACK
        small.textSize = 11f * d
        c.drawText("RANK", (w - off) / 2f, 26f * d, small)
        big.color = Ui.BLACK
        big.textSize = 104f * d
        c.drawText(letter, (w - off) / 2f + 4f * d, h - off - 18f * d, big)
    }
}

/** A hexagon with a small caption over a big number: the sector badge on the result card and the world badges. [color] tints the edge and the text. */
class HexBadge(ctx: Context, private val caption: String, private val value: String, private val color: Int, private val wDp: Float = 54f, private val hDp: Float = 60f) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.MITER }
    private val cap = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif-medium", Typeface.BOLD); textAlign = Paint.Align.CENTER; letterSpacing = 0.12f }
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD_ITALIC); textAlign = Paint.Align.CENTER }
    private val shape = Path()

    init { contentDescription = "$caption $value" }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        setMeasuredDimension((wDp * d).toInt(), (hDp * d).toInt())
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val m = 1.5f * d
        shape.reset()
        shape.moveTo(w / 2f, m); shape.lineTo(w - m, h * 0.25f); shape.lineTo(w - m, h * 0.75f)
        shape.lineTo(w / 2f, h - m); shape.lineTo(m, h * 0.75f); shape.lineTo(m, h * 0.25f); shape.close()
        fill.color = Color.rgb(13, 13, 13)
        c.drawPath(shape, fill)
        edge.color = color
        edge.strokeWidth = 2f * d
        c.drawPath(shape, edge)
        cap.color = color
        cap.textSize = 8.5f * d
        c.drawText(caption.uppercase(), w / 2f, h * 0.36f, cap)
        big.color = color
        big.textSize = 20f * d
        c.drawText(value, w / 2f, h * 0.7f, big)
    }
}

/** A medal dot: 0 empty ring, 1 bronze, 2 silver, 3 gold. Used in the sector rows and in the summary line. */
object Medal {
    fun color(m: Int): Int = when (m) { 3 -> Ui.GOLD; 2 -> Ui.SILVER; 1 -> Ui.BRONZE; else -> Color.rgb(80, 80, 80) }
    fun name(m: Int): String = when (m) { 3 -> "gold"; 2 -> "silver"; 1 -> "bronze"; else -> "no medal" }

    fun draw(c: Canvas, cx: Float, cy: Float, r: Float, m: Int, fill: Paint, line: Paint) {
        if (m <= 0) {
            line.shader = null
            line.color = color(0)
            line.strokeWidth = r * 0.22f
            c.drawCircle(cx, cy, r * 0.8f, line)
            return
        }
        fill.shader = null
        fill.color = color(m)
        c.drawCircle(cx, cy, r, fill)
        fill.color = Color.argb(90, 255, 255, 255)
        c.drawCircle(cx - r * 0.25f, cy - r * 0.3f, r * 0.4f, fill)
    }
}

/**
 * The 10-node track of one world: finished sectors are solid yellow nodes joined by a yellow line, the sector you are in is a ringed node,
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
        val x0 = 12f * d
        val step = (w - 2f * x0) / (n - 1)
        val y = height / 2f
        val dash = android.graphics.DashPathEffect(floatArrayOf(2f * d, 4f * d), 0f)
        val grey = Color.rgb(90, 90, 90)
        for (i in 0 until n - 1) {
            val xa = x0 + i * step
            val xb = xa + step
            when {
                i < current -> { line.pathEffect = null; line.color = Ui.GOLD; line.strokeWidth = 2.5f * d; c.drawLine(xa, y, xb, y, line) }
                i == current -> {
                    val xm = xa + step * frac.coerceIn(0f, 1f)
                    line.pathEffect = null; line.color = Ui.GOLD; line.strokeWidth = 2.5f * d; c.drawLine(xa, y, xm, y, line)
                    line.pathEffect = dash; line.color = grey; line.strokeWidth = 2f * d; c.drawLine(xm, y, xb, y, line)
                }
                else -> { line.pathEffect = dash; line.color = Color.rgb(58, 58, 58); line.strokeWidth = 2f * d; c.drawLine(xa, y, xb, y, line) }
            }
        }
        line.pathEffect = null
        for (i in 0 until n) {
            val x = x0 + i * step
            when {
                i < current -> { fill.color = Ui.GOLD; c.drawCircle(x, y, 5.5f * d, fill) }
                i == current -> {
                    fill.color = Color.argb(60, 255, 208, 0); c.drawCircle(x, y, 11f * d, fill)
                    fill.color = Color.BLACK; c.drawCircle(x, y, 7.5f * d, fill)
                    line.color = Ui.GOLD; line.strokeWidth = 2.2f * d; c.drawCircle(x, y, 7.5f * d, line)
                    fill.color = Ui.TEXT; c.drawCircle(x, y, 3f * d, fill)
                }
                else -> {
                    fill.color = Color.BLACK; c.drawCircle(x, y, 5f * d, fill)
                    line.color = grey; line.strokeWidth = 1.8f * d; c.drawCircle(x, y, 5f * d, line)
                }
            }
        }
    }
}

/**
 * One sector in the Sectors list: a diamond with its number, its name and what it adds, the score it starts at, the medal held and a marker.
 * [state]: AHEAD (not reached), REACHED, BEST (the deepest so far) or LOCKED (its world is closed). [medal] is 0..3.
 */
class SectorRow(ctx: Context, private val number: String, private val what: String, private val from: Int, private val state: Int, private val medal: Int = 0) : View(ctx) {
    companion object { const val AHEAD = 0; const val REACHED = 1; const val BEST = 2; const val LOCKED = 3 }

    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.MITER }
    private val disp = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD_ITALIC) }
    private val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif", Typeface.NORMAL) }
    private val tmpPath = Path()
    private val tmpRect = RectF()

    init {
        contentDescription = "Sector $number, from $from points, " + Medal.name(medal) + (if (state == BEST) ", your deepest" else if (state == LOCKED) ", locked" else if (state == AHEAD) ", not reached yet" else "")
    }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        setMeasuredDimension(resolveSize(suggestedMinimumWidth, wSpec), (54f * d).toInt())
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val dim = state == AHEAD || state == LOCKED
        val col = when (state) { BEST -> Ui.GOLD; REACHED -> Ui.TEXT; else -> Color.rgb(96, 96, 96) }
        val soft = if (dim) Color.rgb(140, 140, 140) else Color.rgb(208, 208, 208)
        fill.color = if (state == BEST) Color.rgb(26, 21, 0) else Color.rgb(11, 11, 11)
        c.drawRect(0f, 0f, w, h, fill)
        fill.color = col
        c.drawRect(0f, 0f, 5f * d, h, fill)
        // the diamond
        val cx = 38f * d
        val cy = h / 2f
        val hs = 15f * d
        c.save()
        c.rotate(45f, cx, cy)
        if (state == BEST) { fill.color = Ui.GOLD; c.drawRect(cx - hs, cy - hs, cx + hs, cy + hs, fill) }
        line.strokeWidth = 2f * d
        line.color = col
        c.drawRect(cx - hs, cy - hs, cx + hs, cy + hs, line)
        c.restore()
        disp.textAlign = Paint.Align.CENTER
        disp.textSize = 19f * d
        disp.color = if (state == BEST) Ui.BLACK else col
        c.drawText(number, cx, cy - (disp.descent() + disp.ascent()) / 2f, disp)
        // name and what it adds
        disp.textAlign = Paint.Align.LEFT
        disp.textSize = 21f * d
        disp.color = if (dim) Color.rgb(140, 140, 140) else col
        c.drawText("SECTOR $number", 66f * d, cy - 3f * d, disp)
        body.textSize = 12f * d
        body.color = soft
        val maxW = w - 66f * d - 150f * d
        var t = what
        while (t.length > 3 && body.measureText(t) > maxW) t = t.dropLast(2)
        if (t.length < what.length) t = t.trimEnd() + "…"
        c.drawText(t, 66f * d, cy + 15f * d, body)
        // the score it starts at
        disp.textAlign = Paint.Align.RIGHT
        disp.textSize = 22f * d
        disp.color = if (dim) Color.rgb(140, 140, 140) else col
        c.drawText("$from+", w - 84f * d, cy + 7f * d, disp)
        // the medal, then the marker
        if (state != LOCKED) Medal.draw(c, w - 66f * d, cy, 8f * d, medal, fill, line)
        when (state) {
            BEST -> {
                fill.color = Ui.RED
                c.drawRect(w - 48f * d, cy - 11f * d, w - 8f * d, cy + 11f * d, fill)
                body.textAlign = Paint.Align.CENTER
                body.textSize = 11f * d
                body.typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                body.color = Color.WHITE
                c.drawText("BEST", w - 28f * d, cy - (body.descent() + body.ascent()) / 2f, body)
                body.typeface = Typeface.create("sans-serif", Typeface.NORMAL)
                body.textAlign = Paint.Align.LEFT
            }
            REACHED, LOCKED -> {
                c.save()
                c.translate(w - 34f * d, cy - 10f * d)
                c.scale(20f * d / 24f, 20f * d / 24f)
                IconView.draw(c, if (state == LOCKED) Icon.LOCK else Icon.CHECK, if (state == LOCKED) Color.rgb(110, 110, 110) else Ui.TEXT, line, tmpPath, tmpRect)
                c.restore()
            }
        }
    }
}

/** The big orb on the Orbs screen: a spotlight from above, a ring, and the orb in the chosen colour. */
class OrbPreview(ctx: Context, private val color: Int, private val style: Int = 0) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val shape = Path()
    private val oval = RectF()

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        setMeasuredDimension(resolveSize(suggestedMinimumWidth, wSpec), resolveSize(suggestedMinimumHeight, hSpec))
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f
        val cy = h * 0.5f
        val r = minOf(w * 0.5f, h) * 0.34f
        // the spotlight
        shape.reset()
        shape.moveTo(cx - w * 0.07f, 0f); shape.lineTo(cx + w * 0.07f, 0f); shape.lineTo(cx + w * 0.34f, h); shape.lineTo(cx - w * 0.34f, h); shape.close()
        fill.shader = LinearGradient(0f, 0f, 0f, h, Color.argb(46, 255, 255, 255), Color.argb(0, 255, 255, 255), Shader.TileMode.CLAMP)
        c.drawPath(shape, fill)
        fill.shader = null
        // the ring
        c.save()
        c.rotate(-14f, cx, cy)
        oval.set(cx - r * 1.65f, cy - r * 0.36f, cx + r * 1.65f, cy + r * 0.36f)
        line.strokeWidth = 1.6f * d
        line.color = Color.argb(130, 255, 255, 255)
        c.drawOval(oval, line)
        c.restore()
        // the glow and the orb
        for (i in 4 downTo 1) {
            fill.color = Color.argb(22 + (4 - i) * 6, Color.red(color), Color.green(color), Color.blue(color))
            c.drawCircle(cx, cy, r + i * 9f * d, fill)
        }
        if (style != 0) {
            // the premium design, animated, at the same size and place as the plain ball so every orb is judged the same way
            val tt = (android.os.SystemClock.uptimeMillis() % 100000L) * 0.001f
            c.save()
            c.translate(cx, cy)
            c.scale(1.2f, 1.2f)
            OrbStyles.draw(c, style, 0f, 0f, r, color, -0.35f, tt, 1f)
            c.restore()
            postInvalidateOnAnimation()
            return
        }
        fill.shader = RadialGradient(cx - r * 0.34f, cy - r * 0.4f, r * 1.5f, intArrayOf(Color.WHITE, color, Color.rgb(Color.red(color) / 4, Color.green(color) / 4, Color.blue(color) / 4)), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r, fill)
        fill.shader = null
    }
}

/** A small orb on a leaning plate: one choice in the row under the big preview. */
class OrbThumb(ctx: Context, private val color: Int, private val selected: Boolean, private val locked: Boolean, desc: String, private val style: Int = 0) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val shape = Path()
    private val tmpPath = Path()
    private val tmpRect = RectF()
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    init {
        contentDescription = desc
        isClickable = true
        isFocusable = true
    }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        setMeasuredDimension((60f * d).toInt(), (64f * d).toInt())
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val m = 2f * d
        Slant.path(shape, m, m, w - m, h - m, 10f * d)
        fill.color = if (selected) Ui.GOLD else Color.rgb(30, 30, 30)
        c.drawPath(shape, fill)
        Slant.path(shape, m + 3f * d, m + 3f * d, w - m - 3f * d, h - m - 3f * d, 9f * d)
        fill.color = Color.BLACK
        c.drawPath(shape, fill)
        val cx = w / 2f
        val cy = h / 2f
        val r = 14f * d
        if (style != 0) {
            c.save(); c.translate(cx, cy)
            OrbStyles.draw(c, style, 0f, 0f, r * 0.8f, color, -0.5f, 0.6f, if (locked) 0.45f else 1f)
            c.restore()
            return
        }
        val col = if (locked) Color.argb(110, Color.red(color), Color.green(color), Color.blue(color)) else color
        fill.shader = RadialGradient(cx - r * 0.35f, cy - r * 0.4f, r * 1.5f, intArrayOf(Color.WHITE, col, Color.rgb(Color.red(col) / 4, Color.green(col) / 4, Color.blue(col) / 4)), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r, fill)
        fill.shader = null
    }
}

/** The Founder's Pack poster in the Shop: a yellow slab with a red stripe, three orbs on it, and the name in big letters. */
class Poster(ctx: Context, private val title1: String, private val title2: String, private val caption: String, private val tag: String) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val disp = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD_ITALIC) }
    private val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
    private val shape = Path()

    init { contentDescription = "$title1 $title2" }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        setMeasuredDimension(resolveSize(suggestedMinimumWidth, wSpec), (200f * d).toInt())
    }

    private fun orb(c: Canvas, x: Float, y: Float, r: Float, col: Int) {
        fill.color = Color.argb(70, Color.red(col), Color.green(col), Color.blue(col))
        c.drawCircle(x, y, r * 1.35f, fill)
        fill.shader = RadialGradient(x - r * 0.35f, y - r * 0.4f, r * 1.5f, intArrayOf(Color.WHITE, col, Color.rgb(Color.red(col) / 4, Color.green(col) / 4, Color.blue(col) / 4)), floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(x, y, r, fill)
        fill.shader = null
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        fill.color = Ui.INK
        c.drawRect(0f, 0f, w, h, fill)
        c.save()
        c.clipRect(0f, 0f, w, h)
        val lean = 0.25f * h
        shape.reset()
        shape.moveTo(-10f * d + lean, 0f); shape.lineTo(w * 0.62f + lean, 0f); shape.lineTo(w * 0.62f, h); shape.lineTo(-10f * d, h); shape.close()
        fill.color = Ui.GOLD
        c.drawPath(shape, fill)
        shape.reset()
        shape.moveTo(w * 0.62f + lean, 0f); shape.lineTo(w * 0.62f + lean + 26f * d, 0f); shape.lineTo(w * 0.62f + 26f * d, h); shape.lineTo(w * 0.62f, h); shape.close()
        fill.color = Ui.RED
        c.drawPath(shape, fill)
        orb(c, w * 0.17f, h * 0.25f, 28f * d, Color.rgb(255, 210, 77))
        orb(c, w * 0.40f, h * 0.30f, 20f * d, Color.rgb(255, 138, 61))
        orb(c, w * 0.29f, h * 0.14f, 11f * d, Color.rgb(108, 123, 255))
        c.restore()
        // the tag
        disp.textSize = 14f * d
        disp.letterSpacing = 0.18f
        val tw = disp.measureText(tag)
        fill.color = Color.BLACK
        c.drawRect(w - tw - 28f * d, 12f * d, w - 12f * d, 12f * d + 24f * d, fill)
        disp.color = Ui.GOLD
        c.drawText(tag, w - tw - 20f * d, 12f * d + 18f * d, disp)
        // the title
        disp.letterSpacing = 0.01f
        disp.textSize = 44f * d
        disp.color = Color.WHITE
        c.drawText(title1, 16f * d, h - 66f * d, disp)
        c.drawText(title2, 16f * d, h - 24f * d, disp)
        body.textSize = 12f * d
        val cw = body.measureText(caption)
        fill.color = Color.BLACK
        c.drawRect(w - cw - 24f * d, h - 32f * d, w - 8f * d, h - 10f * d, fill)
        body.color = Color.WHITE
        c.drawText(caption, w - cw - 16f * d, h - 16f * d, body)
    }
}
