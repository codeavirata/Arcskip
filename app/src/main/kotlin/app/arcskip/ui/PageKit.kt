package app.arcskip.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import app.arcskip.design.Theme

/** The ruby red of the currency pills and the Ruby packs. A currency colour, never used for a button or a warning. */
val RUBY_RED: Int = android.graphics.Color.rgb(244, 63, 94)

/**
 * A row of choices, one of them chosen. [Style.JOINED] is a track with the chosen segment lit inside it (periods, Shop sections, worlds);
 * [Style.UNDERLINE] is a strip of words with a cyan bar under the chosen one, for the tabs under a page's title. Every choice is its own 48 dp view with its
 * name and selected state, so a screen reader can walk them. A tap always calls [onSelect], also on the one already chosen, so a Shop tab can scroll back.
 */
class SegBar(ctx: Context, labels: List<String>, selected: Int, private val style: Style, private val onSelect: (Int) -> Unit) : LinearLayout(ctx) {
    enum class Style { UNDERLINE, JOINED }

    private val cells = labels.mapIndexed { i, l -> Cell(ctx, l).also { c -> c.setOnClickListener { select(i) } } }

    init {
        orientation = HORIZONTAL
        if (style == Style.JOINED) {
            background = Ui.swatch(ctx, Theme.SLATE, 18f)
            val p = Ui.dp(ctx, 4f)
            setPadding(p, 0, p, 0)
        }
        for (c in cells) addView(c, LayoutParams(0, Ui.dp(ctx, 48f), 1f))
        cells.forEachIndexed { k, c -> c.isSelected = k == selected }
    }

    private fun select(i: Int) {
        if (Ui.haptics) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        cells.forEachIndexed { k, c -> c.isSelected = k == i; c.invalidate() }
        onSelect(i)
    }

    private inner class Cell(ctx: Context, private val label: String) : View(ctx) {
        private val d = ctx.resources.displayMetrics.density
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Ui.MEDIUM }
        private val box = RectF()

        init { isClickable = true; isFocusable = true; contentDescription = label }

        override fun setPressed(pressed: Boolean) { super.setPressed(pressed); invalidate() }

        override fun onDraw(c: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            if (style == Style.JOINED) {
                if (isSelected || isPressed) {
                    fill.color = Theme.mix(Theme.SLATE, Ui.ACCENT, if (isSelected) 0.32f else 0.14f)
                    box.set(0f, 4f * d, w, h - 4f * d)
                    c.drawRoundRect(box, 14f * d, 14f * d, fill)
                }
            } else if (isSelected) {
                fill.color = Ui.ACCENT
                val bw = minOf(w * 0.5f, 44f * d)
                box.set((w - bw) / 2f, h - 4f * d, (w + bw) / 2f, h)
                c.drawRoundRect(box, 2f * d, 2f * d, fill)
            }
            txt.textSize = 14.5f * d
            txt.color = if (isSelected) Ui.TEXT else Ui.DIM
            val tw = txt.measureText(label)
            val room = w - 8f * d
            if (tw > room && room > 0f) txt.textSize = txt.textSize * room / tw
            c.drawText(label, w / 2f, h / 2f - (txt.descent() + txt.ascent()) / 2f, txt)
        }
    }
}

/**
 * Progress as an orbit: a faint ring, the part flown in [tint] and the orb at its tip. It is how every goal in the menus is shown (missions, the
 * next sector, the league, the result of a run). [open] leaves a gap at the bottom, for the large gauges that carry a score; put the words over it with [gauge].
 */
class ArcGauge(ctx: Context, frac: Float, private val tint: Int = Ui.ACCENT, private val sizeDp: Float = 56f, private val open: Boolean = false, private val icon: Icon? = null) : View(ctx) {
    var frac: Float = frac.coerceIn(0f, 1f)
        set(v) { field = v.coerceIn(0f, 1f); invalidate() }

    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val box = RectF()

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val s = (sizeDp * d).toInt()
        setMeasuredDimension(s, s)
    }

    override fun onDraw(c: Canvas) {
        val big = sizeDp >= 120f
        val stroke = (if (big) 10f else 5f) * d
        val orb = (if (big) 9f else 4.5f) * d
        val cx = width / 2f
        val cy = height / 2f
        val r = minOf(width, height) / 2f - orb * 1.9f
        val from = if (open) 135f else -90f
        val span = if (open) 270f else 360f
        box.set(cx - r, cy - r, cx + r, cy + r)
        line.strokeWidth = stroke
        line.color = Theme.alpha(Theme.INK, 0.12f)
        c.drawArc(box, from, span, false, line)
        if (frac > 0f) {
            line.color = tint
            c.drawArc(box, from, span * frac, false, line)
        }
        if (frac < 1f || open) {
            val a = Math.toRadians((from + span * frac).toDouble())
            val ox = cx + r * Math.cos(a).toFloat()
            val oy = cy + r * Math.sin(a).toFloat()
            fill.color = Theme.alpha(tint, 0.35f)
            c.drawCircle(ox, oy, orb * 1.75f, fill)
            fill.color = Ui.BONE
            c.drawCircle(ox, oy, orb, fill)
        }
        if (icon != null) IconView.drawAt(c, icon, cx, cy, minOf(22f * d, r), d, if (frac >= 1f) tint else Ui.TEXT, line)
    }
}

/** [gauge] with [middle] centred over it. */
fun gauge(ctx: Context, gauge: ArcGauge, middle: View): FrameLayout = FrameLayout(ctx).apply {
    addView(gauge, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
    addView(middle, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
}

/** One destination of the bottom bar: an icon in a pill that lights when it is the page on show, and its name. [badge] is a count waiting there (0 for none). */
class NavItem(ctx: Context, private val icon: Icon, private val label: String, private val badge: Int, private val low: Boolean) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Ui.MEDIUM }
    private val box = RectF()

    init {
        isClickable = true
        isFocusable = true
        contentDescription = if (badge > 0) "$label, $badge ready" else label
    }

    override fun onMeasure(wSpec: Int, hSpec: Int) = setMeasuredDimension(resolveSize(suggestedMinimumWidth, wSpec), ((if (low) 56f else 68f) * d).toInt())

    override fun setPressed(pressed: Boolean) { super.setPressed(pressed); invalidate() }

    override fun performClick(): Boolean {
        if (Ui.haptics) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        return super.performClick()
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        val cy = (if (low) 20f else 25f) * d
        if (isSelected || isPressed) {
            fill.color = Theme.mix(Theme.SLATE, Ui.ACCENT, if (isSelected) 0.34f else 0.16f)
            box.set(cx - 29f * d, cy - 16f * d, cx + 29f * d, cy + 16f * d)
            c.drawRoundRect(box, 16f * d, 16f * d, fill)
        }
        IconView.drawAt(c, icon, cx, cy, 23f * d, d, if (isSelected) Ui.TEXT else Ui.DIM, line)
        txt.textSize = 12f * d
        txt.color = if (isSelected) Ui.TEXT else Ui.DIM
        c.drawText(label, cx, height - (if (low) 6f else 9f) * d, txt)
        if (badge > 0) {
            fill.color = Ui.IGNITION
            c.drawCircle(cx + 14f * d, cy - 9f * d, 8f * d, fill)
            txt.textSize = 11f * d
            txt.color = Ui.VOID
            c.drawText(badge.toString(), cx + 14f * d, cy - 9f * d - (txt.descent() + txt.ascent()) / 2f, txt)
        }
    }
}

/** What the pilot can spend, Star Shards then Rubies, in one pill. The whole pill is the tap target; give it the way to the Shop. */
fun walletPill(ctx: Context, shards: Long, rubies: Long): LinearLayout = LinearLayout(ctx).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
    contentDescription = "$shards Star Shards, $rubies Rubies. Open the Shop"
    setPadding(Ui.dp(ctx, 14f), 0, Ui.dp(ctx, 16f), 0)
    minimumHeight = Ui.dp(ctx, 48f)
    background = Ui.swatch(ctx, Theme.SLATE, 24f)
    fun count(icon: Icon, tint: Int, n: Long, left: Float) {
        addView(IconView(ctx, icon, tint), LinearLayout.LayoutParams(Ui.dp(ctx, 18f), Ui.dp(ctx, 18f)).also { it.leftMargin = Ui.dp(ctx, left) })
        addView(Ui.num(ctx, Ui.grouped(n.toInt()), 15f, Ui.TEXT).also { it.setPadding(Ui.dp(ctx, 6f), 0, 0, 0) })
    }
    count(Icon.GEM, Ui.ACCENT, shards, 0f)
    count(Icon.RUBY, RUBY_RED, rubies, 14f)
    Ui.pressable(this)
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

/** A sector's number on a small planet with a ring: the badge of a row of the Sectors list. [tint] colours the ring and the number. */
class PlanetBadge(ctx: Context, private val number: String, private val tint: Int, private val filled: Boolean = false) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Ui.NUMBERS }

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val s = (40f * d).toInt()
        setMeasuredDimension(s, s)
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        fill.color = if (filled) Theme.mix(Theme.SLATE, tint, 0.28f) else Theme.SLATE_LIFT
        c.drawCircle(cx, cy, 18f * d, fill)
        if (filled) {
            line.strokeWidth = 2f * d
            line.color = tint
            c.drawCircle(cx, cy, 18f * d, line)
        }
        txt.textSize = 14f * d
        txt.color = if (filled) Ui.TEXT else tint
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
