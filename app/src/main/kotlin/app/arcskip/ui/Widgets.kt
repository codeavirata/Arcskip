package app.arcskip.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout

/** A round glass button with an icon: back, settings, help, and the row under Game Over. [primary] makes it the gradient call to action. */
class RoundButton(ctx: Context, private val icon: Icon, private val sizeDp: Float = 48f, private val primary: Boolean = false) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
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
        scaleX = if (pressed) 0.94f else 1f
        scaleY = scaleX
        invalidate()
    }

    override fun performClick(): Boolean {
        if (Ui.haptics) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        return super.performClick()
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f
        val cy = h / 2f
        val rad = minOf(w, h) / 2f - 4f * d
        if (primary) {
            for (i in 3 downTo 1) {
                fill.shader = null
                fill.color = (26 / i shl 24) or (Ui.CYAN and 0x00FFFFFF)
                c.drawCircle(cx, cy, rad + i * 2.5f * d, fill)
            }
            fill.shader = LinearGradient(0f, 0f, w, h, Ui.CYAN, Ui.VIOLET, Shader.TileMode.CLAMP)
            c.drawCircle(cx, cy, rad, fill)
            fill.shader = null
        } else {
            fill.shader = LinearGradient(0f, cy - rad, 0f, cy + rad, if (isPressed) 0x58B4C8FF else 0x34B4C8FF, 0x16A0B4FF, Shader.TileMode.CLAMP)
            c.drawCircle(cx, cy, rad, fill)
            fill.shader = null
            line.color = 0x55B4C8FF
            line.strokeWidth = 1.2f * d
            c.drawCircle(cx, cy, rad, line)
        }
        val s = rad * 1.05f
        c.save()
        c.translate(cx - s / 2f, cy - s / 2f)
        c.scale(s / 24f, s / 24f)
        IconView.draw(c, icon, if (primary) Ui.NAVY else Ui.TEXT, line, tmpPath, tmpRect)
        c.restore()
    }
}

/** A glass tile with an icon over a caption: the three entry points on the home screen. */
class Tile(ctx: Context, private val icon: Icon, private val caption: String, private val accent: Int, private val heightDp: Float = 92f) : View(ctx) {
    var dimmed = false
        set(v) { field = v; invalidate() }
    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        letterSpacing = 0.14f
    }
    private val tmpPath = Path()
    private val tmpRect = RectF()
    private val box = RectF()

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
        scaleX = if (pressed) 0.96f else 1f
        scaleY = scaleX
        invalidate()
    }

    override fun performClick(): Boolean {
        if (Ui.haptics) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        return super.performClick()
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val pad = 4f * d
        box.set(pad, pad, w - pad, h - pad)
        val r = 20f * d
        val a = if (dimmed) 0.5f else 1f
        fill.shader = LinearGradient(0f, box.top, 0f, box.bottom, if (isPressed) 0x58B4C8FF else 0x34B4C8FF, 0x14A0B4FF, Shader.TileMode.CLAMP)
        c.drawRoundRect(box.left, box.top, box.right, box.bottom, r, r, fill)
        fill.shader = null
        line.color = (accent and 0x00FFFFFF) or ((120 * a).toInt() shl 24)
        line.strokeWidth = 1.2f * d
        c.drawRoundRect(box.left, box.top, box.right, box.bottom, r, r, line)
        val isz = 30f * d
        c.save()
        c.translate((w - isz) / 2f, 16f * d)
        c.scale(isz / 24f, isz / 24f)
        IconView.draw(c, icon, (accent and 0x00FFFFFF) or ((255 * a).toInt() shl 24), line, tmpPath, tmpRect)
        c.restore()
        txt.color = Ui.TEXT and 0x00FFFFFF or ((235 * a).toInt() shl 24)
        txt.textSize = 11.5f * d
        c.drawText(caption, w / 2f, h - 16f * d, txt)
    }
}

/** A tab strip: the selected segment is a gradient pill. */
class Segmented(ctx: Context, private val labels: List<String>, private var selected: Int, private val onSelect: (Int) -> Unit) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        letterSpacing = 0.1f
    }
    private val box = RectF()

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
        box.set(1f * d, 1f * d, w - 1f * d, h - 1f * d)
        fill.color = 0x20A0B4FF
        c.drawRoundRect(box.left, box.top, box.right, box.bottom, h / 2f, h / 2f, fill)
        line.color = 0x44B4C8FF
        line.strokeWidth = 1f * d
        c.drawRoundRect(box.left, box.top, box.right, box.bottom, h / 2f, h / 2f, line)
        val seg = (w - 8f * d) / labels.size
        for (i in labels.indices) {
            val l = 4f * d + seg * i
            if (i == selected) {
                fill.shader = LinearGradient(l, 0f, l + seg, 0f, Ui.CYAN, Ui.VIOLET, Shader.TileMode.CLAMP)
                c.drawRoundRect(l, 4f * d, l + seg, h - 4f * d, (h - 8f * d) / 2f, (h - 8f * d) / 2f, fill)
                fill.shader = null
            }
            txt.color = if (i == selected) Ui.NAVY else Ui.DIM
            txt.textSize = 11.5f * d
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
            p.color = if (on) Ui.CYAN else Color.argb(90, 150, 160, 200)
            c.drawRoundRect(0f, 0f, w, h, h / 2, h / 2, p)
            p.color = if (on) Ui.NAVY else Color.WHITE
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

/** A small stat: caption over a value, on glass. */
fun statChip(ctx: Context, caption: String, value: String, color: Int): LinearLayout = LinearLayout(ctx).apply {
    orientation = LinearLayout.VERTICAL
    gravity = Gravity.CENTER
    val d = ctx.resources.displayMetrics.density
    setPadding((8 * d).toInt(), (10 * d).toInt(), (8 * d).toInt(), (10 * d).toInt())
    background = Ui.glass(ctx, 14f, accent = Color.argb(50, 150, 175, 255), fillTop = Color.argb(30, 170, 190, 255), fillBottom = Color.argb(12, 120, 140, 230))
    addView(Ui.label(ctx, caption, Ui.FAINT, Ui.MICRO))
    addView(Ui.text(ctx, value, 17f, color, bold = true).also { it.setPadding(0, (4 * d).toInt(), 0, 0) })
}

/** The header of every screen but the first: a round Back button, the title in the middle and a spacer so the title stays centred. */
fun titleBar(ctx: Context, title: String, onBack: () -> Unit): LinearLayout = LinearLayout(ctx).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
    val back = RoundButton(ctx, Icon.BACK, 44f)
    back.setOnClickListener { onBack() }
    addView(back)
    addView(Ui.text(ctx, title.uppercase(), 18f, Ui.TEXT, bold = true, spacing = 0.18f), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    addView(View(ctx), LinearLayout.LayoutParams(Ui.dp(ctx, 44f), Ui.dp(ctx, 44f)))
}
