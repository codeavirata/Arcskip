package app.arcskip.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import app.arcskip.design.GlassDrawable
import app.arcskip.design.Theme

/**
 * The screens' design system, on the "Orbit" tokens in [Theme]: a deep-space void, solid indigo panels, ignition orange for the one main
 * action of a page, cyan for progress and selection, and gold kept for prestige only (Legacy, Best, Skip). Spacing is a 4 dp grid. Titles and
 * scores are in Unbounded, everything that is read is in Figtree, in sentence case and never smaller than [MICRO]. Digits are tabular in both.
 */
object Ui {
    val VOID = Theme.VOID_EDGE
    val NAVY = Theme.VOID_EDGE // ink on light fills (the name is kept from the older palette)
    val IGNITION = Theme.IGNITION
    val BLACK = Theme.VOID_EDGE
    val ACCENT = Theme.ACCENT
    val CYAN = Theme.ACCENT
    val VIOLET = Theme.INK
    val RED = Theme.HAZARD_RED
    val PINK = Theme.HAZARD_RED
    val AMBER = Theme.HAZARD_AMBER
    /** Prestige only: Legacy, Best, Skip, Founder. Never a button, a progress bar or a plain number. */
    val GOLD = Theme.GOLD
    val SILVER = Color.rgb(203, 213, 225)
    val BRONZE = Color.rgb(184, 142, 108)
    val GREEN = Theme.ACCENT
    val TEXT = Theme.INK
    val DIM = Theme.SECONDARY
    val FAINT = Color.rgb(131, 144, 172)
    val INK = Theme.SLATE // panels
    val PLATE = Theme.SLATE_LIFT // buttons and tabs
    val EDGE = Theme.HAIR_DEFAULT // hairlines
    val BONE = Color.rgb(248, 250, 252) // the orb, and a filled progress tip

    const val DISPLAY = 56f
    const val TITLE = 24f
    const val BODY = 15f
    const val LABEL = 12f
    const val MICRO = 12f

    /** Set from the settings screen; buttons read it when they are tapped. */
    @Volatile var haptics = true

    fun dp(ctx: Context, v: Float): Int = (v * ctx.resources.displayMetrics.density + 0.5f).toInt()

    val REGULAR: Typeface get() = Theme.text
    val MEDIUM: Typeface get() = Theme.strong
    val SEMI: Typeface get() = Theme.display
    val NUMBERS: Typeface get() = Theme.strong

    /** Dims a tappable view while a finger is on it, for rows and cards that do not draw their own pressed state. */
    fun <T : View> pressable(v: T): T {
        v.setOnTouchListener { t, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> t.alpha = 0.65f
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> t.animate().alpha(1f).setDuration(140).start()
            }
            false
        }
        return v
    }

    fun text(
        ctx: Context,
        s: String,
        sizeSp: Float,
        color: Int = TEXT,
        bold: Boolean = false,
        spacing: Float = 0f,
        gravity: Int = Gravity.CENTER,
    ): TextView = TextView(ctx).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, maxOf(sizeSp, MICRO))
        setTextColor(color)
        typeface = if (bold) MEDIUM else REGULAR
        letterSpacing = spacing
        this.gravity = gravity
        includeFontPadding = false
    }

    /** A small caption in the secondary ink. */
    fun label(ctx: Context, s: String, color: Int = DIM, sizeSp: Float = 11f): TextView = TextView(ctx).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, maxOf(sizeSp + 1f, MICRO))
        setTextColor(color)
        typeface = NUMBERS
        letterSpacing = 0f
        gravity = Gravity.CENTER
        includeFontPadding = false
    }

    /** A number on its own: the display face from 18 sp up, the text face below. For scores, counts and timers. */
    fun num(ctx: Context, s: String, sizeSp: Float, color: Int = TEXT, gravity: Int = Gravity.CENTER): TextView = TextView(ctx).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(color)
        typeface = if (sizeSp >= 18f) SEMI else NUMBERS
        letterSpacing = if (sizeSp >= 18f) -0.02f else 0f
        this.gravity = gravity
        includeFontPadding = false
    }

    fun gap(ctx: Context, heightDp: Float): View = View(ctx).apply {
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, heightDp))
    }

    /** A hairline rule, for the lists that are divided by lines rather than boxed in cards. */
    fun rule(ctx: Context): View = View(ctx).apply {
        setBackgroundColor(Theme.HAIR_DEFAULT)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxOf(1, dp(ctx, 1f)))
    }

    /** A panel: a solid indigo surface, 20 dp radius. [border] picks its wash (default, active cyan, gold). */
    fun glass(ctx: Context, border: GlassDrawable.Border = GlassDrawable.Border.DEFAULT, fillAlpha: Float = Theme.GLASS_ALPHA_MAX): GlassDrawable =
        GlassDrawable(ctx.resources.displayMetrics.density, border, fillAlpha)

    /** A small rounded fill with no border: the track of a progress bar, a dot. */
    fun swatch(ctx: Context, color: Int, radiusDp: Float): GradientDrawable = GradientDrawable().apply {
        cornerRadius = dp(ctx, radiusDp).toFloat()
        setColor(color)
    }

    /** The display face: Unbounded. For titles and the names of things. */
    fun display(ctx: Context, s: String, sizeSp: Float, color: Int = TEXT, spacing: Float = -0.01f, gravity: Int = Gravity.CENTER): TextView = TextView(ctx).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(color)
        typeface = SEMI
        letterSpacing = minOf(spacing, 0f)
        this.gravity = gravity
        includeFontPadding = false
    }

    fun grouped(number: Int): String {
        val s = number.toString()
        if (s.length <= 3) return s
        val sb = StringBuilder()
        for (i in s.indices) {
            if (i > 0 && (s.length - i) % 3 == 0) sb.append(',')
            sb.append(s[i])
        }
        return sb.toString()
    }
}
