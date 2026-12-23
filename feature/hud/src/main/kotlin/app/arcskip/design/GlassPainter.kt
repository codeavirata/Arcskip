package app.arcskip.design

import android.graphics.Canvas
import android.graphics.Paint

/**
 * The panel for code that draws straight onto a canvas (the HUD and the tutorial), where there is no View to put a [GlassDrawable] on.
 * Same recipe: a solid indigo surface with 20dp corners. The default border is not drawn; an active or gold one is. Allocation-free.
 */
class GlassPainter {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    /** A card from ([l], [t]) to ([r], [b]). [radius] defaults to the card radius; use half the height for a pill. [alpha] scales the whole card (fades). */
    fun card(c: Canvas, l: Float, t: Float, r: Float, b: Float, density: Float, border: Int = Theme.HAIR_DEFAULT, radius: Float = Theme.CARD_RADIUS_DP * density, fillAlpha: Float = Theme.GLASS_ALPHA_MAX, alpha: Float = 1f) {
        val hair = Theme.HAIR_DP * density
        val rad = minOf(radius, (b - t) / 2f, (r - l) / 2f)
        fill.color = Theme.alpha(Theme.withAlpha(Theme.SLATE, fillAlpha), alpha)
        c.drawRoundRect(l, t, r, b, rad, rad, fill)
        if (border == Theme.HAIR_DEFAULT) return
        line.strokeWidth = hair
        line.color = Theme.alpha(border, alpha)
        c.drawRoundRect(l + hair / 2f, t + hair / 2f, r - hair / 2f, b - hair / 2f, rad - hair / 2f, rad - hair / 2f, line)
    }

    /** A pill: a card whose radius is half its height. */
    fun pill(c: Canvas, l: Float, t: Float, r: Float, b: Float, density: Float, border: Int = Theme.HAIR_DEFAULT, alpha: Float = 1f) =
        card(c, l, t, r, b, density, border, (b - t) / 2f, Theme.GLASS_ALPHA_MIN, alpha)

    /** A round glass button of diameter [d] centred on ([cx], [cy]). */
    fun disc(c: Canvas, cx: Float, cy: Float, d: Float, density: Float, border: Int = Theme.HAIR_DEFAULT, alpha: Float = 1f) =
        card(c, cx - d / 2f, cy - d / 2f, cx + d / 2f, cy + d / 2f, density, border, d / 2f, Theme.GLASS_ALPHA_MIN, alpha)
}
