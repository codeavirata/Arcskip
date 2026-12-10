package android.graphics.drawable
open class ColorDrawable(color: Int) : Drawable() {
    override fun draw(canvas: android.graphics.Canvas) {}
    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {}
    override fun getOpacity(): Int = 0
}
