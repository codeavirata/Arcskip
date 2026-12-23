package android.graphics
abstract class ColorFilter
class ColorMatrixColorFilter(@JvmField val array: FloatArray) : ColorFilter()
object PixelFormat { const val TRANSLUCENT = -3; const val OPAQUE = -1 }
class RenderEffect private constructor() {
    companion object {
        @JvmStatic fun createBlurEffect(radiusX: Float, radiusY: Float, edgeTreatment: Shader.TileMode): RenderEffect = RenderEffect()
    }
}
