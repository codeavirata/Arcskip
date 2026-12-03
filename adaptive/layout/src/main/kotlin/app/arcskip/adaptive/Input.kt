package app.arcskip.adaptive

/** What a touch means, given the current plan. */
enum class Route { NONE, TAP, TAP_P1, TAP_P2, PAUSE, MODE_TOGGLE }

object TapRouter {
    /**
     * HUD buttons win. In Split-Orbit a tap left of the midline is P1 and right of it is P2. In solo play a touch
     * inside the tap zone is a tap: on a phone that is the lower 75% of the safe area, on tablets and foldables
     * the whole window. Docked panels are display only and do not swallow taps.
     */
    fun route(plan: LayoutPlan, x: Int, y: Int): Route {
        for (s in plan.hud) {
            if (s.kind.button && s.rect.contains(x, y)) return if (s.kind == HudKind.PAUSE) Route.PAUSE else Route.MODE_TOGGLE
        }
        if (plan.mode == Mode.SPLIT_ORBIT) return if (x < plan.splitMid) Route.TAP_P1 else Route.TAP_P2
        return if (plan.tapZone.contains(x, y)) Route.TAP else Route.NONE
    }
}

/**
 * Android key codes, copied as plain ints so the mapping can be tested on a JVM. The Android layer carries an
 * audit that compares every value here with the real KeyEvent constant at startup in debug builds.
 */
object KeyCodes {
    const val BACK = 4
    const val DPAD_CENTER = 23
    const val A = 29
    const val L = 40
    const val P = 44
    const val SHIFT_LEFT = 59
    const val SHIFT_RIGHT = 60
    const val SPACE = 62
    const val ENTER = 66
    const val BUTTON_A = 96
    const val BUTTON_START = 108
    const val BUTTON_SELECT = 109
    const val BUTTON_MODE = 110
    const val BUTTON_1 = 188
    const val BUTTON_16 = 203
    const val ESCAPE = 111
    const val NUMPAD_ENTER = 160

    /** BUTTON_A..BUTTON_MODE, then the generic BUTTON_1..BUTTON_16 block. */
    fun isGamepadButton(code: Int): Boolean = code in BUTTON_A..BUTTON_MODE || code in BUTTON_1..BUTTON_16
}

enum class KeyAction { NONE, TAP, TAP_P1, TAP_P2, PAUSE }

object KeyMap {
    /**
     * Solo: Space, Enter, numpad Enter, D-pad centre and every gamepad button except Start/Select/Mode feed the one
     * tap. Escape, P, Back and Start/Select/Mode pause.
     * Split-Orbit: A or Left Shift is P1, L or Right Shift is P2; a gamepad's buttons belong to the player its
     * [padSlot] was assigned (first pad to press = P1, second = P2). Space and Enter mean nothing, because there is
     * no way to tell whose they are. [padSlot] is -1 for events that are not from a gamepad.
     */
    fun action(keyCode: Int, mode: Mode, padSlot: Int): KeyAction {
        when (keyCode) {
            KeyCodes.BACK, KeyCodes.ESCAPE, KeyCodes.P, KeyCodes.BUTTON_START, KeyCodes.BUTTON_SELECT, KeyCodes.BUTTON_MODE -> return KeyAction.PAUSE
        }
        if (mode == Mode.SOLO) {
            return when {
                keyCode == KeyCodes.SPACE || keyCode == KeyCodes.ENTER || keyCode == KeyCodes.NUMPAD_ENTER || keyCode == KeyCodes.DPAD_CENTER -> KeyAction.TAP
                KeyCodes.isGamepadButton(keyCode) -> KeyAction.TAP
                else -> KeyAction.NONE
            }
        }
        if (KeyCodes.isGamepadButton(keyCode)) {
            return when (padSlot) {
                0 -> KeyAction.TAP_P1
                1 -> KeyAction.TAP_P2
                else -> KeyAction.NONE
            }
        }
        return when (keyCode) {
            KeyCodes.A, KeyCodes.SHIFT_LEFT -> KeyAction.TAP_P1
            KeyCodes.L, KeyCodes.SHIFT_RIGHT -> KeyAction.TAP_P2
            else -> KeyAction.NONE
        }
    }
}

/** Hands out player slots 0 and 1 to gamepad device ids in the order they first press a button. Allocation-free. */
class GamepadSlots {
    private val ids = intArrayOf(UNSET, UNSET)

    /** The slot for [deviceId], assigning the first free one on first sight; -1 when both are taken. */
    fun slotFor(deviceId: Int): Int {
        for (i in ids.indices) if (ids[i] == deviceId) return i
        for (i in ids.indices) if (ids[i] == UNSET) {
            ids[i] = deviceId
            return i
        }
        return -1
    }

    fun remove(deviceId: Int) {
        for (i in ids.indices) if (ids[i] == deviceId) ids[i] = UNSET
    }

    fun clear() {
        ids[0] = UNSET
        ids[1] = UNSET
    }

    private companion object {
        const val UNSET = Int.MIN_VALUE
    }
}
