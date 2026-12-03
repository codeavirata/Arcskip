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
 * The design system in one place. Colours match the logo (deep navy, cyan and violet neon, pink for player two, gold for bests).
 * Spacing is a 4 dp grid (4, 8, 12, 16, 24, 32). Type has five sizes: DISPLAY 56, TITLE 24, BODY 15, LABEL 12 and MICRO 10, with a
 * letter-spaced all-caps style for labels and a plain style for sentences. Surfaces are "glass": a faint top-lit fill with a hairline border.
 */
object Ui {
    val NAVY = Color.rgb(7, 11, 30)
    val CYAN = Color.rgb(111, 231, 255)
    val VIOLET = Color.rgb(155, 123, 255)
    val PINK = Color.rgb(255, 110, 210)
    val GOLD = Color.rgb(255, 210, 60)
    val SILVER = Color.rgb(205, 214, 235)
    val BRONZE = Color.rgb(232, 150, 96)
    val GREEN = Color.rgb(110, 240, 170)
    val TEXT = Color.rgb(234, 240, 255)
    val DIM = Color.argb(176, 200, 208, 240)
    val FAINT = Color.argb(110, 200, 208, 240)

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

    /** The glass surface: a fill that is a little brighter at the top, and a hairline border. [accent] tints the border. */
    fun glass(ctx: Context, radiusDp: Float = 20f, accent: Int = Color.argb(70, 150, 175, 255), fillTop: Int = Color.argb(44, 170, 190, 255), fillBottom: Int = Color.argb(20, 120, 140, 230)): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(fillTop, fillBottom)).apply {
            cornerRadius = dp(ctx, radiusDp).toFloat()
            setStroke(maxOf(1, dp(ctx, 1f)), accent)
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
