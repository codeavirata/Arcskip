package app.arcskip.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout

/** A leaning plate with an icon: back, settings, help, and the row under Game Over. [primary] makes it the yellow call to action with the red shadow. */
class RoundButton(ctx: Context, private val icon: Icon, private val sizeDp: Float = 48f, private val primary: Boolean = false) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val shape = Path()
    private val tmpPath = Path()
    private val tmpRect = RectF()

    init {
        contentDescription = icon.name.lowercase().replaceFirstChar { it.uppercase() }
        isClickable = true
        isFocusable = true
    }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val s = (sizeDp * d).toInt()
        setMeasuredDimension(s, s)
    }

    override fun setPressed(pressed: Boolean) {
        super.setPressed(pressed)
        invalidate()
    }

    override fun performClick(): Boolean {
        if (Ui.haptics) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        return super.performClick()
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val off = if (primary) 5f * d else 0f
        val press = if (isPressed) off * 0.7f else 0f
        val pad = 3f * d
        val l = pad + press
        val t = pad + press + (if (primary) 0f else 2f * d)
        val r = w - pad - off + press
        val b = h - pad - off + press - (if (primary) 0f else 2f * d)
        val cut = minOf(10f * d, (b - t) * 0.3f)
        if (primary) {
            Slant.path(shape, pad + off, pad + off, w - pad, h - pad, cut)
            fill.color = Ui.RED
            c.drawPath(shape, fill)
            Slant.path(shape, l, t, r, b, cut)
            fill.color = Ui.GOLD
            c.drawPath(shape, fill)
        } else {
            Slant.path(shape, l, t, r, b, cut)
            fill.color = if (isPressed) Color.rgb(40, 40, 40) else Ui.PLATE
            c.drawPath(shape, fill)
            line.color = Color.rgb(90, 90, 90)
            line.strokeWidth = 1.2f * d
            c.drawPath(shape, line)
        }
        val s = minOf(r - l, b - t) * 0.5f
        c.save()
        c.translate((l + r) / 2f - s / 2f, (t + b) / 2f - s / 2f)
        c.scale(s / 24f, s / 24f)
        IconView.draw(c, icon, if (primary) Ui.BLACK else Ui.TEXT, line, tmpPath, tmpRect)
        c.restore()
    }
}

/** A tab with an icon over a caption: the four entry points in the dock under the Home buttons. [badge] over 0 shows a red count. */
class Tile(ctx: Context, private val icon: Icon, private val caption: String, private val accent: Int, private val heightDp: Float = 58f, private val label: String = caption, private val badge: Int = 0) : View(ctx) {
    var dimmed = false
        set(v) { field = v; invalidate() }
    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        letterSpacing = 0.12f
    }
    private val shape = Path()
    private val tmpPath = Path()
    private val tmpRect = RectF()

    init {
        contentDescription = caption
        isClickable = true
        isFocusable = true
    }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        setMeasuredDimension(resolveSize(suggestedMinimumWidth, wSpec), (heightDp * d).toInt())
    }

    override fun setPressed(pressed: Boolean) {
        super.setPressed(pressed)
        invalidate()
    }

    override fun performClick(): Boolean {
        if (Ui.haptics) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        return super.performClick()
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val a = if (dimmed) 0.5f else 1f
        val pad = 2f * d
        Slant.path(shape, pad, pad, w - pad, h - pad, minOf(12f * d, h * 0.25f))
        fill.color = if (isPressed) Color.rgb(40, 40, 40) else Color.rgb(20, 20, 20)
        c.drawPath(shape, fill)
        line.color = Color.rgb(58, 58, 58)
        line.strokeWidth = 1f * d
        c.drawPath(shape, line)
        val isz = 22f * d
        c.save()
        c.translate((w - isz) / 2f, 7f * d)
        c.scale(isz / 24f, isz / 24f)
        IconView.draw(c, icon, (accent and 0x00FFFFFF) or ((255 * a).toInt() shl 24), line, tmpPath, tmpRect)
        c.restore()
        txt.color = Ui.TEXT and 0x00FFFFFF or ((235 * a).toInt() shl 24)
        txt.textSize = 10.5f * d
        c.drawText(label, w / 2f, h - 9f * d, txt)
        if (badge > 0) {
            val bx = w - 20f * d
            val by = 5f * d
            fill.color = Ui.RED
            c.drawRect(bx, by, bx + 17f * d, by + 17f * d, fill)
            txt.color = Ui.TEXT
            txt.textSize = 11f * d
            c.drawText(if (badge > 9) "9+" else badge.toString(), bx + 8.5f * d, by + 13f * d, txt)
        }
    }
}

/** A tab strip of leaning tabs: the selected one is yellow. */
class Segmented(ctx: Context, private val labels: List<String>, private var selected: Int, private val onSelect: (Int) -> Unit) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD_ITALIC)
        letterSpacing = 0.1f
    }
    private val shape = Path()

    init { isClickable = true }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        setMeasuredDimension(resolveSize(suggestedMinimumWidth, wSpec), (44f * d).toInt())
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_UP) {
            val i = ((e.x / width) * labels.size).toInt().coerceIn(0, labels.size - 1)
            if (i != selected) {
                selected = i
                if (Ui.haptics) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                invalidate()
                onSelect(i)
            }
            performClick()
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val gap = 6f * d
        val seg = (w - gap * (labels.size - 1)) / labels.size
        for (i in labels.indices) {
            val l = i * (seg + gap)
            Slant.path(shape, l, 0f, l + seg, h, 12f * d)
            fill.color = if (i == selected) Ui.GOLD else Ui.PLATE
            c.drawPath(shape, fill)
            txt.color = if (i == selected) Ui.BLACK else Color.rgb(190, 190, 190)
            txt.textSize = 17f * d
            c.drawText(labels[i], l + seg / 2f, h / 2f - (txt.descent() + txt.ascent()) / 2f, txt)
        }
    }
}

/** An indeterminate spinner: a bright arc turning round a faint ring. */
class Spinner(ctx: Context) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val r = RectF()
    private var angle = 0f
    private var anim: ValueAnimator? = null

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val s = (40f * d).toInt()
        setMeasuredDimension(s, s)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        anim = ValueAnimator.ofFloat(0f, 360f).apply {
            duration = 900
            repeatCount = ValueAnimator.INFINITE
            interpolator = android.view.animation.LinearInterpolator()
            addUpdateListener { angle = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        anim?.cancel()
        anim = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(c: Canvas) {
        val pad = 6f * d
        r.set(pad, pad, width - pad, height - pad)
        p.strokeWidth = 3f * d
        p.color = 0x26B4C8FF
        c.drawArc(r, 0f, 360f, false, p)
        p.color = Ui.CYAN
        c.drawArc(r, angle, 90f, false, p)
    }
}

/** A line in a settings list: title, one-line hint, and a switch. */
class ToggleRow(ctx: Context, title: String, hint: String, initial: Boolean, private val onChange: (Boolean) -> Unit) : LinearLayout(ctx) {
    private val pill = Pill(ctx, initial)

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val d = ctx.resources.displayMetrics.density
        setPadding((16 * d).toInt(), (14 * d).toInt(), (16 * d).toInt(), (14 * d).toInt())
        background = Ui.glass(ctx, 18f)
        val col = LinearLayout(ctx).apply { orientation = VERTICAL }
        col.addView(Ui.text(ctx, title, Ui.BODY, Ui.TEXT, bold = true, gravity = Gravity.START))
        col.addView(Ui.text(ctx, hint, Ui.LABEL, Ui.DIM, gravity = Gravity.START).also { it.setPadding(0, (3 * d).toInt(), 0, 0) })
        addView(col, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(pill, LayoutParams((52 * d).toInt(), (30 * d).toInt()))
        isClickable = true
        setOnClickListener {
            pill.on = !pill.on
            onChange(pill.on)
            if (Ui.haptics || pill.on) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        }
    }

    private class Pill(ctx: Context, initial: Boolean) : View(ctx) {
        var on = initial
            set(v) { field = v; invalidate() }
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun onDraw(c: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            p.style = Paint.Style.FILL
            p.color = if (on) Ui.GOLD else Color.rgb(60, 60, 60)
            c.drawRoundRect(0f, 0f, w, h, h / 2, h / 2, p)
            p.color = if (on) Ui.BLACK else Color.WHITE
            val rad = h / 2 - 4f * resources.displayMetrics.density
            val cx = if (on) w - h / 2 else h / 2
            c.drawCircle(cx, h / 2, rad, p)
        }
    }
}

/** A tappable settings line: title and hint on the left, a value and a chevron on the right. */
class NavRow(ctx: Context, title: String, hint: String, value: String?, accent: Int = Ui.CYAN, onClick: () -> Unit) : LinearLayout(ctx) {
    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val d = ctx.resources.displayMetrics.density
        setPadding((16 * d).toInt(), (14 * d).toInt(), (12 * d).toInt(), (14 * d).toInt())
        background = Ui.glass(ctx, 18f)
        val col = LinearLayout(ctx).apply { orientation = VERTICAL }
        col.addView(Ui.text(ctx, title, Ui.BODY, Ui.TEXT, bold = true, gravity = Gravity.START))
        col.addView(Ui.text(ctx, hint, Ui.LABEL, Ui.DIM, gravity = Gravity.START).also { it.setPadding(0, (3 * d).toInt(), 0, 0) })
        addView(col, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (value != null) addView(Ui.text(ctx, value, Ui.BODY, accent, bold = true).also { it.setPadding((8 * d).toInt(), 0, (4 * d).toInt(), 0) })
        val chev = IconView(ctx, Icon.BACK, Ui.FAINT)
        chev.rotation = 180f
        addView(chev, LayoutParams((22 * d).toInt(), (22 * d).toInt()))
        isClickable = true
        setOnClickListener {
            if (Ui.haptics) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            onClick()
        }
    }
}

/** A small stat: caption over a value, on a square-cut panel. */
fun statChip(ctx: Context, caption: String, value: String, color: Int): LinearLayout = LinearLayout(ctx).apply {
    orientation = LinearLayout.VERTICAL
    gravity = Gravity.CENTER
    val d = ctx.resources.displayMetrics.density
    setPadding((8 * d).toInt(), (10 * d).toInt(), (8 * d).toInt(), (10 * d).toInt())
    background = Ui.glass(ctx, 3f)
    addView(Ui.label(ctx, caption, Ui.FAINT, Ui.MICRO))
    addView(Ui.display(ctx, value, 24f, color).also { it.setPadding(0, (3 * d).toInt(), 0, 0) })
}

/** The header of every screen but the first: a leaning Back button, the title in the middle and a spacer so the title stays centred. */
fun titleBar(ctx: Context, title: String, onBack: () -> Unit): LinearLayout = LinearLayout(ctx).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
    val back = RoundButton(ctx, Icon.BACK, 44f)
    back.setOnClickListener { onBack() }
    addView(back)
    addView(Ui.display(ctx, title.uppercase(), 28f, Ui.TEXT, 0.12f), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    addView(View(ctx), LinearLayout.LayoutParams(Ui.dp(ctx, 44f), Ui.dp(ctx, 44f)))
}
