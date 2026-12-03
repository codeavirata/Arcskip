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
import app.arcskip.boards.ClientInfo
import app.arcskip.boards.FileOutboxStore
import app.arcskip.boards.HttpLogin
import app.arcskip.boards.HttpUploadTransport
import app.arcskip.boards.OutboxWorker
import app.arcskip.boards.PgsBoards
import app.arcskip.boards.RunRecorder
import app.arcskip.boards.SessionManager
import app.arcskip.boards.SessionStore
import app.arcskip.boards.StoredSession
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
import app.arcskip.monetization.Clock
import app.arcskip.monetization.CosmeticSink
import app.arcskip.monetization.EntitlementCodec
import app.arcskip.monetization.EntitlementStore
import app.arcskip.monetization.NullAdProvider
import app.arcskip.monetization.PurchaseCoordinator
import app.arcskip.monetization.android.MaxAdProvider
import app.arcskip.monetization.android.MaxAdUnits
import app.arcskip.monetization.android.PlayBilling
import app.arcskip.policy.AdGateState
import app.arcskip.policy.Entitlements
import app.arcskip.policy.PolicyConfig
import app.arcskip.policy.RunKind
import java.io.File
import java.util.concurrent.Executors

/**
 * The composition root for everything Phase 4 adds: the upload pipeline (run -> outbox -> server -> Play Games), the ad
 * coordinator, Play Billing and the entitlement coordinator. It is the only place that sees both the game's runs and the
 * monetization and integrity modules, and it passes plain data between them (a finished run is a [FinishedRun], never a Sim).
 *
 * Threads: runs arrive on the game thread and are handed to one IO thread; ad and billing coordinators run on the main thread.
 * Not exercised on a device: this class compiles against hand-written SDK stubs only.
 *
 * What is NOT wired because the game has no screen for it yet: the revive offer, the Game Over -> Menu hand-off (interstitial),
 * the shop (purchases), missions (2x shards) and the Daily Seed picker. [ads], [purchases], [billing] and [boardIds] are ready
 * for those screens to call; today the live game plays free-play runs, uploads the qualifying ones and counts runs for ad pacing.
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
    private val adProvider: AdProvider =
        if (BuildConfig.MAX_SDK_KEY.isEmpty()) NullAdProvider
        else MaxAdProvider(MaxAdUnits(BuildConfig.MAX_REWARDED_UNIT, BuildConfig.MAX_INTERSTITIAL_UNIT, BuildConfig.MAX_BANNER_UNIT), { bannerHost })
    val ads = AdCoordinator(PolicyConfig(), adProvider, PrefsAdGate(prefs), { purchases.current }, clock)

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
    }

    fun onActivityDestroyed(a: Activity) {
        ads.onActivityGone()
        (adProvider as? MaxAdProvider)?.detach()
        bannerHost = null
    }

    fun onResumed(a: Activity) { foreground = a }
    fun onPaused(a: Activity) { if (foreground === a) foreground = null }

    fun onStarted() {
        if (!started) {
            started = true
            MaxAdProvider.initialize(app, BuildConfig.MAX_SDK_KEY, null) {}
            billing.connect { ok -> if (ok) purchases.refresh() }
        }
        io.execute { warmUpAndPump() }
        main.removeCallbacks(tick)
        main.postDelayed(tick, PUMP_EVERY_MS)
    }

    fun onStopped() { main.removeCallbacks(tick) }

    private val tick: Runnable = Runnable {
        io.execute { warmUpAndPump() }
        main.postDelayed(tick, PUMP_EVERY_MS)
    }

    // ---- runs (game thread) ----------------------------------------------------------------------------------
    fun onRunFinished(run: FinishedRun) {
        main.post { ads.onRunFinalized(if (run.mode == "DAILY") RunKind.DAILY else RunKind.FREE, run.ticks) }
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
