package app.arcskip.engine.render.design

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.View

/**
 * The frosted slate card every panel sits on: a 16dp-radius slate fill, a 1dp hairline border and a 1dp inner highlight along the top.
 *
 * Blur: on API 31 and up the card's fill is the flat slate at 78..86 % opacity, and [GlassBlur.apply] puts a 28 px blur on the
 * backing view that paints the soft backdrop behind the card. Below API 31 there is no blur, so the fill becomes a dark vertical gradient
 * (E6 0B111E to D9 0F172A) that reads as the same glass. Either way the border is the same hairline.
 */
class GlassDrawable(private val density: Float, border: Border = Border.DEFAULT, fillAlpha: Float = Theme.GLASS_ALPHA_MAX) : Drawable() {
    enum class Border(val argb: Int) {
        DEFAULT(Theme.HAIR_DEFAULT),
        ACTIVE(Theme.HAIR_ACTIVE),
        /** Legacy / Founder / Best. */
        GOLD(Theme.HAIR_GOLD),
    }

    var border: Border = border
        set(v) { field = v; invalidateSelf() }

    private var fillAlpha = fillAlpha.coerceIn(Theme.GLASS_ALPHA_MIN, Theme.GLASS_ALPHA_MAX)
    private val blurred = Build.VERSION.SDK_INT >= 31
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val shine = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val box = RectF()

    override fun onBoundsChange(bounds: android.graphics.Rect) {
        if (!blurred) {
            fill.shader = LinearGradient(0f, bounds.top.toFloat(), 0f, bounds.bottom.toFloat(), Theme.GLASS_FALLBACK_TOP, Theme.GLASS_FALLBACK_BOTTOM, Shader.TileMode.CLAMP)
        }
    }

    override fun draw(canvas: Canvas) {
        val b = getBounds()
        val hair = Theme.HAIR_DP * density
        val r = Theme.CARD_RADIUS_DP * density
        box.set(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat())
        if (blurred) fill.color = Theme.withAlpha(Theme.SLATE, fillAlpha)
        canvas.drawRoundRect(box.left, box.top, box.right, box.bottom, r, r, fill)
        // the border sits half a hairline inside the bounds, so it is never clipped
        line.strokeWidth = hair
        line.color = border.argb
        canvas.drawRoundRect(box.left + hair / 2f, box.top + hair / 2f, box.right - hair / 2f, box.bottom - hair / 2f, r - hair / 2f, r - hair / 2f, line)
        // a 1dp highlight just under the top edge, between the corner arcs
        shine.strokeWidth = hair
        shine.color = Theme.HIGHLIGHT
        val y = box.top + hair * 1.5f
        canvas.drawLine(box.left + r, y, box.right - r, y, shine)
    }

    override fun setAlpha(alpha: Int) { fillAlpha = (alpha / 255f).coerceIn(Theme.GLASS_ALPHA_MIN, Theme.GLASS_ALPHA_MAX); invalidateSelf() }
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** Puts the frosted blur on the backing view that paints the soft backdrop behind a [GlassDrawable] card (API 31+; a no-op below). */
object GlassBlur {
    fun apply(backing: View) {
        if (Build.VERSION.SDK_INT >= 31) {
            backing.setRenderEffect(RenderEffect.createBlurEffect(Theme.GLASS_BLUR_PX, Theme.GLASS_BLUR_PX, Shader.TileMode.CLAMP))
        }
    }
}
