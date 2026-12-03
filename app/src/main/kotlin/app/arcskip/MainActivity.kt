package app.arcskip

import android.app.Activity
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Bundle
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowSetup.apply(this)
        auditKeyCodes()
        services = (application as ArcSkipApp).services
        store = UiStore(this)
        Ui.haptics = store.haptics
        game = GameSurfaceView(this)
        game.runListener = RunListener { services.onRunFinished(it) }
        // The banner (menus only, never during play) is added on top of this frame later; the game view itself is not resized by it.
        val root = FrameLayout(this)
        root.addView(game, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        ui = UiLayer(this, uiHost, store)
        root.addView(ui, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        game.uiListener = UiStateListener { state, score, streak, outcome, score2, duel -> ui.onGameState(state, score, streak, outcome, score2, duel) }
        setContentView(root)
        services.onActivityCreated(this, root)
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

    /** Which side the player holds the device with; set on the settings screen. */
    private fun readHand(): Hand = if (store.leftHand) Hand.LEFT else Hand.RIGHT

    /** What the menu, pause and game-over screens can ask of the game and the app. */
    private val uiHost = object : UiLayer.Host {
        override fun play() = game.play()
        override fun duel() = game.duel()
        override fun resume() = game.resume()
        override fun restart() = game.restart()
        override fun toMenu() = game.toMenu()
        override fun leaderboard() = services.showLeaderboard(this@MainActivity)
        override fun setHand(left: Boolean) { observer.hand = if (left) Hand.LEFT else Hand.RIGHT }
        override val duelAvailable: Boolean get() = game.duelAvailable
        override val leaderboardAvailable: Boolean get() = services.leaderboardAvailable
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
