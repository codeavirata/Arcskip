package android.widget
open class FrameLayout(context: android.content.Context) : android.view.ViewGroup(context) {
    open class LayoutParams(width: Int, height: Int) : android.view.ViewGroup.LayoutParams(width, height) {
        constructor(width: Int, height: Int, gravity: Int) : this(width, height) { this.gravity = gravity }
        @JvmField var gravity: Int = 0
    }
}
