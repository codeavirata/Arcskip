package androidx.window.layout
import android.app.Activity
import android.graphics.Rect
import androidx.core.util.Consumer

interface DisplayFeature { val bounds: Rect }
interface FoldingFeature : DisplayFeature {
    enum class Orientation { HORIZONTAL, VERTICAL }
    enum class State { FLAT, HALF_OPENED }
    enum class OcclusionType { NONE, FULL }
    val orientation: Orientation
    val state: State
    val occlusionType: OcclusionType
    val isSeparating: Boolean
}
class WindowLayoutInfo { val displayFeatures: List<DisplayFeature> = emptyList() }
class WindowInfoTracker { companion object { @JvmStatic fun getOrCreate(activity: Activity): WindowInfoTracker = WindowInfoTracker() } }
