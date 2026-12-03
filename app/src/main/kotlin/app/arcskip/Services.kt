package app.arcskip

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.google.android.gms.games.PlayGames
import android.util.Log
import android.widget.FrameLayout
import app.arcskip.boards.BoardFetch
import app.arcskip.boards.ClientInfo
import app.arcskip.boards.FileOutboxStore
import app.arcskip.boards.HttpLogin
import app.arcskip.boards.HttpUploadTransport
import app.arcskip.boards.OutboxWorker
import app.arcskip.boards.PgsBoards
import app.arcskip.boards.PublicBoardClient
import app.arcskip.boards.RunRecorder
import app.arcskip.boards.SessionManager
import app.arcskip.boards.SessionStore
import app.arcskip.boards.StoredSession
import app.arcskip.boards.SubmitResult
import app.arcskip.boards.UploadStats
import app.arcskip.boards.UploadStatsStore
import app.arcskip.boards.android.ActivitySource
import app.arcskip.boards.android.PlayGamesAuthCodes
import app.arcskip.boards.android.PlayGamesPort
import app.arcskip.engine.render.FinishedRun
import app.arcskip.integrity.IntegrityClient
import app.arcskip.integrity.IntegrityTokens
import app.arcskip.integrity.TokenResult
import app.arcskip.integrity.android.PlayIntegrityPort
import app.arcskip.monetization.AdCoordinator
import app.arcskip.monetization.AdGateCodec
import app.arcskip.monetization.AdGateStore
import app.arcskip.monetization.AdProvider
import app.arcskip.monetization.BillingOutcome
import app.arcskip.monetization.Clock
import app.arcskip.monetization.CosmeticSink
import app.arcskip.monetization.EntitlementCodec
import app.arcskip.monetization.EntitlementStore
import app.arcskip.monetization.NullAdProvider
import app.arcskip.monetization.Products
import app.arcskip.monetization.PurchaseCoordinator
import app.arcskip.monetization.RewardedEvents
import app.arcskip.monetization.InterstitialEvents
import app.arcskip.monetization.RewardedPlacement
import app.arcskip.monetization.RewardResult
import app.arcskip.monetization.android.MaxAdProvider
import app.arcskip.monetization.android.MaxAdUnits
import app.arcskip.monetization.android.PlayBilling
import app.arcskip.engine.render.UiState
import app.arcskip.policy.AdGateState
import app.arcskip.policy.BannerPolicy
import app.arcskip.policy.GameOverExit
import app.arcskip.policy.ReviveOfferPolicy
import app.arcskip.policy.RunEnd
import app.arcskip.policy.Screen as PolicyScreen
import app.arcskip.ui.AdPreview
import app.arcskip.ui.BoardPage
import app.arcskip.ui.BoardRow
import app.arcskip.ui.BoardScope
import app.arcskip.ui.ShopState
import app.arcskip.ui.UiStore
import app.arcskip.policy.Entitlements
import app.arcskip.policy.PolicyConfig
import app.arcskip.policy.RunKind
import java.io.File
import java.util.concurrent.Executors

/**
 * The composition root: the upload pipeline (run -> outbox -> server -> Play Games), the public leaderboard, the ad coordinator,
 * Play Billing and the entitlement coordinator. It is the only place that sees both the game's runs and the monetization and
 * integrity modules, and it passes plain data between them (a finished run is a [FinishedRun], never a Sim).
 *
 * Test mode ([testMode]): a debug build with no ad network key. Ads are then clearly labelled TEST ads from [PreviewAdProvider], the shop
 * simulates purchases on the device, and the leaderboard shows sample rows when no server address is set. A release build is never in test
 * mode: with no keys it shows no ads, and purchases always go through Play.
 *
 * Threads: runs arrive on the game thread and are handed to one IO thread; ad and billing coordinators run on the main thread.
 * Not exercised on a device by tests: this class compiles against hand-written SDK stubs only.
 */
class Services(private val app: Application) {
    private val prefs: SharedPreferences = app.getSharedPreferences("arcskip", Context.MODE_PRIVATE)
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "arcskip-io").also { it.isDaemon = true } }
    private val main = Handler(Looper.getMainLooper())
    private val clock = Clock { System.currentTimeMillis() }
    @Volatile private var foreground: Activity? = null
    private val activities = ActivitySource { foreground }
    private var bannerHost: FrameLayout? = null
    private var started = false
    private var lastPlayer: String? = null
    val store = UiStore(app)

    /** A debug build with no ad network key: ads and purchases are simulated, and labelled as such. */
    val testMode: Boolean = BuildConfig.DEBUG && BuildConfig.MAX_SDK_KEY.isEmpty()

    val boardIds = PgsBoards(BuildConfig.PGS_BOARD_ALL_TIME, BuildConfig.PGS_BOARD_DAILY)
    private val uploadsEnabled = BuildConfig.BASE_URL.startsWith("https://")

    // ---- upload pipeline -------------------------------------------------------------------------------------
    private val sessions = SessionManager(
        PlayGamesAuthCodes(activities, BuildConfig.PGS_SERVER_CLIENT_ID),
        HttpLogin(if (uploadsEnabled) BuildConfig.BASE_URL else "https://unconfigured.invalid"),
        PrefsSessionStore(prefs),
        { System.currentTimeMillis() / 1000 },
    )
    private val integrity: IntegrityTokens? =
        if (BuildConfig.INTEGRITY_CLOUD_PROJECT != 0L) IntegrityClient(PlayIntegrityPort(app, BuildConfig.INTEGRITY_CLOUD_PROJECT)) else null
    private val worker = OutboxWorker(
        FileOutboxStore(File(app.filesDir, "outbox")),
        HttpUploadTransport(if (uploadsEnabled) BuildConfig.BASE_URL else "https://unconfigured.invalid", sessions),
        integrity ?: IntegrityTokens { TokenResult.Unavailable("not configured", false) },
        PlayGamesPort(activities),
        boardIds,
        ClientInfo(app.packageName, BuildConfig.VERSION_CODE, Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown", if (app.resources.configuration.smallestScreenWidthDp >= 600) "tablet" else "phone"),
    )
    private val recorder = RunRecorder(worker, PrefsUploadStats(prefs))

    // ---- monetization ----------------------------------------------------------------------------------------
    val billing = PlayBilling(app) { main.post { purchases.refresh() } }
    val purchases: PurchaseCoordinator by lazy { PurchaseCoordinator(billing, PrefsEntitlements(prefs), PrefsCosmetics(prefs), { System.currentTimeMillis() / 1000 }) }
    private val preview = PreviewAdProvider { bannerHost }
    private val adProvider: AdProvider = when {
        BuildConfig.MAX_SDK_KEY.isNotEmpty() ->
            MaxAdProvider(MaxAdUnits(BuildConfig.MAX_REWARDED_UNIT, BuildConfig.MAX_INTERSTITIAL_UNIT, BuildConfig.MAX_BANNER_UNIT), { bannerHost })
        testMode -> preview
        else -> NullAdProvider
    }

    /** What the player owns. In test mode the simulated purchases count too; a release build only believes Play. */
    fun entitlements(): Entitlements {
        val e = purchases.current
        return if (testMode) Entitlements(e.removeAds || store.testRemoveAds, e.foundersPack || store.testFounders, e.verifiedAtUtc) else e
    }

    val ads = AdCoordinator(PolicyConfig(), adProvider, PrefsAdGate(prefs), { entitlements() }, clock)

    /** Read on the game thread when a run ends: is a rewarded ad loaded right now? Refreshed on the main thread a few times a second. */
    @Volatile private var rewardedReady = false
    @Volatile var bannerShown = false
        private set

    /** Game thread: should the orb's death wait for a "continue" offer? The policy decides; no ad ready means no offer. */
    fun shouldOfferRevive(score: Int, endCode: String, revives: Int): Boolean {
        val end = RunEnd.parse(endCode) ?: return false
        if (!rewardedReady) return false
        return ReviveOfferPolicy.decide(PolicyConfig().sanitized(), RunKind.FREE, end, score, store.best, revives).offer
    }

    /** The banner follows the policy: menu screens only, never in play, never after Remove Ads. Call before the screen is built. */
    fun onUiState(state: Int) {
        val screen = when (state) {
            UiState.MENU -> PolicyScreen.MENU
            UiState.PAUSED -> PolicyScreen.PAUSE
            UiState.OVER -> PolicyScreen.GAME_OVER
            else -> PolicyScreen.GAME
        }
        val show = BannerPolicy.decide(entitlements(), screen).show
        bannerShown = show
        adProvider.setBannerVisible(show)
    }

    private val pulse: Runnable = object : Runnable {
        override fun run() {
            ads.tick()
            rewardedReady = ads.isRewardedReady(RewardedPlacement.REVIVE)
            main.postDelayed(this, 250)
        }
    }

    // ---- Game Over: continue, interstitial ---------------------------------------------------------------------

    /** Main thread, the game-over card is being built. True when the Continue button should be offered (the game is holding the run open for it). */
    fun reviveOnOffer(held: Boolean, score: Int, previousBest: Int): Boolean {
        if (!held) return false
        return ads.onRunDied(RunKind.FREE, RunEnd.COLL, score, previousBest).show
    }

    fun watchToContinue(done: (Boolean) -> Unit) {
        ads.requestRevive { r -> done(r is RewardResult.Granted) }
    }

    fun gameOverExit(retry: Boolean) {
        ads.onGameOverExit(RunKind.FREE, if (retry) GameOverExit.RETRY else GameOverExit.MENU)
    }

    // ---- shop ------------------------------------------------------------------------------------------------

    fun shopState(): ShopState {
        val e = entitlements()
        fun price(id: String, fallback: String) = billing.priceOf(id) ?: if (testMode) fallback else "..."
        return ShopState(e.removeAds, e.foundersPack, price(Products.REMOVE_ADS, "\u20B9199"), price(Products.FOUNDERS_PACK, "\u20B9399"), testMode)
    }

    /** Opens Play's purchase sheet; in test mode the purchase is only simulated on this device. [done] gets a short message. */
    fun buy(a: Activity, removeAds: Boolean, done: (String) -> Unit) {
        val product = if (removeAds) Products.REMOVE_ADS else Products.FOUNDERS_PACK
        if (testMode) {
            if (removeAds) store.testRemoveAds = true else store.testFounders = true
            main.post { onUiState(UiState.MENU) }
            return done("Test purchase: no money was charged.")
        }
        billing.buy(a, product) { out ->
            main.post {
                purchases.refresh {
                    done(when (out) {
                        BillingOutcome.OK, BillingOutcome.ALREADY_OWNED -> "Purchase complete. Thank you!"
                        BillingOutcome.PENDING -> "Payment is pending. It will unlock when it completes."
                        BillingOutcome.CANCELLED -> "Purchase cancelled."
                        BillingOutcome.UNAVAILABLE -> "Google Play is not available right now."
                        BillingOutcome.ERROR -> "The purchase could not be completed."
                    })
                }
            }
        }
    }

    fun restore(done: (String) -> Unit) {
        if (testMode) return done(if (store.testRemoveAds || store.testFounders) "Test purchases restored." else "No purchases to restore.")
        purchases.refresh { done(if (purchases.current.removeAds || purchases.current.foundersPack) "Purchases restored." else "No purchases found on this Google account.") }
    }

    /** Test mode only: show an ad on demand so its look can be reviewed. */
    fun previewAd(kind: AdPreview) {
        when (kind) {
            AdPreview.BANNER -> { bannerShown = true; adProvider.setBannerVisible(true) }
            AdPreview.INTERSTITIAL -> preview.showInterstitial(object : InterstitialEvents { override fun onDisplayed() {}; override fun onClosed() {}; override fun onFailed(reason: String) {} })
            AdPreview.REWARDED -> preview.showRewarded(RewardedPlacement.REVIVE, "preview", object : RewardedEvents { override fun onEarned() {}; override fun onClosed() {}; override fun onFailed(reason: String) {} })
        }
    }

    // ---- public leaderboard ----------------------------------------------------------------------------------
    private val boardClient: PublicBoardClient? =
        BuildConfig.LEADERBOARD_URL.trimEnd('/').takeIf { it.startsWith("https://") }?.let { PublicBoardClient(it) }

    /** Loads a board on a worker thread and answers on the main thread. */
    fun loadBoard(scope: BoardScope, done: (BoardPage) -> Unit) {
        val client = boardClient
        if (client == null) {
            main.post { done(if (testMode) sampleBoard() else BoardPage(emptyList(), null, 0, notConnected = true)) }
            return
        }
        io.execute {
            flushBoard()
            val me = store.playerId
            val page = when (val r = client.top(scope.wire, me, 50)) {
                is BoardFetch.Failed -> BoardPage(emptyList(), null, 0, error = r.reason)
                is BoardFetch.Ok -> {
                    val b = r.board
                    val m = b.me
                    BoardPage(
                        b.rows.map { BoardRow(it.rank, it.name, it.score, m != null && it.rank == m.rank && it.name == m.name) },
                        m?.let { BoardRow(it.rank, it.name, it.score, true) },
                        b.total,
                    )
                }
            }
            main.post { done(page) }
        }
    }

    /** Test builds with no server address: a believable full list so the screen can be reviewed. Marked as sample on screen. */
    private fun sampleBoard(): BoardPage {
        val names = listOf("Nova", "Kestrel", "Orbit-9", "Luna", "Vega", "Pilot-7F2A", "Zenith", "Comet", "Atlas", "Ion", "Rhea", "Quasar")
        val scores = listOf(184, 171, 160, 152, 143, 131, 124, 117, 109, 98, 90, 83)
        val mine = store.best
        val rows = ArrayList<BoardRow>()
        var meRow: BoardRow? = null
        var rank = 1
        var placed = mine <= 0
        for (i in names.indices) {
            if (!placed && mine >= scores[i]) { meRow = BoardRow(rank, store.playerName, mine, true); rows.add(meRow); rank++; placed = true }
            rows.add(BoardRow(rank, names[i], scores[i], false)); rank++
        }
        if (!placed) { meRow = BoardRow(rank, store.playerName, mine, true); rows.add(meRow) }
        return BoardPage(rows, meRow, rows.size, sample = true, notConnected = true)
    }

    /** Queues the run's score for the public board when it is the player's best so far (game thread; the work happens on the IO thread). */
    private fun queueBoardScore(run: FinishedRun) {
        if (boardClient == null || run.mode != "FREE" || run.score <= 0) return
        val sent = prefs.getInt("board_sent_best", 0)
        val pending = prefs.getInt("board_pending_score", 0)
        if (run.score <= sent || run.score <= pending) return
        val replay = if (run.replayJson.length <= 40_000) run.replayJson else ""
        val body = PublicBoardClient.scoreBody(store.playerId, store.playerName, run.score, run.streak, run.ticks, run.sim.ifEmpty { "s2" }, run.seedId, BuildConfig.VERSION_CODE, replay)
        prefs.edit().putInt("board_pending_score", run.score).apply()
        store.pendingBoardBody = body
        io.execute { flushBoard() }
    }

    /** IO thread: sends the pending best score. A network failure keeps it for next time; a refusal drops it. */
    private fun flushBoard() {
        val client = boardClient ?: return
        val body = store.pendingBoardBody ?: return
        val score = prefs.getInt("board_pending_score", 0)
        when (client.submit(body)) {
            SubmitResult.ACCEPTED -> { prefs.edit().putInt("board_sent_best", score).putInt("board_pending_score", 0).apply(); store.pendingBoardBody = null }
            SubmitResult.REJECTED -> { prefs.edit().putInt("board_pending_score", 0).apply(); store.pendingBoardBody = null }
            SubmitResult.RETRY -> {}
        }
    }

    // ---- screens ---------------------------------------------------------------------------------------------
    /** The Ranks button needs Play Games to be configured (its app id and the all-time board id). */
    val leaderboardAvailable: Boolean get() = BuildConfig.PGS_APP_ID.isNotEmpty() && BuildConfig.PGS_BOARD_ALL_TIME.isNotEmpty()

    /** Opens Google's own leaderboard screen for the all-time board. */
    fun showLeaderboard(a: Activity) {
        if (!leaderboardAvailable) return
        PlayGames.getLeaderboardsClient(a).getLeaderboardIntent(BuildConfig.PGS_BOARD_ALL_TIME)
            .addOnSuccessListener { intent -> a.startActivityForResult(intent, RC_LEADERBOARD) }
            .addOnFailureListener { Toast.makeText(a, "Sign in to Google Play Games to see the ranks.", Toast.LENGTH_LONG).show() }
    }

    // ---- Activity lifecycle (main thread) -------------------------------------------------------------------
    fun onActivityCreated(a: Activity, host: FrameLayout) {
        bannerHost = host
        (adProvider as? MaxAdProvider)?.attach(a)
        preview.refresh()
    }

    fun onActivityDestroyed(a: Activity) {
        ads.onActivityGone()
        (adProvider as? MaxAdProvider)?.detach()
        bannerHost = null
        preview.refresh()
    }

    fun onResumed(a: Activity) { foreground = a }
    fun onPaused(a: Activity) { if (foreground === a) foreground = null }

    fun onStarted() {
        if (!started) {
            started = true
            MaxAdProvider.initialize(app, BuildConfig.MAX_SDK_KEY, null) {}
            billing.connect { ok -> if (ok) purchases.refresh() }
        }
        io.execute { warmUpAndPump(); flushBoard() }
        main.removeCallbacks(tick)
        main.postDelayed(tick, PUMP_EVERY_MS)
        main.removeCallbacks(pulse)
        main.post(pulse)
    }

    fun onStopped() { main.removeCallbacks(tick); main.removeCallbacks(pulse) }

    private val tick: Runnable = Runnable {
        io.execute { warmUpAndPump(); flushBoard() }
        main.postDelayed(tick, PUMP_EVERY_MS)
    }

    // ---- runs (game thread) ----------------------------------------------------------------------------------
    fun onRunFinished(run: FinishedRun) {
        main.post { ads.onRunFinalized(if (run.mode == "DAILY") RunKind.DAILY else RunKind.FREE, run.ticks) }
        queueBoardScore(run)
        if (!uploadsEnabled) return
        io.execute {
            try {
                recorder.onRunFinished(run.mode, run.score, run.streak, run.replayJson, System.currentTimeMillis())
                warmUpAndPump()
            } catch (t: Throwable) {
                Log.w(TAG, "could not queue the run", t)
            }
        }
    }

    private fun warmUpAndPump() {
        if (!uploadsEnabled) return
        try {
            (integrity as? IntegrityClient)?.warmUp()
            val r = worker.pump(System.currentTimeMillis())
            announcePlayer()
            if (r.attempted > 0) Log.i(TAG, "outbox: attempted=${r.attempted} ranked=${r.ranked} retried=${r.retried} dead=${r.dead} pgs=${r.pgsSubmitted}")
        } catch (t: Throwable) {
            Log.w(TAG, "outbox pump failed", t)
        }
    }

    /** The ad network's {USER_ID} must be the id the server knows the player by; set it once a sign-in has happened. */
    private fun announcePlayer() {
        val id = sessions.playerId()
        if (id == lastPlayer || BuildConfig.MAX_SDK_KEY.isEmpty()) return
        lastPlayer = id
        main.post { MaxAdProvider.setPlayer(app, id) }
    }

    private companion object {
        const val TAG = "ArcSkip"
        const val PUMP_EVERY_MS = 5L * 60_000
        const val RC_LEADERBOARD = 9004
    }
}

// ---- small stores: every one only keeps a string the pure codecs understand -----------------------------------------

private class PrefsSessionStore(private val p: SharedPreferences) : SessionStore {
    override fun load(): StoredSession? {
        val parts = (p.getString("session", null) ?: return null).split('|')
        if (parts.size != 3) return null
        val exp = parts[1].toLongOrNull() ?: return null
        return StoredSession(parts[0], exp, parts[2].ifEmpty { null })
    }

    override fun save(s: StoredSession?) {
        if (s == null) p.edit().remove("session").apply()
        else p.edit().putString("session", s.token + "|" + s.expiresUtcSec + "|" + (s.playerId ?: "")).apply()
    }
}

private class PrefsUploadStats(private val p: SharedPreferences) : UploadStatsStore {
    override fun load(): UploadStats {
        val v = (p.getString("upload_stats", null) ?: return UploadStats()).split(';')
        return try { UploadStats(v[0].toInt(), v[1].toLong(), v[2].toInt()) } catch (e: Exception) { UploadStats() }
    }

    override fun save(s: UploadStats) { p.edit().putString("upload_stats", "${s.bestFree};${s.freeDay};${s.freeToday}").apply() }
}

private class PrefsAdGate(private val p: SharedPreferences) : AdGateStore {
    override fun load(): AdGateState = AdGateCodec.decode(p.getString("ad_gate", null))
    override fun save(s: AdGateState) { p.edit().putString("ad_gate", AdGateCodec.encode(s)).apply() }
}

private class PrefsEntitlements(private val p: SharedPreferences) : EntitlementStore {
    override fun load(): Entitlements = EntitlementCodec.decode(p.getString("entitlements", null))
    override fun save(e: Entitlements) { p.edit().putString("entitlements", EntitlementCodec.encode(e)).apply() }
}

/** The set of cosmetic ids the player owns; a set makes every grant idempotent. The collection screen reads it later. */
private class PrefsCosmetics(private val p: SharedPreferences) : CosmeticSink {
    override fun grant(g: app.arcskip.monetization.CosmeticGrant) {
        val have = HashSet(p.getStringSet("cosmetics", emptySet()) ?: emptySet())
        if (have.addAll(g.cosmeticIds)) p.edit().putStringSet("cosmetics", have).apply()
    }
}
