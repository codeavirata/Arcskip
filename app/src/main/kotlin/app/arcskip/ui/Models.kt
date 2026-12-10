package app.arcskip.ui

/** One line of a leaderboard. [me] marks the player's own line. [founder]: the pilot owns the Founder's Pack (the server checked), so the line glows gold. */
class BoardRow(val rank: Int, val name: String, val score: Int, val me: Boolean, val assisted: Boolean = false, val founder: Boolean = false)

/** A run kept on this phone. [waiting] means it has not reached the server yet. */
class SavedRow(val score: Int, val playedUtc: Long, val waiting: Boolean)

/**
 * What the Ranks screen shows. [error] is a short reason when nothing could be loaded; [notConnected] means no server address is set in this build (nothing to retry). [sample] is true for the placeholder rows a test
 * build shows when no leaderboard server is configured, so a design review can see a full list.
 */
class BoardPage(
    val rows: List<BoardRow>,
    val me: BoardRow?,
    val total: Int,
    val error: String? = null,
    val sample: Boolean = false,
    val notConnected: Boolean = false,
    /** The pilot's best runs on this phone: what the screen shows when the board cannot be loaded. */
    val saved: List<SavedRow> = emptyList(),
    /** How many scores are saved on this phone and not yet sent. */
    val waiting: Int = 0,
)

/** What the Shop screen shows. [testMode] means purchases are simulated on this device (a test build with no Play Console products). */
class ShopState(
    val removeAds: Boolean,
    val founders: Boolean,
    val removeAdsPrice: String,
    val foundersPrice: String,
    val testMode: Boolean,
)

/** What the Run Report shows for the run that just ended: throws, how many were inside the Sweet Spot arc, planets locked, best combo, sector, and what ended it. */
class RunReport(val releases: Int, val sweet: Int, val catches: Int, val maxStreak: Int, val sector: Int, val cause: String) {
    val sweetPct: Int get() = if (releases <= 0) 0 else sweet * 100 / releases
}

/** Ads a test build can show on demand from the settings screen, to see how they will look. */
enum class AdPreview { BANNER, INTERSTITIAL, REWARDED }

/** Which leaderboard period. */
enum class BoardScope(val wire: String, val title: String) {
    DAY("day", "TODAY"), WEEK("week", "WEEK"), ALL("all", "ALL TIME")
}

// ---- Daily Seed, missions, locker, league ---------------------------------------------------------------------------

/**
 * Today's Daily Seed as the Daily screen shows it. [access] is one of [DailyView.FREE] (the day's first run), [GRANTED] (an extra attempt
 * already earned), [NEEDS_AD] (watch a video for one more) or [EXHAUSTED]. Daily runs are kept on this device only for now: the online Daily
 * board needs the game server, so nothing here is uploaded.
 */
class DailyView(
    val seedId: String,
    val dateLabel: String,
    val access: Int,
    val used: Int,
    val allowed: Int,
    val adAttemptsLeft: Int,
    val bestToday: Int,
    val adReady: Boolean,
) {
    companion object { const val FREE = 0; const val GRANTED = 1; const val NEEDS_AD = 2; const val EXHAUSTED = 3 }
}

class MissionRow(
    val index: Int,
    val title: String,
    val progress: Int,
    val target: Int,
    val reward: Int,
    val done: Boolean,
    val claimed: Boolean,
    val boosted: Boolean,
    /** A finished, unclaimed mission whose reward can be doubled by watching a video, and a video is ready. */
    val canBoost: Boolean,
)

class LockerItem(
    val id: String,
    val kind: String,
    val name: String,
    val price: Int,
    val argb: Int,
    val owned: Boolean,
    val equipped: Boolean,
    val trialRunsLeft: Int,
    val founder: Boolean,
    val canBuy: Boolean,
    val canTrial: Boolean,
    /** Ruby price of a premium item (0 for the others) and whether the player can pay it now. */
    val rubies: Int = 0,
    val canBuyRubies: Boolean = false,
    /** The premium orb design the preview draws (0 for a plain ball, and for trails and palettes). */
    val style: Int = 0,
    /** Included with Pro, and the loadout this piece belongs to (empty for the older single items). */
    val pro: Boolean = false,
    val loadout: String = "",
)

class LockerState(val shards: Long, val items: List<LockerItem>, val trialAdReady: Boolean, val rubies: Long = 0)

/** The Ruby side of the Shop: the balance, and what the one-way Shards to Rubies exchange can still do today. */
class RubyState(val rubies: Long, val shards: Long, val exchangeLeft: Int, val canExchange: Boolean, val shardsPerRuby: Int)

/** The weekly league. [connected] false: this build has no server. [signedOut]: the server needs a Play Games sign-in. [sample]: placeholder numbers of a test build. */
class LeagueView(
    val connected: Boolean,
    val signedOut: Boolean = false,
    val error: String? = null,
    val division: String = "",
    val rank: Int? = null,
    val total: Int? = null,
    val week: String = "",
    val sample: Boolean = false,
)

/** A Ruby pack the Shop offers: its product id, the Rubies it gives and Play's price text. */
class RubyPack(val productId: String, val rubies: Int, val price: String)
