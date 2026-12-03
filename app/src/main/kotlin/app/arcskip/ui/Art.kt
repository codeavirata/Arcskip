package app.arcskip.ui

import android.animation.ValueAnimator
import android.content.Context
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

/** The ArcSkip name: a spaced, heavy italic wordmark with a white-to-cyan metal fill, a soft cyan glow behind it and a short rule either side. */
class Wordmark(ctx: Context) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD_ITALIC)
        letterSpacing = 0.1f
    }
    private val rule = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }

    init { contentDescription = "ArcSkip" }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        setMeasuredDimension(resolveSize(suggestedMinimumWidth, wSpec), resolveSize(suggestedMinimumHeight, hSpec))
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val word = "ARCSKIP"
        p.textSize = 100f
        val full = p.measureText(word)
        val ruleW = minOf(38f * d, w * 0.1f)
        val room = w - 2f * (ruleW + 12f * d)
        val size = minOf(100f * room / full, h * 0.9f)
        p.textSize = size
        val tw = p.measureText(word)
        val x = (w - tw) / 2f
        val y = h / 2f - (p.descent() + p.ascent()) / 2f
        val top = y + p.ascent()
        val bottom = y + p.descent()
        // the glow: the same word, wide and faint
        p.shader = null
        p.style = Paint.Style.STROKE
        p.strokeWidth = size * 0.16f
        p.strokeJoin = Paint.Join.ROUND
        p.color = Color.argb(34, 92, 225, 255)
        c.drawText(word, x, y, p)
        p.strokeWidth = size * 0.07f
        p.color = Color.argb(46, 92, 225, 255)
        c.drawText(word, x, y, p)
        p.style = Paint.Style.FILL
        p.color = Color.WHITE
        p.shader = LinearGradient(0f, top, 0f, bottom, intArrayOf(Color.WHITE, Color.rgb(191, 243, 255), Color.rgb(92, 214, 245)), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        c.drawText(word, x, y, p)
        p.shader = null
        // the rules either side, fading outwards
        val cy = h / 2f
        rule.strokeWidth = 2f * d
        rule.shader = LinearGradient(x - 12f * d - ruleW, 0f, x - 12f * d, 0f, Color.TRANSPARENT, Ui.CYAN, Shader.TileMode.CLAMP)
        c.drawLine(x - 12f * d - ruleW, cy, x - 12f * d, cy, rule)
        rule.shader = LinearGradient(x + tw + 12f * d, 0f, x + tw + 12f * d + ruleW, 0f, Ui.CYAN, Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawLine(x + tw + 12f * d, cy, x + tw + 12f * d + ruleW, cy, rule)
        rule.shader = null
    }
}

/**
 * The picture in the middle of Home (the A3 hero): a violet ringed planet in a haze, a ticked orbit with the orb gliding along it and a
 * cyan trail, two small moons, and HUD corner brackets round the whole thing. It fills whatever room the screen has left and draws itself
 * inside it, so a short or large-text screen only makes it smaller.
 */
class HomeArt(ctx: Context) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val arc = RectF()
    private val oval = RectF()
    private val clip = Path()
    private var angle = -50f
    private var anim: ValueAnimator? = null

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        setMeasuredDimension(resolveSize(suggestedMinimumWidth, wSpec), resolveSize(suggestedMinimumHeight, hSpec))
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        anim = ValueAnimator.ofFloat(0f, 360f).apply {
            duration = 18000
            repeatCount = ValueAnimator.INFINITE
            interpolator = android.view.animation.LinearInterpolator()
            addUpdateListener { angle = -50f + it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        anim?.cancel()
        anim = null
        super.onDetachedFromWindow()
    }

    private fun bracket(c: Canvas, x: Float, y: Float, dx: Float, dy: Float, len: Float) {
        c.drawLine(x, y + dy * len, x, y, line)
        c.drawLine(x, y, x + dx * len, y, line)
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f
        val cy = h / 2f
        // HUD corner brackets
        line.shader = null
        line.strokeWidth = 1.5f * d
        line.color = Color.argb(140, 92, 225, 255)
        val m = 6f * d
        val bl = minOf(18f * d, h * 0.14f)
        bracket(c, m, m, 1f, 1f, bl)
        bracket(c, w - m, m, -1f, 1f, bl)
        bracket(c, m, h - m, 1f, -1f, bl)
        bracket(c, w - m, h - m, -1f, -1f, bl)
        val r = minOf(w * 0.5f, h * 0.5f) / 1.9f
        val orR = r * 1.78f
        // the ticked orbit: a long tick every ninth step, short ones between
        line.color = Color.argb(70, 140, 170, 255)
        line.strokeWidth = 1f * d
        for (i in 0 until 72) {
            val a = Math.toRadians(i * 5.0)
            val long = i % 9 == 0
            val r0 = orR + (if (long) -2f else 0f) * d
            val r1 = orR + (if (long) 7f else 3.5f) * d
            if (long) line.color = Color.argb(140, 140, 170, 255)
            c.drawLine(cx + r0 * Math.cos(a).toFloat(), cy + r0 * Math.sin(a).toFloat(), cx + r1 * Math.cos(a).toFloat(), cy + r1 * Math.sin(a).toFloat(), line)
            if (long) line.color = Color.argb(70, 140, 170, 255)
        }
        // the dotted ring and the haze
        line.color = Color.argb(100, 140, 170, 255)
        line.pathEffect = android.graphics.DashPathEffect(floatArrayOf(1f * d, 6f * d), 0f)
        c.drawCircle(cx, cy, orR - 10f * d, line)
        line.pathEffect = null
        fill.shader = RadialGradient(cx, cy, r * 1.4f, intArrayOf(Color.argb(0, 142, 123, 255), Color.argb(140, 142, 123, 255), Color.argb(0, 142, 123, 255)), floatArrayOf(0.62f, 0.78f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r * 1.4f, fill)
        // the back half of the ring, behind the planet
        c.save()
        c.rotate(-18f, cx, cy)
        val rx = r * 1.72f
        val ry = r * 0.46f
        oval.set(cx - rx, cy - ry, cx + rx, cy + ry)
        line.shader = LinearGradient(cx - rx, 0f, cx + rx, 0f, intArrayOf(Ui.VIOLET, Color.rgb(220, 230, 255), Ui.VIOLET), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        line.strokeWidth = 4.5f * d
        line.alpha = 120
        c.drawArc(oval, 180f, 180f, false, line)
        c.restore()
        // the planet
        fill.shader = RadialGradient(cx - r * 0.36f, cy - r * 0.46f, r * 1.7f, intArrayOf(Color.rgb(205, 185, 255), Color.rgb(123, 99, 230), Color.rgb(42, 31, 132), Color.rgb(18, 12, 74)), floatArrayOf(0f, 0.35f, 0.8f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r, fill)
        fill.shader = null
        // faint cloud bands, then the lit rim
        line.shader = null
        line.color = Color.argb(22, 255, 255, 255)
        line.strokeWidth = 7f * d
        c.save()
        clip.reset()
        clip.addCircle(cx, cy, r, Path.Direction.CW)
        c.clipPath(clip)
        c.drawLine(cx - r, cy - r * 0.34f, cx + r, cy - r * 0.26f, line)
        line.strokeWidth = 10f * d
        line.color = Color.argb(18, 255, 255, 255)
        c.drawLine(cx - r, cy + r * 0.1f, cx + r, cy + r * 0.2f, line)
        c.restore()
        line.color = Color.argb(215, 207, 248, 255)
        line.strokeWidth = 2.2f * d
        arc.set(cx - r + d, cy - r + d, cx + r - d, cy + r - d)
        c.drawArc(arc, 196f, 70f, false, line)
        // the front half of the ring, over the planet
        c.save()
        c.rotate(-18f, cx, cy)
        line.shader = LinearGradient(cx - rx, 0f, cx + rx, 0f, intArrayOf(Ui.VIOLET, Color.rgb(232, 238, 255), Ui.VIOLET), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        line.strokeWidth = 5f * d
        line.alpha = 255
        c.drawArc(oval, 0f, 180f, false, line)
        line.shader = null
        line.color = Color.argb(120, 232, 238, 255)
        line.strokeWidth = 1.4f * d
        oval.set(cx - rx * 0.88f, cy - ry * 0.86f, cx + rx * 0.88f, cy + ry * 0.86f)
        c.drawArc(oval, 0f, 180f, false, line)
        c.restore()
        // two small moons
        fill.shader = RadialGradient(cx - orR * 0.62f, cy + orR * 0.4f, 9f * d, Color.rgb(255, 226, 160), Color.rgb(201, 112, 31), Shader.TileMode.CLAMP)
        c.drawCircle(cx - orR * 0.62f + 2f * d, cy + orR * 0.4f + 2f * d, 6f * d, fill)
        fill.shader = null
        fill.color = Color.rgb(255, 154, 208)
        c.drawCircle(cx + orR * 0.88f, cy + orR * 0.6f, 3f * d, fill)
        // the trail and the orb on the orbit
        arc.set(cx - orR, cy - orR, cx + orR, cy + orR)
        line.shader = null
        line.strokeWidth = 4.5f * d
        for (i in 0 until 8) {
            line.color = Color.argb(30 + i * 28, 92, 225, 255)
            c.drawArc(arc, angle - 70f + i * 8.5f, 9.5f, false, line)
        }
        val ox = cx + orR * Math.cos(Math.toRadians(angle.toDouble())).toFloat()
        val oy = cy + orR * Math.sin(Math.toRadians(angle.toDouble())).toFloat()
        fill.color = Color.argb(46, 92, 225, 255)
        c.drawCircle(ox, oy, 15f * d, fill)
        fill.color = Color.argb(96, 92, 225, 255)
        c.drawCircle(ox, oy, 11f * d, fill)
        fill.color = Color.WHITE
        c.drawCircle(ox, oy, 7f * d, fill)
        line.color = Ui.CYAN
        line.strokeWidth = 2f * d
        c.drawCircle(ox, oy, 7f * d, line)
    }
}

/**
 * A cut-corner tag with text in it: BEST, NEW BEST, ASSISTED. [face] is its colour and [ink] the text; [shade] (when not 0) adds a thin
 * darker outline. Amber with dark ink is the usual combination.
 */
class SlantTag(ctx: Context, private val text: String, private val face: Int, private val ink: Int, private val shade: Int = 0, private val sizeSp: Float = 16f) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD_ITALIC)
        letterSpacing = 0.12f
    }
    private val shape = Path()

    init { contentDescription = text }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        p.textSize = sizeSp * d
        val w = (p.measureText(text) + 32f * d).toInt()
        val h = (sizeSp * 1.9f * d).toInt()
        setMeasuredDimension(w, h)
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val cut = minOf(8f * d, h * 0.3f)
        Chamfer.path(shape, 0f, 0f, w, h, cut)
        fill.color = face
        c.drawPath(shape, fill)
        if (shade != 0) {
            edge.color = shade
            edge.strokeWidth = 1.2f * d
            c.drawPath(shape, edge)
        }
        p.textSize = sizeSp * d
        p.color = ink
        val tw = p.measureText(text)
        c.drawText(text, (w - tw) / 2f, h / 2f - (p.descent() + p.ascent()) / 2f, p)
    }
}

/** A hexagon with a small caption over a big number: the sector badge on the result card and the world badges. [color] tints it. */
class HexBadge(ctx: Context, private val caption: String, private val value: String, private val color: Int, private val wDp: Float = 54f, private val hDp: Float = 60f) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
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
        fill.color = Color.argb(48, Color.red(color), Color.green(color), Color.blue(color))
        c.drawPath(shape, fill)
        edge.color = Color.argb(200, Color.red(color), Color.green(color), Color.blue(color))
        edge.strokeWidth = 1.4f * d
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
    fun color(m: Int): Int = when (m) { 3 -> Ui.GOLD; 2 -> Ui.SILVER; 1 -> Ui.BRONZE; else -> Color.rgb(70, 84, 143) }
    fun name(m: Int): String = when (m) { 3 -> "gold"; 2 -> "silver"; 1 -> "bronze"; else -> "no medal" }

    fun draw(c: Canvas, cx: Float, cy: Float, r: Float, m: Int, fill: Paint, line: Paint) {
        if (m <= 0) {
            line.shader = null
            line.color = color(0)
            line.strokeWidth = r * 0.22f
            c.drawCircle(cx, cy, r * 0.8f, line)
            return
        }
        fill.shader = RadialGradient(cx - r * 0.3f, cy - r * 0.35f, r * 1.4f, intArrayOf(Color.WHITE, color(m), Color.argb(255, Color.red(color(m)) * 6 / 10, Color.green(color(m)) * 6 / 10, Color.blue(color(m)) * 6 / 10)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r, fill)
        fill.shader = null
    }
}

/**
 * The 10-node track of one world: finished sectors are solid cyan nodes joined by a cyan line, the sector you are in is a ringed node with
 * a glow, the ones ahead are hollow with a dotted line. [current] is the node index (0..9) in this world, or -1 when none has been reached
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
        for (i in 0 until n - 1) {
            val xa = x0 + i * step
            val xb = xa + step
            when {
                i < current -> { line.pathEffect = null; line.color = Ui.CYAN; line.strokeWidth = 2.5f * d; c.drawLine(xa, y, xb, y, line) }
                i == current -> {
                    val xm = xa + step * frac.coerceIn(0f, 1f)
                    line.pathEffect = null; line.color = Ui.CYAN; line.strokeWidth = 2.5f * d; c.drawLine(xa, y, xm, y, line)
                    line.pathEffect = dash; line.color = Color.rgb(70, 84, 143); line.strokeWidth = 2f * d; c.drawLine(xm, y, xb, y, line)
                }
                else -> { line.pathEffect = dash; line.color = Color.rgb(42, 53, 107); line.strokeWidth = 2f * d; c.drawLine(xa, y, xb, y, line) }
            }
        }
        line.pathEffect = null
        for (i in 0 until n) {
            val x = x0 + i * step
            when {
                i < current -> { fill.color = Ui.CYAN; c.drawCircle(x, y, 5.5f * d, fill) }
                i == current -> {
                    fill.color = Color.argb(46, 92, 225, 255); c.drawCircle(x, y, 11f * d, fill)
                    fill.color = Ui.PANEL_BOTTOM; c.drawCircle(x, y, 7.5f * d, fill)
                    line.color = Ui.CYAN; line.strokeWidth = 2.2f * d; c.drawCircle(x, y, 7.5f * d, line)
                    fill.color = Ui.TEXT; c.drawCircle(x, y, 3f * d, fill)
                }
                else -> {
                    fill.color = Ui.PANEL_BOTTOM; c.drawCircle(x, y, 5f * d, fill)
                    line.color = Color.rgb(70, 84, 143); line.strokeWidth = 1.8f * d; c.drawCircle(x, y, 5f * d, line)
                }
            }
        }
    }
}

/**
 * One sector in the Sectors list: a hexagon with its number, its name and what it adds, the score it starts at, and the medal held.
 * [state]: AHEAD (not reached), REACHED, BEST (the deepest so far) or LOCKED (its world is closed). [medal] is 0..3.
 */
class SectorRow(ctx: Context, private val number: String, private val what: String, private val from: Int, private val state: Int, private val medal: Int = 0) : View(ctx) {
    companion object { const val AHEAD = 0; const val REACHED = 1; const val BEST = 2; const val LOCKED = 3 }

    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.MITER }
    private val disp = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD_ITALIC) }
    private val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif", Typeface.NORMAL) }
    private val shape = Path()
    private val hex = Path()

    init {
        contentDescription = "Sector $number, from $from points, " + Medal.name(medal) + (if (state == BEST) ", your deepest" else if (state == LOCKED) ", locked" else if (state == AHEAD) ", not reached yet" else "")
    }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        setMeasuredDimension(resolveSize(suggestedMinimumWidth, wSpec), (56f * d).toInt())
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val best = state == BEST
        val dim = state == AHEAD || state == LOCKED
        val col = when { best -> Ui.CYAN; dim -> Color.rgb(98, 112, 168); else -> Ui.TEXT }
        Chamfer.path(shape, 0f, 1f * d, w, h - 1f * d, 10f * d)
        fill.shader = LinearGradient(0f, 0f, 0f, h, if (best) Color.rgb(20, 52, 96) else Ui.PANEL_TOP, Ui.PANEL_BOTTOM, Shader.TileMode.CLAMP)
        fill.alpha = if (dim) 150 else 255
        c.drawPath(shape, fill)
        fill.shader = null
        fill.alpha = 255
        line.color = if (best) Color.argb(220, 92, 225, 255) else Color.argb(if (dim) 60 else 110, 124, 150, 255)
        line.strokeWidth = 1.2f * d
        c.drawPath(shape, line)
        // the hexagon with the number
        val cx = 34f * d
        val cy = h / 2f
        val hw = 17f * d
        hex.reset()
        hex.moveTo(cx, cy - hw * 1.1f); hex.lineTo(cx + hw, cy - hw * 0.55f); hex.lineTo(cx + hw, cy + hw * 0.55f)
        hex.lineTo(cx, cy + hw * 1.1f); hex.lineTo(cx - hw, cy + hw * 0.55f); hex.lineTo(cx - hw, cy - hw * 0.55f); hex.close()
        fill.color = Color.argb(if (best) 255 else 40, Color.red(col), Color.green(col), Color.blue(col))
        c.drawPath(hex, fill)
        line.color = col
        line.strokeWidth = 1.6f * d
        c.drawPath(hex, line)
        disp.textAlign = Paint.Align.CENTER
        disp.textSize = 17f * d
        disp.color = if (best) Ui.NAVY else col
        c.drawText(number, cx, cy - (disp.descent() + disp.ascent()) / 2f, disp)
        // name and what it adds
        disp.textAlign = Paint.Align.LEFT
        disp.textSize = 19f * d
        disp.color = col
        c.drawText("SECTOR $number", 64f * d, cy - 3f * d, disp)
        body.textSize = 12f * d
        body.color = if (dim) Color.rgb(98, 112, 168) else Ui.DIM
        val maxW = w - 64f * d - 112f * d
        var t = what
        while (t.length > 3 && body.measureText(t) > maxW) t = t.dropLast(2)
        if (t.length < what.length) t = t.trimEnd() + "…"
        c.drawText(t, 64f * d, cy + 15f * d, body)
        // the score it starts at, and the medal
        disp.textAlign = Paint.Align.RIGHT
        disp.textSize = 20f * d
        disp.color = col
        c.drawText("$from+", w - 44f * d, cy + 7f * d, disp)
        if (state == LOCKED) {
            c.save()
            c.translate(w - 34f * d, cy - 10f * d)
            c.scale(20f * d / 24f, 20f * d / 24f)
            IconView.draw(c, Icon.LOCK, Color.rgb(98, 112, 168), line, shape, RectF())
            c.restore()
        } else {
            Medal.draw(c, w - 22f * d, cy, 8f * d, medal, fill, line)
        }
    }
}

/** The big orb on the Orbs screen: a spotlight from above, a ring, and the orb in the chosen colour. */
class OrbPreview(ctx: Context, private val color: Int) : View(ctx) {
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
        line.color = Color.argb(150, 124, 240, 255)
        c.drawOval(oval, line)
        c.restore()
        // the glow and the orb
        for (i in 4 downTo 1) {
            fill.color = Color.argb(22 + (4 - i) * 6, Color.red(color), Color.green(color), Color.blue(color))
            c.drawCircle(cx, cy, r + i * 9f * d, fill)
        }
        fill.shader = RadialGradient(cx - r * 0.34f, cy - r * 0.4f, r * 1.5f, intArrayOf(Color.WHITE, color, Color.rgb(Color.red(color) / 4, Color.green(color) / 4, Color.blue(color) / 4)), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r, fill)
        fill.shader = null
    }
}

/** A small orb on a cut-corner plate: one choice in the row under the big preview. The chosen one has a cyan edge. */
class OrbThumb(ctx: Context, private val color: Int, private val selected: Boolean, private val locked: Boolean, desc: String) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val shape = Path()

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
        Chamfer.path(shape, m, m, w - m, h - m, 10f * d)
        fill.shader = LinearGradient(0f, 0f, 0f, h, Ui.PANEL_TOP, Ui.PANEL_BOTTOM, Shader.TileMode.CLAMP)
        c.drawPath(shape, fill)
        fill.shader = null
        line.color = if (selected) Ui.CYAN else Color.argb(110, 124, 150, 255)
        line.strokeWidth = (if (selected) 2f else 1.2f) * d
        c.drawPath(shape, line)
        val cx = w / 2f
        val cy = h / 2f
        val r = 14f * d
        val col = if (locked) Color.argb(110, Color.red(color), Color.green(color), Color.blue(color)) else color
        fill.shader = RadialGradient(cx - r * 0.35f, cy - r * 0.4f, r * 1.5f, intArrayOf(Color.WHITE, col, Color.rgb(Color.red(col) / 4, Color.green(col) / 4, Color.blue(col) / 4)), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r, fill)
        fill.shader = null
    }
}

/** The Founder's Pack poster in the Shop: a navy cut-corner slab with an amber band, three orbs on it, and the name in big letters. */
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
        val m = 1f * d
        Chamfer.path(shape, m, m, w - m, h - m, 18f * d)
        fill.shader = LinearGradient(0f, 0f, 0f, h, Ui.PANEL_TOP, Ui.PANEL_BOTTOM, Shader.TileMode.CLAMP)
        c.drawPath(shape, fill)
        fill.shader = null
        c.save()
        c.clipPath(shape)
        // the amber band, a soft glow along it, and the orbs on top
        val lean = 0.25f * h
        val band = Path().apply {
            moveTo(-10f * d + lean, 0f); lineTo(w * 0.6f + lean, 0f); lineTo(w * 0.6f, h); lineTo(-10f * d, h); close()
        }
        fill.shader = LinearGradient(0f, 0f, w * 0.6f, h, Color.argb(235, 255, 211, 110), Color.argb(215, 255, 190, 60), Shader.TileMode.CLAMP)
        c.drawPath(band, fill)
        fill.shader = null
        fill.color = Color.argb(60, 92, 225, 255)
        val edge = Path().apply { moveTo(w * 0.6f + lean, 0f); lineTo(w * 0.6f + lean + 14f * d, 0f); lineTo(w * 0.6f + 14f * d, h); lineTo(w * 0.6f, h); close() }
        c.drawPath(edge, fill)
        orb(c, w * 0.17f, h * 0.25f, 28f * d, Color.rgb(92, 225, 255))
        orb(c, w * 0.40f, h * 0.30f, 20f * d, Color.rgb(255, 138, 61))
        orb(c, w * 0.29f, h * 0.14f, 11f * d, Color.rgb(142, 123, 255))
        c.restore()
        line.shader = LinearGradient(0f, 0f, w, h, intArrayOf(Ui.EDGE_A, Ui.EDGE_B, Ui.EDGE_C), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        line.strokeWidth = 1.2f * d
        c.drawPath(shape, line)
        line.shader = null
        // the tag
        disp.textSize = 14f * d
        disp.letterSpacing = 0.18f
        val tw = disp.measureText(tag)
        Chamfer.path(shape, w - tw - 30f * d, 14f * d, w - 14f * d, 14f * d + 26f * d, 7f * d)
        fill.color = Ui.GOLD
        c.drawPath(shape, fill)
        disp.color = Ui.AMBER_INK
        c.drawText(tag, w - tw - 22f * d, 14f * d + 19f * d, disp)
        // the title
        disp.letterSpacing = 0.01f
        disp.textSize = 44f * d
        disp.color = Color.WHITE
        c.drawText(title1, 16f * d, h - 66f * d, disp)
        c.drawText(title2, 16f * d, h - 24f * d, disp)
        body.textSize = 12f * d
        val cw = body.measureText(caption)
        Chamfer.path(shape, w - cw - 28f * d, h - 36f * d, w - 12f * d, h - 12f * d, 6f * d)
        fill.color = Color.argb(180, 4, 8, 24)
        c.drawPath(shape, fill)
        body.color = Ui.TEXT
        c.drawText(caption, w - cw - 20f * d, h - 19f * d, body)
    }
}
