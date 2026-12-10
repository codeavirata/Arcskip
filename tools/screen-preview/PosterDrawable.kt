package android.graphics.drawable
import android.graphics.Canvas
import android.graphics.ColorFilter
// Dev-only: stands in for the poster webp of the Home emblem in screen-preview, painting a PNG made from it.
class PosterDrawable(path: String) : Drawable() {
    private val img: java.awt.image.BufferedImage? = try { javax.imageio.ImageIO.read(java.io.File(path)) } catch (t: Throwable) { null }
    override fun draw(canvas: Canvas) {
        val g = canvas.g ?: return
        val b = getBounds()
        g.drawImage(img ?: return, b.left, b.top, b.right - b.left, b.bottom - b.top, null)
    }
    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    override fun getOpacity(): Int = -1
}
