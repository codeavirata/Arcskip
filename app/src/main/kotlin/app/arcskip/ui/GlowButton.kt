package app.arcskip.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.HapticFeedbackConstants
import android.view.View

/** A rounded neon button drawn by hand: PRIMARY is a cyan-to-violet gradient with a glow, SECONDARY is glass with a thin border, GHOST is text. */
class GlowButton(ctx: Context, label: String, private val kind: Kind = Kind.SECONDARY) : View(ctx) {
    enum class Kind { PRIMARY, SECONDARY, GHOST }

    var label: String = label
        set(v) { field = v; invalidate() }

    /** A button that looks asleep but still answers a tap (so it can explain why it is not available). */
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
    private val box = RectF()
    private val glow = RectF()

    init {
        isClickable = true
        isFocusable = true
        minimumHeight = (heightDp() * d).toInt()
    }

    private fun heightDp(): Float = when (kind) { Kind.PRIMARY -> 66f; Kind.SECONDARY -> 54f; Kind.GHOST -> 44f }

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
        val r = 18f * d
        val a = if (dimmed) 0.45f else 1f
        when (kind) {
            Kind.PRIMARY -> {
                for (i in 3 downTo 1) {
                    glow.set(box.left - i * 2.5f * d, box.top - i * 2.5f * d, box.right + i * 2.5f * d, box.bottom + i * 2.5f * d)
                    fill.shader = null
                    fill.color = ((26 * a / i).toInt() shl 24) or (Ui.CYAN and 0x00FFFFFF)
                    c.drawRoundRect(glow, r + i * 2.5f * d, r + i * 2.5f * d, fill)
                }
                fill.shader = LinearGradient(box.left, 0f, box.right, 0f, Ui.CYAN, Ui.VIOLET, Shader.TileMode.CLAMP)
                fill.alpha = (255 * a).toInt()
                c.drawRoundRect(box, r, r, fill)
                fill.shader = null
                line.color = 0x66FFFFFF
                line.strokeWidth = 1.2f * d
                c.drawRoundRect(box, r, r, line)
                txt.color = Ui.NAVY
                txt.textSize = 20f * d
            }
            Kind.SECONDARY -> {
                fill.shader = null
                fill.color = if (isPressed) 0x40A0B4FF else 0x24A0B4FF
                c.drawRoundRect(box, r, r, fill)
                line.shader = LinearGradient(box.left, 0f, box.right, 0f, Ui.CYAN, Ui.VIOLET, Shader.TileMode.CLAMP)
                line.alpha = (170 * a).toInt()
                line.strokeWidth = 1.6f * d
                c.drawRoundRect(box, r, r, line)
                line.shader = null
                txt.color = Ui.TEXT
                txt.textSize = 15f * d
            }
            Kind.GHOST -> {
                txt.color = if (isPressed) Ui.CYAN else Ui.DIM
                txt.textSize = 13f * d
            }
        }
        if (dimmed) txt.alpha = (txt.alpha * 0.6f).toInt()
        val y = h / 2f - (txt.descent() + txt.ascent()) / 2f
        c.drawText(label, w / 2f, y, txt)
    }
}
