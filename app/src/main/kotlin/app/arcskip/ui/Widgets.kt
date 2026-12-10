package app.arcskip.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import app.arcskip.design.Theme

/** A round glass button with an icon: back, settings, help, close. [primary] makes it the bone disc, the one call to action. */
class RoundButton(ctx: Context, private val icon: Icon, private val sizeDp: Float = 44f, private val primary: Boolean = false) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    init {
        contentDescription = icon.name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }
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
        val cx = width / 2f
        val cy = height / 2f
        val r = minOf(width, height) / 2f - 2f * d
        if (primary) {
            fill.color = Theme.alpha(Theme.INK, if (isPressed) 0.07f else 0.04f)
            c.drawCircle(cx, cy, r + 2f * d, fill)
            fill.color = if (isPressed) Ui.SILVER else Ui.BONE
            c.drawCircle(cx, cy, r, fill)
        } else {
            fill.color = Theme.alpha(Theme.SLATE, if (isPressed) 0.95f else 0.82f)
            c.drawCircle(cx, cy, r, fill)
            line.strokeWidth = 1f * d
            line.color = Theme.HAIR_DEFAULT
            c.drawCircle(cx, cy, r - 0.5f * d, line)
        }
        IconView.drawAt(c, icon, cx, cy, minOf(24f * d, r * 1.05f), d, if (primary) Ui.VOID else Ui.TEXT, line)
    }
}

/** A glass tab with an icon over a caption: the entry points in the dock under the Home buttons. [badge] over 0 shows an amber count. */
class Tile(ctx: Context, private val icon: Icon, private val caption: String, private val accent: Int, private val heightDp: Float = 62f, private val label: String = caption, private val badge: Int = 0) : View(ctx) {
    var dimmed = false
        set(v) { field = v; invalidate() }
    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Ui.NUMBERS
        letterSpacing = 0.1f
    }
    private val box = RectF()
    private val glass = Ui.glass(ctx)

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
        glass.border = if (isPressed) app.arcskip.design.GlassDrawable.Border.ACTIVE else app.arcskip.design.GlassDrawable.Border.DEFAULT
        glass.setBounds(0, 0, width, height)
        glass.draw(c)
        IconView.drawAt(c, icon, w / 2f, h * 0.38f, 22f * d, d, Theme.alpha(if (isPressed) accent else Ui.TEXT, a), line)
        txt.color = Theme.alpha(Ui.DIM, a)
        txt.textSize = 9f * d
        c.drawText(label.uppercase(), w / 2f, h - 11f * d, txt)
        if (badge > 0) {
            val bx = w / 2f + 11f * d
            val by = 9f * d
            fill.color = Ui.AMBER
            c.drawCircle(bx, by, 4f * d, fill)
        }
    }
}

/** A hairline tab strip: the selected tab is a lifted white wash with bright text, the others sit quiet in the secondary ink. */
class Segmented(ctx: Context, private val labels: List<String>, private var selected: Int, private val onSelect: (Int) -> Unit) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Ui.NUMBERS
        letterSpacing = 0.12f
    }
    private val box = RectF()

    init { isClickable = true }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        setMeasuredDimension(resolveSize(suggestedMinimumWidth, wSpec), (42f * d).toInt())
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
        val hair = 1f * d
        box.set(hair / 2f, hair / 2f, w - hair / 2f, h - hair / 2f)
        fill.color = Theme.alpha(Theme.SLATE, 0.82f)
        c.drawRoundRect(box, h / 2f, h / 2f, fill)
        line.strokeWidth = hair
        line.color = Theme.HAIR_DEFAULT
        c.drawRoundRect(box, h / 2f, h / 2f, line)
        val seg = (w - 8f * d) / labels.size
        for (i in labels.indices) {
            val l = 4f * d + i * seg
            if (i == selected) {
                box.set(l, 4f * d, l + seg, h - 4f * d)
                fill.color = Theme.alpha(Theme.INK, 0.12f)
                c.drawRoundRect(box, (h - 8f * d) / 2f, (h - 8f * d) / 2f, fill)
            }
            txt.color = if (i == selected) Ui.TEXT else Ui.DIM
            txt.textSize = 11f * d
            val s = labels[i].uppercase()
            var tw = txt.measureText(s)
            if (tw > seg - 8f * d) { txt.textSize = txt.textSize * (seg - 8f * d) / tw; tw = txt.measureText(s) }
            c.drawText(s, l + seg / 2f, h / 2f - (txt.descent() + txt.ascent()) / 2f, txt)
        }
    }
}

/** An indeterminate spinner: a 1.5 dp accent arc turning round a faint ring. */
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
            duration = 1100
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
        p.strokeWidth = 1.5f * d
        p.color = Theme.HAIR_DEFAULT
        c.drawArc(r, 0f, 360f, false, p)
        p.color = Ui.ACCENT
        c.drawArc(r, angle, 80f, false, p)
    }
}

/** A flat row of a divided list, drawing its own hairline underneath unless [last]. Settings, Missions and Daily are lists of these. */
open class ListRow(ctx: Context) : LinearLayout(ctx) {
    var last = false
        set(v) { field = v; invalidate() }
    private val rulePaint = Paint().apply { color = Theme.HAIR_DEFAULT }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setWillNotDraw(false)
        val d = ctx.resources.displayMetrics.density
        setPadding((16 * d).toInt(), (14 * d).toInt(), (16 * d).toInt(), (14 * d).toInt())
    }

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        if (!last) {
            val d = resources.displayMetrics.density
            c.drawRect(16f * d, height - maxOf(1f, d), width - 16f * d, height.toFloat(), rulePaint)
        }
    }
}

/** A line in a settings list: title, one-line hint, and a switch. */
class ToggleRow(ctx: Context, title: String, hint: String, initial: Boolean, private val onChange: (Boolean) -> Unit) : ListRow(ctx) {
    private val pill = Switch(ctx, initial)

    init {
        val d = ctx.resources.displayMetrics.density
        val col = LinearLayout(ctx).apply { orientation = VERTICAL }
        col.addView(Ui.text(ctx, title, Ui.BODY, Ui.TEXT, bold = true, gravity = Gravity.START))
        if (hint.isNotEmpty()) col.addView(Ui.text(ctx, hint, Ui.LABEL, Ui.DIM, gravity = Gravity.START).also { it.setPadding(0, (3 * d).toInt(), 0, 0) })
        addView(col, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(pill, LayoutParams((44 * d).toInt(), (24 * d).toInt()).also { it.leftMargin = (12 * d).toInt() })
        isClickable = true
        contentDescription = title
        setOnClickListener {
            pill.on = !pill.on
            onChange(pill.on)
            if (Ui.haptics) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        }
    }

    /** The 44 x 24 switch: a bone pill with a void knob when on, a quiet outline with a slate knob when off. */
    class Switch(ctx: Context, initial: Boolean) : View(ctx) {
        var on = initial
            set(v) { field = v; invalidate() }
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val box = RectF()

        init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

        override fun onDraw(c: Canvas) {
            val d = resources.displayMetrics.density
            val w = width.toFloat()
            val h = height.toFloat()
            p.style = Paint.Style.FILL
            p.color = if (on) Ui.BONE else Theme.alpha(Theme.INK, 0.08f)
            box.set(0f, 0f, w, h)
            c.drawRoundRect(box, h / 2f, h / 2f, p)
            if (!on) {
                p.style = Paint.Style.STROKE
                p.strokeWidth = 1f * d
                p.color = Theme.HAIR_DEFAULT
                box.set(d / 2f, d / 2f, w - d / 2f, h - d / 2f)
                c.drawRoundRect(box, h / 2f, h / 2f, p)
            }
            p.style = Paint.Style.FILL
            p.color = if (on) Ui.VOID else Ui.DIM
            val rad = h / 2f - 4f * d
            c.drawCircle(if (on) w - h / 2f else h / 2f, h / 2f, rad, p)
        }
    }
}

/** A tappable list line: title and hint on the left, a value and a chevron on the right. */
class NavRow(ctx: Context, title: String, hint: String, value: String?, accent: Int = Ui.ACCENT, onClick: () -> Unit) : ListRow(ctx) {
    init {
        val d = ctx.resources.displayMetrics.density
        val col = LinearLayout(ctx).apply { orientation = VERTICAL }
        col.addView(Ui.text(ctx, title, Ui.BODY, Ui.TEXT, bold = true, gravity = Gravity.START))
        if (hint.isNotEmpty()) col.addView(Ui.text(ctx, hint, Ui.LABEL, Ui.DIM, gravity = Gravity.START).also { it.setPadding(0, (3 * d).toInt(), 0, 0) })
        addView(col, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (value != null) addView(Ui.text(ctx, value, Ui.LABEL + 1f, accent, bold = true).also { it.setPadding((8 * d).toInt(), 0, (4 * d).toInt(), 0) })
        val chev = IconView(ctx, Icon.BACK, Ui.FAINT)
        chev.rotation = 180f
        addView(chev, LayoutParams((20 * d).toInt(), (20 * d).toInt()))
        isClickable = true
        contentDescription = title
        setOnClickListener {
            if (Ui.haptics) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            onClick()
        }
    }
}

/** A column that is a glass card: the container of a divided list or a grouped block. */
fun glassColumn(ctx: Context, border: app.arcskip.design.GlassDrawable.Border = app.arcskip.design.GlassDrawable.Border.DEFAULT): LinearLayout = LinearLayout(ctx).apply {
    orientation = LinearLayout.VERTICAL
    background = Ui.glass(ctx, border)
}

/** A small stat: micro-label over a monospace value, on a glass card. */
fun statChip(ctx: Context, caption: String, value: String, color: Int): LinearLayout = LinearLayout(ctx).apply {
    orientation = LinearLayout.VERTICAL
    gravity = Gravity.CENTER
    val d = ctx.resources.displayMetrics.density
    setPadding((8 * d).toInt(), (12 * d).toInt(), (8 * d).toInt(), (12 * d).toInt())
    background = Ui.glass(ctx)
    addView(Ui.label(ctx, caption, Ui.DIM, Ui.MICRO))
    addView(Ui.num(ctx, value, 22f, color).also { it.setPadding(0, (4 * d).toInt(), 0, 0) })
}

/** A rounded tag with a hairline outline and monospace capitals: BEST, LEGACY, ASSISTED, a plan name. [tint] colours the outline and the text. */
class PillTag(ctx: Context, private val text: String, private val tint: Int = Ui.DIM, private val filled: Boolean = false, private val sizeSp: Float = 10f) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Ui.NUMBERS
        letterSpacing = 0.14f
    }
    private val box = RectF()

    init { contentDescription = text }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        txt.textSize = sizeSp * d
        setMeasuredDimension((txt.measureText(text.uppercase()) + 20f * d).toInt(), (sizeSp * d + 14f * d).toInt())
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val hair = 1f * d
        box.set(hair / 2f, hair / 2f, w - hair / 2f, h - hair / 2f)
        fill.color = Theme.alpha(tint, if (filled) 0.18f else 0.06f)
        c.drawRoundRect(box, h / 2f, h / 2f, fill)
        line.strokeWidth = hair
        line.color = Theme.alpha(tint, 0.55f)
        c.drawRoundRect(box, h / 2f, h / 2f, line)
        txt.textSize = sizeSp * d
        txt.color = tint
        c.drawText(text.uppercase(), w / 2f, h / 2f - (txt.descent() + txt.ascent()) / 2f, txt)
    }
}

/** A 2 dp progress bar: a faint track and a fill that is the accent when done and bone while it is filling. */
class Meter(ctx: Context, private val value: Int, private val max: Int, private val done: Boolean = value >= max && max > 0, private val tint: Int = 0) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val box = RectF()

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        setMeasuredDimension(resolveSize(suggestedMinimumWidth, wSpec), (4f * d).toInt())
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = 2f * d
        val y = (height - h) / 2f
        p.color = Theme.alpha(Theme.INK, 0.10f)
        box.set(0f, y, w, y + h)
        c.drawRoundRect(box, h / 2f, h / 2f, p)
        val f = if (max <= 0) 0f else (value.toFloat() / max).coerceIn(0f, 1f)
        if (f > 0f) {
            p.color = if (tint != 0) tint else if (done) Ui.ACCENT else Ui.BONE
            box.set(0f, y, maxOf(h, w * f), y + h)
            c.drawRoundRect(box, h / 2f, h / 2f, p)
        }
    }
}

/** The header of every screen but the first: a round Back button, the title in the middle in tracked capitals and a spacer so it stays centred. */
fun titleBar(ctx: Context, title: String, onBack: () -> Unit): LinearLayout = LinearLayout(ctx).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
    val back = RoundButton(ctx, Icon.BACK, 44f)
    back.setOnClickListener { onBack() }
    addView(back)
    addView(Ui.display(ctx, title.uppercase(), 17f, Ui.TEXT, 0.2f), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    addView(View(ctx), LinearLayout.LayoutParams(Ui.dp(ctx, 44f), Ui.dp(ctx, 44f)))
}
