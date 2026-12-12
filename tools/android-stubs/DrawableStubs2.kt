package android.graphics.drawable
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Rect
abstract class Drawable {
    abstract fun draw(canvas: Canvas)
    abstract fun setAlpha(alpha: Int)
    abstract fun setColorFilter(colorFilter: ColorFilter?)
    abstract fun getOpacity(): Int
    open fun onBoundsChange(bounds: Rect) {}
    fun getBounds(): Rect = Rect()
    fun invalidateSelf() {}
    fun setBounds(l: Int, t: Int, r: Int, b: Int) {}
}
