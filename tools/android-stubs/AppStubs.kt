package android.app
import android.os.Bundle
import android.view.View
import android.view.Window
import android.window.OnBackInvokedDispatcher
open class Activity : android.content.Context() {
    val window: Window = Window()
    val application: Application = Application()
    val onBackInvokedDispatcher: OnBackInvokedDispatcher = OnBackInvokedDispatcher()
    open fun onCreate(savedInstanceState: Bundle?) {}
    open fun onWindowFocusChanged(hasFocus: Boolean) {}
    open fun onStart() {}
    open fun onStop() {}
    open fun onPause() {}
    open fun onResume() {}
    open fun onBackPressed() {}
    open fun onKeyDown(keyCode: Int, event: android.view.KeyEvent): Boolean = false
    open fun onDestroy() {}
    val isFinishing: Boolean = false
    val isDestroyed: Boolean = false
    fun runOnUiThread(r: Runnable) {}
    @Suppress("DEPRECATION")
    fun startActivityForResult(intent: android.content.Intent, requestCode: Int) {}
    fun setContentView(v: View) {}
    fun finish() {}
}
open class Application : android.content.Context() {
    open fun onCreate() {}
}
