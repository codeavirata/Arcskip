package app.arcskip.adaptive.posture

import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import app.arcskip.adaptive.GamepadSlots
import app.arcskip.adaptive.HudKind
import app.arcskip.adaptive.KeyAction
import app.arcskip.adaptive.KeyCodes
import app.arcskip.adaptive.KeyMap
import app.arcskip.adaptive.LayoutPlan
import app.arcskip.adaptive.Mode
import app.arcskip.adaptive.Route
import app.arcskip.adaptive.TapRouter

/** What the input bridge reports. The host implements it; it must be cheap and must not block (UI thread). */
interface InputSink {
    /** [player] 0 is solo or P1, 1 is P2. [onPad] is true when the touch landed on the tabletop launch pad. */
    fun tap(player: Int, onPad: Boolean)
    fun pause()
    fun toggleMode()
}

/**
 * Turns MotionEvents and KeyEvents into [InputSink] calls using the current plan and the pure [TapRouter] and
 * [KeyMap]. UI thread only, allocation-free.
 *
 * Touch: every ACTION_DOWN and ACTION_POINTER_DOWN counts, so two thumbs can play a duel at the same time.
 * Keys: key repeats are ignored (holding Space is one tap); Back is left to the Activity, which owns the
 * system back gesture.
 */
class InputBridge(private val plan: () -> LayoutPlan?, private val sink: InputSink) {
    private val pads = GamepadSlots()

    fun onTouch(e: MotionEvent): Boolean {
        val a = e.actionMasked
        if (a != MotionEvent.ACTION_DOWN && a != MotionEvent.ACTION_POINTER_DOWN) return true
        val p = plan() ?: return true
        val i = e.actionIndex
        val x = e.getX(i).toInt()
        val y = e.getY(i).toInt()
        when (TapRouter.route(p, x, y)) {
            Route.TAP -> sink.tap(0, onPad(p, x, y))
            Route.TAP_P1 -> sink.tap(0, false)
            Route.TAP_P2 -> sink.tap(1, false)
            Route.PAUSE -> sink.pause()
            Route.MODE_TOGGLE -> sink.toggleMode()
            Route.NONE -> {}
        }
        return true
    }

    /** Returns true when the key was consumed. */
    fun onKeyDown(keyCode: Int, e: KeyEvent): Boolean {
        if (keyCode == KeyCodes.BACK) return false
        val p = plan()
        val mode = p?.mode ?: Mode.SOLO
        val pad = if ((e.source and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD) pads.slotFor(e.deviceId) else -1
        val act = KeyMap.action(keyCode, mode, pad)
        if (act == KeyAction.NONE) return false
        if (e.repeatCount > 0) return true
        when (act) {
            KeyAction.TAP, KeyAction.TAP_P1 -> sink.tap(0, false)
            KeyAction.TAP_P2 -> sink.tap(1, false)
            KeyAction.PAUSE -> sink.pause()
            KeyAction.NONE -> {}
        }
        return true
    }

    private fun onPad(p: LayoutPlan, x: Int, y: Int): Boolean {
        for (s in p.hud) if (s.kind == HudKind.LAUNCH_PAD) return s.rect.contains(x, y)
        return false
    }
}
