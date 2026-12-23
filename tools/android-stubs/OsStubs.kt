package android.os
class Bundle
open class Looper {
    companion object {
        @JvmStatic fun getMainLooper(): Looper = Looper()
        @JvmStatic fun myLooper(): Looper? = null
    }
}
open class Handler(looper: Looper) {
    fun post(r: Runnable): Boolean = true
    fun postDelayed(r: Runnable, delayMillis: Long): Boolean = true
    fun removeCallbacks(r: Runnable) {}
}
open class HandlerThread(name: String) : Thread(name) { val looper: Looper = Looper(); fun quitSafely(): Boolean = true }
object SystemClock { @JvmField var fakeMs: Long = 0L; fun elapsedRealtime(): Long = fakeMs; fun elapsedRealtimeNanos(): Long = 0L; fun uptimeMillis(): Long = fakeMs }
object Build {
    @JvmField val SUPPORTED_ABIS: Array<String> = arrayOf("arm64-v8a")
    object VERSION { @JvmField val SDK_INT: Int = 35 }
}
