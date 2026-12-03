package app.arcskip.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

/**
 * The design system in one place ("arcade navy on black"): a pure black universe with a real star field, navy panels with a thin
 * cyan-to-violet edge and cut corners, a cyan call to action, amber for rewards and shards, pink for a lost orbit.
 * Spacing is a 4 dp grid (4, 8, 12, 16, 24, 32). Type has five sizes: DISPLAY 56, TITLE 24, BODY 15, LABEL 12 and MICRO 10, with a
 * letter-spaced all-caps style for labels and a plain style for sentences. Every plate shares one outline ([Chamfer]).
 */
object Ui {
    val BLACK = Color.BLACK // the universe
    val NAVY = Color.rgb(4, 32, 43) // ink on the cyan buttons (the name is kept from the older palettes)
    val CYAN = Color.rgb(92, 225, 255) // the second voice: links, numbers, highlights
    val CYAN_HI = Color.rgb(143, 243, 255) // top of the PLAY gradient
    val CYAN_MID = Color.rgb(60, 201, 238)
    val CYAN_LO = Color.rgb(29, 156, 196) // bottom of the PLAY gradient
    val VIOLET = Color.rgb(142, 123, 255)
    val PINK = Color.rgb(255, 140, 196) // "orbit lost"
    val RED = Color.rgb(255, 92, 138) // badges and the record tag
    val GOLD = Color.rgb(255, 201, 77) // amber: shards, rewards, the best
    val GOLD_HI = Color.rgb(255, 211, 110)
    val AMBER_INK = Color.rgb(42, 27, 0) // ink on amber
    val SILVER = Color.rgb(205, 214, 235)
    val BRONZE = Color.rgb(232, 150, 96)
    val GREEN = Color.rgb(78, 232, 170)
    val TEXT = Color.rgb(242, 245, 255)
    val DIM = Color.rgb(159, 176, 224)
    val FAINT = Color.rgb(111, 127, 181)
    val PANEL_TOP = Color.rgb(23, 35, 90) // panels: #17235A to #0B1434
    val PANEL_BOTTOM = Color.rgb(11, 20, 52)
    val INK = Color.rgb(11, 20, 52) // the flat panel colour
    val PLATE = Color.rgb(22, 35, 90) // buttons and tabs
    val EDGE = Color.rgb(43, 62, 143) // hairlines
    val EDGE_A = Color.argb(166, 124, 240, 255) // the panel edge: cyan, violet, cyan
    val EDGE_B = Color.argb(61, 142, 123, 255)
    val EDGE_C = Color.argb(41, 124, 240, 255)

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

    /** A panel: navy, cut-corner, with a cyan-violet edge. [accent] replaces the edge with one flat colour. (Kept as `glass` so every screen picks the new look up.) */
    fun glass(ctx: Context, radiusDp: Float = 20f, accent: Int = EDGE, fillTop: Int = PANEL_TOP, fillBottom: Int = PANEL_BOTTOM): Drawable =
        ChamferDrawable(ctx, cutDp = if (radiusDp >= 18f) 14f else if (radiusDp >= 8f) 10f else 8f, top = fillTop, bottom = fillBottom, accent = if (accent == EDGE || accent == Color.argb(70, 150, 175, 255)) 0 else accent)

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
