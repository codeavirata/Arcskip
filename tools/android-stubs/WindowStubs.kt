package android.window
fun interface OnBackInvokedCallback { fun onBackInvoked() }
class OnBackInvokedDispatcher {
    fun registerOnBackInvokedCallback(priority: Int, callback: OnBackInvokedCallback) {}
    fun unregisterOnBackInvokedCallback(callback: OnBackInvokedCallback) {}
    companion object { const val PRIORITY_DEFAULT = 0 }
}
