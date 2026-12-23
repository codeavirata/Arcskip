package app.arcskip.engine.render

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.view.Choreographer
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import app.arcskip.adaptive.LayoutPlan
import app.arcskip.adaptive.Mode
import app.arcskip.adaptive.ResumeGate
import app.arcskip.adaptive.posture.InputBridge
import app.arcskip.adaptive.posture.InputSink
import app.arcskip.duel.DuelSession
import app.arcskip.engine.host.GameHost
import app.arcskip.engine.loop.RunStats
import app.arcskip.engine.loop.SoloSession
import app.arcskip.hud.TutorialCoach
import app.arcskip.hud.draw.HudFrame
import app.arcskip.hud.draw.HudRenderer
import app.arcskip.replay.ReplayCodec
import app.arcskip.replay.ReplayData
import app.arcskip.sim.Sim
import java.security.SecureRandom

/** A finished solo run as plain data, so the code that uploads it never sees the sim. [replayJson] is the canonical replay exactly as it will be hashed and sent. */
class FinishedRun(val mode: String, val seedId: String, val score: Int, val streak: Int, val ticks: Int, val replayJson: String, val sim: String = "", val endIdx: Int = 0, val revives: Int = 0, val stats: RunStats? = null)

fun interface RunListener { fun onRunFinished(run: FinishedRun) }

/**
 * The Android half of the game: a SurfaceView, a game thread paced by Choreographer, and the renderers. All decisions
 * (commands, plan swaps, pause and countdown, run lifecycle, Solo/Split-Orbit) live in the pure-JVM [GameHost], which
 * is what the tests exercise; this class feeds it input and frames and draws what it says.
 *
 * Threads. The UI thread routes touches and keys through [InputBridge] into the host's queue, publishes layout plans
 * and the host-active flag; the game thread runs [GameHost.onFrame] and draws. Nothing else crosses.
 *
 * Fairness. The sim is never told anything about the screen. The plan only changes where the fixed logical window is
 * drawn and what is docked around it.
 */
class GameSurfaceView(context: Context) : SurfaceView(context), SurfaceHolder.Callback, Choreographer.FrameCallback, InputSink {
    private val random = SecureRandom()
    private val host = GameHost(
        newSeedMaterial = { random.nextLong() },
        events = object : GameHost.Events {
            override fun onSoloRunEnded(solo: SoloSession) = writeReplay(solo)

            override fun onDuelRunEnded(duel: DuelSession) {
                // A duel is never uploaded and has no replay file; each side's tap log is still a valid solo replay.
                Log.i(TAG, "duel ended: ${duel.outcome()} p1=${duel.match.a.score} p2=${duel.match.b.score}")
            }

            override fun onWantSplitChanged(want: Boolean) {
                post { modeListener?.invoke(want) }
            }
        },
        startInMenu = true,
        tapRestarts = false, // the game-over card has its own Retry button
    )
    private val sprites = Sprites()
    private val world = WorldRenderer(sprites)
    private val stars = Starfield()
    @Volatile private var hud = HudRenderer()
    private val frame = HudFrame()
    private val bridge = InputBridge({ uiPlan }, this)

    @Volatile private var uiPlan: LayoutPlan? = null
    @Volatile private var running = false
    @Volatile private var padTapNs = 0L

    /** False while the Activity is paused or without window focus; the game thread turns it into a countdown on return. */
    var hostActive: Boolean
        get() = host.hostActive
        set(value) {
            host.hostActive = value
        }

    /** Told on the game thread when a solo run ends. Duels are never reported. */
    @Volatile var runListener: RunListener? = null

    /** Told on the game thread when a solo run is held open for a continue offer, with the run as it would be recorded if it ended here. */
    @Volatile var heldListener: RunListener? = null

    /** Told on the UI thread when the game moves between menu, play, pause and game over. */
    @Volatile var uiListener: UiStateListener? = null

    /** Sound/haptic cue sink (game thread). */
    var cues: GameCues?
        get() = world.cues
        set(v) { world.cues = v }

    /** Equipped cosmetic colours as ARGB ints (0 = default). Safe from any thread; applied at the next frame. */
    fun setCosmetics(orb: Int, trail: Int, palette: Int, orbStyle: Int = 0, trailStyle: Int = 0, glowStyle: Int = 0) { sprites.trailStyle = trailStyle; sprites.glowStyle = glowStyle; sprites.orbStyle = orbStyle; sprites.orbTint = orb; sprites.setTints(orb, trail, palette) }

    /** Real data for the tablet side panels (missions, rank line). Safe from any thread. */
    fun setHudData(data: app.arcskip.hud.HudDataSource) { hud = HudRenderer(data) }

    /** Told on the UI thread when the player toggles a 1v1 (or the layout cancels it): true means "wants Split-Orbit". */
    var modeListener: ((Boolean) -> Unit)? = null

    private var lastUi = -1
    private val menuBackdrop = MenuBackdrop(stars)

    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var choreographer: Choreographer? = null

    init {
        holder.addCallback(this)
        isFocusable = true
        isFocusableInTouchMode = true
    }

    // ---- UI thread API ---------------------------------------------------------------------------------------------

    /** A new layout from the posture observer. Replaces any plan the game thread has not picked up yet. */
    fun submitPlan(p: LayoutPlan) {
        uiPlan = p
        host.submitPlan(p)
    }

    /** True when the current window can host a 1v1 (a tablet, an unfolded foldable, a wide split). */
    val duelAvailable: Boolean get() = uiPlan?.splitOrbitAvailable == true

    /** Menu Play: a fresh solo run. */
    fun play() = host.start()

    /** Play this Daily Seed (same seed, same planets for everyone); the next run after it is a normal one. */
    fun playDaily(seedId: String, seed: Long) = host.startDaily(GameHost.DailyPick(seedId, seed))

    /** True while the run on screen (or just finished) is a Daily Seed run. */
    val runIsDaily: Boolean get() = host.runIsDaily

    /** The planet number to mark as "BEST" (0 = none). Safe from any thread. */
    fun setGhost(idx: Int) { world.ghostIdx = idx }

    /** Tints the fading ghost planets gold once Legacy is unlocked. */
    fun setLegacyGhosts(on: Boolean) { world.legacyGhosts = on }

    // ---- finger tutorial (UI thread) -----------------------------------------------------------------------------------

    /** The tutorial coach while the finger tutorial is running (read on both threads, replaced only on the UI thread), else null. */
    @Volatile private var coach: TutorialCoach? = null
    @Volatile private var onTutorialDone: (() -> Unit)? = null
    @Volatile private var retryPosted = false
    @Volatile private var doneFired = false

    /** True while the finger tutorial is the thing on screen. */
    val tutorialActive: Boolean get() = coach != null

    /**
     * Starts the four-stage finger tutorial over a fresh real run. Nothing is recorded: no replay, no score book, no revive offer,
     * and no game-over screen (a death shows "Try again" and starts the run again, keeping the lesson reached). [onDone] is called once on
     * the UI thread after "Calibration Complete" has been on screen; the tutorial is over by then and the menu is for the app to show.
     */
    fun startTutorial(onDone: () -> Unit) {
        onTutorialDone = onDone
        retryPosted = false
        doneFired = false
        coach = TutorialCoach()
        host.simHold = false
        host.start()
    }

    /** Leaves the tutorial now (a Skip button, or the app going to the menu). The run on screen is abandoned by the caller. */
    fun stopTutorial() {
        coach = null
        onTutorialDone = null
        host.simHold = false
    }

    /** Game thread, once per frame while the tutorial runs: feeds the coach, restarts after a death, and calls the app back at the end. */
    private fun tickTutorial(c: TutorialCoach, s0: app.arcskip.sim.SimSnapshot, nowNs: Long) {
        val nowMs = nowNs / 1_000_000L
        c.update(s0, nowMs)
        host.simHold = c.holding // the walkthrough waits for the tap at each release window
        if (!c.died) retryPosted = false // the new run has been seen: the next death may ask again
        if (c.died && !c.complete && !retryPosted && host.sinceDeathMs(nowNs) >= RETRY_AFTER_MS) {
            retryPosted = true
            post { if (coach === c) host.start() } // commands come from the UI thread only
        }
        if (c.complete && !doneFired && nowMs - c.stageChangedMs >= COMPLETE_HOLD_MS) {
            doneFired = true
            host.simHold = false
            post {
                val cb = onTutorialDone
                coach = null
                onTutorialDone = null
                cb?.invoke()
            }
        }
    }

    /** Menu Duel: ask for Split-Orbit and start it. Only call when [duelAvailable]. */
    fun duel() {
        host.toggleMode()
        host.start()
    }

    /**
     * Decides on the game thread, at each solo death, whether the run is held open for a revive offer: called with the score, the end
     * code (AST, DRIFT, COLL, CAP) and how many revives this run has had. Plain values only, so the app's policy never sees the sim.
     */
    @Volatile var reviveOffer: ((Int, String, Int) -> Boolean)? = null
        set(v) {
            field = v
            host.reviveOffer = if (v == null) null else { solo ->
                lastStats = RunStats.of(solo.sim)
                // a tutorial run is never held open for an ad
                val hold = coach == null && v(solo.sim.score, Sim.whyName(solo.sim.endWhy), solo.sim.reviveCount)
                if (hold) heldListener?.onRunFinished(finished(solo))
                hold
            }
        }

    /** What the run that just died (or ended) did, for the Run Report. Written on the game thread, read anywhere. */
    @Volatile var lastStats: RunStats? = null
        private set

    /** True while a death is waiting for the revive offer to be answered. */
    val reviveHeld: Boolean get() = host.reviveHeld

    /** The rewarded ad was watched: the orb comes back at its last planet. */
    fun revive() = host.revive()

    /** The offer was declined or timed out: the run is recorded as it ended. */
    fun declineRevive() = host.declineRevive()

    /** Pause card Resume: the same toggle the pause button uses (it counts down 3 seconds first). */
    fun resume() = host.pause()

    /** Retry and Restart: a fresh run now. */
    fun restart() = host.start()

    /** Abandon whatever is on screen and show the menu. */
    fun toMenu() { stopTutorial(); host.toMenu() }

    /** Back gesture or key: pauses a live run and returns true; false means "nothing to pause, let the app handle it". */
    fun handleBack(): Boolean = host.handleBack()

    // ---- surface lifecycle (UI thread) --------------------------------------------------------------------------------

    override fun surfaceCreated(h: SurfaceHolder) {
        val t = HandlerThread("arcskip-game").also { it.start() }
        thread = t
        handler = Handler(t.looper).also { hd ->
            hd.post {
                choreographer = Choreographer.getInstance() // must be fetched on the thread that owns the looper
                host.onThreadStart()
                running = true
                choreographer?.postFrameCallback(this)
            }
        }
    }

    override fun surfaceChanged(h: SurfaceHolder, format: Int, w: Int, hh: Int) {}

    override fun surfaceDestroyed(h: SurfaceHolder) {
        running = false
        handler?.post { choreographer?.removeFrameCallback(this) }
        thread?.quitSafely()
        thread?.join()
        thread = null
        handler = null
        host.onSurfaceLost() // the game thread is gone, so this is safe: the run waits and counts down on return
    }

    // ---- input (UI thread) -----------------------------------------------------------------------------------------------

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean = bridge.onTouch(e)

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean = bridge.onKeyDown(keyCode, event) || super.onKeyDown(keyCode, event)

    override fun tap(player: Int, onPad: Boolean) {
        val tut = coach
        if (tut != null && tut.holding) { // the walkthrough's orb is waiting: this tap lets it go
            tut.release()
            host.simHold = false
        }
        host.tap(player)
        if (onPad) {
            padTapNs = SystemClock.elapsedRealtimeNanos()
            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        }
    }

    override fun pause() = host.pause()

    override fun toggleMode() = host.toggleMode()

    // ---- game thread --------------------------------------------------------------------------------------------------------

    override fun doFrame(frameTimeNanos: Long) {
        if (!running) return
        val now = SystemClock.elapsedRealtimeNanos()
        if (host.onFrame(frameTimeNanos, now)) host.plan?.let { render(it, now) }
        publishUiState(now)
        choreographer?.postFrameCallback(this)
    }

    /** Game thread: works out which screen should be showing and, when that changes, tells the UI thread once. */
    private fun publishUiState(now: Long) {
        val p = host.plan ?: return
        val session = host.session
        val state = when {
            host.inMenu -> UiState.MENU
            host.gate.phase == ResumeGate.Phase.PAUSED_USER -> UiState.PAUSED
            !session.inProgress && host.sinceDeathMs(now) >= END_CARD_DELAY_MS && coach == null -> UiState.OVER
            else -> UiState.PLAYING
        }
        if (state == lastUi) return
        lastUi = state
        val s0 = session.snapshot(0)
        val s1 = session.snapshot(session.playerCount - 1)
        val score = s0.score
        val streak = s0.maxStreak
        val outcome = host.outcomeCode()
        val score2 = s1.score
        val duel = p.mode == Mode.SPLIT_ORBIT
        post { uiListener?.onUiState(state, score, streak, outcome, score2, duel) }
    }

    private fun render(p: LayoutPlan, now: Long) {
        val canvas = holder.lockHardwareCanvas() ?: return
        try {
            sprites.sync()
            if (host.inMenu) {
                menuBackdrop.draw(canvas, p, now)
                return
            }
            val session = host.session
            world.density = p.density
            stars.draw(canvas, p.windowW, p.windowH, now, p.corridors[0].transform.rotation, p.density, world.scroll(0))
            for (i in 0 until p.corridors.size) {
                world.draw(canvas, p.corridors[i], i, session.snapshot(if (i < session.playerCount) i else 0), host.runner.alpha, now)
            }
            val tut = coach
            if (tut != null) tickTutorial(tut, session.snapshot(0), now)
            frame.coach = tut
            frame.camX = world.camOffsetX(0)
            frame.camY = world.camOffsetY(0)
            frame.nowMs = now / 1_000_000L
            frame.phase = host.gate.phase
            frame.secondsLeft = host.gate.secondsLeft
            frame.fractionLeft = host.gate.fractionLeft
            frame.inProgress = session.inProgress
            frame.sinceDeathMs = host.sinceDeathMs(now)
            frame.outcome = host.outcomeCode()
            val sincePad = (now - padTapNs).toFloat() / PAD_FLASH_NS
            frame.hideEndCards = uiListener != null
            frame.padFlash = if (padTapNs == 0L || sincePad >= 1f) 0f else 1f - sincePad
            hud.draw(canvas, p, frame, session.snapshot(0), session.snapshot(session.playerCount - 1))
        } finally {
            holder.unlockCanvasAndPost(canvas)
        }
    }

    /**
     * A solo run just ended (game thread). Builds the canonical replay once and hands it to [runListener]; the listener must
     * return quickly (the app queues the work on its own IO thread). Nothing here touches the disk or the network.
     */
    private fun writeReplay(solo: SoloSession) {
        val run = finished(solo)
        Log.i(TAG, "run ended: score=${run.score} ticks=${run.ticks} why=${Sim.whyName(solo.sim.endWhy)} bytes=${run.replayJson.length}")
        lastStats = run.stats
        if (coach != null) return // a tutorial run is practice: nothing is recorded or uploaded
        runListener?.onRunFinished(run)
    }

    private fun finished(solo: SoloSession): FinishedRun {
        val r = ReplayData.fromSim(solo.sim, solo.seedId)
        return FinishedRun(r.mode, r.seedId, r.endScore, r.endStreak, r.endTick, ReplayCodec.encode(r), r.sim, solo.sim.hostIdx, r.rev.size, RunStats.of(solo.sim))
    }

    private companion object {
        const val TAG = "Arcskip"
        const val PAD_FLASH_NS = 160_000_000f
        const val END_CARD_DELAY_MS = 650L
        const val RETRY_AFTER_MS = 1100L
        const val COMPLETE_HOLD_MS = 2600L
    }
}
