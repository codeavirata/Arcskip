package androidx.window.java.layout
import android.app.Activity
import androidx.core.util.Consumer
import androidx.window.layout.WindowInfoTracker
import androidx.window.layout.WindowLayoutInfo
import java.util.concurrent.Executor

class WindowInfoTrackerCallbackAdapter(tracker: WindowInfoTracker) {
    fun addWindowLayoutInfoListener(activity: Activity, executor: Executor, consumer: Consumer<WindowLayoutInfo>) {}
    fun removeWindowLayoutInfoListener(consumer: Consumer<WindowLayoutInfo>) {}
}
