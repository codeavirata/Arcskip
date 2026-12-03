package app.arcskip.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.HapticFeedbackConstants
import android.view.View

/** The outline every button, tab and tag shares: the cut-corner plate ([Chamfer]). The name is kept so every caller picks the new look up. */
object Slant {
    fun path(p: Path, l: Float, t: Float, r: Float, b: Float, cut: Float) = Chamfer.path(p, l, t, r, b, cut)

    /** The mirror, for a button that points back. */
    fun pathBack(p: Path, l: Float, t: Float, r: Float, b: Float, cut: Float) = Chamfer.pathBack(p, l, t, r, b, cut)
}

/**
 * The one button used for actions, in the A3 style: a cut-corner plate. PRIMARY is the glowing cyan call to action (one per screen), GOLD is
 * amber (rewards: watch an ad, get shards), SECONDARY is a navy plate with a cyan-violet edge and GHOST is plain text. An optional [icon] sits left of the label and an optional [sub] line under it. Drawn by hand, so it scales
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
        val glow = if (kind == Kind.PRIMARY || kind == Kind.GOLD) 4f * d else 0f
        val pad = 3f * d
        val l = pad + glow
        val t = pad + glow
        val r = w - pad - glow
        val b = h - pad - glow
        val shiftY = if (isPressed) 1.5f * d else 0f
        val cut = minOf(14f * d, (b - t) * 0.3f)
        var ink = Ui.TEXT
        var size = 20f
        when (kind) {
            Kind.PRIMARY, Kind.GOLD -> {
                val cyan = kind == Kind.PRIMARY
                val glowColor = if (cyan) Ui.CYAN else Ui.GOLD
                // the glow: three fading outlines grown outwards from the plate
                for (i in 3 downTo 1) {
                    val g = i * 1.6f * d
                    Slant.path(shape, l - g, t - g + shiftY, r + g, b + g + shiftY, cut + g)
                    fill.shader = null
                    fill.color = withAlpha(glowColor, a * (if (isPressed) 0.05f else 0.09f) * (4 - i))
                    c.drawPath(shape, fill)
                }
                Slant.path(shape, l, t + shiftY, r, b + shiftY, cut)
                fill.shader = if (cyan) LinearGradient(0f, t, 0f, b, intArrayOf(Ui.CYAN_HI, Ui.CYAN_MID, Ui.CYAN_LO), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
                else LinearGradient(0f, t, 0f, b, Ui.GOLD_HI, Ui.GOLD, Shader.TileMode.CLAMP)
                fill.alpha = (255 * a).toInt()
                c.drawPath(shape, fill)
                fill.shader = null
                fill.alpha = 255
                // a thin highlight along the top edge
                line.shader = null
                line.color = withAlpha(Color.WHITE, a * 0.55f)
                line.strokeWidth = 1f * d
                c.drawLine(l + cut, t + shiftY + 0.5f * d, r, t + shiftY + 0.5f * d, line)
                ink = if (cyan) Ui.NAVY else Ui.AMBER_INK
                size = if (cyan) 32f else 24f
            }
            Kind.SECONDARY -> {
                Slant.path(shape, l, t + shiftY, r, b + shiftY, cut)
                fill.shader = LinearGradient(0f, t, 0f, b, if (isPressed) Ui.EDGE else Ui.PANEL_TOP, Ui.PANEL_BOTTOM, Shader.TileMode.CLAMP)
                fill.alpha = (255 * a).toInt()
                c.drawPath(shape, fill)
                fill.shader = null
                fill.alpha = 255
                line.shader = LinearGradient(l, t, r, b, intArrayOf(Ui.EDGE_A, Ui.EDGE_B, Ui.EDGE_C), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
                line.alpha = (255 * a).toInt()
                line.strokeWidth = 1.2f * d
                c.drawPath(shape, line)
                line.shader = null
                line.alpha = 255
                size = 20f
            }
            Kind.GHOST -> {
                ink = if (isPressed) Ui.CYAN else Ui.DIM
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
            subTxt.color = withAlpha(if (kind == Kind.PRIMARY) Color.argb(200, 4, 32, 43) else if (kind == Kind.GOLD) Color.argb(200, 42, 27, 0) else Ui.DIM, a)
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
