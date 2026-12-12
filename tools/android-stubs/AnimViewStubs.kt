package android.view.animation
import android.animation.TimeInterpolator
class LinearInterpolator : TimeInterpolator { override fun getInterpolation(input: Float): Float = input }
class DecelerateInterpolator : TimeInterpolator { override fun getInterpolation(input: Float): Float = input }
class AccelerateDecelerateInterpolator : TimeInterpolator { override fun getInterpolation(input: Float): Float = input }
