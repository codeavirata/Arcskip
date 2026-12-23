package app.arcskip.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import app.arcskip.design.Theme

/** A round button with an icon: settings, sound, share. The touch area is at least 48 dp. [primary] makes it the ignition disc. */
class RoundButton(ctx: Context, private val icon: Icon, private val sizeDp: Float = 48f, private val primary: Boolean = false) : View(ctx) {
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
        fill.color = if (primary) (if (isPressed) Theme.IGNITION_LIP else Ui.IGNITION) else if (isPressed) Theme.mix(Theme.SLATE_LIFT, Ui.ACCENT, 0.3f) else Theme.SLATE_LIFT
        c.drawCircle(cx, cy, r, fill)
        IconView.drawAt(c, icon, cx, cy, 22f * d, d, if (primary) Ui.VOID else Ui.TEXT, line)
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
        setPadding((18 * d).toInt(), (13 * d).toInt(), (18 * d).toInt(), (13 * d).toInt())
        minimumHeight = (56 * d).toInt()
    }

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        if (!last) {
            val d = resources.displayMetrics.density
            c.drawRect(18f * d, height - maxOf(1f, d), width - 18f * d, height.toFloat(), rulePaint)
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
        addView(pill, LayoutParams((52 * d).toInt(), (30 * d).toInt()).also { it.leftMargin = (12 * d).toInt() })
        isClickable = true
        describe(title)
        setOnClickListener {
            pill.on = !pill.on
            describe(title)
            onChange(pill.on)
            if (Ui.haptics) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        }
    }

    private fun describe(title: String) { contentDescription = title + (if (pill.on) ", on" else ", off") }

    /** The 52 x 30 capsule switch: cyan with a void knob when on, slate with a grey knob when off. */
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
            p.color = if (on) Ui.ACCENT else SLATE_OFF
            box.set(0f, 0f, w, h)
            c.drawRoundRect(box, h / 2f, h / 2f, p)
            p.color = if (on) Ui.VOID else KNOB_OFF
            val rad = h / 2f - 4f * d
            c.drawCircle(if (on) w - h / 2f else h / 2f, h / 2f, rad, p)
        }

        private companion object {
            val SLATE_OFF = Color.rgb(62, 71, 110)
            val KNOB_OFF = Color.rgb(203, 213, 225)
        }
    }
}

/** A tappable list line: title and hint on the left, a value and a chevron on the right. */
class NavRow(ctx: Context, title: String, hint: String, value: String?, accent: Int = Ui.ACCENT, badge: String? = null, onClick: () -> Unit) : ListRow(ctx) {
    init {
        val d = ctx.resources.displayMetrics.density
        val col = LinearLayout(ctx).apply { orientation = VERTICAL }
        col.addView(Ui.text(ctx, title, Ui.BODY, Ui.TEXT, bold = true, gravity = Gravity.START))
        if (hint.isNotEmpty()) col.addView(Ui.text(ctx, hint, Ui.LABEL, Ui.DIM, gravity = Gravity.START).also { it.setPadding(0, (3 * d).toInt(), 0, 0) })
        addView(col, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (badge != null) addView(PillTag(ctx, badge, accent, sizeSp = 11.5f), LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.leftMargin = (8 * d).toInt() })
        if (value != null) addView(Ui.text(ctx, value, Ui.LABEL + 1f, accent, bold = true).also { it.typeface = Ui.NUMBERS; it.setPadding((8 * d).toInt(), 0, (4 * d).toInt(), 0) })
        val chev = IconView(ctx, Icon.BACK, Ui.FAINT)
        chev.rotation = 180f
        addView(chev, LayoutParams((20 * d).toInt(), (20 * d).toInt()))
        isClickable = true
        contentDescription = if (value != null) "$title, $value" else title
        Ui.pressable(this)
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

/** A small stat: caption over a value, on a lifted tile. */
fun statChip(ctx: Context, caption: String, value: String, color: Int): LinearLayout = LinearLayout(ctx).apply {
    orientation = LinearLayout.VERTICAL
    gravity = Gravity.CENTER
    val d = ctx.resources.displayMetrics.density
    setPadding((8 * d).toInt(), (12 * d).toInt(), (8 * d).toInt(), (12 * d).toInt())
    background = Ui.swatch(ctx, Theme.SLATE_LIFT, 16f)
    addView(Ui.label(ctx, caption, Ui.DIM, Ui.MICRO))
    addView(Ui.num(ctx, value, 22f, color).also { it.setPadding(0, (4 * d).toInt(), 0, 0) })
}

/** A rounded tag on a wash of its [tint]: Best, Legacy, Assisted, a plan name. */
class PillTag(ctx: Context, private val text: String, private val tint: Int = Ui.DIM, private val filled: Boolean = false, sizeSp: Float = 12f) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Ui.NUMBERS
    }
    private val box = RectF()

    private val sizeSp = maxOf(sizeSp, 11.5f)

    init { contentDescription = text }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        txt.textSize = this.sizeSp * d
        setMeasuredDimension((txt.measureText(text) + 20f * d).toInt(), (sizeSp * d + 12f * d).toInt())
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        box.set(0f, 0f, w, h)
        fill.color = Theme.alpha(tint, if (filled) 0.30f else 0.16f)
        c.drawRoundRect(box, h / 2f, h / 2f, fill)
        txt.textSize = sizeSp * d
        txt.color = tint
        c.drawText(text, w / 2f, h / 2f - (txt.descent() + txt.ascent()) / 2f, txt)
    }
}

/** A 6 dp progress bar: a faint track and a fill that is the accent when done and bone while it is filling. */
class Meter(ctx: Context, private val value: Int, private val max: Int, private val done: Boolean = value >= max && max > 0, private val tint: Int = 0) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val box = RectF()

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        setMeasuredDimension(resolveSize(suggestedMinimumWidth, wSpec), (6f * d).toInt())
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = 6f * d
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
