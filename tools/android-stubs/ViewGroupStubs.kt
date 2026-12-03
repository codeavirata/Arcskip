package android.view
open class ViewGroup(context: android.content.Context) : View(context), ViewParent {
    open class LayoutParams(@JvmField var width: Int, @JvmField var height: Int) {
        companion object { const val MATCH_PARENT = -1; const val WRAP_CONTENT = -2 }
    }
    fun addView(child: View, params: LayoutParams) {}
    fun addView(child: View) {}
    fun removeView(child: View) {}
}
object Gravity { const val BOTTOM = 80; const val CENTER_HORIZONTAL = 1 }
