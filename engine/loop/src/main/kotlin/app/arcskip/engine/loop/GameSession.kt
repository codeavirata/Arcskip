package app.arcskip.engine.loop

import app.arcskip.sim.Sim
import app.arcskip.sim.SimSnapshot
import app.arcskip.sim.fill

/**
 * One play session as the host sees it: some number of players, a [Stepper] for the runner, and a snapshot per
 * player for the renderer and HUD. Solo and Split-Orbit both implement it, so the surface view has one code path.
 * No Android imports, so it is testable on a JVM.
 */
interface GameSession {
    val playerCount: Int
    val stepper: Stepper

    /** Seed id of the run in progress (the replay and the daily/free identity). */
    val seedId: String

    /** The snapshot for player [i]; valid after [fillSnapshots]. */
    fun snapshot(i: Int): SimSnapshot

    fun fillSnapshots()

    /** Start a fresh run. The host resolves [seedId] to [seed]; the session only uses them. */
    fun newRun(seedId: String, seed: Long)

    /** Player [player] tapped. Safe to call from the UI thread. */
    fun tap(player: Int)

    /** True while at least one player is still alive. */
    val inProgress: Boolean

    /** Discard sim events nobody consumed, so the fixed event buffers never fill. */
    fun clearEvents()
}

/** Free play: one sim, one latch. [sim] is exposed so the host can build the replay when the run ends. */
class SoloSession : GameSession {
    val sim = Sim()
    val latch = TapLatch()
    private val snap = SimSnapshot()
    override val stepper: Stepper = SoloStepper(sim, latch)
    override val playerCount = 1
    override var seedId: String = ""
        private set

    override fun snapshot(i: Int): SimSnapshot = snap

    override fun fillSnapshots() = sim.fill(snap)

    /** The next [newRun] is a Daily Seed run (the tier ramps with the planet number, not the score). Set by the host before it starts the run. */
    @JvmField var daily = false

    override fun newRun(seedId: String, seed: Long) {
        this.seedId = seedId
        sim.reset(seed, if (daily) Sim.MODE_DAILY else Sim.MODE_FREE)
        latch.clear()
    }

    override fun tap(player: Int) = latch.press()

    override val inProgress: Boolean get() = sim.state != Sim.DEAD

    override fun clearEvents() = sim.clearEvents()
}
