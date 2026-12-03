package android.content.res
import android.util.DisplayMetrics
class Configuration { @JvmField val smallestScreenWidthDp: Int = 360 }
class Resources { val displayMetrics: DisplayMetrics = DisplayMetrics(); val configuration: Configuration = Configuration() }
