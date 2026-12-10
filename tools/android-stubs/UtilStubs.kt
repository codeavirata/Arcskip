package android.util
object Log {
    fun i(tag: String, msg: String): Int = 0
    fun w(tag: String, msg: String, tr: Throwable): Int = 0
    fun w(tag: String, msg: String): Int = 0
    fun e(tag: String, msg: String): Int = 0
}
class DisplayMetrics { @JvmField var density: Float = 1f; @JvmField var widthPixels: Int = 1080; @JvmField var heightPixels: Int = 2400 }
