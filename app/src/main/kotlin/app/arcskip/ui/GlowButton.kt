package app.arcskip.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.HapticFeedbackConstants
import android.view.View

/** The shape every button, tab and tag shares: a parallelogram that leans right by [cut], like a speed line. */
object Slant {
    /** Leaning right: the top edge is shifted right and the bottom edge left. */
    fun path(p: Path, l: Float, t: Float, r: Float, b: Float, cut: Float) {
        p.reset()
        p.moveTo(l + cut, t); p.lineTo(r, t); p.lineTo(r - cut, b); p.lineTo(l, b); p.close()
    }

    /** Leaning left (the mirror), for a button that points back. */
    fun pathBack(p: Path, l: Float, t: Float, r: Float, b: Float, cut: Float) {
        p.reset()
        p.moveTo(l, t); p.lineTo(r - cut, t); p.lineTo(r, b); p.lineTo(l + cut, b); p.close()
    }
}

/**
 * The one button used for actions, in the arcade-black style: a leaning plate with a hard offset shadow. PRIMARY is yellow with a red
 * shadow (the one call to action of a screen), GOLD is cyan (rewards: watch an ad, go and get it), SECONDARY is a dark plate with an
 * edge and GHOST is plain text. An optional [icon] sits left of the label and an optional [sub] line under it. Drawn by hand, so it scales
 * with the screen and never shows platform chrome. The label shrinks to fit rather than being cut off.
 */
class GlowButton(ctx: Context, label: String, private val kind: Kind = Kind.SECONDARY, private val icon: Icon? = null, sub: String? = null) : View(ctx) {
    enum class Kind { PRIMARY, GOLD, SECONDARY, GHOST }

    var label: String = label
        set(v) { field = v; contentDescription = v; invalidate() }

    var sub: String? = sub
        set(v) { field = v; invalidate() }

    /** A button that looks asleep but still answers a tap (so it can explain why it is not available). */
    var dimmed = false
        set(v) { field = v; invalidate() }

    /** The height in dp; each kind has its own default. A short screen can ask for a smaller one. */
    var heightDp: Float = when (kind) { Kind.PRIMARY -> 76f; Kind.GOLD -> 64f; Kind.SECONDARY -> 56f; Kind.GHOST -> 44f }
        set(v) { field = v; requestLayout() }

    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.MITER }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD_ITALIC)
    }
    private val subTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        letterSpacing = 0.14f
    }
    private val shape = Path()
    private val tmpPath = Path()
    private val tmpRect = RectF()

    init {
        contentDescription = label
        isClickable = true
        isFocusable = true
    }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val w = resolveSize(suggestedMinimumWidth, wSpec)
        setMeasuredDimension(w, (heightDp * d).toInt())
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
        val a = if (dimmed) 0.45f else 1f
        val off = (if (kind == Kind.PRIMARY || kind == Kind.GOLD) 5f else if (kind == Kind.SECONDARY) 3f else 0f) * d
        val press = if (isPressed) off * 0.7f else 0f
        val pad = 3f * d
        val l = pad + press
        val t = pad + press
        val r = w - pad - off + press
        val b = h - pad - off + press
        val cut = minOf(14f * d, (b - t) * 0.3f)
        var ink = Ui.TEXT
        var size = 20f
        when (kind) {
            Kind.PRIMARY, Kind.GOLD -> {
                val face = if (kind == Kind.PRIMARY) Ui.GOLD else Ui.CYAN
                val shade = if (kind == Kind.PRIMARY) Ui.RED else Color.rgb(11, 107, 120)
                Slant.path(shape, l - press + off, t - press + off, r - press + off, b - press + off, cut)
                fill.color = withAlpha(shade, a)
                c.drawPath(shape, fill)
                Slant.path(shape, l, t, r, b, cut)
                fill.color = withAlpha(face, a)
                c.drawPath(shape, fill)
                ink = Ui.BLACK
                size = if (kind == Kind.PRIMARY) 32f else 24f
            }
            Kind.SECONDARY -> {
                Slant.path(shape, l - press + off, t - press + off, r - press + off, b - press + off, cut)
                fill.color = withAlpha(Color.rgb(40, 40, 40), a)
                c.drawPath(shape, fill)
                Slant.path(shape, l, t, r, b, cut)
                fill.color = withAlpha(if (isPressed) Color.rgb(40, 40, 40) else Ui.PLATE, a)
                c.drawPath(shape, fill)
                line.color = withAlpha(Color.rgb(90, 90, 90), a)
                line.strokeWidth = 1.2f * d
                c.drawPath(shape, line)
                size = 20f
            }
            Kind.GHOST -> {
                ink = if (isPressed) Ui.GOLD else Ui.DIM
                size = 14f
                txt.typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            }
        }
        txt.color = withAlpha(ink, a)
        txt.textSize = size * d
        txt.letterSpacing = if (kind == Kind.GHOST) 0.1f else 0.06f
        val iconSize = if (icon != null) (if (kind == Kind.PRIMARY) 28f else 22f) * d else 0f
        val iconGap = if (icon != null) 10f * d else 0f
        val room = (r - l) - 2f * cut - 8f * d
        var tw = txt.measureText(label)
        if (tw + iconSize + iconGap > room && room > 0f) {
            txt.textSize = txt.textSize * room / (tw + iconSize + iconGap)
            tw = txt.measureText(label)
        }
        val total = iconSize + iconGap + tw
        val left = l + ((r - l) - total) / 2f
        val s = sub
        val cy = (t + b) / 2f
        if (s != null) {
            subTxt.textSize = 10.5f * d
            subTxt.color = withAlpha(if (kind == Kind.PRIMARY || kind == Kind.GOLD) Color.argb(190, 0, 0, 0) else Ui.DIM, a)
            c.drawText(label, left + iconSize + iconGap, cy - 2f * d, txt)
            val sw = subTxt.measureText(s.uppercase())
            c.drawText(s.uppercase(), (l + r) / 2f - sw / 2f, cy + 16f * d, subTxt)
        } else {
            c.drawText(label, left + iconSize + iconGap, cy - (txt.descent() + txt.ascent()) / 2f, txt)
        }
        if (icon != null) {
            c.save()
            c.translate(left, cy - iconSize / 2f - (if (s != null) 8f * d else 0f))
            c.scale(iconSize / 24f, iconSize / 24f)
            IconView.draw(c, icon, withAlpha(ink, a), line, tmpPath, tmpRect)
            c.restore()
        }
    }

    private fun withAlpha(color: Int, a: Float): Int = (((Color.alpha(color) * a).toInt()) shl 24) or (color and 0x00FFFFFF)
}
