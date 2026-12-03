package app.arcskip.ui

import android.content.Context
import android.content.SharedPreferences

/** The few things the screens remember: best score, how many runs, haptics and which hand. Same prefs file as the rest of the app. */
class UiStore(ctx: Context) {
    private val p: SharedPreferences = ctx.getSharedPreferences("arcskip", Context.MODE_PRIVATE)

    var best: Int
        get() = p.getInt("best_score", 0)
        set(v) { p.edit().putInt("best_score", v).apply() }

    var bestStreak: Int
        get() = p.getInt("best_streak", 0)
        set(v) { p.edit().putInt("best_streak", v).apply() }

    var runs: Int
        get() = p.getInt("run_count", 0)
        set(v) { p.edit().putInt("run_count", v).apply() }

    var haptics: Boolean
        get() = p.getBoolean("haptics", true)
        set(v) { p.edit().putBoolean("haptics", v).apply() }

    var leftHand: Boolean
        get() = p.getString("hand", "right") == "left"
        set(v) { p.edit().putString("hand", if (v) "left" else "right").apply() }

    /** True after the first run: the how-to-play card is offered once, never forced. */
    var seenHowTo: Boolean
        get() = p.getBoolean("seen_howto", false)
        set(v) { p.edit().putBoolean("seen_howto", v).apply() }
}
