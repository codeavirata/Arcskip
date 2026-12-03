package androidx.core.view
import android.view.View
import android.view.Window
import androidx.core.graphics.Insets

class WindowInsetsCompat {
    fun getInsets(typeMask: Int): Insets = Insets()
    object Type {
        @JvmStatic fun systemBars(): Int = 1
        @JvmStatic fun displayCutout(): Int = 128
    }
}
fun interface OnApplyWindowInsetsListener { fun onApplyWindowInsets(v: View, insets: WindowInsetsCompat): WindowInsetsCompat }
object ViewCompat {
    @JvmStatic fun setOnApplyWindowInsetsListener(v: View, l: OnApplyWindowInsetsListener?) {}
    @JvmStatic fun requestApplyInsets(v: View) {}
}
object WindowCompat { @JvmStatic fun setDecorFitsSystemWindows(window: Window, decorFitsSystemWindows: Boolean) {} }
class WindowInsetsControllerCompat(window: Window, view: View) {
    var systemBarsBehavior: Int = 0
    fun hide(types: Int) {}
    companion object { const val BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE = 2 }
}
