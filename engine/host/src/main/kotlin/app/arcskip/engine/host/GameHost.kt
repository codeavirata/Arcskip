package app.arcskip.engine.host

import app.arcskip.adaptive.LayoutPlan
import app.arcskip.adaptive.LayoutTuning
import app.arcskip.adaptive.Mode
import app.arcskip.adaptive.ResumeGate
import app.arcskip.duel.DuelSession
import app.arcskip.duel.Outcome
import app.arcskip.engine.loop.Command
import app.arcskip.engine.loop.FixedStepRunner
import app.arcskip.engine.loop.GameSession
import app.arcskip.engine.loop.InputQueue
import app.arcskip.engine.loop.SoloSession
import app.arcskip.replay.Seeds
import java.util.concurrent.atomic.AtomicReference

/**
 * Everything the game thread decides, with the drawing taken out. One [onFrame] call per display frame: it drains the
 * UI thread's commands, swaps in the newest layout plan, runs the pause/countdown state machine, ticks the sim(s) and
 * notices when a run ends.
 *
 * Two threads touch it, with a strict split:
 *  - the UI thread only calls [submitPlan], [tap], [pause], [toggleMode], [handleBack] and sets [hostActive];
 *  - the game thread calls everything else, and is the only one that reads or writes the sims and the gate.
 * So the sim, the gate and the runners need no locks, and a fold or rotation never touches the sim: it only produces
 * a plan, and a significant plan change just stops ticking for a 3-second countdown (the tick count, and therefore
 * the replay, does not move while it runs).
 */
class GameHost(
    private val newSeedMaterial: () -> Long,
    private val events: Events,
    /** True: wait on the menu until [start] is called, instead of beginning a run with the first layout. */
    startInMenu: Boolean = false,
    /** False when the screen has its own Retry button: a tap after a death then does nothing. */
    private val tapRestarts: Boolean = true,
) {
    interface Events {
        /** A solo run just ended; the host app writes the replay. */
        fun onSoloRunEnded(solo: SoloSession)

        /** A duel just ended (both dead). Never uploaded. */
        fun onDuelRunEnded(duel: DuelSession)

        /** The wish for Split-Orbit changed here (toggle button, or the window can no longer host one). Called on the game thread. */
        fun onWantSplitChanged(want: Boolean)
    }

    val solo = SoloSession()
    val duel = DuelSession()
    private val soloRunner = FixedStepRunner(solo.stepper)
    private val duelRunner = FixedStepRunner(duel.stepper)

    var session: GameSession = solo
        private set
    var runner: FixedStepRunner = soloRunner
        private set
    val gate = ResumeGate()

    /** The plan in force on the game thread. Null until the first plan arrives; nothing runs before that. */
    var plan: LayoutPlan? = null
        private set

    private val queue = InputQueue()
    private val pending = AtomicReference<LayoutPlan?>(null)
    private var wantSplit = false
    private var lastHostActive = true
    private var recorded = false
    private var menu = startInMenu

    /** True while the menu is up: nothing ticks and no run exists. Written on the game thread, readable anywhere. */
    @Volatile var inMenu = startInMenu
        private set

    /** Elapsed-realtime nanoseconds at which the current run ended; 0 while it is live. */
    var deadSinceNs = 0L
        private set

    /** False while the Activity is paused or has no window focus. Set from the UI thread. */
    @Volatile var hostActive = true

    /** True while Back would pause a live run (as opposed to leaving the app). Published for the UI thread. */
    @Volatile var backConsumable = false
        private set

    // ---- UI thread -----------------------------------------------------------------------------------------------

    fun submitPlan(p: LayoutPlan) = pending.set(p)

    fun tap(player: Int) {
        queue.offer(if (player == 0) Command.TAP_P1 else Command.TAP_P2)
    }

    fun pause() {
        queue.offer(Command.PAUSE)
    }

    fun toggleMode() {
        queue.offer(Command.MODE_TOGGLE)
    }

    /**
     * Asked on the game thread, once per death in a solo run: true holds the run open (it is not recorded yet) so the UI can offer a
     * revive. The answer must come back through [revive] or [declineRevive]; leaving the screen also settles it.
     */
    @Volatile var reviveOffer: ((SoloSession) -> Boolean)? = null

    /** True from the death until the offer is settled. Read by the UI to decide whether the game-over card has a Continue button. */
    @Volatile var reviveHeld = false
        private set

    /**
     * The guided walkthrough only: while true the run stays on screen but no tick runs (the orb waits for the player's tap). Set by the
     * surface from the tutorial coach; a normal run never sets it, and nothing about it reaches the sim, a replay or a score.
     */
    @Volatile var simHold = false

    /** The rewarded ad was watched: bring the orb back at its last planet with a shield. */
    fun revive() {
        queue.offer(Command.REVIVE)
    }

    /** No revive: the run is recorded as it ended. */
    fun declineRevive() {
        queue.offer(Command.DECLINE_REVIVE)
    }

    /** A Daily Seed to play: the next run that starts is this seed in Daily mode (once; later runs are Free again). */
    class DailyPick(val seedId: String, val seed: Long)

    @Volatile private var dailyNext: DailyPick? = null

    /** True when the run now on screen (or just ended) is a Daily Seed run. */
    @Volatile var runIsDaily = false
        private set

    /** UI thread: queue [pick] and start it. */
    fun startDaily(pick: DailyPick) {
        dailyNext = pick
        queue.offer(Command.START)
    }

    /** Start a fresh run: from the menu, as a retry after a death, or as a restart from the pause screen. */
    fun start() {
        queue.offer(Command.START)
    }

    /** Abandon the current run (it is not recorded) and go back to the menu. */
    fun toMenu() {
        queue.offer(Command.MENU)
    }

    /** Back: pauses a live run and returns true; false means there was nothing to pause and the app should handle it. */
    fun handleBack(): Boolean {
        if (!backConsumable) return false
        queue.offer(Command.PAUSE)
        return true
    }

    // ---- game thread --------------------------------------------------------------------------------------------------

    /** The game thread is (re)starting after a surface came back: drop the clock so the gap is not caught up. */
    fun onThreadStart() = runner.restart()

    /** The surface is gone and the game thread has stopped: that counts as leaving the screen. */
    fun onSurfaceLost() {
        if (lastHostActive) {
            lastHostActive = false
            gate.onHostStopped(session.inProgress)
        }
    }

    /**
     * One display frame. [frameTimeNs] is the Choreographer clock (drives the sim and the countdown); [nowNs] is
     * elapsed real time (drives the 120 ms death-skip rule). Returns true when there is a plan to draw.
     */
    fun onFrame(frameTimeNs: Long, nowNs: Long): Boolean {
        syncHost()
        drainCommands(nowNs)
        applyPendingPlan()
        val p = plan ?: return false

        gate.onFrame(frameTimeNs)
        if (gate.consumeResumed()) runner.restart() // the pause must not show up as one huge catch-up step
        if (!menu && gate.simMayRun && !p.tooSmall) {
            if (simHold) runner.hold(frameTimeNs) else runner.onFrame(frameTimeNs)
            session.clearEvents() // no audio or event consumers yet
            if (!session.inProgress && !recorded && !reviveHeld) {
                if (session === solo && reviveOffer?.invoke(solo) == true) {
                    reviveHeld = true
                    deadSinceNs = nowNs
                } else {
                    onRunEnded(nowNs)
                }
            }
        }
        session.fillSnapshots()
        backConsumable = !menu && session.inProgress && (gate.phase == ResumeGate.Phase.RUNNING || gate.phase == ResumeGate.Phase.COUNTDOWN)
        return true
    }

    fun sinceDeathMs(nowNs: Long): Long = if (deadSinceNs == 0L) 0L else (nowNs - deadSinceNs) / 1_000_000L

    /** Split-Orbit result for the HUD: 0 undecided or solo, 1 P1, 2 P2, 3 draw. */
    fun outcomeCode(): Int {
        if (session !== duel || duel.inProgress) return 0
        return when (duel.outcome()) {
            Outcome.P1_WINS -> 1
            Outcome.P2_WINS -> 2
            Outcome.DRAW -> 3
            Outcome.ONGOING -> 0
        }
    }

    private fun syncHost() {
        val a = hostActive
        if (a == lastHostActive) return
        lastHostActive = a
        if (a) gate.onHostStarted() else gate.onHostStopped(session.inProgress)
    }

    private fun drainCommands(nowNs: Long) {
        while (true) {
            val cmd = queue.poll()
            if (cmd == InputQueue.EMPTY) return
            when (cmd) {
                Command.TAP_P1 -> onTap(0, nowNs)
                Command.TAP_P2 -> onTap(1, nowNs)
                Command.PAUSE -> onPauseCommand()
                Command.MODE_TOGGLE -> onModeToggle()
                Command.START -> onStart(nowNs)
                Command.MENU -> onMenu(nowNs)
                Command.REVIVE -> onRevive(nowNs)
                Command.DECLINE_REVIVE -> settleHold(nowNs)
            }
        }
    }

    /** A held run (revive offer open) ends here, as recorded: the player moved on without taking the offer. */
    private fun settleHold(nowNs: Long) {
        if (!reviveHeld) return
        reviveHeld = false
        if (!recorded) onRunEnded(nowNs)
    }

    private fun onRevive(nowNs: Long) {
        if (!reviveHeld) return
        reviveHeld = false
        if (session === solo && solo.sim.revive()) {
            solo.latch.clear()
            recorded = false
            deadSinceNs = 0L
            gate.reset()
            runner.restart()
        } else if (!recorded) {
            onRunEnded(nowNs)
        }
    }

    private fun onStart(nowNs: Long) {
        if (plan == null) return
        settleHold(nowNs)
        menu = false
        inMenu = false
        startRun()
    }

    private fun onMenu(nowNs: Long) {
        settleHold(nowNs)
        menu = true
        inMenu = true
        gate.reset()
        if (wantSplit) {
            wantSplit = false // the next Play is a solo run unless the player asks for a duel again
            events.onWantSplitChanged(false)
        }
    }

    private fun onTap(player: Int, nowNs: Long) {
        val p = plan ?: return
        if (menu || p.tooSmall) return
        when (gate.phase) {
            ResumeGate.Phase.RUNNING -> {
                if (session.inProgress) {
                    if (player < session.playerCount) session.tap(player)
                } else if (tapRestarts && nowNs - deadSinceNs > RESTART_AFTER_NS) {
                    startRun() // skippable death: a tap after 120 ms starts the next run at once
                }
            }
            ResumeGate.Phase.PAUSED_USER -> gate.userResume()
            ResumeGate.Phase.COUNTDOWN, ResumeGate.Phase.PAUSED_HOST -> {}
        }
    }

    private fun onPauseCommand() {
        if (menu) return
        when (gate.phase) {
            ResumeGate.Phase.RUNNING, ResumeGate.Phase.COUNTDOWN -> gate.userPause(session.inProgress)
            ResumeGate.Phase.PAUSED_USER -> gate.userResume()
            ResumeGate.Phase.PAUSED_HOST -> {}
        }
    }

    private fun onModeToggle() {
        val p = plan ?: return
        if (!wantSplit && !p.splitOrbitAvailable) return
        wantSplit = !wantSplit
        events.onWantSplitChanged(wantSplit)
    }

    /** Swap in the newest plan at a frame boundary. A mode change starts a new run; any other significant change counts down. */
    private fun applyPendingPlan() {
        val p = pending.getAndSet(null) ?: return
        val old = plan
        plan = p
        if (wantSplit && p.mode == Mode.SOLO && !p.splitOrbitAvailable) {
            wantSplit = false // the window can no longer host a duel (folded, shrunk): forget the request
            events.onWantSplitChanged(false)
        }
        val duelNow = p.mode == Mode.SPLIT_ORBIT
        if (old == null || (session === duel) != duelNow) {
            session = if (duelNow) duel else solo
            runner = if (duelNow) duelRunner else soloRunner
            if (!menu) startRun()
            return
        }
        val tol = (LayoutTuning.SIGNIFICANT_DP * p.density).toInt()
        gate.onLayoutChanged(p.differsSignificantly(old, tol), session.inProgress)
    }

    private fun startRun() {
        if (reviveHeld) { // a run is replaced while its revive offer is open: it still counts as it ended
            reviveHeld = false
            if (!recorded) onRunEnded(deadSinceNs)
        }
        val pick = if (session === solo) dailyNext else null
        dailyNext = null
        if (pick != null) {
            solo.daily = true
            runIsDaily = true
            session.newRun(pick.seedId, pick.seed)
        } else {
            solo.daily = false
            runIsDaily = false
            val id = Seeds.freeId(newSeedMaterial() and ((1L shl 60) - 1))
            val seed = Seeds.free(id) ?: error("generated seed id must resolve")
            session.newRun(id, seed)
        }
        runner.restart()
        gate.reset()
        recorded = false
        deadSinceNs = 0L
    }

    private fun onRunEnded(nowNs: Long) {
        recorded = true
        deadSinceNs = nowNs
        if (session === solo) events.onSoloRunEnded(solo) else events.onDuelRunEnded(duel)
    }

    companion object {
        const val RESTART_AFTER_NS = 120_000_000L
    }
}
