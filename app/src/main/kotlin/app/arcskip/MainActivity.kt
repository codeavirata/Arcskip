package app.arcskip

import android.app.Activity
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.KeyEvent
import android.view.ViewGroup
import android.widget.FrameLayout
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import app.arcskip.adaptive.Hand
import app.arcskip.adaptive.posture.KeyAudit
import app.arcskip.adaptive.posture.PostureObserver
import app.arcskip.adaptive.posture.WindowSetup
import app.arcskip.engine.render.GameSurfaceView
import app.arcskip.engine.render.RunListener
import app.arcskip.engine.render.UiStateListener
import app.arcskip.ui.AdPreview
import app.arcskip.ui.BoardPage
import app.arcskip.ui.BoardScope
import app.arcskip.ui.GoogleProfile
import app.arcskip.ui.ShopState
import app.arcskip.ui.Ui
import app.arcskip.ui.UiLayer
import app.arcskip.ui.UiStore

/**
 * One full-window game view that adapts to whatever window it gets: phone, tablet, foldable in any posture, split
 * screen. Folding, unfolding, rotating and resizing never recreate this Activity (see the manifest's configChanges);
 * the [PostureObserver] turns every change into a new layout plan and the view swaps it in at a frame boundary.
 */
class MainActivity : Activity() {
    private lateinit var game: GameSurfaceView
    private lateinit var services: Services
    private lateinit var observer: PostureObserver
    private lateinit var ui: UiLayer
    private lateinit var store: UiStore
    private var resumed = false
    private var focused = false
    private var backCallback: OnBackInvokedCallback? = null

    /** The first time the game opens with Play Games configured, Google's own sign-in sheet is offered once; after that the Ranks and Settings screens carry the button. */
    private fun offerGoogleSignIn() {
        if (!services.playGamesConfigured) return
        val prefs = getSharedPreferences("arcskip_pgs", MODE_PRIVATE)
        if (prefs.getBoolean("offered", false)) return
        prefs.edit().putBoolean("offered", true).apply()
        app.arcskip.boards.android.PlayGamesProfile.signIn(this) { p -> showGoogle(p) }
    }

    private var google: GoogleProfile? = null // the signed-in player, for the menus

    /** Keeps what Google said about the player and shows it. A late null (offline, a cancelled sheet) never hides a player who is signed in. */
    private fun showGoogle(p: app.arcskip.boards.android.PlayGamesPlayer?) {
        if (p == null || isDestroyed) return
        store.adoptGoogleName(p.name)
        val old = google
        google = GoogleProfile(p.name, if (old?.name == p.name) old.avatar else null)
        ui.googleChanged()
        app.arcskip.boards.android.PlayGamesProfile.picture(this, p) { d ->
            if (isDestroyed) return@picture
            google = GoogleProfile(p.name, d)
            ui.googleChanged()
        }
    }

    /** Google signs a returning player in by itself; this reads who it is. */
    private fun loadGoogle() {
        if (services.playGamesConfigured && google == null) app.arcskip.boards.android.PlayGamesProfile.load(this) { p -> showGoogle(p) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowSetup.apply(this)
        auditKeyCodes()
        services = (application as ArcSkipApp).services
        store = UiStore(this)
        Ui.haptics = store.haptics
        game = GameSurfaceView(this)
        game.runListener = RunListener { services.onRunFinished(it) }
        game.heldListener = RunListener { services.onRunHeld(it) }
        // The banner (menus only, never during play) is added on top of this frame later; the game view itself is not resized by it.
        val root = FrameLayout(this)
        root.addView(game, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        ui = UiLayer(this, uiHost, store)
        root.addView(ui, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        game.cues = services.audio
        game.setHudData(services.hud)
        services.onProfileChanged = { applyCosmetics() }
        applyCosmetics()
        game.reviveOffer = { score, end, revives -> services.shouldOfferRevive(score, end, revives) }
        // The banner decision comes first, so the screen that is built next already knows whether it must leave room for it.
        game.uiListener = UiStateListener { state, score, streak, outcome, score2, duel ->
            services.onUiState(state)
            ui.onGameState(state, score, streak, outcome, score2, duel)
        }
        setContentView(root)
        services.onActivityCreated(this, root)
        loadGoogle()
        offerGoogleSignIn()
        game.requestFocus()
        observer = PostureObserver(this, game) { plan -> game.submitPlan(plan) }
        observer.hand = readHand()
        game.modeListener = { wantSplit -> observer.wantSplitOrbit = wantSplit }
        if (Build.VERSION.SDK_INT >= 33) {
            // With predictive back (default for apps targeting 35) onBackPressed is no longer called.
            val cb = OnBackInvokedCallback { if (!ui.handleBack() && !game.handleBack()) finish() }
            backCallback = cb
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb)
        }
    }

    override fun onStart() {
        super.onStart()
        observer.start()
        services.onStarted()
    }

    override fun onStop() {
        services.onStopped()
        observer.stop()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        services.onResumed(this)
        updateHost()
    }

    override fun onPause() {
        resumed = false
        services.onPaused(this)
        updateHost()
        super.onPause()
    }

    override fun onDestroy() {
        game.runListener = null
        game.heldListener = null
        services.onProfileChanged = null
        services.onActivityDestroyed(this)
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        focused = hasFocus
        if (hasFocus) WindowSetup.hideBars(this)
        updateHost()
    }

    /** The game runs only while the Activity is resumed and has window focus; coming back always counts down 3 seconds. */
    private fun updateHost() {
        game.hostActive = resumed && focused
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (ui.handleBack()) return
        if (!game.handleBack()) super.onBackPressed()
    }

    /** Keyboards and gamepads normally reach the focused game view; this catches the moments when focus is elsewhere. */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean = game.onKeyDown(keyCode, event) || super.onKeyDown(keyCode, event)

    /** Equipped skins to the renderer (main thread; the renderer picks them up on its next frame). */
    private fun applyCosmetics() {
        val t = services.tints()
        game.setCosmetics(t[0], t[1], t[2], services.orbStyle(), services.trailStyle(), services.glowStyle())
    }

    /** Which side the player holds the device with; set on the settings screen. */
    private fun readHand(): Hand = if (store.leftHand) Hand.LEFT else Hand.RIGHT

    private val uiHandler = Handler(Looper.getMainLooper())

    /** What the menu, pause and game-over screens can ask of the game and the app. */
    private val uiHost = object : UiLayer.Host {
        override fun play() { services.onFreeRunStarting(); game.setGhost(services.ghostIdx(null)); services.ads.onRunStarted(); game.play() }
        override fun duel() { services.onFreeRunStarting(); game.setGhost(0); services.ads.onRunStarted(); game.duel() }
        override fun resume() = game.resume()
        override fun restart() {
            if (game.runIsDaily) {
                // a Daily run is not restarted for free: back to the Daily screen, where attempts are counted
                ui.openDailyAfterMenu()
                game.toMenu()
                return
            }
            services.onFreeRunStarting()
            game.setGhost(services.ghostIdx(null))
            services.ads.onRunStarted()
            game.restart()
        }
        override fun toMenu() {
            // leaving the tutorial from the pause card counts as skipping it: no reward, and it is not offered again
            if (game.tutorialActive) { store.coachDone = true; game.stopTutorial() }
            game.toMenu()
        }
        override fun startTutorial(done: () -> Unit) = game.startTutorial(done)
        override fun setHand(left: Boolean) { observer.hand = if (left) Hand.LEFT else Hand.RIGHT }
        override val duelAvailable: Boolean get() = game.duelAvailable

        override var playerName: String
            get() = store.playerName
            set(v) { store.playerName = v; store.nameChosen = true }
        override fun loadBoard(scope: BoardScope, assisted: Boolean, done: (BoardPage) -> Unit) = services.loadBoard(scope, assisted, done)
        override val playGamesAvailable: Boolean get() = services.playGamesConfigured
        override val playGamesBoardAvailable: Boolean get() = services.leaderboardAvailable
        override fun openPlayGames() = services.showLeaderboard(this@MainActivity)
        override fun coachFinished() { services.onCoachFinished() }
        override val googleProfile: GoogleProfile? get() = google
        override fun googleSignIn(done: (GoogleProfile?) -> Unit) {
            if (!services.playGamesConfigured) { done(null); return }
            app.arcskip.boards.android.PlayGamesProfile.signIn(this@MainActivity) { p ->
                showGoogle(p)
                done(if (p != null) google else null)
            }
        }

        override fun shopState(): ShopState = services.shopState()
        override fun buy(removeAds: Boolean, done: (String) -> Unit) = services.buy(this@MainActivity, removeAds, done)
        override fun restorePurchases(done: (String) -> Unit) = services.restore(done)
        override val adPrivacyAvailable: Boolean get() = services.adPrivacyAvailable
        override fun openAdPrivacy(done: (Boolean) -> Unit) = services.openAdPrivacy(this@MainActivity, done)
        override fun openPrivacyPolicy() = services.openPrivacyPolicy(this@MainActivity)
        override val adPreviewAvailable: Boolean get() = services.testMode
        override fun previewAd(kind: AdPreview) = services.previewAd(kind)
        override val bannerSpace: Boolean get() = services.bannerShown
        override val bannerSpaceDp: Float get() = services.bannerSpaceDp

        override fun reviveAvailable(score: Int, previousBest: Int): Boolean {
            val held = game.reviveHeld
            val offer = services.reviveOnOffer(held, score, previousBest)
            // The game held the run open for an offer that cannot be made after all (no ad left, or the policy changed): let it end normally.
            if (held && !offer) game.declineRevive()
            return offer
        }

        override fun watchAdToContinue(done: (Boolean) -> Unit) {
            services.watchToContinue { granted ->
                if (granted) revive() else if (!services.ads.reviveFlowOpen) game.declineRevive()
                done(granted)
            }
        }

        private fun revive() {
            services.onRunRevived()
            game.revive()
        }

        override fun continuesLeft(): Int = services.continuesLeft()
        override fun videoContinueOffered(): Boolean = services.videoOffered
        override fun continuesUsed(): Int = services.continuesUsed()
        override fun canPayContinue(): Boolean = services.canPayContinue()
        override val continueShardCost: Int get() = app.arcskip.policy.Economy.CONTINUE_SHARDS
        override fun isPro(): Boolean = services.isPro()
        override fun founderSince(): String? = services.founderSince()
        override fun runReport(): app.arcskip.ui.RunReport? = services.runReport(game.lastStats)
        override fun flightLog(): app.arcskip.policy.FlightLog = services.flightLog()
        override fun canPayContinueRubies(): Boolean = services.canPayContinueRubies()
        override val continueRubyCost: Int get() = services.continueRubyCost()
        override fun payToContinueRubies(): Boolean {
            if (!services.payContinueRubies()) return false
            revive()
            return true
        }
        override val rubies: Long get() = services.rubies
        override fun rubyState(): app.arcskip.ui.RubyState = services.rubyState()
        override fun exchangeRubies(): String = services.exchangeRubies()
        override fun lockerBuyRubies(id: String): String = services.lockerBuyRubies(id)
        override fun grantRubies(events: List<Pair<String, Long>>) = services.grantRubies(events)
        override fun rubyPacks(): List<app.arcskip.ui.RubyPack> = services.rubyPacks()
        override fun buyRubyPack(productId: String, done: (String) -> Unit) = services.buyRubyPack(this@MainActivity, productId, done)
        override fun payToContinue(): Boolean {
            if (!services.payContinue()) return false
            revive()
            return true
        }

        override fun leaveGameOver(retry: Boolean) {
            val wasHeld = game.reviveHeld
            if (wasHeld) game.declineRevive()
            services.ads.declineRevive()
            // A held run is recorded a moment after the decline; the ad pacing must see that run before it decides about an interstitial.
            if (wasHeld) uiHandler.postDelayed({ services.gameOverExit(retry) }, 250) else services.gameOverExit(retry)
        }

        override var soundOn: Boolean
            get() = services.soundOn
            set(v) { services.soundOn = v }
        override var muteAll: Boolean
            get() = services.muteAll
            set(v) { services.muteAll = v }
        override var musicOn: Boolean
            get() = services.musicOn
            set(v) { services.musicOn = v }

        override val runIsDaily: Boolean get() = game.runIsDaily
        override val runIsPractice: Boolean get() = game.runIsDaily && services.dailyPracticeNow
        override fun dailyView() = services.dailyView()
        override fun playDaily(practice: Boolean): Boolean {
            val pick = services.beginDaily(practice) ?: return false
            game.setGhost(services.ghostIdx(pick.first))
            services.ads.onRunStarted()
            game.playDaily(pick.first, pick.second)
            return true
        }
        override fun buyDailyAttempt(done: (String) -> Unit) = services.requestDailyAttempt(done)

        override val shards: Long get() = services.shards
        override fun missions() = services.missions()
        override fun claimMission(index: Int, boost: Boolean, done: (String) -> Unit) = services.claimMission(index, boost, done)
        override fun runShards(score: Int): Int = services.runShards(score, game.reviveHeld)

        override fun locker() = services.locker()
        override fun lockerBuy(id: String) = services.lockerBuy(id)
        override fun lockerEquip(id: String) = services.lockerEquip(id)
        override fun lockerEquipSet(loadoutId: String) = services.lockerEquipSet(loadoutId)
        override fun lockerTrial(id: String, done: (String) -> Unit) = services.lockerTrial(id, done)

        override fun loadLeague(done: (app.arcskip.ui.LeagueView) -> Unit) = services.loadLeague(done)

        override fun testShards() = services.testShards()

        override fun share(score: Int) {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, "I scored $score in Arcskip: Space Arcade, the one-tap orb game. Can you beat it? https://play.google.com/store/apps/details?id=$packageName")
            startActivity(Intent.createChooser(send, "Share your score"))
            services.onShared()
        }

        override fun shareApp(): Int {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, "Try ArcSkip, the one-tap orb game: https://play.google.com/store/apps/details?id=$packageName")
            startActivity(Intent.createChooser(send, "Share Arcskip"))
            return services.onShared()
        }
        override val feedbackAvailable: Boolean get() = services.feedbackAvailable
        override fun sendFeedback(stars: Int, comment: String, done: (Boolean) -> Unit) = services.sendFeedback(stars, comment, done)
        override fun openPlayListing() = services.openPlayListing(this@MainActivity)
    }

    /** KeyCodes copies Android's key codes as plain ints so they can be tested on a JVM; this checks the copies. */
    private fun auditKeyCodes() {
        val bad = KeyAudit.mismatches()
        if (bad.isEmpty()) return
        val msg = "KeyCodes differ from the platform: $bad"
        Log.e("Arcskip", msg)
        if ((applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0) error(msg)
    }
}
