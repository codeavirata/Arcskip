package app.arcskip.adaptive.posture

import android.view.KeyEvent
import app.arcskip.adaptive.KeyCodes

/**
 * [KeyCodes] holds plain ints so the key map can be tested without Android. This compares each one with the real
 * KeyEvent constant. Run it at startup: debug builds fail loudly, release builds log and carry on.
 */
object KeyAudit {
    /** Names of every constant whose value differs from the platform's; empty when all match. */
    fun mismatches(): List<String> {
        val out = ArrayList<String>()
        fun chk(name: String, ours: Int, real: Int) { if (ours != real) out.add("$name ours=$ours platform=$real") }
        chk("BACK", KeyCodes.BACK, KeyEvent.KEYCODE_BACK)
        chk("DPAD_CENTER", KeyCodes.DPAD_CENTER, KeyEvent.KEYCODE_DPAD_CENTER)
        chk("A", KeyCodes.A, KeyEvent.KEYCODE_A)
        chk("L", KeyCodes.L, KeyEvent.KEYCODE_L)
        chk("P", KeyCodes.P, KeyEvent.KEYCODE_P)
        chk("SHIFT_LEFT", KeyCodes.SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_LEFT)
        chk("SHIFT_RIGHT", KeyCodes.SHIFT_RIGHT, KeyEvent.KEYCODE_SHIFT_RIGHT)
        chk("SPACE", KeyCodes.SPACE, KeyEvent.KEYCODE_SPACE)
        chk("ENTER", KeyCodes.ENTER, KeyEvent.KEYCODE_ENTER)
        chk("BUTTON_A", KeyCodes.BUTTON_A, KeyEvent.KEYCODE_BUTTON_A)
        chk("BUTTON_START", KeyCodes.BUTTON_START, KeyEvent.KEYCODE_BUTTON_START)
        chk("BUTTON_SELECT", KeyCodes.BUTTON_SELECT, KeyEvent.KEYCODE_BUTTON_SELECT)
        chk("BUTTON_MODE", KeyCodes.BUTTON_MODE, KeyEvent.KEYCODE_BUTTON_MODE)
        chk("ESCAPE", KeyCodes.ESCAPE, KeyEvent.KEYCODE_ESCAPE)
        chk("NUMPAD_ENTER", KeyCodes.NUMPAD_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER)
        chk("BUTTON_1", KeyCodes.BUTTON_1, KeyEvent.KEYCODE_BUTTON_1)
        chk("BUTTON_16", KeyCodes.BUTTON_16, KeyEvent.KEYCODE_BUTTON_16)
        return out
    }
}
