package app.arcskip.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

/**
 * The design system in one place ("arcade black"): pure black space, yellow for the action, red for hard shadows and records, cyan for the second action.
 * Spacing is a 4 dp grid (4, 8, 12, 16, 24, 32). Type has five sizes: DISPLAY 56, TITLE 24, BODY 15, LABEL 12 and MICRO 10, with a
 * letter-spaced all-caps style for labels and a plain style for sentences. Surfaces are near-black square panels with a hairline edge; buttons and tabs lean 14 dp with a hard offset shadow.
 */
object Ui {
    // Arcade black: a pure black universe, yellow to act, red for the hard shadows and records, cyan for the second action.
    val NAVY = Color.BLACK // ink on the coloured buttons (the name is kept from the older palette)
    val BLACK = Color.BLACK
    val CYAN = Color.rgb(0, 229, 255)
    val VIOLET = Color.rgb(225, 225, 235) // no violet any more: the neutral highlight
    val RED = Color.rgb(255, 59, 31)
    val PINK = RED
    val GOLD = Color.rgb(255, 208, 0)
    val SILVER = Color.rgb(205, 214, 235)
    val BRONZE = Color.rgb(232, 150, 96)
    val GREEN = Color.rgb(46, 229, 157)
    val TEXT = Color.WHITE
    val DIM = Color.rgb(168, 168, 168)
    val FAINT = Color.rgb(124, 124, 124)
    val INK = Color.rgb(13, 13, 13) // panels
    val PLATE = Color.rgb(22, 22, 22) // buttons and tabs
    val EDGE = Color.rgb(44, 44, 44) // hairlines

    const val DISPLAY = 56f
    const val TITLE = 24f
    const val BODY = 15f
    const val LABEL = 12f
    const val MICRO = 10f

    /** Set from the settings screen; buttons read it when they are tapped. */
    @Volatile var haptics = true

    fun dp(ctx: Context, v: Float): Int = (v * ctx.resources.displayMetrics.density + 0.5f).toInt()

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
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(color)
        typeface = if (bold) Typeface.create("sans-serif-medium", Typeface.BOLD) else Typeface.create("sans-serif", Typeface.NORMAL)
        letterSpacing = spacing
        this.gravity = gravity
        includeFontPadding = false
    }

    /** A small all-caps label: dim, spaced out. */
    fun label(ctx: Context, s: String, color: Int = DIM, sizeSp: Float = LABEL): TextView = text(ctx, s.uppercase(), sizeSp, color, bold = true, spacing = 0.22f)

    fun gap(ctx: Context, heightDp: Float): View = View(ctx).apply {
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, heightDp))
    }

    /** A panel: near-black, square-cut, with a hairline edge. [accent] tints the edge. (Kept as `glass` so every screen picks the new look up.) */
    fun glass(ctx: Context, radiusDp: Float = 20f, accent: Int = EDGE, fillTop: Int = INK, fillBottom: Int = Color.rgb(9, 9, 9)): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(fillTop, fillBottom)).apply {
            cornerRadius = dp(ctx, minOf(radiusDp, 4f)).toFloat()
            setStroke(maxOf(1, dp(ctx, 1f)), if (accent == Color.argb(70, 150, 175, 255)) EDGE else accent)
        }

    /** The display face: condensed, heavy, italic. For scores, titles and big numbers. */
    fun display(ctx: Context, s: String, sizeSp: Float, color: Int = TEXT, spacing: Float = 0.04f, gravity: Int = Gravity.CENTER): TextView = TextView(ctx).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(color)
        typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD_ITALIC)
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
