package app.arcskip.design

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.View

/**
 * The panel every group sits on: a solid indigo surface with 20dp corners and no outline, so groups are told apart by tone. ACTIVE is
 * the same panel washed with the accent (something here is ready or chosen); GOLD is washed with gold and keeps a hairline (Legacy).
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
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val box = RectF()

    override fun draw(canvas: Canvas) {
        val b = getBounds()
        val hair = Theme.HAIR_DP * density
        val r = Theme.CARD_RADIUS_DP * density
        box.set(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat())
        val tone = when (border) {
            Border.DEFAULT -> Theme.SLATE
            Border.ACTIVE -> Theme.mix(Theme.SLATE, Theme.ACCENT, 0.16f)
            Border.GOLD -> Theme.mix(Theme.SLATE, Theme.GOLD, 0.13f)
        }
        fill.color = Theme.withAlpha(tone, fillAlpha)
        canvas.drawRoundRect(box.left, box.top, box.right, box.bottom, r, r, fill)
        if (border != Border.GOLD) return
        // the border sits half a hairline inside the bounds, so it is never clipped
        line.strokeWidth = hair
        line.color = border.argb
        canvas.drawRoundRect(box.left + hair / 2f, box.top + hair / 2f, box.right - hair / 2f, box.bottom - hair / 2f, r - hair / 2f, r - hair / 2f, line)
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
