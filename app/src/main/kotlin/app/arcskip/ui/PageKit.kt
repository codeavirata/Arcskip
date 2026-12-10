package app.arcskip.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import app.arcskip.design.Theme

/** The ruby red of the currency pills and the Ruby packs. A currency colour, never used for a button or a warning. */
val RUBY_RED: Int = android.graphics.Color.rgb(244, 63, 94)

/**
 * The tab bar of a page. [Style.SOLID] is a row of buttons with the chosen one filled cyan (Ranks: Main board / Assisted); [Style.OUTLINE] a row
 * of buttons with the chosen one in a cyan hairline (periods, Shop sections); [Style.PILL] round pills with the chosen one filled (the world
 * numbers); [Style.UNDERLINE] a full-width strip of words between two hairlines with a cyan bar under the chosen one (the Locker). A tap always
 * calls [onSelect], also on the tab that is already chosen, so a Shop tab can scroll back to its section.
 */
class SegBar(ctx: Context, private val labels: List<String>, selected: Int, private val style: Style, private val onSelect: (Int) -> Unit) : View(ctx) {
    enum class Style { SOLID, OUTLINE, PILL, UNDERLINE, JOINED }

    var selected: Int = selected
        set(v) { field = v; invalidate() }

    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val box = RectF()

    init { isClickable = true }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val h = when (style) { Style.SOLID -> 44f; Style.OUTLINE -> 40f; Style.PILL -> 40f; Style.UNDERLINE -> 46f; Style.JOINED -> 44f }
        setMeasuredDimension(resolveSize(suggestedMinimumWidth, wSpec), (h * d).toInt())
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_UP) {
            val i = ((e.x / width) * labels.size).toInt().coerceIn(0, labels.size - 1)
            if (Ui.haptics) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            selected = i
            onSelect(i)
            performClick()
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val n = labels.size
        val gap = if (style == Style.UNDERLINE || style == Style.JOINED) 0f else 8f * d
        val cell = (w - gap * (n - 1)) / n
        if (style == Style.UNDERLINE) {
            fill.color = Theme.alpha(Theme.SLATE, 0.55f)
            c.drawRect(0f, 0f, w, h, fill)
            line.strokeWidth = 1f * d
            line.color = Theme.HAIR_DEFAULT
            c.drawLine(0f, d / 2f, w, d / 2f, line)
            c.drawLine(0f, h - d / 2f, w, h - d / 2f, line)
        }
        if (style == Style.JOINED) {
            // one box with a divider between the segments; the chosen one is lit inside it
            box.set(0f, 0f, w, h)
            fill.color = Theme.alpha(Theme.SLATE, 0.6f)
            c.drawRoundRect(box, 10f * d, 10f * d, fill)
            line.strokeWidth = 1f * d
            line.color = Theme.HAIR_DEFAULT
            for (i in 1 until n) if (i != selected && i - 1 != selected) c.drawLine(i * cell, 8f * d, i * cell, h - 8f * d, line)
            box.set(0.5f * d, 0.5f * d, w - 0.5f * d, h - 0.5f * d)
            c.drawRoundRect(box, 10f * d, 10f * d, line)
        }
        for (i in 0 until n) {
            val l = i * (cell + gap)
            val on = i == selected
            val shown = labels[i].uppercase()
            when (style) {
                Style.SOLID, Style.OUTLINE, Style.PILL -> {
                    val rad = if (style == Style.PILL) h / 2f else 10f * d
                    box.set(l, 0f, l + cell, h)
                    when {
                        on && style != Style.OUTLINE -> { fill.color = Ui.ACCENT; c.drawRoundRect(box, rad, rad, fill) }
                        on -> {
                            fill.color = Theme.alpha(Ui.ACCENT, 0.14f); c.drawRoundRect(box, rad, rad, fill)
                            line.strokeWidth = 1.5f * d; line.color = Ui.ACCENT
                            box.inset(0.75f * d, 0.75f * d); c.drawRoundRect(box, rad, rad, line)
                        }
                        else -> {
                            fill.color = Theme.alpha(Theme.SLATE, 0.82f); c.drawRoundRect(box, rad, rad, fill)
                            line.strokeWidth = 1f * d; line.color = Theme.HAIR_DEFAULT
                            box.inset(0.5f * d, 0.5f * d); c.drawRoundRect(box, rad, rad, line)
                        }
                    }
                    txt.typeface = if (style == Style.PILL) Ui.NUMBERS else Ui.SEMI
                    txt.letterSpacing = if (style == Style.PILL) 0.02f else 0.1f
                    txt.textSize = (if (style == Style.PILL) 14f else 12f) * d
                    txt.color = if (on && style != Style.OUTLINE) Ui.VOID else if (on) Ui.ACCENT else if (style == Style.PILL) Ui.TEXT else Ui.DIM
                }
                Style.JOINED -> {
                    if (on) {
                        box.set(l, 0f, l + cell, h)
                        fill.color = Theme.alpha(Ui.ACCENT, 0.14f); c.drawRoundRect(box, 10f * d, 10f * d, fill)
                        line.strokeWidth = 1.5f * d; line.color = Ui.ACCENT
                        box.inset(0.75f * d, 0.75f * d); c.drawRoundRect(box, 10f * d, 10f * d, line)
                    }
                    txt.typeface = Ui.SEMI
                    txt.letterSpacing = 0.1f
                    txt.textSize = 12.5f * d
                    txt.color = if (on) Ui.TEXT else Ui.DIM
                }
                Style.UNDERLINE -> {
                    txt.typeface = Ui.SEMI
                    txt.letterSpacing = 0.1f
                    txt.textSize = 12.5f * d
                    txt.color = if (on) Ui.ACCENT else Ui.DIM
                    if (on) {
                        val bw = cell * 0.6f
                        fill.color = Ui.ACCENT
                        box.set(l + (cell - bw) / 2f, h - 3f * d, l + (cell + bw) / 2f, h)
                        c.drawRoundRect(box, 1.5f * d, 1.5f * d, fill)
                    }
                }
            }
            var tw = txt.measureText(shown)
            val room = cell - 10f * d
            if (tw > room && room > 0f) { txt.textSize = txt.textSize * room / tw; tw = txt.measureText(shown) }
            c.drawText(shown, l + cell / 2f, h / 2f - (txt.descent() + txt.ascent()) / 2f - (if (style == Style.UNDERLINE) 1f * d else 0f), txt)
        }
    }
}

/** A currency count in a pill with a coloured hairline: Star Shards in cyan, Rubies in ruby red. Icon, then the number in monospace. */
fun currencyPill(ctx: Context, icon: Icon, tint: Int, n: Long, what: String, textSp: Float = 13f, iconDp: Float = 14f): LinearLayout = LinearLayout(ctx).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
    contentDescription = "$what $n"
    val h = Ui.dp(ctx, 10f)
    setPadding(h, Ui.dp(ctx, 6f), h + Ui.dp(ctx, 2f), Ui.dp(ctx, 6f))
    background = GradientDrawable().apply {
        cornerRadius = Ui.dp(ctx, 30f).toFloat()
        setColor(Theme.alpha(tint, 0.08f))
        setStroke(maxOf(1, Ui.dp(ctx, 1.5f)), Theme.alpha(tint, 0.7f))
    }
    addView(IconView(ctx, icon, tint), LinearLayout.LayoutParams(Ui.dp(ctx, iconDp), Ui.dp(ctx, iconDp)))
    addView(Ui.num(ctx, Ui.grouped(n.toInt()), textSp, Ui.TEXT).also { it.setPadding(Ui.dp(ctx, 6f), 0, 0, 0) })
}

/** A 4 dp progress bar on a faint track. With [gradient] the fill runs cyan to gold (the weekly league). */
class Bar(ctx: Context, private val frac: Float, private val tint: Int = Ui.ACCENT, private val gradient: Boolean = false, private val heightDp: Float = 4f) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val box = RectF()

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        setMeasuredDimension(resolveSize(suggestedMinimumWidth, wSpec), (heightDp * d).toInt())
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        p.shader = null
        p.color = Theme.alpha(Theme.INK, 0.10f)
        box.set(0f, 0f, w, h)
        c.drawRoundRect(box, h / 2f, h / 2f, p)
        val f = frac.coerceIn(0f, 1f)
        if (f <= 0f) return
        val fw = maxOf(h, w * f)
        if (gradient) p.shader = LinearGradient(0f, 0f, fw, 0f, Ui.ACCENT, Ui.GOLD, Shader.TileMode.CLAMP) else p.color = tint
        box.set(0f, 0f, fw, h)
        c.drawRoundRect(box, h / 2f, h / 2f, p)
        p.shader = null
    }
}

/** The loading state of a board: five skeleton lines that pulse. Replaces a spinner, so the page already has its final shape. */
class ShimmerRows(ctx: Context, private val rows: Int = 5) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val box = RectF()
    private var anim: ValueAnimator? = null

    /** 0..1, the pulse. The dev renderer sets it by hand. */
    var phase = 0.35f
        set(v) { field = v; invalidate() }

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        setMeasuredDimension(resolveSize(suggestedMinimumWidth, wSpec), (rows * 48f * d).toInt())
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1500
            repeatCount = ValueAnimator.INFINITE
            interpolator = android.view.animation.LinearInterpolator()
            addUpdateListener { phase = it.animatedValue as Float }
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
        val pulse = 0.5f - 0.5f * Math.cos(phase * 2.0 * Math.PI).toFloat()
        p.color = Theme.alpha(Theme.INK, 0.05f + 0.05f * pulse)
        for (i in 0 until rows) {
            val cy = (i * 48f + 24f) * d
            val nameW = w * (0.22f + 0.09f * ((i * 3) % 4))
            box.set(16f * d, cy - 5f * d, 34f * d, cy + 5f * d); c.drawRoundRect(box, 3f * d, 3f * d, p)
            box.set(48f * d, cy - 6f * d, 48f * d + nameW, cy + 6f * d); c.drawRoundRect(box, 4f * d, 4f * d, p)
            box.set(w - 16f * d - 46f * d, cy - 6f * d, w - 16f * d, cy + 6f * d); c.drawRoundRect(box, 4f * d, 4f * d, p)
        }
    }
}

/** The picture on the Daily Seed card: four planets on tilted orbits round a core, joined by a dashed flight line that ends on a gold planet. */
class DailyConstellation(ctx: Context) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val box = RectF()
    private val path = Path()
    private var anim: ValueAnimator? = null

    /** 0..1, the march of the dashes. The dev renderer sets it by hand. */
    var phase = 0f
        set(v) { field = v; invalidate() }

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        setMeasuredDimension(resolveSize(suggestedMinimumWidth, wSpec), (148f * d).toInt())
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 2400
            repeatCount = ValueAnimator.INFINITE
            interpolator = android.view.animation.LinearInterpolator()
            addUpdateListener { phase = it.animatedValue as Float }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        anim?.cancel()
        anim = null
        super.onDetachedFromWindow()
    }

    private fun px(rx: Float, ry: Float, t: Double): Float = (rx * Math.cos(t)).toFloat()
    private fun py(rx: Float, ry: Float, t: Double): Float = (ry * Math.sin(t)).toFloat()

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f
        val cy = h / 2f
        // four concentric orbits, wider than tall
        val rings = arrayOf(floatArrayOf(84f, 56f), floatArrayOf(66f, 45f), floatArrayOf(50f, 34f), floatArrayOf(32f, 22f))
        line.strokeWidth = 1f * d
        for ((k, rr) in rings.withIndex()) {
            line.color = Theme.alpha(Ui.ACCENT, 0.24f + 0.07f * k)
            box.set(cx - rr[0] * d, cy - rr[1] * d, cx + rr[0] * d, cy + rr[1] * d)
            c.drawOval(box, line)
        }
        // tick marks round the outside, on the sides and at top and bottom
        line.color = Theme.alpha(Ui.ACCENT, 0.30f)
        for (deg in intArrayOf(-30, -18, -6, 6, 18, 30, 150, 162, 174, 186, 198, 210, 90, 270)) {
            val t = Math.toRadians(deg.toDouble())
            val r0 = 94f; val r1 = if (deg == 90 || deg == 270) 104f else 101f
            val ry0 = if (deg == 90 || deg == 270) 64f else 63f
            val ry1 = if (deg == 90 || deg == 270) 74f else 69f
            c.drawLine(cx + px(r0, ry0, t) * d, cy + py(r0, ry0, t) * d, cx + px(r1, ry1, t) * d, cy + py(r1, ry1, t) * d, line)
        }
        // the core
        fill.color = Theme.alpha(Ui.ACCENT, 0.10f)
        c.drawCircle(cx, cy, 9f * d, fill)
        line.strokeWidth = 1.5f * d
        line.color = Theme.alpha(Ui.TEXT, 0.9f)
        c.drawCircle(cx, cy, 9f * d, line)
        // the flight: a dashed orbit tilted across the others, a planet on it at either end of the arc
        val tilt = Math.toRadians(-38.0)
        val ox = 6f * d; val oy = -4f * d
        val ex = 56f; val ey = 22f
        path.reset()
        for (k in 0..72) {
            val t = k * Math.PI * 2 / 72
            val ux = ex * Math.cos(t); val uy = ey * Math.sin(t)
            val x = cx + ox + ((ux * Math.cos(tilt) - uy * Math.sin(tilt)).toFloat() * d)
            val y = cy + oy + ((ux * Math.sin(tilt) + uy * Math.cos(tilt)).toFloat() * d)
            if (k == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        line.strokeWidth = 1.3f * d
        line.color = Ui.ACCENT
        line.pathEffect = DashPathEffect(floatArrayOf(4f * d, 4f * d), -phase * 8f * d)
        c.drawPath(path, line)
        line.pathEffect = null
        for (deg in doubleArrayOf(-8.0, 62.0)) {
            val t = Math.toRadians(deg)
            val ux = ex * Math.cos(t); val uy = ey * Math.sin(t)
            val x = cx + ox + ((ux * Math.cos(tilt) - uy * Math.sin(tilt)).toFloat() * d)
            val y = cy + oy + ((ux * Math.sin(tilt) + uy * Math.cos(tilt)).toFloat() * d)
            fill.color = Theme.alpha(Ui.ACCENT, 0.25f)
            c.drawCircle(x, y, 8f * d, fill)
            fill.color = Ui.ACCENT
            c.drawCircle(x, y, 4.5f * d, fill)
        }
        // two small planets on the quiet orbits
        for ((ring, deg) in listOf(3 to 157.0, 1 to 132.0)) {
            val t = Math.toRadians(deg)
            val x = cx + px(rings[ring][0], rings[ring][1], t) * d
            val y = cy + py(rings[ring][0], rings[ring][1], t) * d
            fill.color = Ui.VOID
            c.drawCircle(x, y, if (ring == 3) 3.5f * d else 5f * d, fill)
            line.strokeWidth = 1.3f * d
            line.color = Theme.alpha(Ui.ACCENT, 0.95f)
            c.drawCircle(x, y, if (ring == 3) 3.5f * d else 5f * d, line)
        }
    }
}

/** The small crown orb on the Founder's Pack card: a gold ring with four spikes turning slowly round a bone core. */
class FounderCrownMini(ctx: Context) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private var anim: ValueAnimator? = null

    /** 0..1, one turn. The dev renderer sets it by hand. */
    var phase = 0.08f
        set(v) { field = v; invalidate() }

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val s = (52f * d).toInt()
        setMeasuredDimension(s, s)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 9000
            repeatCount = ValueAnimator.INFINITE
            interpolator = android.view.animation.LinearInterpolator()
            addUpdateListener { phase = it.animatedValue as Float }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        anim?.cancel()
        anim = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = minOf(width, height) / 2f
        fill.color = Theme.alpha(Ui.GOLD, 0.10f)
        c.drawCircle(cx, cy, r - 1f * d, fill)
        c.save()
        c.rotate(phase * 360f, cx, cy)
        line.strokeWidth = 1.5f * d
        line.color = Ui.GOLD
        c.drawCircle(cx, cy, r * 0.56f, line)
        for (i in 0 until 4) {
            val a = Math.toRadians(i * 90.0)
            val ca = Math.cos(a).toFloat()
            val sa = Math.sin(a).toFloat()
            c.drawLine(cx + ca * r * 0.56f, cy + sa * r * 0.56f, cx + ca * r * 0.86f, cy + sa * r * 0.86f, line)
        }
        c.restore()
        fill.color = Theme.alpha(Ui.BONE, 0.25f)
        c.drawCircle(cx, cy, r * 0.30f, fill)
        fill.color = Ui.BONE
        c.drawCircle(cx, cy, r * 0.20f, fill)
    }
}

/** A sector's number on a rounded diamond: the badge of a row of the Sectors list. [tint] colours the outline and the number. */
class DiamondBadge(ctx: Context, private val number: String, private val tint: Int, private val filled: Boolean = false) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Ui.NUMBERS }
    private val path = Path()

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val s = (38f * d).toInt()
        setMeasuredDimension(s, s)
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = 16f * d
        path.reset()
        path.moveTo(cx, cy - r); path.lineTo(cx + r, cy); path.lineTo(cx, cy + r); path.lineTo(cx - r, cy); path.close()
        if (filled) { fill.color = Theme.alpha(tint, 0.12f); c.drawPath(path, fill) }
        line.strokeWidth = 1f * d
        line.color = Theme.alpha(tint, 0.75f)
        c.drawPath(path, line)
        txt.textSize = 11.5f * d
        txt.color = tint
        c.drawText(number, cx, cy - (txt.descent() + txt.ascent()) / 2f, txt)
    }
}

/** A medal as a small ring: gold, silver or bronze with a centre, or a faint empty ring. */
class MedalDot(ctx: Context, private val medal: Int, private val sizeDp: Float = 18f) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    init { contentDescription = Medal.name(medal) }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val s = (sizeDp * d).toInt()
        setMeasuredDimension(s, s)
    }

    override fun onDraw(c: Canvas) {
        Medal.draw(c, width / 2f, height / 2f, minOf(width, height) / 2f, medal, fill, line)
    }
}
