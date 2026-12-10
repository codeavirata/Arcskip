package android.view
import android.content.Context
import android.graphics.Canvas

interface ViewParent

open class View(context: Context) {
    val context: Context = context
    val resources: android.content.res.Resources get() = context.resources
    var visibility: Int = 0
    var layoutParams: ViewGroup.LayoutParams? = null
    val parent: ViewParent? = null
    val width: Int = 0
    val height: Int = 0
    var isFocusable: Boolean = false
    var isFocusableInTouchMode: Boolean = false
    fun requestFocus(): Boolean = true
    companion object { const val VISIBLE = 0; const val INVISIBLE = 4; const val GONE = 8 }
    fun performHapticFeedback(feedbackConstant: Int): Boolean = true
    fun post(r: Runnable): Boolean = true
    fun setRenderEffect(effect: android.graphics.RenderEffect?) {}
    fun addOnLayoutChangeListener(l: OnLayoutChangeListener) {}
    fun removeOnLayoutChangeListener(l: OnLayoutChangeListener) {}
    open fun onTouchEvent(e: MotionEvent): Boolean = false
    open fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean = false
    open fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean = false
    fun interface OnLayoutChangeListener {
        fun onLayoutChange(v: View, left: Int, top: Int, right: Int, bottom: Int, oldLeft: Int, oldTop: Int, oldRight: Int, oldBottom: Int)
    }
}
class MotionEvent {
    val actionMasked: Int = 0
    val actionIndex: Int = 0
    val pointerCount: Int = 1
    fun getX(i: Int): Float = 0f
    fun getY(i: Int): Float = 0f
    companion object { const val ACTION_DOWN = 0; const val ACTION_POINTER_DOWN = 5 }
}
class KeyEvent {
    val keyCode: Int = 0
    val action: Int = 0
    val repeatCount: Int = 0
    val deviceId: Int = 0
    val source: Int = 0
    companion object {
        const val ACTION_DOWN = 0
        const val KEYCODE_BACK = 4
        const val KEYCODE_DPAD_CENTER = 23
        const val KEYCODE_A = 29
        const val KEYCODE_L = 40
        const val KEYCODE_P = 44
        const val KEYCODE_SHIFT_LEFT = 59
        const val KEYCODE_SHIFT_RIGHT = 60
        const val KEYCODE_SPACE = 62
        const val KEYCODE_ENTER = 66
        const val KEYCODE_BUTTON_A = 96
        const val KEYCODE_BUTTON_START = 108
        const val KEYCODE_BUTTON_SELECT = 109
        const val KEYCODE_BUTTON_MODE = 110
        const val KEYCODE_ESCAPE = 111
        const val KEYCODE_NUMPAD_ENTER = 160
        const val KEYCODE_BUTTON_1 = 188
        const val KEYCODE_BUTTON_16 = 203
    }
}
object InputDevice { const val SOURCE_GAMEPAD = 0x401 }
object HapticFeedbackConstants { const val VIRTUAL_KEY = 1 }
interface SurfaceHolder {
    interface Callback {
        fun surfaceCreated(holder: SurfaceHolder)
        fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int)
        fun surfaceDestroyed(holder: SurfaceHolder)
    }
    fun addCallback(callback: Callback)
    fun lockHardwareCanvas(): Canvas?
    fun unlockCanvasAndPost(canvas: Canvas)
}
open class SurfaceView(context: Context) : View(context) { val holder: SurfaceHolder get() = throw NotImplementedError() }
class Choreographer {
    interface FrameCallback { fun doFrame(frameTimeNanos: Long) }
    fun postFrameCallback(cb: FrameCallback) {}
    fun removeFrameCallback(cb: FrameCallback) {}
    companion object { fun getInstance(): Choreographer = Choreographer() }
}
class WindowManager { class LayoutParams { @JvmField var layoutInDisplayCutoutMode: Int = 0
    companion object { const val LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES = 1; const val LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS = 3 } } }
class Window {
    val decorView: View get() = throw NotImplementedError()
    var attributes: WindowManager.LayoutParams = WindowManager.LayoutParams()
}
