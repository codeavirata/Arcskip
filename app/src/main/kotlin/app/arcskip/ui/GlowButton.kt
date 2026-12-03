package app.arcskip.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.HapticFeedbackConstants
import android.view.View

/**
 * The one button used for actions. PRIMARY is the cyan-to-violet call to action, GOLD is for rewards (watch an ad, new best), SECONDARY
 * is glass with a gradient hairline and GHOST is plain text. An optional [icon] sits left of the label and an optional [sub] line sits
 * under it. Drawn by hand, so it scales with the screen and never shows platform chrome.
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

    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
    }
    private val subTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }
    private val box = RectF()
    private val glow = RectF()
    private val tmpPath = Path()
    private val tmpRect = RectF()

    init {
        contentDescription = label
        isClickable = true
        isFocusable = true
        minimumHeight = (heightDp() * d).toInt()
    }

    private fun heightDp(): Float = when (kind) { Kind.PRIMARY, Kind.GOLD -> 64f; Kind.SECONDARY -> 52f; Kind.GHOST -> 44f }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val w = resolveSize(suggestedMinimumWidth, wSpec)
        setMeasuredDimension(w, (heightDp() * d).toInt())
    }

    override fun setPressed(pressed: Boolean) {
        super.setPressed(pressed)
        val s = if (pressed) 0.97f else 1f
        scaleX = s
        scaleY = s
        invalidate()
    }

    override fun performClick(): Boolean {
        if (Ui.haptics) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        return super.performClick()
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val pad = 6f * d
        box.set(pad, pad, w - pad, h - pad)
        val r = (h - 2 * pad) / 2f * (if (kind == Kind.SECONDARY) 0.62f else 0.5f) + 4f * d
        val a = if (dimmed) 0.45f else 1f
        var ink = Ui.TEXT
        var size = 15f
        when (kind) {
            Kind.PRIMARY, Kind.GOLD -> {
                val c0 = if (kind == Kind.PRIMARY) Ui.CYAN else Ui.GOLD
                val c1 = if (kind == Kind.PRIMARY) Ui.VIOLET else android.graphics.Color.rgb(255, 140, 60)
                for (i in 3 downTo 1) {
                    glow.set(box.left - i * 2.5f * d, box.top - i * 2.5f * d, box.right + i * 2.5f * d, box.bottom + i * 2.5f * d)
                    fill.shader = null
                    fill.color = ((26 * a / i).toInt() shl 24) or (c0 and 0x00FFFFFF)
                    c.drawRoundRect(glow.left, glow.top, glow.right, glow.bottom, r + i * 2.5f * d, r + i * 2.5f * d, fill)
                }
                fill.shader = LinearGradient(box.left, 0f, box.right, 0f, c0, c1, Shader.TileMode.CLAMP)
                fill.alpha = (255 * a).toInt()
                c.drawRoundRect(box.left, box.top, box.right, box.bottom, r, r, fill)
                // a highlight along the top edge
                fill.shader = LinearGradient(0f, box.top, 0f, box.top + (box.bottom - box.top) * 0.5f, 0x55FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
                c.drawRoundRect(box.left, box.top, box.right, box.bottom, r, r, fill)
                fill.shader = null
                line.shader = null
                line.color = 0x66FFFFFF
                line.strokeWidth = 1.2f * d
                c.drawRoundRect(box.left, box.top, box.right, box.bottom, r, r, line)
                ink = Ui.NAVY
                size = 19f
            }
            Kind.SECONDARY -> {
                fill.shader = LinearGradient(0f, box.top, 0f, box.bottom, if (isPressed) 0x58B4C8FF else 0x34B4C8FF, if (isPressed) 0x34B4C8FF else 0x16A0B4FF, Shader.TileMode.CLAMP)
                c.drawRoundRect(box.left, box.top, box.right, box.bottom, r, r, fill)
                fill.shader = null
                line.shader = LinearGradient(box.left, 0f, box.right, 0f, Ui.CYAN, Ui.VIOLET, Shader.TileMode.CLAMP)
                line.alpha = (150 * a).toInt()
                line.strokeWidth = 1.4f * d
                c.drawRoundRect(box.left, box.top, box.right, box.bottom, r, r, line)
                line.shader = null
                size = 14f
            }
            Kind.GHOST -> {
                ink = if (isPressed) Ui.CYAN else Ui.DIM
                size = 13f
            }
        }
        txt.color = ink
        txt.textSize = size * d
        txt.letterSpacing = if (kind == Kind.GHOST) 0.08f else 0.1f
        if (dimmed) txt.alpha = (txt.alpha * 0.6f).toInt()
        val iconSize = if (icon != null) 22f * d else 0f
        val iconGap = if (icon != null) 10f * d else 0f
        val tw = txt.measureText(label)
        val total = iconSize + iconGap + tw
        val left = (w - total) / 2f
        val s = sub
        val cy = h / 2f
        val ty: Float
        if (s != null) {
            subTxt.textSize = 11f * d
            subTxt.color = if (kind == Kind.PRIMARY || kind == Kind.GOLD) 0xB0071230.toInt() else Ui.DIM
            ty = cy - 1f * d
            c.drawText(label, left + iconSize + iconGap, ty, txt)
            c.drawText(s, left + iconSize + iconGap, cy + 15f * d, subTxt)
        } else {
            ty = cy - (txt.descent() + txt.ascent()) / 2f
            c.drawText(label, left + iconSize + iconGap, ty, txt)
        }
        if (icon != null) {
            c.save()
            c.translate(left, cy - iconSize / 2f)
            c.scale(iconSize / 24f, iconSize / 24f)
            IconView.draw(c, icon, if (dimmed) ink and 0x99FFFFFF.toInt() else ink, line, tmpPath, tmpRect)
            c.restore()
        }
    }
}
