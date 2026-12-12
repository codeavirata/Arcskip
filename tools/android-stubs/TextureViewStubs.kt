package android.view
import android.content.Context
import android.graphics.SurfaceTexture
// Type-only shapes of Surface and TextureView (the real classes ship with Android).
class Surface(texture: SurfaceTexture) { fun release() {} }
open class TextureView(context: Context) : View(context) {
    interface SurfaceTextureListener {
        fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int)
        fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int)
        fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean
        fun onSurfaceTextureUpdated(surface: SurfaceTexture)
    }
    var surfaceTextureListener: SurfaceTextureListener? = null
    val isAvailable: Boolean get() = false
    val surfaceTexture: SurfaceTexture? get() = null
}
