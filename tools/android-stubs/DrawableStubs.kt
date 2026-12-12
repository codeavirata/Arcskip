package android.graphics
abstract class ColorFilter
object PixelFormat { const val TRANSLUCENT = -3; const val OPAQUE = -1 }
class RenderEffect private constructor() {
    companion object {
        @JvmStatic fun createBlurEffect(radiusX: Float, radiusY: Float, edgeTreatment: Shader.TileMode): RenderEffect = RenderEffect()
    }
}
