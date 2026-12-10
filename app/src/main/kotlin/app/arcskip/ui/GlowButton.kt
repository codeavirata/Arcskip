package app.arcskip.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.View
import app.arcskip.design.Theme

/**
 * The one button used for actions, in the aerospace style, never a default Material button. PRIMARY is a solid cyan button with void-coloured
 * text (the one call to action of a page); HERO is the bone pill with a soft white glow, for the Home PLAY button and the Pause and Game
 * Over cards; ACCENT is a cyan hairline button (rewards: watch an ad, go and get it); SECONDARY is a hairline button with a 4 % white fill;
 * PRESTIGE is the gold hairline button for Legacy and Founder; GHOST is plain text. All but HERO have 14 dp corners.
 * An optional [icon] sits left of the label and an optional [sub] line (monospace) under it. The label is tracked capitals and shrinks to fit
 * rather than being cut off. Drawn by hand, so it scales with the screen and never shows platform chrome.
 */
class GlowButton(ctx: Context, label: String, private val kind: Kind = Kind.SECONDARY, private val icon: Icon? = null, sub: String? = null) : View(ctx) {
    enum class Kind { PRIMARY, HERO, ACCENT, SECONDARY, PRESTIGE, GHOST }

    var label: String = label
        set(v) { field = v; contentDescription = v; invalidate() }

    var sub: String? = sub
        set(v) { field = v; invalidate() }

    /** A button that looks asleep but still answers a tap (so it can explain why it is not available). */
    var dimmed = false
        set(v) { field = v; invalidate() }

    /** The height in dp; each kind has its own default. A short screen can ask for a smaller one. */
    var heightDp: Float = when (kind) { Kind.PRIMARY -> 48f; Kind.HERO -> 60f; Kind.ACCENT -> 50f; Kind.SECONDARY -> 48f; Kind.PRESTIGE -> 50f; Kind.GHOST -> 44f }
        set(v) { field = v; requestLayout() }

    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        typeface = Ui.MEDIUM
    }
    private val subTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        typeface = Ui.NUMBERS
        letterSpacing = 0.12f
    }
    private val box = RectF()

    /**
     * The tap-guard. Once armed, a tap does nothing until [guardMs] after the button first appears on screen, and a pale sweep fills the pill
     * while it waits, so a late tap from play can never spend anything. The clock starts when the view is attached, not when it is built.
     */
    private var guardMs = 0L
    private var guardArmed = false
    private var guardStarted = false
    private var guardFrom = 0L
    private var guardUntil = 0L

    /** True while the sweep is still running (or has not started because the button is not on screen yet). */
    val guarding: Boolean get() = guardArmed && (!guardStarted || SystemClock.uptimeMillis() < guardUntil)

    /** Arms the guard: the button answers taps only [ms] after it is shown. */
    fun armGuard(ms: Long) {
        guardMs = ms
        guardArmed = true
        guardStarted = false
        if (isAttachedToWindow) startGuard()
    }

    private fun startGuard() {
        guardFrom = SystemClock.uptimeMillis()
        guardUntil = guardFrom + guardMs
        guardStarted = true
        postInvalidateOnAnimation()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (guardArmed && !guardStarted) startGuard()
    }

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
        if (guarding) return false
        if (Ui.haptics) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        return super.performClick()
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val now = SystemClock.uptimeMillis()
        val sweep = if (!guardArmed) -1f else if (!guardStarted) 0f else if (now < guardUntil && guardMs > 0L) (now - guardFrom).toFloat() / guardMs else -1f
        val a = if (dimmed) 0.45f else if (sweep >= 0f) 0.62f else 1f
        val hero = kind == Kind.HERO
        val light = hero || kind == Kind.PRIMARY // the two kinds with a light fill and void ink
        val glow = if (hero) 6f * d else 0f
        val inset = glow + 1f * d
        val l = inset
        val t = (if (hero) 3f else 1f) * d + (if (isPressed) 0.7f * d else 0f)
        val r = w - inset
        val b = h - (if (hero) 3f else 1f) * d - (if (isPressed) 0.7f * d else 0f)
        val rad = if (hero) (b - t) / 2f else minOf((b - t) / 2f, 14f * d)
        var ink = Ui.TEXT
        var size = 13f
        when (kind) {
            Kind.PRIMARY -> {
                box.set(l, t, r, b)
                fill.color = Theme.alpha(Theme.mix(Ui.ACCENT, Ui.VOID, if (isPressed) 0.22f else 0f), a)
                c.drawRoundRect(box, rad, rad, fill)
                ink = Ui.VOID
                size = 13f
            }
            Kind.HERO -> {
                // a soft white glow: three faint pills growing outwards
                for (i in 3 downTo 1) {
                    box.set(l - i * 2f * d, t - i * 1.5f * d, r + i * 2f * d, b + i * 1.5f * d)
                    fill.color = Theme.alpha(Theme.INK, a * (0.035f + (3 - i) * 0.02f))
                    c.drawRoundRect(box, rad + i * 2f * d, rad + i * 2f * d, fill)
                }
                box.set(l, t, r, b)
                fill.color = Theme.alpha(if (isPressed) Ui.SILVER else Ui.BONE, a)
                c.drawRoundRect(box, rad, rad, fill)
                ink = Ui.VOID
                size = 14f
            }
            Kind.ACCENT -> {
                box.set(l, t, r, b)
                fill.color = Theme.alpha(Ui.ACCENT, a * (if (isPressed) 0.20f else 0.10f))
                c.drawRoundRect(box, rad, rad, fill)
                line.strokeWidth = 1f * d
                line.color = Theme.alpha(Theme.HAIR_ACTIVE, a)
                box.set(l + 0.5f * d, t + 0.5f * d, r - 0.5f * d, b - 0.5f * d)
                c.drawRoundRect(box, rad, rad, line)
                ink = Ui.ACCENT
            }
            Kind.SECONDARY -> {
                box.set(l, t, r, b)
                fill.color = Theme.alpha(0x0AFFFFFF, a * (if (isPressed) 2.5f else 1f))
                c.drawRoundRect(box, rad, rad, fill)
                line.strokeWidth = 1f * d
                line.color = Theme.alpha(0x2EFFFFFF, a)
                box.set(l + 0.5f * d, t + 0.5f * d, r - 0.5f * d, b - 0.5f * d)
                c.drawRoundRect(box, rad, rad, line)
            }
            Kind.PRESTIGE -> {
                box.set(l, t, r, b)
                fill.color = Theme.alpha(Ui.GOLD, a * (if (isPressed) 0.20f else 0.08f))
                c.drawRoundRect(box, rad, rad, fill)
                line.strokeWidth = 1f * d
                line.color = Theme.alpha(Theme.HAIR_GOLD, a)
                box.set(l + 0.5f * d, t + 0.5f * d, r - 0.5f * d, b - 0.5f * d)
                c.drawRoundRect(box, rad, rad, line)
                ink = Ui.GOLD
            }
            Kind.GHOST -> {
                ink = if (isPressed) Ui.TEXT else Ui.DIM
                size = 12f
            }
        }
        txt.color = Theme.alpha(ink, a)
        txt.textSize = size * d
        txt.typeface = if (kind == Kind.PRIMARY) Ui.SEMI else Ui.MEDIUM
        txt.letterSpacing = if (kind == Kind.GHOST) 0.1f else if (hero) 0.18f else 0.12f
        val shown = label.uppercase()
        val iconSize = if (icon != null) 18f * d else 0f
        val iconGap = if (icon != null) 8f * d else 0f
        val room = (r - l) - 2f * rad * 0.6f - 8f * d
        var tw = txt.measureText(shown)
        if (tw + iconSize + iconGap > room && room > 0f) {
            txt.textSize = txt.textSize * room / (tw + iconSize + iconGap)
            tw = txt.measureText(shown)
        }
        val total = iconSize + iconGap + tw
        val left = (l + r) / 2f - total / 2f
        val s = sub
        val cy = (t + b) / 2f
        if (s != null) {
            subTxt.textSize = 9.5f * d
            subTxt.color = Theme.alpha(if (light) Theme.alpha(Ui.VOID, 0.7f) else Ui.DIM, a)
            val su = s.uppercase()
            var sw = subTxt.measureText(su)
            if (sw > room && room > 0f) { subTxt.textSize = subTxt.textSize * room / sw; sw = subTxt.measureText(su) }
            c.drawText(shown, left + iconSize + iconGap, cy - 3f * d, txt)
            c.drawText(su, (l + r) / 2f - sw / 2f, cy + 13f * d, subTxt)
        } else {
            c.drawText(shown, left + iconSize + iconGap, cy - (txt.descent() + txt.ascent()) / 2f, txt)
        }
        if (icon != null) {
            IconView.drawAt(c, icon, left + iconSize / 2f, cy - (if (s != null) 8f * d else 0f), iconSize, d, Theme.alpha(ink, a), line)
        }
        if (sweep >= 0f) {
            // the guard: a pale wash grows left to right inside the pill, with a bright edge at its front
            val x = l + (r - l) * sweep
            c.save()
            box.set(l, t, r, b)
            c.clipRect(l, t, x, b)
            fill.color = Theme.alpha(if (light) Ui.VOID else Theme.INK, 0.14f)
            c.drawRoundRect(box, rad, rad, fill)
            c.restore()
            line.strokeWidth = 1f * d
            line.color = Theme.alpha(if (light) Ui.VOID else Ui.TEXT, 0.55f)
            c.drawLine(x, t + rad * 0.35f, x, b - rad * 0.35f, line)
            postInvalidateOnAnimation()
        }
    }
}
