package app.arcskip.engine.loop

import app.arcskip.sim.Sim

/**
 * What a run did, as plain numbers, taken from the sim the moment the orb dies (and again when the run is final). It feeds the Run Report and the
 * Flight Log and nothing else: the sim never reads it, so it cannot change a run or a replay.
 */
class RunStats(
    val score: Int,
    /** 1 to 50. */
    val sector: Int,
    val catches: Int,
    val maxStreak: Int,
    val releases: Int,
    /** Releases inside the Sweet Spot arc. */
    val sweetReleases: Int,
    /** One of Sim.H_*, or 0 when no hazard ended the run. */
    val killKind: Int,
    /** One of Sim.WHY_*. */
    val endWhy: Int,
    val revives: Int,
) {
    companion object {
        fun of(sim: Sim): RunStats = RunStats(sim.score, sim.tier + 1, sim.catches, sim.maxStreak, sim.releases, sim.sweetReleases, sim.killKind, sim.endWhy, sim.reviveCount)
    }
}
