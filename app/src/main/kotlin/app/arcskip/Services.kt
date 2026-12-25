package app.arcskip

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.content.Intent
import android.net.Uri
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
import app.arcskip.boards.SavedScore
import app.arcskip.boards.ScoreOutbox
import app.arcskip.boards.ScoreState
import app.arcskip.boards.SessionManager
import app.arcskip.boards.SessionStore
import app.arcskip.boards.StoredSession
import app.arcskip.boards.SubmitResult
import app.arcskip.boards.UploadStats
import app.arcskip.boards.UploadStatsStore
import app.arcskip.sim.Sim
import app.arcskip.sim.Tuning
import app.arcskip.engine.loop.RunStats
import app.arcskip.policy.DeathCause
import app.arcskip.policy.FlightLog
import app.arcskip.policy.FlightLogCodec
import app.arcskip.ui.RunReport
import app.arcskip.boards.HttpsWalletTransport
import app.arcskip.boards.PinnedTls
import app.arcskip.boards.Wallet
import app.arcskip.boards.WalletOp
import app.arcskip.boards.WalletOutcome
import app.arcskip.boards.WalletStorage
import app.arcskip.boards.WalletSync
import app.arcskip.boards.android.ActivitySource
import app.arcskip.boards.android.PlayGamesAuthCodes
import app.arcskip.boards.android.PlayGamesPort
import app.arcskip.boards.android.ScoreDb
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
import app.arcskip.monetization.RubyPacks
import app.arcskip.monetization.Products
import app.arcskip.monetization.PurchaseState
import app.arcskip.monetization.PurchaseCoordinator
import app.arcskip.monetization.RewardedEvents
import app.arcskip.monetization.InterstitialEvents
import app.arcskip.monetization.RewardedPlacement
import app.arcskip.monetization.RewardResult
import app.arcskip.monetization.android.AdConsent
import app.arcskip.monetization.android.AdMobProvider
import app.arcskip.monetization.android.AdMobUnits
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
import app.arcskip.ui.RubyPack
import app.arcskip.ui.SavedRow
import app.arcskip.ui.RubyState
import app.arcskip.ui.ShopState
import app.arcskip.ui.RunBook
import app.arcskip.ui.UiStore
import app.arcskip.policy.AttemptAccess
import app.arcskip.policy.Catalog
import app.arcskip.policy.CosmeticKind
import app.arcskip.policy.DailyAttemptPolicy
import app.arcskip.policy.Economy
import app.arcskip.policy.Missions
import app.arcskip.policy.Profile
import app.arcskip.policy.ProfileCodec
import app.arcskip.policy.ShardBoostPolicy
import app.arcskip.policy.SkinTrialPolicy
import app.arcskip.policy.Entitlements
import app.arcskip.boards.HeldRun
import app.arcskip.boards.HeldRunCodec
import app.arcskip.boards.LeagueClient
import app.arcskip.boards.LeagueResult
import app.arcskip.hud.HudDataSource
import app.arcskip.replay.Seeds
import app.arcskip.monetization.Grant
import app.arcskip.ui.DailyView
import app.arcskip.ui.LeagueView
import app.arcskip.ui.LockerItem
import app.arcskip.ui.LockerState
import app.arcskip.ui.MissionRow
import java.time.LocalDate
import java.time.ZoneOffset
import app.arcskip.policy.PolicyConfig
import app.arcskip.policy.RunKind
import java.io.File
import java.util.concurrent.Executors

/**
 * The composition root: the upload pipeline (run -> outbox -> server -> Play Games), the public leaderboard, the ad coordinator,
 * Play Billing and the entitlement coordinator. It is the only place that sees both the game's runs and the monetization and
 * integrity modules, and it passes plain data between them (a finished run is a [FinishedRun], never a Sim).
 *
 * Test mode ([testMode]): a debug build (Google forbids real ads in one). Ads are then clearly labelled TEST ads from [PreviewAdProvider], the shop
 * simulates purchases on the device, and the leaderboard shows sample rows when no server address is set. A release build is never in test
 * mode: its ads come from AdMob, and purchases always go through Play.
 *
 * Threads: runs arrive on the game thread and are handed to one IO thread; ad and billing coordinators run on the main thread.
 * Not exercised on a device by tests: this class compiles against hand-written SDK stubs only.
 */
class Services(private val app: Application, private val telemetry: Telemetry) {
    private val prefs: SharedPreferences = app.getSharedPreferences("arcskip", Context.MODE_PRIVATE)
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "arcskip-io").also { it.isDaemon = true } }
    private val main = Handler(Looper.getMainLooper())
    private val clock = Clock { System.currentTimeMillis() }
    @Volatile private var foreground: Activity? = null
    private val activities = ActivitySource { foreground }
    private var bannerHost: FrameLayout? = null
    private var started = false
    val store = UiStore(app)

    /** A debug build: ads and purchases are simulated, and labelled as such. With SAMPLE_ADS it loads Google's own sample ads through the real SDK instead. */
    val testMode: Boolean = BuildConfig.DEBUG && !BuildConfig.SAMPLE_ADS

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
    val billing = PlayBilling(app) { main.post { purchases.refresh(); claimRubyPacks() } }
    val purchases: PurchaseCoordinator by lazy { PurchaseCoordinator(billing, PrefsEntitlements(prefs), PrefsCosmetics(prefs), { System.currentTimeMillis() / 1000 }) }
    private val preview = PreviewAdProvider { bannerHost }
    private val adProvider: AdProvider = when {
        testMode -> preview
        BuildConfig.ADMOB_APP_ID.isNotEmpty() ->
            AdMobProvider(AdMobUnits(BuildConfig.ADMOB_REWARDED_UNIT, BuildConfig.ADMOB_INTERSTITIAL_UNIT, BuildConfig.ADMOB_BANNER_UNIT), { bannerHost })
        else -> NullAdProvider
    }
    private val adMob: AdMobProvider? get() = adProvider as? AdMobProvider
    private val consent: AdConsent? by lazy { if (adMob == null) null else AdConsent(app) }
    private var consentAsked = false
    private var adsStarted = false

    /** Every launch: ask Google whether a consent message is due, then start the ads if the player's choice allows it. Main thread. */
    private fun startAds(a: Activity) {
        val c = consent ?: return
        if (!consentAsked) {
            consentAsked = true
            c.gather(a) {
                startAdsIfAllowed()
                telemetry.allowAnalytics(c.analyticsAllowed)
            }
        }
        startAdsIfAllowed() // the choice from the last launch is enough to start; a new one is picked up when the message closes
    }

    private fun startAdsIfAllowed() {
        val p = adMob ?: return
        if (adsStarted || consent?.canRequestAds != true) return
        adsStarted = true
        AdMobProvider.initialize(app, BuildConfig.ADMOB_APP_ID) { p.onSdkReady() }
    }

    /** True where the player must be able to change the ad choice later (Europe, for example). */
    val adPrivacyAvailable: Boolean get() = consent?.hasPrivacyOptions == true

    fun openAdPrivacy(a: Activity, done: (Boolean) -> Unit) {
        val c = consent ?: return done(false)
        c.showPrivacyOptions(a) { ok ->
            startAdsIfAllowed()
            telemetry.allowAnalytics(c.analyticsAllowed)
            done(ok)
        }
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

    /** How much room the menu screens leave at the bottom while a banner is up: the banner's own height (an adaptive banner is taller on a tablet) and a little air. */
    val bannerSpaceDp: Float get() = (adMob?.bannerHeightDp() ?: 50) + 14f

    /** Game thread: should the orb's death wait for a "continue" offer? The policy decides; no ad ready means no offer. */
    fun shouldOfferRevive(score: Int, endCode: String, revives: Int): Boolean {
        val end = RunEnd.parse(endCode) ?: return false
        if (revives >= Tuning.MAX_REVIVES || !ReviveOfferPolicy.allowed(PolicyConfig().sanitized(), runKindNow, end, revives)) return false
        // Rubies keep a run alive whenever the player can pay, with no ad and no score threshold.
        if (Economy.canPayContinueRubies(profile, revives)) return true
        if (!rewardedReady) return false
        return ReviveOfferPolicy.decide(PolicyConfig().sanitized(), runKindNow, end, score, store.best, revives).offer
    }

    /** The banner follows the policy: menu screens only, never in play, never after Remove Ads. Call before the screen is built. */
    fun onUiState(state: Int) {
        audio.onUiState(state)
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
            syncFounders()
            main.postDelayed(this, 250)
        }
    }

    // ---- Game Over: continue, interstitial ---------------------------------------------------------------------

    /** Main thread, the game-over card is being built. True when the Continue button should be offered (the game is holding the run open for it). */
    fun reviveOnOffer(held: Boolean, score: Int, previousBest: Int): Boolean {
        if (!held) return false
        val offer = ads.onRunDied(runKindNow, RunEnd.COLL, score, previousBest, Economy.canPayContinueRubies(profile, ads.gate.revivesThisRun))
        videoOffered = offer.video
        return offer.show
    }

    /** The open offer includes the rewarded video (and the shard payment), not only Rubies. */
    @Volatile var videoOffered = false
        private set

    fun watchToContinue(done: (Boolean) -> Unit) {
        ads.requestRevive { r -> done(r is RewardResult.Granted) }
    }

    /** Continues the run on screen may still use, counting the one on offer. */
    fun continuesLeft(): Int = ads.revivesLeft

    /** Continues already taken in the run on screen. */
    fun continuesUsed(): Int = ads.gate.revivesThisRun

    /** The last continue of a run can be paid in Star Shards instead of a video. True when this offer is that one and the player can afford it. */
    fun canPayContinue(): Boolean = videoOffered && ads.revivesLeft == 1 && Economy.canPayContinue(profile)

    /** Pays for the offered continue with shards (main thread). False when it is not payable now. */
    fun payContinue(): Boolean {
        if (!canPayContinue() || !ads.takeReviveWithShards()) return false
        update { Economy.payContinue(it) }
        return true
    }

    /** Any continue of the run (not only the last) can be paid in Rubies, while an offer is open; the run still counts as assisted, like every continue. */
    fun canPayContinueRubies(): Boolean = ads.rubyContinueOpen && Economy.canPayContinueRubies(profile, ads.gate.revivesThisRun)

    /** Rubies the offered continue costs: it rises with every continue already used in this run. */
    fun continueRubyCost(): Int = Economy.continueCost(ads.gate.revivesThisRun)

    /** Pays for the offered continue with Rubies (main thread). False when it is not payable now. */
    fun payContinueRubies(): Boolean {
        val taken = ads.gate.revivesThisRun
        val cost = Economy.continueCost(taken)
        if (!canPayContinueRubies() || !ads.takeRevive()) return false
        update { Economy.payContinueRubies(it, taken) }
        walletNote(WalletOp.spend("sp:" + java.util.UUID.randomUUID().toString().replace("-", "").take(24), cost, "continue"))
        return true
    }

    // ---- rubies ----------------------------------------------------------------------------------------------

    val rubies: Long get() = profile.rubies

    fun rubyState(): RubyState {
        val p = profile
        return RubyState(p.rubies, p.shards, Economy.exchangeLeft(p, dayId()), Economy.canExchange(p, dayId()), Economy.SHARDS_PER_RUBY)
    }

    // ---- the server wallet --------------------------------------------------------------------------------------------
    // The server holds the true Ruby balance (cloudflare/leaderboard/src/wallet.js). This phone keeps a mirror so screens answer at once,
    // queues what the player did, sends it signed over a pinned connection, and replaces the mirror with the server's number.
    // It only takes the server's side when the server says it can verify Google Play purchases itself; otherwise Rubies stay local.

    private val walletStorage = object : WalletStorage {
        override var key: String? get() = store.walletKey; set(v) { store.walletKey = v }
        override var pendingJson: String get() = store.walletPending; set(v) { store.walletPending = v }
        override var offeredKey: String? get() = store.walletOfferedKey; set(v) { store.walletOfferedKey = v }
        override var opened: Boolean get() = store.walletOpened; set(v) { store.walletOpened = v }
    }
    private val wallet: WalletSync? =
        BuildConfig.LEADERBOARD_URL.trimEnd('/').takeIf { it.startsWith("https://") }?.let { url ->
            val pins = PinnedTls.parsePins(BuildConfig.LEADERBOARD_PINS)
            WalletSync(HttpsWalletTransport(url, if (pins.isEmpty()) null else PinnedTls.factory(pins)), walletStorage, store.playerId)
        }

    /** Sends the queue (and [extra]) and, when the server is authoritative and nothing is waiting, makes the local balance equal to its. Worker thread. */
    private fun walletFlush(extra: List<WalletOp> = emptyList()): WalletOutcome? {
        val w = wallet ?: return null
        if (testMode) return null
        val out = w.flush(extra) { profile.rubies }
        if (out is WalletOutcome.Synced && out.adopt) {
            val balance = out.balance
            // something done since then is still to be sent: the server's number does not know it yet, and the next answer will
            main.post { if (w.pendingCount() == 0 && profile.rubies != balance) update { it.copy(rubies = balance) } }
        }
        return out
    }

    /** Tells the wallet what the player did; sends it in the background. */
    private fun walletNote(op: WalletOp) {
        val w = wallet ?: return
        if (testMode) return
        w.enqueue(op)
        io.execute { walletFlush() }
    }

    /** Called when the app opens: send anything left over and take the server's balance. */
    fun walletSyncNow() { if (wallet != null && !testMode) io.execute { walletFlush() } }

    /** One Ruby for 100 Star Shards, two a day at most. Returns a short message. */
    fun exchangeRubies(): String {
        val day = dayId()
        if (Economy.exchangeLeft(profile, day) <= 0) return "Two Rubies a day from shards. Come back tomorrow."
        if (profile.shards < Economy.SHARDS_PER_RUBY) return "You need " + Economy.SHARDS_PER_RUBY + " Star Shards for 1 Ruby."
        update { Economy.exchange(it, day) }
        walletNote(WalletOp.exchange("ex:" + day + ":" + profile.exchangedToday))
        return "+1 Ruby"
    }

    /**
     * A Founder's Pack that Play says is paid: tells the server, which asks Google itself and then shows the gold glow on this pilot's leaderboard
     * line to everyone (a refund takes it away again; the server checks once a day). Nothing is consumed or credited, so repeating it is harmless;
     * after the server confirmed, it is not asked again for the same purchase, and after a failure it waits six hours.
     */
    private fun claimFounder() {
        if (wallet == null || testMode) return
        billing.queryOwned { q ->
            val p = q.purchases.firstOrNull { it.productId == Products.FOUNDERS_PACK && it.state == PurchaseState.PURCHASED } ?: return@queryOwned
            val opId = "fd:" + Wallet.sha256Hex(p.purchaseToken).take(24)
            val now = System.currentTimeMillis()
            if (prefs.getString("founder_claimed", null) == opId || now - prefs.getLong("founder_claim_try", 0L) < 6L * 3_600_000) return@queryOwned
            prefs.edit().putLong("founder_claim_try", now).apply()
            io.execute {
                val out = walletFlush(listOf(WalletOp.founder(opId, Products.FOUNDERS_PACK, p.purchaseToken)))
                if (out is WalletOutcome.Synced && (opId in out.applied || out.founder)) prefs.edit().putString("founder_claimed", opId).apply()
            }
        }
    }

    /**
     * Ruby packs Play says were paid. With a server wallet that can verify purchases, the server asks Google itself and credits; the purchase is
     * consumed only after it did (or said it had already). Without one, the pack is credited here (idempotent by order) as before.
     */
    fun claimRubyPacks() {
        claimFounder()
        billing.claimRubyPacks { productId, eventId, token, consume ->
            val pack = RubyPacks.of(productId) ?: return@claimRubyPacks
            val w = wallet
            if (w == null || testMode) {
                update { Economy.grantRubies(it, eventId, pack.rubies) }
                consume()
                return@claimRubyPacks
            }
            io.execute {
                val opId = "play:" + Wallet.sha256Hex(token).take(40)
                val out = walletFlush(listOf(WalletOp.claim(opId, productId, token)))
                if (out is WalletOutcome.Synced) {
                    val why = out.rejected[opId]
                    when {
                        opId in out.applied || why == "order used" -> consume()
                        why == "wallet off" || !out.play -> { main.post { update { Economy.grantRubies(it, eventId, pack.rubies) }; consume() } }
                        // "not paid": Google does not know this purchase as paid, so nothing is credited and nothing consumed
                    }
                }
                // offline or a server error: the purchase stays unconsumed and the next claim tries again (Play refunds an unacknowledged one after 3 days)
            }
        }
    }

    /** The packs the Shop offers: id, rubies, price text. */
    fun rubyPacks(): List<RubyPack> = RubyPacks.ALL.map { pk ->
        RubyPack(pk.productId, pk.rubies.toInt(), billing.priceOf(pk.productId) ?: if (testMode) "\u20B9" + pk.inr else "...")
    }

    fun buyRubyPack(a: Activity, productId: String, done: (String) -> Unit) {
        val pack = RubyPacks.of(productId) ?: return done("That pack is not available.")
        if (testMode) {
            update { Economy.grantRubies(it, "test:ruby:" + System.currentTimeMillis(), pack.rubies) }
            return done("Test purchase: +" + pack.rubies + " Rubies, no money was charged.")
        }
        billing.buy(a, productId) { out ->
            main.post {
                claimRubyPacks()
                done(when (out) {
                    BillingOutcome.OK, BillingOutcome.ALREADY_OWNED -> "Purchase complete: Rubies are on their way."
                    BillingOutcome.PENDING -> "Payment is pending. The Rubies arrive when it completes."
                    BillingOutcome.CANCELLED -> "Purchase cancelled."
                    BillingOutcome.UNAVAILABLE -> "Google Play is not available right now."
                    BillingOutcome.ERROR -> "The purchase could not be completed."
                })
            }
        }
    }

    fun lockerBuyRubies(id: String): String {
        if (!Economy.canBuyWithRubies(profile, id)) return "Not enough Rubies yet."
        val before = profile.rubies
        update { Economy.equip(Economy.buyWithRubies(it, id), id) }
        val cost = (before - profile.rubies).toInt()
        if (cost > 0) walletNote(WalletOp.spend("sp:" + java.util.UUID.randomUUID().toString().replace("-", "").take(24), cost, "item"))
        return "Unlocked and equipped."
    }

    /** Free Rubies from medals and streaks: each event id pays once. */
    fun grantRubies(events: List<Pair<String, Long>>) {
        val before = profile.rubies
        update { p -> events.fold(p) { q, e -> Economy.grantRubies(q, e.first, e.second) } }
        for (e in events) walletNote(WalletOp.earn(e.first))
        val n = profile.rubies - before
        if (n > 0) main.post { Toast.makeText(app, "+$n Rubies", Toast.LENGTH_SHORT).show() }
    }

    /** The guided first run was played to its end: 5 Rubies, once (the ledger makes a second call add nothing). */
    fun onCoachFinished() { telemetry.tutorialFinished(); update { Economy.grantRubies(it, "coach", Economy.RUBIES_TUTORIAL) }; walletNote(WalletOp.earn("coach")) }

    fun gameOverExit(retry: Boolean) {
        ads.onGameOverExit(runKindNow, if (retry) GameOverExit.RETRY else GameOverExit.MENU)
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

    /** Loads a board on a worker thread and answers on the main thread. With no connection the page carries the pilot's own saved runs instead. */
    fun loadBoard(scope: BoardScope, assisted: Boolean, done: (BoardPage) -> Unit) {
        val client = boardClient
        if (client == null) {
            main.post { done(if (testMode) sampleBoard() else BoardPage(emptyList(), null, 0, notConnected = true)) }
            return
        }
        io.execute {
            flushBoard()
            val me = store.playerId
            val page = when (val r = client.top(scope.wire, me, 50, assisted)) {
                is BoardFetch.Failed -> offlinePage(r.reason)
                is BoardFetch.Ok -> {
                    val b = r.board
                    val m = b.me
                    if (scope == BoardScope.ALL && !assisted) { cachedRank = m?.rank ?: 0; main.post { refreshHud() } }
                    BoardPage(
                        b.rows.map { BoardRow(it.rank, it.name, it.score, m != null && it.rank == m.rank && it.name == m.name, it.assisted, it.founder) },
                        m?.let { BoardRow(it.rank, it.name, it.score, true, it.assisted, it.founder) },
                        b.total,
                        waiting = waitingScores(),
                    )
                }
            }
            main.post { done(page) }
        }
    }

    /** IO thread: the board could not be loaded, so show what the phone itself knows: the pilot's best runs, and which of them are still to be sent. */
    private fun offlinePage(reason: String): BoardPage {
        val saved = try {
            scoreOutbox.best(10).map { SavedRow(it.score, it.createdUtc, it.state == ScoreState.PENDING) }
        } catch (e: Exception) {
            Log.w(TAG, "could not read the saved scores", e)
            emptyList()
        }
        return BoardPage(emptyList(), null, 0, error = reason, saved = saved, waiting = waitingScores())
    }

    private fun waitingScores(): Int = try { scoreOutbox.waiting() } catch (e: Exception) { 0 }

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
            rows.add(BoardRow(rank, names[i], scores[i], false, founder = i == 0 || i == 3 || i == 6)); rank++
        }
        if (!placed) { meRow = BoardRow(rank, store.playerName, mine, true); rows.add(meRow) }
        return BoardPage(rows, meRow, rows.size, sample = true, notConnected = true)
    }

    /**
     * The phone's own score book (SQLite). Every finished run is written here first; a Free run that beats everything sent so far also waits in it for
     * the server, so a run that ends with no connection is sent later instead of lost. Always used on the IO thread.
     */
    private val scoreOutbox: ScoreOutbox by lazy {
        ScoreOutbox(
            ScoreDb(app),
            { s, late -> PublicBoardClient.scoreBody(store.playerId, store.playerName, s.score, s.streak, s.ticks, s.sim.ifEmpty { "s12" }, s.seed, BuildConfig.VERSION_CODE, s.replay, s.revives, late, s.createdUtc) },
            { body -> boardClient?.submit(body) ?: SubmitResult.RETRY },
            { System.currentTimeMillis() },
            { prefs.getInt("board_sent_best", 0) },
        )
    }

    /** Game thread: keeps the finished run in the phone's score book and, when it is a new best, sends it (on the IO thread) or leaves it waiting for a connection. */
    private fun queueBoardScore(saved: SavedScore) {
        if (saved.score <= 0) return
        io.execute {
            try {
                if (scoreOutbox.record(saved)) flushBoard()
            } catch (e: Exception) {
                Log.w(TAG, "could not save the score", e)
            }
        }
    }

    private fun savedScore(run: FinishedRun): SavedScore {
        val replay = if (run.replayJson.length <= 40_000) run.replayJson else ""
        return SavedScore("r" + java.util.UUID.randomUUID().toString().replace("-", ""), run.mode, run.score, run.streak, run.ticks, run.sim.ifEmpty { "s12" }, run.seedId, run.revives, System.currentTimeMillis(), replay)
    }

    /** IO thread: sends the best waiting score. A network failure keeps it for next time; a refusal drops it. */
    private fun flushBoard() {
        val client = boardClient ?: return
        try {
            // a score an older version left waiting in the preferences goes first, once
            val old = store.pendingBoardBody
            if (old != null) {
                val score = prefs.getInt("board_pending_score", 0)
                when (client.submit(old)) {
                    SubmitResult.ACCEPTED -> { prefs.edit().putInt("board_sent_best", maxOf(score, prefs.getInt("board_sent_best", 0))).putInt("board_pending_score", 0).apply(); store.pendingBoardBody = null }
                    SubmitResult.REJECTED -> { prefs.edit().putInt("board_pending_score", 0).apply(); store.pendingBoardBody = null }
                    SubmitResult.RETRY -> {}
                }
            }
            scoreOutbox.flush()
        } catch (e: Exception) {
            Log.w(TAG, "could not send the waiting score", e)
        }
    }

    // ---- feedback, review and share ----------------------------------------------------------------------------
    /** True when a feedback server is configured (the same Worker as the public board). */
    val feedbackAvailable: Boolean get() = boardClient != null || testMode

    /** Private feedback: stars and a comment to the developer. It never earns anything (Google Play forbids rewards for ratings and reviews). [done] runs on the main thread. */
    fun sendFeedback(stars: Int, comment: String, done: (Boolean) -> Unit) {
        val client = boardClient
        if (client == null) { main.post { done(testMode) }; return }
        io.execute {
            val ok = client.sendFeedback(PublicBoardClient.feedbackBody(store.playerId, stars, comment, BuildConfig.VERSION_CODE))
            main.post { done(ok) }
        }
    }

    /** Opens this app's Google Play page so the player can rate it there. Everyone is sent there the same way, whatever they said in the private dialog. */
    fun openPlayListing(a: Activity) {
        val id = a.packageName
        try { a.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$id"))) }
        catch (e: Exception) { a.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$id"))) }
    }

    /** Opens the privacy policy page. A phone with no browser gets the address to read instead. */
    fun openPrivacyPolicy(a: Activity) {
        try { a.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PRIVACY_POLICY_URL))) }
        catch (e: Exception) { Toast.makeText(a, PRIVACY_POLICY_URL, Toast.LENGTH_LONG).show() }
    }

    /** A share sheet was opened: 10 Star Shards, once per UTC day. Returns the shards paid (0 when today's is taken). */
    fun onShared(): Int {
        val before = profile.shards
        update { Economy.grant(it, "share:" + dayId(), SHARE_SHARDS.toLong()) }
        return (profile.shards - before).toInt()
    }

    // ---- screens ---------------------------------------------------------------------------------------------
    /** Signing in needs only the Play Games project id; it works without any leaderboard. */
    val playGamesConfigured: Boolean get() = BuildConfig.PGS_APP_ID.isNotEmpty()

    /** Google's own leaderboard screen also needs the all-time board id. */
    val leaderboardAvailable: Boolean get() = playGamesConfigured && BuildConfig.PGS_BOARD_ALL_TIME.isNotEmpty()

    /** Opens Google's own leaderboard screen for the all-time board. */
    fun showLeaderboard(a: Activity) {
        if (!leaderboardAvailable) return
        PlayGames.getLeaderboardsClient(a).getLeaderboardIntent(BuildConfig.PGS_BOARD_ALL_TIME)
            .addOnSuccessListener { intent -> a.startActivityForResult(intent, RC_LEADERBOARD) }
            .addOnFailureListener { Toast.makeText(a, "Sign in to Google Play Games to see the ranks.", Toast.LENGTH_LONG).show() }
    }

    // ---- sound -------------------------------------------------------------------------------------------------
    val audio = GameAudio().also { it.setEnabled(store.sound && !store.muteAll, store.music && !store.muteAll) }

    var soundOn: Boolean
        get() = store.sound
        set(v) { store.sound = v; applyAudio() }

    var musicOn: Boolean
        get() = store.music
        set(v) { store.music = v; applyAudio() }

    /** The speaker button on the menu: everything silent at once, the two separate settings stay as they were. */
    var muteAll: Boolean
        get() = store.muteAll
        set(v) { store.muteAll = v; applyAudio() }

    fun applyAudio() { audio.setEnabled(store.sound && !store.muteAll, store.music && !store.muteAll) }

    // ---- profile: Star Shards, missions, skins, Daily attempts, personal-best markers ------------------------------------
    private val profileLock = Any()
    @Volatile private var profile: Profile = loadProfile()

    /** The saved profile, or the copy from the last start when the main text cannot be read. A good one becomes the next copy. */
    private fun loadProfile(): Profile {
        val text = prefs.getString("profile", null)
        if (ProfileCodec.readable(text)) {
            prefs.edit().putString("profile_copy", text).apply()
            return ProfileCodec.decode(text)
        }
        return ProfileCodec.decode(prefs.getString("profile_copy", null))
    }
    @Volatile private var cachedRank = 0

    /** Main thread: the profile changed (apply cosmetics, refresh the docked panels). */
    var onProfileChanged: (() -> Unit)? = null

    /** What kind of run is on screen now; the ad rules differ for a Daily run. */
    @Volatile var runKindNow: RunKind = RunKind.FREE
        private set

    /** True for a Daily run that does not count (practice): no attempt used, no shards, no mission progress. */
    @Volatile private var dailyPractice = false

    /** True while the Daily run on screen is practice (it counts for nothing: no medals, no streak, no shards). */
    val dailyPracticeNow: Boolean get() = dailyPractice

    /** Day id for missions and the Daily Seed: the UTC date, so every device agrees. */
    private fun dayId(): String = LocalDate.now(ZoneOffset.UTC).toString().replace("-", "")

    private fun update(f: (Profile) -> Profile) {
        var changed = false
        synchronized(profileLock) {
            val n = f(profile)
            if (n !== profile) { profile = n; prefs.edit().putString("profile", ProfileCodec.encode(n)).apply(); changed = true }
        }
        if (changed) main.post { refreshHud(); onProfileChanged?.invoke() }
    }

    private fun syncFounders() {
        val on = entitlements().foundersPack
        if (profile.founders != on) update { Economy.withFounders(it, on) }
        val pro = entitlements().removeAds
        if (profile.pro != pro) update { Economy.withPro(it, pro) }
        // the Founder's certificate: the day this device first saw the pack, kept for good
        if (on && prefs.getString("founder_since", null) == null) prefs.edit().putString("founder_since", dayId()).apply()
    }

    // ---- Pro and Founder ----------------------------------------------------------------------------------------------

    /** Pro (the product the Shop sells as "ArcSkip Pro"; its Play id is still remove_forced_ads): no ads, +25 percent shards, the Run Report and the Flight Log. */
    fun isPro(): Boolean = entitlements().removeAds

    /** "07.12.2026": the day the Founder's Pack was first seen on this device, or null without the pack. */
    fun founderSince(): String? {
        if (!profile.founders) return null
        val d = prefs.getString("founder_since", null) ?: return null
        return if (d.length == 8) d.substring(6) + "." + d.substring(4, 6) + "." + d.substring(0, 4) else null
    }

    @Volatile private var flight: FlightLog = FlightLogCodec.decode(prefs.getString("flight_log", null))

    /** The lifetime Flight Log. Every player's runs are counted, so a player who buys Pro later finds their history already there. */
    fun flightLog(): FlightLog = flight

    private fun causeOf(st: RunStats): DeathCause = when {
        st.endWhy == Sim.WHY_CAP -> DeathCause.CAP
        st.endWhy == Sim.WHY_DRIFT -> DeathCause.DRIFT
        st.endWhy == Sim.WHY_COLL -> DeathCause.RING
        st.killKind == Sim.H_BELT -> DeathCause.BELT
        st.killKind == Sim.H_HOLE -> DeathCause.HOLE
        st.killKind == Sim.H_PIRATE || st.killKind == Sim.H_SHOT -> DeathCause.PIRATE
        st.killKind == Sim.H_COMET -> DeathCause.COMET
        st.killKind == Sim.H_RING -> DeathCause.DEBRIS
        st.killKind == Sim.H_FLARE -> DeathCause.FLARE
        st.killKind == Sim.H_MINE -> DeathCause.MINE
        st.killKind == Sim.H_TETHER || st.killKind == Sim.H_BEACON || st.killKind == Sim.H_GATE || st.killKind == Sim.H_PHASE -> DeathCause.BARRIER
        st.killKind == Sim.H_CASC -> DeathCause.CASCADE
        else -> DeathCause.ROCK
    }

    private fun noteFlight(st: RunStats) {
        val n = flight.add(st.sector, st.catches, st.maxStreak, st.releases, st.sweetReleases, causeOf(st))
        flight = n
        prefs.edit().putString("flight_log", FlightLogCodec.encode(n)).apply()
    }

    /** The Run Report for the run on screen (Pro shows it, others see a teaser). Null before any run has ended. */
    fun runReport(st: RunStats?): RunReport? {
        if (st == null) return null
        return RunReport(st.releases, st.sweetReleases, st.catches, st.maxStreak, st.sector, causeOf(st).label)
    }

    /** A finished run (game thread): the run's shards, mission progress, the trial run, and the personal-best marker. */
    private fun applyRunToProfile(run: FinishedRun, daily: Boolean) {
        val counted = !(daily && dailyPractice)
        update { p ->
            var q = p
            if (counted) q = Economy.onRunCompleted(q, dayId(), if (daily) RunKind.DAILY else RunKind.FREE, run.score, run.streak, run.seedId + ":" + run.ticks + ":" + System.currentTimeMillis(), isPro()).profile
            Economy.noteBestIdx(q, if (daily) run.seedId else null, run.endIdx)
        }
        if (daily && counted) {
            val old = prefs.getString("daily_best", null)?.split(':')
            val oldScore = if (old != null && old.size == 2 && old[0] == run.seedId) old[1].toIntOrNull() ?: 0 else 0
            if (run.score > oldScore) prefs.edit().putString("daily_best", run.seedId + ":" + run.score).apply()
        }
        lastRunShards = if (counted) Economy.runShardsFor(run.score, isPro()) else 0
        run.stats?.let { noteFlight(it) }
    }

    /** Star Shards the run that just ended earned. A run held open for a revive offer is not recorded yet, so it is estimated from its score. */
    @Volatile private var lastRunShards = 0

    fun runShards(score: Int, held: Boolean): Int = if (held) (if (runKindNow == RunKind.DAILY && dailyPractice) 0 else Economy.runShardsFor(score, isPro())) else lastRunShards

    /** The planet to mark as "BEST" for the next run: this player's furthest planet in a free run, or on today's Daily seed. */
    fun ghostIdx(dailySeed: String?): Int = if (dailySeed == null) profile.bestFreeIdx else profile.bestDailyIdx[dailySeed] ?: 0

    /** Main thread: a free run is about to start. */
    fun onFreeRunStarting() { runKindNow = RunKind.FREE; dailyPractice = false }

    /** Equipped skins as ARGB tints for the renderer; 0 means "the normal look". */
    fun tints(): IntArray {
        val p = profile
        fun tint(k: CosmeticKind): Int = Economy.active(p, k).let { if (it.price == 0 && !it.founder && !it.premium && !it.pro) 0 else it.argb }
        return intArrayOf(tint(CosmeticKind.ORB), Economy.trailTint(p), Economy.skyTint(p), Economy.glowTint(p))
    }

    /** The loadout trail and glow designs of the equipped pieces (0 = the plain trail / halo), for the renderer. */
    fun trailStyle(): Int = Economy.active(profile, CosmeticKind.TRAIL).style
    fun glowStyle(): Int = Economy.active(profile, CosmeticKind.GLOW).style

    /** The premium design of the equipped orb (0 when it is a plain ball), for the renderer. */
    fun orbStyle(): Int = Economy.active(profile, CosmeticKind.ORB).style

    val shards: Long get() = profile.shards

    /** Test builds only. */
    fun testShards() { if (testMode) update { Economy.grant(it, "test:" + System.nanoTime(), 500) } }

    // ---- docked panels (tablet) read this ------------------------------------------------------------------------------
    val hud = LiveHud()

    fun refreshHud() {
        val p = profile
        val day = dayId()
        val defs = Missions.forDay(day)
        val st = Economy.missionsFor(p, day)
        hud.set(
            Array(defs.size) { defs[it].title },
            IntArray(defs.size) { st.progress[it] },
            IntArray(defs.size) { defs[it].target },
            if (cachedRank > 0) "Rank #$cachedRank" else if (store.best > 0) "Best: ${store.best}" else "Play to get ranked",
        )
    }

    // ---- Daily Seed ----------------------------------------------------------------------------------------------------
    fun dailySeedId(): String = "D" + dayId()

    fun dailyView(): DailyView {
        val seed = dailySeedId()
        val st = DailyAttemptPolicy.rollover(profile.daily, seed)
        val cfg = PolicyConfig().sanitized()
        val access = when (DailyAttemptPolicy.access(cfg, st)) {
            AttemptAccess.FREE -> DailyView.FREE
            AttemptAccess.GRANTED -> DailyView.GRANTED
            AttemptAccess.NEEDS_AD -> DailyView.NEEDS_AD
            AttemptAccess.EXHAUSTED -> DailyView.EXHAUSTED
        }
        val best = prefs.getString("daily_best", null)?.split(':')?.takeIf { it.size == 2 && it[0] == seed }?.get(1)?.toIntOrNull() ?: 0
        val d = dayId()
        return DailyView(
            seed, d.substring(6) + "." + d.substring(4, 6) + "." + d.substring(0, 4), access, st.attemptsUsed, DailyAttemptPolicy.allowed(st),
            cfg.maxAdAttemptsPerDay - st.adAttemptsGranted, best, ads.isRewardedReady(RewardedPlacement.DAILY_ATTEMPT),
        )
    }

    /**
     * Main thread. The seed to play and whether it counts. A counted attempt is used up as it starts (quitting halfway does not give it
     * back); returns null when no attempt is left. [practice] always works and changes nothing.
     */
    fun beginDaily(practice: Boolean): Pair<String, Long>? {
        val seed = dailySeedId()
        val v = Seeds.dailyForDevelopment(seed) ?: return null
        if (!practice) {
            val st = DailyAttemptPolicy.rollover(profile.daily, seed)
            val a = DailyAttemptPolicy.access(PolicyConfig().sanitized(), st)
            if (a != AttemptAccess.FREE && a != AttemptAccess.GRANTED) return null
            update { it.copy(daily = DailyAttemptPolicy.onAttemptStarted(DailyAttemptPolicy.rollover(it.daily, seed))) }
        }
        dailyPractice = practice
        runKindNow = RunKind.DAILY
        return seed to v
    }

    /** Watch a video for one more counted attempt today. [done] gets a short message. */
    fun requestDailyAttempt(done: (String) -> Unit) {
        val st = DailyAttemptPolicy.rollover(profile.daily, dailySeedId())
        ads.requestExtraDailyAttempt(st, store.playerId) { r, g ->
            if (r is RewardResult.Granted && g is Grant.ExtraDailyAttempt) {
                update { it.copy(daily = g.state) }
                done("Extra attempt unlocked.")
            } else done("The video was not finished, so no extra attempt.")
        }
    }

    // ---- missions --------------------------------------------------------------------------------------------------
    fun missions(): List<MissionRow> {
        val p = profile
        val day = dayId()
        val st = Economy.missionsFor(p, day)
        val cfg = PolicyConfig().sanitized()
        val ready = ads.isRewardedReady(RewardedPlacement.MISSION_SHARDS)
        return Missions.forDay(day).map { d ->
            val ci = Economy.claimInfo(p, day, d)
            MissionRow(d.index, d.title, st.progress[d.index], d.target, d.reward, ci.done, ci.claimed, ci.boosted, ready && ShardBoostPolicy.canOffer(cfg, ci))
        }
    }

    fun claimMission(index: Int, boost: Boolean, done: (String) -> Unit) {
        val day = dayId()
        val d = Missions.forDay(day).firstOrNull { it.index == index } ?: return done("")
        if (!boost) {
            update { Economy.claim(it, day, d, false) }
            return done("+" + d.reward + " Star Shards")
        }
        ads.requestMissionBoost(Economy.claimInfo(profile, day, d)) { r, g ->
            if (r is RewardResult.Granted && g is Grant.MissionBonus) {
                update { Economy.claim(it, day, d, true) }
                done("+" + (d.reward + g.bonusShards) + " Star Shards (doubled)")
            } else done("The video was not finished, so the mission is still waiting.")
        }
    }

    // ---- locker ------------------------------------------------------------------------------------------------------
    fun locker(): LockerState {
        syncFounders()
        val p = profile
        val items = Catalog.all.map { c ->
            val trial = p.trials.firstOrNull { it.cosmeticId == c.id }?.runsLeft ?: 0
            LockerItem(
                c.id, c.kind.name, c.name, c.price, c.argb, Economy.ownedOrFree(p, c), Economy.active(p, c.kind).id == c.id,
                trial, c.founder, Economy.canBuy(p, c.id), SkinTrialPolicy.canOffer(p.owned, p.trials, c.id) && !(c.founder && p.founders),
                c.rubies, Economy.canBuyWithRubies(p, c.id), c.style, c.pro, c.loadout,
            )
        }
        return LockerState(p.shards, items, ads.isRewardedReady(RewardedPlacement.SKIN_TRIAL), p.rubies)
    }

    fun lockerBuy(id: String): String {
        if (!Economy.canBuy(profile, id)) return if (Catalog.get(id)?.founder == true) "Comes with the Founder's Pack." else "Not enough Star Shards yet."
        update { Economy.equip(Economy.buy(it, id), id) }
        return "Unlocked and equipped."
    }

    fun lockerEquip(id: String) { update { Economy.equipWithSet(it, id) } }

    /** EQUIP FULL SET: wears every usable piece of the loadout. */
    fun lockerEquipSet(loadoutId: String) { update { Economy.equipLoadout(it, loadoutId) } }

    fun lockerTrial(id: String, done: (String) -> Unit) {
        ads.requestSkinTrial(profile.owned, profile.trials, id) { r, g ->
            if (r is RewardResult.Granted && g is Grant.SkinTrialStarted) {
                update { Economy.equip(Economy.startTrial(it, id), id) }
                done("Trial started: it lasts for your next 3 runs.")
            } else done("The video was not finished, so no trial.")
        }
    }

    // ---- weekly league -------------------------------------------------------------------------------------------------
    private val leagueClient: LeagueClient? = if (uploadsEnabled) LeagueClient(BuildConfig.BASE_URL, sessions) else null

    fun loadLeague(done: (LeagueView) -> Unit) {
        val c = leagueClient
        if (c == null) {
            main.post { done(if (testMode) LeagueView(true, division = "Asteroid", rank = 7, total = 30, week = "sample", sample = true) else LeagueView(false)) }
            return
        }
        io.execute {
            val v = when (val r = c.standing()) {
                is LeagueResult.Ok -> LeagueView(true, division = r.standing.divisionName, rank = r.standing.rank, total = r.standing.total, week = r.standing.week)
                LeagueResult.SignedOut -> LeagueView(true, signedOut = true)
                is LeagueResult.Failed -> LeagueView(true, error = r.reason)
            }
            main.post { done(v) }
        }
    }

    // ---- Activity lifecycle (main thread) -------------------------------------------------------------------
    fun onActivityCreated(a: Activity, host: FrameLayout) {
        bannerHost = host
        recordHeldRun()
        refreshHud()
        adMob?.attach(a)
        startAds(a)
        preview.refresh()
    }

    fun onActivityDestroyed(a: Activity) {
        ads.onActivityGone()
        adMob?.detach()
        bannerHost = null
        preview.refresh()
    }

    fun onResumed(a: Activity) { foreground = a }
    fun onPaused(a: Activity) { if (foreground === a) foreground = null }

    fun onStarted() {
        if (!started) {
            started = true
            billing.connect { ok -> if (ok) { purchases.refresh(); claimRubyPacks() } }
        }
        io.execute { warmUpAndPump(); flushBoard() }
        walletSyncNow()
        main.removeCallbacks(tick)
        main.postDelayed(tick, PUMP_EVERY_MS)
        main.removeCallbacks(pulse)
        main.post(pulse)
        audio.start()
    }

    fun onStopped() { main.removeCallbacks(tick); main.removeCallbacks(pulse); audio.stop() }

    private val tick: Runnable = Runnable {
        io.execute { warmUpAndPump(); flushBoard() }
        main.postDelayed(tick, PUMP_EVERY_MS)
    }

    // ---- runs (game thread) ----------------------------------------------------------------------------------

    /** Game thread: the run is over but waits for the player's answer to a continue offer. It is written down now, so closing the app there does not lose it. */
    fun onRunHeld(run: FinishedRun) {
        prefs.edit().putString("held_run", HeldRunCodec.encode(HeldRun(savedScore(run), run.endIdx))).apply()
    }

    /** The held run goes on: it will be held or finished again later. */
    fun onRunRevived() { prefs.edit().remove("held_run").apply() }

    /** Main thread, a new Activity: a run that was still waiting when the app was closed is recorded as it ended. Only Free runs are ever held. */
    private fun recordHeldRun() {
        val text = prefs.getString("held_run", null) ?: return
        prefs.edit().remove("held_run").commit() // first, so nothing can count it twice
        val h = HeldRunCodec.decode(text) ?: return
        val s = h.run
        applyRunToProfile(FinishedRun(s.mode, s.seed, s.score, s.streak, s.ticks, s.replay, s.sim, h.endIdx, s.revives), daily = false)
        grantRubies(RunBook.record(store, s.score, s.streak, daily = false, practice = false, continues = s.revives))
        queueBoardScore(s)
    }

    fun onRunFinished(run: FinishedRun) {
        prefs.edit().remove("held_run").apply()
        telemetry.runFinished(run.mode, run.score, run.ticks)
        val daily = run.mode == "DAILY"
        main.post { ads.onRunFinalized(if (daily) RunKind.DAILY else RunKind.FREE, run.ticks) }
        applyRunToProfile(run, daily)
        // Every run is kept in the phone's score book; only Free runs go to the public board. Daily Seed runs stay on this device: their seed is
        // derived on the phone, not by the server, so the server would refuse them (and count a strike). Online Daily ranking comes with the server's signed seed manifest.
        queueBoardScore(savedScore(run))
        if (daily) return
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
            if (r.attempted > 0) Log.i(TAG, "outbox: attempted=${r.attempted} ranked=${r.ranked} retried=${r.retried} dead=${r.dead} pgs=${r.pgsSubmitted}")
        } catch (t: Throwable) {
            Log.w(TAG, "outbox pump failed", t)
        }
    }

    private companion object {
        const val SHARE_SHARDS = 10
        const val PRIVACY_POLICY_URL = "https://codeavirata.in/arcskip/privacy.html"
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

/** What the tablet's docked panels read every frame. Replaced whole on the main thread, read on the game thread, so nothing is built per frame. */
class LiveHud : HudDataSource {
    private class Data(val titles: Array<String>, val progress: IntArray, val target: IntArray, val rank: String)
    @Volatile private var d = Data(arrayOf("Mission 1", "Mission 2", "Mission 3"), IntArray(3), intArrayOf(1, 1, 1), "Play to get ranked")

    fun set(titles: Array<String>, progress: IntArray, target: IntArray, rank: String) { d = Data(titles, progress, target, rank) }

    override val missionCount: Int get() = d.titles.size
    override fun missionTitle(i: Int): String = d.titles[i]
    override fun missionProgress(i: Int): Int = d.progress[i]
    override fun missionTarget(i: Int): Int = d.target[i]
    override val rankLine: String get() = d.rank
}
