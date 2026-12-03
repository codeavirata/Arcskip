package app.arcskip.engine.loop

import app.arcskip.sim.Sim

/**
 * What the [FixedStepRunner] drives: one tick of one or more sims, with each sim's own input. Solo play steps one
 * sim; Split-Orbit steps two in lockstep under the same clock, so a frame hitch can never favour a side.
 */
interface Stepper {
    /** Run exactly one sim tick, feeding each sim the input that was waiting for it. */
    fun stepOnce()

    /** True when ticking would change nothing more because every sim is dead. */
    val finished: Boolean

    /** Drop any waiting input. */
    fun clearInput()
}

/** The ordinary case: one sim, one latch. Behaves exactly as the runner did before it was generalised. */
class SoloStepper(private val sim: Sim, private val latch: TapLatch) : Stepper {
    override fun stepOnce() {
        if (sim.step(latch.peek())) latch.consume()
    }

    override val finished: Boolean get() = sim.state == Sim.DEAD

    override fun clearInput() = latch.clear()
}
