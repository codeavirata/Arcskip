package app.arcskip.adaptive.posture

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.view.View
import androidx.core.view.OnApplyWindowInsetsListener
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.util.Consumer
import androidx.window.java.layout.WindowInfoTrackerCallbackAdapter
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import androidx.window.layout.WindowLayoutInfo
import app.arcskip.adaptive.FoldInfo
import app.arcskip.adaptive.FoldOrientation
import app.arcskip.adaptive.FoldState
import app.arcskip.adaptive.Hand
import app.arcskip.adaptive.IRect
import app.arcskip.adaptive.Insets
import app.arcskip.adaptive.LayoutInput
import app.arcskip.adaptive.LayoutPlan
import app.arcskip.adaptive.LayoutPlanner
import java.util.concurrent.Executor

/**
 * Watches everything that changes the window (size, display cutouts, folds and hinges) and turns it into a
 * [LayoutPlan] with the pure [LayoutPlanner]. It never recreates the Activity: the manifest declares every
 * relevant configChange, and Jetpack WindowManager delivers fold state as callbacks.
 *
 * Everything here runs on the UI thread. Planning allocates, but it only runs when something changed, never per
 * frame. The listener receives only plans that differ from the previous one.
 */
class PostureObserver(
    private val activity: Activity,
    private val view: View,
    private val listener: (LayoutPlan) -> Unit,
) {
    private val adapter = WindowInfoTrackerCallbackAdapter(WindowInfoTracker.getOrCreate(activity))
    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executor { r -> mainHandler.post(r) }
    private val consumer = Consumer<WindowLayoutInfo> { info -> onWindowInfo(info) }
    private val layoutListener = View.OnLayoutChangeListener { _, l, t, r, b, oldL, oldT, oldR, oldB ->
        if (r - l != oldR - oldL || b - t != oldB - oldT) replan()
    }

    private var folds: List<FoldInfo> = emptyList()
    private var insets = Insets.NONE
    private var last: LayoutPlan? = null
    private var started = false

    /** Which side the player holds the device with; decides which pane the game takes on a split screen. */
    var hand: Hand = Hand.RIGHT
        set(value) {
            if (field != value) {
                field = value
                replan()
            }
        }

    /** The player asked for a local 1v1. Whether it is possible is the planner's call. */
    var wantSplitOrbit: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                replan()
            }
        }

    val lastPlan: LayoutPlan? get() = last

    fun start() {
        if (started) return
        started = true
        view.addOnLayoutChangeListener(layoutListener)
        ViewCompat.setOnApplyWindowInsetsListener(view, OnApplyWindowInsetsListener { _, ins ->
            // Only display cutouts. The system bars are hidden in immersive mode and come back as transient overlays;
            // reserving space for them would shrink the game every time a bar slid in.
            val c = ins.getInsets(WindowInsetsCompat.Type.displayCutout())
            val next = Insets(c.left, c.top, c.right, c.bottom)
            if (next != insets) {
                insets = next
                replan()
            }
            ins
        })
        ViewCompat.requestApplyInsets(view)
        adapter.addWindowLayoutInfoListener(activity, executor, consumer)
        replan()
    }

    fun stop() {
        if (!started) return
        started = false
        adapter.removeWindowLayoutInfoListener(consumer)
        view.removeOnLayoutChangeListener(layoutListener)
        ViewCompat.setOnApplyWindowInsetsListener(view, null)
    }

    private fun onWindowInfo(info: WindowLayoutInfo) {
        val out = ArrayList<FoldInfo>(2)
        for (f in info.displayFeatures) {
            if (f !is FoldingFeature) continue
            val b = f.bounds
            out.add(
                FoldInfo(
                    bounds = IRect(b.left, b.top, b.right, b.bottom),
                    orientation = if (f.orientation == FoldingFeature.Orientation.HORIZONTAL) FoldOrientation.HORIZONTAL else FoldOrientation.VERTICAL,
                    state = if (f.state == FoldingFeature.State.FLAT) FoldState.FLAT else FoldState.HALF_OPENED,
                    occluding = f.occlusionType == FoldingFeature.OcclusionType.FULL,
                    separating = f.isSeparating,
                ),
            )
        }
        folds = out
        replan()
    }

    private fun replan() {
        val w = view.width
        val h = view.height
        if (!started || w <= 0 || h <= 0) return
        val plan = LayoutPlanner.plan(
            LayoutInput(
                windowW = w,
                windowH = h,
                density = view.resources.displayMetrics.density,
                insets = insets,
                folds = folds,
                hand = hand,
                wantSplitOrbit = wantSplitOrbit,
            ),
        )
        if (plan == last) return
        last = plan
        listener(plan)
    }
}
