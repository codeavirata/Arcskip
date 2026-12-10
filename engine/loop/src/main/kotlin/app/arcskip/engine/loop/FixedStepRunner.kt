package app.arcskip.engine.loop

import app.arcskip.sim.Sim
import app.arcskip.sim.Tuning

/**
 * Turns wall-clock frames into whole simulation ticks.
 *
 * The clock only decides how many ticks to run; it never changes what a tick does. Frame times above
 * [maxFrameNs] are clamped (a hitch must not make the sim sprint), and at most [maxSteps] ticks run per
 * frame; the rest of the backlog is dropped. [alpha] is the render interpolation fraction in [0, 1).
 *
 * Runs on the game thread only. Not thread-safe except for the [TapLatch]es its [Stepper] reads.
 */
class FixedStepRunner(
    private val stepper: Stepper,
    private val tickNs: Long = Tuning.TICK_NS,
    private val maxFrameNs: Long = 100_000_000L,
    private val maxSteps: Int = 6,
) {
    /** The Phase 2 form: one sim and its latch. */
    constructor(
        sim: Sim,
        latch: TapLatch,
        tickNs: Long = Tuning.TICK_NS,
        maxFrameNs: Long = 100_000_000L,
        maxSteps: Int = 6,
    ) : this(SoloStepper(sim, latch), tickNs, maxFrameNs, maxSteps)

    private var lastNs = -1L
    private var accNs = 0L

    /** Interpolation fraction for the renderer, 0 <= alpha < 1. */
    var alpha: Float = 0f
        private set

    /** Total wall time discarded by the clamp and the step cap, for diagnostics. */
    var droppedNs: Long = 0L
        private set

    var totalSteps: Long = 0L
        private set

    /** Forget the clock and any waiting tap. Call when a run starts or the app resumes. */
    fun restart() {
        lastNs = -1L
        accNs = 0L
        alpha = 0f
        stepper.clearInput()
    }

    /**
     * A frame in which the sim is held still (the guided walkthrough waits for the player's tap): no ticks run, the clock moves on so the
     * frame that ends the hold is a normal one and not a catch-up, and a tap waiting in the latch is kept for it.
     */
    fun hold(nowNs: Long) {
        lastNs = nowNs
    }

    /** Advance by the time since the previous call. Returns the number of ticks executed. */
    fun onFrame(nowNs: Long): Int {
        if (lastNs < 0L) {
            lastNs = nowNs
            return 0
        }
        var dt = nowNs - lastNs
        lastNs = nowNs
        if (dt < 0L) dt = 0L
        if (dt > maxFrameNs) {
            droppedNs += dt - maxFrameNs
            dt = maxFrameNs
        }
        accNs += dt

        var steps = 0
        while (accNs >= tickNs && steps < maxSteps && !stepper.finished) {
            stepper.stepOnce()
            accNs -= tickNs
            steps++
        }
        if (stepper.finished) {
            accNs = 0L
        } else if (accNs >= tickNs) {
            val extra = accNs - accNs % tickNs
            droppedNs += extra
            accNs -= extra
        }
        alpha = accNs.toFloat() / tickNs.toFloat()
        totalSteps += steps
        return steps
    }
}
