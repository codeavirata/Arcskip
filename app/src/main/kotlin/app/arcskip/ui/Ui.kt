package app.arcskip.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.SpannableString
import android.text.Spanned
import android.text.style.TypefaceSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import app.arcskip.design.GlassDrawable
import app.arcskip.design.Theme

/**
 * The screens' design system, on the aerospace tokens in [Theme]: a deep-space void, slate glass cards with a 1 dp hairline, one cyan
 * accent, and gold kept for prestige only (Legacy, Best, Skip). Spacing is a 4 dp grid. Type has five sizes (DISPLAY 56, TITLE 24, BODY 15,
 * LABEL 12, MICRO 10): sentences in the plain sans, micro-labels in tracked monospace capitals, and every number in a monospace face with
 * tabular figures so scores and timers never jitter.
 */
object Ui {
    val VOID = Theme.VOID_EDGE
    val NAVY = Theme.VOID_EDGE // ink on the bone buttons (the name is kept from the older palette)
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
    val FAINT = Color.rgb(100, 116, 139)
    val INK = Theme.SLATE // panels
    val PLATE = Theme.SLATE_LIFT // buttons and tabs
    val EDGE = Theme.HAIR_DEFAULT // hairlines
    val BONE = Color.rgb(248, 250, 252) // the one call to action

    const val DISPLAY = 56f
    const val TITLE = 24f
    const val BODY = 15f
    const val LABEL = 12f
    const val MICRO = 10f

    /** Set from the settings screen; buttons read it when they are tapped. */
    @Volatile var haptics = true

    fun dp(ctx: Context, v: Float): Int = (v * ctx.resources.displayMetrics.density + 0.5f).toInt()

    private fun weight(w: Int, base: String = "sans-serif"): Typeface =
        if (Build.VERSION.SDK_INT >= 28) Typeface.create(Typeface.create(base, Typeface.NORMAL), w, false) else Typeface.create(base, if (w >= 600) Typeface.BOLD else Typeface.NORMAL)

    val REGULAR: Typeface by lazy { weight(400) }
    val MEDIUM: Typeface by lazy { weight(500) }
    val SEMI: Typeface by lazy { weight(600) }
    val NUMBERS: Typeface by lazy { weight(500, "monospace") }

    private val digitRun = Regex("[0-9]+(?:[.,:/][0-9]+)*")

    /** [s] with every run of digits set in the monospace face, so a number inside a sentence still uses tabular figures. */
    fun numerals(s: String): CharSequence {
        if (s.none { it in '0'..'9' }) return s
        val out = SpannableString(s)
        for (m in digitRun.findAll(s)) out.setSpan(TypefaceSpan("monospace"), m.range.first, m.range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return out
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
        text = numerals(s)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(color)
        typeface = if (bold) MEDIUM else REGULAR
        fontFeatureSettings = "tnum"
        letterSpacing = spacing
        this.gravity = gravity
        includeFontPadding = false
    }

    /** A micro-label: tracked monospace capitals in the secondary ink. */
    fun label(ctx: Context, s: String, color: Int = DIM, sizeSp: Float = 11f): TextView = TextView(ctx).apply {
        text = numerals(s.uppercase())
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(color)
        typeface = NUMBERS
        fontFeatureSettings = "tnum"
        letterSpacing = 0.14f
        gravity = Gravity.CENTER
        includeFontPadding = false
    }

    /** A number on its own: monospace, tabular, whatever its size. For scores, counts and timers. */
    fun num(ctx: Context, s: String, sizeSp: Float, color: Int = TEXT, gravity: Int = Gravity.CENTER): TextView = TextView(ctx).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(color)
        typeface = NUMBERS
        fontFeatureSettings = "tnum"
        letterSpacing = -0.01f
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

    /** A glass card: slate, 16 dp radius, a 1 dp hairline and a 1 dp highlight along the top. [border] picks the hairline (default, active cyan, gold). */
    fun glass(ctx: Context, border: GlassDrawable.Border = GlassDrawable.Border.DEFAULT, fillAlpha: Float = Theme.GLASS_ALPHA_MAX): GlassDrawable =
        GlassDrawable(ctx.resources.displayMetrics.density, border, fillAlpha)

    /** A small rounded fill with no border: the track of a progress bar, a dot. */
    fun swatch(ctx: Context, color: Int, radiusDp: Float): GradientDrawable = GradientDrawable().apply {
        cornerRadius = dp(ctx, radiusDp).toFloat()
        setColor(color)
    }

    /** The display face: upright semibold. For titles and the names of things; numbers inside it are set in monospace. */
    fun display(ctx: Context, s: String, sizeSp: Float, color: Int = TEXT, spacing: Float = 0.02f, gravity: Int = Gravity.CENTER): TextView = TextView(ctx).apply {
        text = numerals(s)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(color)
        typeface = SEMI
        fontFeatureSettings = "tnum"
        letterSpacing = spacing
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
