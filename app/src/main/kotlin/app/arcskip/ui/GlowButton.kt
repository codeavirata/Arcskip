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
 * The one button used for actions: a raised key with an edge under its face that sinks when it is pressed, never a default Material button.
 * PRIMARY and HERO are ignition orange with void ink, the one main action of a page (HERO is the tall one: Play, Resume, Play again); ACCENT is
 * a cyan-washed key for rewards; SECONDARY a lifted indigo key; PRESTIGE a gold-washed key for Legacy and Founder; GHOST is plain text;
 * PLATFORM is a white key for another company's sign-in, with its own [badge].
 * An optional [icon] sits left of the label and an optional [sub] line under it. The label shrinks to fit rather than being cut off.
 */
class GlowButton(ctx: Context, label: String, private val kind: Kind = Kind.SECONDARY, private val icon: Icon? = null, sub: String? = null) : View(ctx) {
    enum class Kind { PRIMARY, HERO, ACCENT, SECONDARY, PRESTIGE, GHOST, PLATFORM }

    var label: String = label
        set(v) { field = v; contentDescription = v; invalidate() }

    var sub: String? = sub
        set(v) { field = v; invalidate() }

    /** A button that looks asleep but still answers a tap (so it can explain why it is not available). */
    var dimmed = false
        set(v) { field = v; invalidate() }

    /** A picture left of the label in place of an icon, drawn in its own colours. */
    var badge: android.graphics.drawable.Drawable? = null
        set(v) { field = v; invalidate() }

    /** The height in dp; each kind has its own default. A short screen can ask for a smaller one. */
    var heightDp: Float = when (kind) { Kind.PRIMARY -> 58f; Kind.HERO -> 72f; Kind.ACCENT, Kind.SECONDARY, Kind.PRESTIGE, Kind.PLATFORM -> 54f; Kind.GHOST -> 48f }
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
        val light = hero || kind == Kind.PRIMARY // the two kinds with a bright face and void ink
        val lip = if (kind == Kind.GHOST) 0f else (if (hero) 6f else 4f) * d
        val sink = if (isPressed) lip * 0.75f else 0f // the face moves down onto its edge; the button's own bounds never change
        val l = 0f
        val r = w
        val t = sink
        val b = h - lip + sink
        val rad = minOf((b - t) / 2f, (if (hero) 24f else 18f) * d)
        val face: Int
        val edge: Int
        val ink: Int
        when (kind) {
            Kind.PRIMARY, Kind.HERO -> { face = Ui.IGNITION; edge = Theme.IGNITION_LIP; ink = Ui.VOID }
            Kind.ACCENT -> { face = Theme.mix(Theme.SLATE, Ui.ACCENT, 0.30f); edge = Theme.mix(Theme.VOID_EDGE, Ui.ACCENT, 0.24f); ink = Theme.mix(Ui.ACCENT, Ui.TEXT, 0.55f) }
            Kind.PRESTIGE -> { face = Theme.mix(Theme.SLATE, Ui.GOLD, 0.26f); edge = Theme.mix(Theme.VOID_EDGE, Ui.GOLD, 0.26f); ink = Theme.mix(Ui.GOLD, Ui.TEXT, 0.35f) }
            Kind.SECONDARY -> { face = Theme.SLATE_LIFT; edge = Theme.mix(Theme.SLATE_LIFT, Theme.VOID_EDGE, 0.55f); ink = Ui.TEXT }
            Kind.PLATFORM -> { face = Ui.BONE; edge = Theme.mix(Ui.BONE, Theme.SLATE_LIFT, 0.45f); ink = Ui.VOID }
            Kind.GHOST -> { face = 0; edge = 0; ink = if (isPressed) Ui.TEXT else Theme.mix(Ui.DIM, Ui.TEXT, 0.3f) }
        }
        if (kind != Kind.GHOST) {
            box.set(l, h - lip - (b - t) + lip, r, h)
            fill.color = Theme.alpha(edge, a)
            c.drawRoundRect(box, rad, rad, fill)
            box.set(l, t, r, b)
            fill.color = Theme.alpha(face, a)
            c.drawRoundRect(box, rad, rad, fill)
        }
        txt.color = Theme.alpha(ink, a)
        txt.textSize = (when (kind) { Kind.HERO -> 21f; Kind.PRIMARY -> 15.5f; else -> 15f }) * d
        txt.typeface = if (light) Ui.SEMI else Ui.MEDIUM
        txt.letterSpacing = 0f
        val shown = label
        val pic = badge
        val iconSize = if (icon != null || pic != null) (if (hero || pic != null) 24f else 20f) * d else 0f
        val iconGap = if (icon != null || pic != null) 8f * d else 0f
        val room = (r - l) - 24f * d
        var tw = txt.measureText(shown)
        if (tw + iconSize + iconGap > room && room > 0f) {
            txt.textSize = txt.textSize * (room - iconSize - iconGap) / tw
            tw = txt.measureText(shown)
        }
        val total = iconSize + iconGap + tw
        val left = (l + r) / 2f - total / 2f
        val s = sub
        val cy = (t + b) / 2f
        if (s != null) {
            subTxt.textSize = 12f * d
            subTxt.color = Theme.alpha(if (light) Theme.alpha(Ui.VOID, 0.82f) else Theme.mix(Ui.DIM, Ui.TEXT, 0.25f), a)
            var sw = subTxt.measureText(s)
            if (sw > room && room > 0f) { subTxt.textSize = subTxt.textSize * room / sw; sw = subTxt.measureText(s) }
            c.drawText(shown, left + iconSize + iconGap, cy - 2f * d, txt)
            c.drawText(s, (l + r) / 2f - sw / 2f, cy + 14f * d, subTxt)
        } else {
            c.drawText(shown, left + iconSize + iconGap, cy - (txt.descent() + txt.ascent()) / 2f, txt)
        }
        if (pic != null) {
            val top = cy - iconSize / 2f
            pic.setBounds(left.toInt(), top.toInt(), (left + iconSize).toInt(), (top + iconSize).toInt())
            pic.setAlpha((255 * a).toInt())
            pic.draw(c)
        } else if (icon != null) {
            IconView.drawAt(c, icon, left + iconSize / 2f, cy - (if (s != null) 7f * d else 0f), iconSize, d, Theme.alpha(ink, a), line)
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
            if (x > l + rad && x < r - rad) c.drawLine(x, t + rad * 0.35f, x, b - rad * 0.35f, line)
            postInvalidateOnAnimation()
        }
    }
}
