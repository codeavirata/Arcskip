package app.arcskip.replay

import app.arcskip.sim.Sim
import app.arcskip.sim.Tuning

/**
 * One finished run, in the form the phone uploads and the server re-runs (design doc section 6.2).
 * [taps] and [rev] hold absolute ticks here; the codec delta-encodes them on the wire.
 */
class ReplayData(
    val v: Int,
    val sim: String,
    val mode: String,
    val seedId: String,
    val hz: Int,
    val taps: IntArray,
    val rev: IntArray,
    val endTick: Int,
    val endWhy: String,
    val endScore: Int,
    val endStreak: Int,
    val endCatches: Int,
    val endHash: Int,
) {
    companion object {
        const val FORMAT_VERSION = 1
        const val MODE_DAILY = "DAILY"
        const val MODE_FREE = "FREE"

        /** Build the upload record from a finished sim. Allocates; called once per run, never per tick. */
        fun fromSim(sim: Sim, seedId: String): ReplayData = ReplayData(
            v = FORMAT_VERSION,
            sim = Tuning.SIM_VERSION,
            mode = if (sim.mode == Sim.MODE_DAILY) MODE_DAILY else MODE_FREE,
            seedId = seedId,
            hz = Tuning.HZ,
            taps = sim.tapTicks.copyOf(sim.tapCount),
            rev = sim.reviveTicks.copyOf(sim.reviveLogged),
            endTick = sim.tick,
            endWhy = Sim.whyName(sim.endWhy),
            endScore = sim.score,
            endStreak = sim.maxStreak,
            endCatches = sim.catches,
            endHash = sim.stateHash(),
        )
    }

    fun hashHex(): String = hex8(endHash)
}

internal fun hex8(v: Int): String {
    val sb = StringBuilder(8)
    for (k in 7 downTo 0) sb.append("0123456789abcdef"[(v ushr (4 * k)) and 0xF])
    return sb.toString()
}
