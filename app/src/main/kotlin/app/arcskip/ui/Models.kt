package app.arcskip.ui

/** One line of a leaderboard. [me] marks the player's own line. */
class BoardRow(val rank: Int, val name: String, val score: Int, val me: Boolean)

/**
 * What the Ranks screen shows. [error] is a short reason when nothing could be loaded; [notConnected] means no server address is set in this build (nothing to retry). [sample] is true for the placeholder rows a test
 * build shows when no leaderboard server is configured, so a design review can see a full list.
 */
class BoardPage(val rows: List<BoardRow>, val me: BoardRow?, val total: Int, val error: String? = null, val sample: Boolean = false, val notConnected: Boolean = false)

/** What the Shop screen shows. [testMode] means purchases are simulated on this device (a test build with no Play Console products). */
class ShopState(
    val removeAds: Boolean,
    val founders: Boolean,
    val removeAdsPrice: String,
    val foundersPrice: String,
    val testMode: Boolean,
)

/** Ads a test build can show on demand from the settings screen, to see how they will look. */
enum class AdPreview { BANNER, INTERSTITIAL, REWARDED }

/** Which leaderboard period. */
enum class BoardScope(val wire: String, val title: String) {
    DAY("day", "TODAY"), WEEK("week", "WEEK"), ALL("all", "ALL TIME")
}
