package app.arcskip.design

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build

/**
 * The frosted slate card for code that draws straight onto a canvas (the HUD and the tutorial), where there is no View to put a
 * [GlassDrawable] on. Same recipe: 16dp radius, a 1dp hairline border and a 1dp highlight under the top edge. The fill is flat slate
 * at 78..86 % opacity (API 31 and up, where the world behind is already soft) or the fallback mid-tone below that. Allocation-free.
 */
class GlassPainter {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val shine = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val box = RectF()
    private val modern = Build.VERSION.SDK_INT >= 31
    private val fallback = Theme.mix(Theme.GLASS_FALLBACK_TOP, Theme.GLASS_FALLBACK_BOTTOM, 0.5f)

    /** A card from ([l], [t]) to ([r], [b]). [radius] defaults to the card radius; use half the height for a pill. [alpha] scales the whole card (fades). */
    fun card(c: Canvas, l: Float, t: Float, r: Float, b: Float, density: Float, border: Int = Theme.HAIR_DEFAULT, radius: Float = Theme.CARD_RADIUS_DP * density, fillAlpha: Float = Theme.GLASS_ALPHA_MAX, alpha: Float = 1f) {
        val hair = Theme.HAIR_DP * density
        val rad = minOf(radius, (b - t) / 2f, (r - l) / 2f)
        fill.color = Theme.alpha(if (modern) Theme.withAlpha(Theme.SLATE, fillAlpha) else Theme.withAlpha(fallback, fillAlpha), alpha)
        c.drawRoundRect(l, t, r, b, rad, rad, fill)
        line.strokeWidth = hair
        line.color = Theme.alpha(border, alpha)
        c.drawRoundRect(l + hair / 2f, t + hair / 2f, r - hair / 2f, b - hair / 2f, rad - hair / 2f, rad - hair / 2f, line)
        if (rad * 2f < r - l - 2f * rad) {
            shine.strokeWidth = hair
            shine.color = Theme.alpha(Theme.HIGHLIGHT, alpha)
            val y = t + hair * 1.5f
            c.drawLine(l + rad, y, r - rad, y, shine)
        }
    }

    /** A pill: a card whose radius is half its height. */
    fun pill(c: Canvas, l: Float, t: Float, r: Float, b: Float, density: Float, border: Int = Theme.HAIR_DEFAULT, alpha: Float = 1f) =
        card(c, l, t, r, b, density, border, (b - t) / 2f, Theme.GLASS_ALPHA_MIN, alpha)

    /** A round glass button of diameter [d] centred on ([cx], [cy]). */
    fun disc(c: Canvas, cx: Float, cy: Float, d: Float, density: Float, border: Int = Theme.HAIR_DEFAULT, alpha: Float = 1f) =
        card(c, cx - d / 2f, cy - d / 2f, cx + d / 2f, cy + d / 2f, density, border, d / 2f, Theme.GLASS_ALPHA_MIN, alpha)
}
