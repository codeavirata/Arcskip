package app.arcskip.tools

import app.arcskip.replay.ReplayData
import app.arcskip.sim.Sim

/** Drives a [Sim] with an [Autopilot] the way the game loop would: latch, step, clear on consume. */
object BotRunner {
    class Outcome(val replay: ReplayData, val ticks: Int)

    /**
     * Run until death (reviving once if [reviveOnce] and the death was not the cap) or [maxTicks].
     * The sim ends up in its final state so callers can inspect it.
     */
    fun run(
        sim: Sim,
        bot: Autopilot,
        seedId: String,
        seed: Long,
        mode: Int,
        startIndex: Int = 0,
        startScore: Int = 0,
        maxTicks: Int = 72_000,
        reviveOnce: Boolean = false,
        revives: Int = if (reviveOnce) 1 else 0,
        onEvents: ((Sim) -> Unit)? = null,
    ): Outcome {
        sim.reset(seed, mode, startIndex, startScore)
        var latch = false
        while (sim.tick < maxTicks) {
            if (sim.state == Sim.DEAD) {
                if (sim.reviveCount < revives && sim.revive()) continue
                break
            }
            if (!latch) latch = bot.decide(sim)
            val consumed = sim.step(latch)
            if (consumed) latch = false
            if (onEvents != null && sim.evCount > 0) {
                onEvents(sim)
                sim.clearEvents()
            } else {
                sim.clearEvents()
            }
        }
        return Outcome(ReplayData.fromSim(sim, seedId), sim.tick)
    }
}
