package android.content.res
import android.util.DisplayMetrics
class Configuration { @JvmField val smallestScreenWidthDp: Int = 360; @JvmField val screenWidthDp: Int = 360 }
class AssetFileDescriptor { val fileDescriptor: java.io.FileDescriptor = java.io.FileDescriptor(); val startOffset: Long = 0L; val length: Long = 0L; fun close() {} }
class Resources { val displayMetrics: DisplayMetrics = DisplayMetrics(); val configuration: Configuration = Configuration(); fun getFont(id: Int): android.graphics.Typeface = android.graphics.Typeface.DEFAULT; fun openRawResourceFd(id: Int): AssetFileDescriptor? = null }
