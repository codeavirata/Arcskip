package app.arcskip.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

/** The look: deep navy base, cyan and violet neon, pink for the second player, gold for bests. Colours match the logo. */
object Ui {
    val NAVY = Color.rgb(7, 11, 30)
    val CYAN = Color.rgb(111, 231, 255)
    val VIOLET = Color.rgb(155, 123, 255)
    val PINK = Color.rgb(255, 110, 210)
    val GOLD = Color.rgb(255, 210, 60)
    val TEXT = Color.rgb(234, 240, 255)
    val DIM = Color.argb(176, 200, 208, 240)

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

    fun gap(ctx: Context, heightDp: Float): View = View(ctx).apply {
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, heightDp))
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
