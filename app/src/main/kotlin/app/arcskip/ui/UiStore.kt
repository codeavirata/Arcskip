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

    /** Sound effects and music; both on by default. */
    var sound: Boolean
        get() = p.getBoolean("sound", true)
        set(v) { p.edit().putBoolean("sound", v).apply() }

    var music: Boolean
        get() = p.getBoolean("music", true)
        set(v) { p.edit().putBoolean("music", v).apply() }

    /** The speaker button: silences everything (effects and music) without losing the two separate settings. */
    var muteAll: Boolean
        get() = p.getBoolean("mute_all", false)
        set(v) { p.edit().putBoolean("mute_all", v).apply() }

    var leftHand: Boolean
        get() = p.getString("hand", "right") == "left"
        set(v) { p.edit().putString("hand", if (v) "left" else "right").apply() }

    /** True after the first run: the how-to-play card is offered once, never forced. */
    var seenHowTo: Boolean
        get() = p.getBoolean("seen_howto", false)
        set(v) { p.edit().putBoolean("seen_howto", v).apply() }

    /** True once the guided first run was finished or skipped; it then never opens by itself again (Settings can replay it). */
    var coachDone: Boolean
        get() = p.getBoolean("coach_done", false)
        set(v) { p.edit().putBoolean("coach_done", v).apply() }

    /** True once the game offered Play Games sign-in after a run; it asks once and never again. */
    var signInOffered: Boolean
        get() = p.getBoolean("signin_offered", false)
        set(v) { p.edit().putBoolean("signin_offered", v).apply() }

    /** One digit per sector: 0 none, 1 bronze, 2 silver, 3 gold (see SectorBook). */
    var sectorMedals: String?
        get() = p.getString("sector_medals", null)
        set(v) { if (v == null) p.edit().remove("sector_medals").apply() else p.edit().putString("sector_medals", v).apply() }

    /** Daily Seed streak: consecutive UTC days with a counted Daily run, and the last such day (days since 1970). */
    var dailyStreakDays: Int
        get() = p.getInt("daily_streak", 0)
        set(v) { p.edit().putInt("daily_streak", v).apply() }

    var dailyStreakLast: Long
        get() = p.getLong("daily_streak_last", -1L)
        set(v) { p.edit().putLong("daily_streak_last", v).apply() }

    /** The streak as it stands on [today]: it survives until the day after the last counted Daily run, then it is gone. */
    fun dailyStreakOn(today: Long): Int = if (dailyStreakLast == today || dailyStreakLast == today - 1) dailyStreakDays else 0

    /** A counted Daily run was finished on [today]. */
    fun noteDailyRun(today: Long) {
        if (dailyStreakLast == today) return
        dailyStreakDays = if (dailyStreakLast == today - 1) dailyStreakDays + 1 else 1
        dailyStreakLast = today
    }

    /** A random id that tells this device's scores apart on the public leaderboard. Made once; it holds no personal data. */
    val playerId: String
        get() {
            val have = p.getString("player_id", null)
            if (have != null && have.length >= 16) return have
            val fresh = java.util.UUID.randomUUID().toString().replace("-", "")
            p.edit().putString("player_id", fresh).apply()
            return fresh
        }

    /** The key that signs this device's wallet requests, and the wallet operations the server has not confirmed yet. */
    var walletKey: String?
        get() = p.getString("wallet_key", null)
        set(v) { p.edit().putString("wallet_key", v).apply() }
    var walletPending: String
        get() = p.getString("wallet_pending", "") ?: ""
        set(v) { p.edit().putString("wallet_pending", v).apply() }
    /** The key this device offers at registration, kept until the server has taken it, and whether the server took over this phone's Rubies. */
    var walletOfferedKey: String?
        get() = p.getString("wallet_offered_key", null)
        set(v) { p.edit().putString("wallet_offered_key", v).apply() }
    var walletOpened: Boolean
        get() = p.getBoolean("wallet_opened", false)
        set(v) { p.edit().putBoolean("wallet_opened", v).apply() }

    /** The name shown beside the score on the leaderboard. Starts as "Pilot-1A2B" and can be changed on the Ranks screen. */
    var playerName: String
        get() = p.getString("player_name", null) ?: ("Pilot-" + playerId.take(4).uppercase())
        set(v) { p.edit().putString("player_name", v.trim().take(16)).apply() }

    /** True once the player typed their own pilot name; the Google name then never overwrites it. */
    var nameChosen: Boolean
        get() = p.getBoolean("name_chosen", false)
        set(v) { p.edit().putBoolean("name_chosen", v).apply() }

    /** Takes the Google Play Games name as the pilot name unless the player picked one themselves. */
    fun adoptGoogleName(name: String) {
        if (!nameChosen && name.isNotBlank()) p.edit().putString("player_name", name.trim().take(16)).apply()
    }

    /** Best score not yet accepted by the leaderboard server, as the request body; sent again on the next chance. */
    var pendingBoardBody: String?
        get() = p.getString("board_pending", null)
        set(v) { if (v == null) p.edit().remove("board_pending").apply() else p.edit().putString("board_pending", v).apply() }

    /** Test builds only: purchases made with the simulated shop. */
    var testRemoveAds: Boolean
        get() = p.getBoolean("test_remove_ads", false)
        set(v) { p.edit().putBoolean("test_remove_ads", v).apply() }

    var testFounders: Boolean
        get() = p.getBoolean("test_founders", false)
        set(v) { p.edit().putBoolean("test_founders", v).apply() }
}
