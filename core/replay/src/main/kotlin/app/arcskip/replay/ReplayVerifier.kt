package app.arcskip.replay

import app.arcskip.sim.Sim
import app.arcskip.sim.Tuning

/**
 * Server-side (and test-side) re-run of a replay. The order follows design doc section 6.2:
 * shape and caps, seed resolution, re-simulation with each tap and revive injected at its tick,
 * then an exact comparison of the claimed result.
 */
object ReplayVerifier {
    enum class Status { ACCEPTED, REJECTED_MISMATCH, REJECTED_SHAPE }

    class Result(val status: Status, val reason: String) {
        val ok: Boolean get() = status == Status.ACCEPTED
        override fun toString(): String = "$status: $reason"
    }

    /** Test and golden-vector only. The production validator never passes this. */
    class StartOverride(val startIndex: Int, val startScore: Int)

    private fun shape(reason: String) = Result(Status.REJECTED_SHAPE, reason)
    private fun mismatch(reason: String) = Result(Status.REJECTED_MISMATCH, reason)

    @JvmOverloads
    fun verify(
        r: ReplayData,
        resolver: SeedResolver,
        start: StartOverride? = null,
        sim: Sim = Sim(),
        /** Called after every tick the verifier steps (the server collects behavioural statistics here). Never changes the result. */
        onStep: ((Sim) -> Unit)? = null,
    ): Result {
        // 1. shape and caps
        if (r.v != ReplayData.FORMAT_VERSION) return shape("unknown replay format ${r.v}")
        if (r.hz != Tuning.HZ) return shape("hz must be ${Tuning.HZ}")
        if (r.sim != Tuning.SIM_VERSION) return shape("no sim build for version ${r.sim}")
        val mode = when (r.mode) {
            ReplayData.MODE_DAILY -> Sim.MODE_DAILY
            ReplayData.MODE_FREE -> Sim.MODE_FREE
            else -> return shape("bad mode")
        }
        if (r.endTick < 1 || r.endTick > Tuning.RUN_CAP_TICKS) return shape("end.tick out of range")
        if (r.taps.size > Sim.MAX_TAPS) return shape("too many taps")
        if (r.rev.size > Tuning.MAX_REVIVES) return shape("too many revives")
        for (i in r.taps.indices) {
            val prev = if (i == 0) -1 else r.taps[i - 1]
            if (r.taps[i] <= prev) return shape("tap gaps must be at least 1")
            if (r.taps[i] >= r.endTick) return shape("tap after end")
        }
        for (t in r.rev) if (t < 1 || t > r.endTick) return shape("revive tick out of range")
        if (r.endWhy != "AST" && r.endWhy != "DRIFT" && r.endWhy != "COLL" && r.endWhy != "CAP") return shape("bad end.why")

        // 3. seed
        val seed = resolver.resolve(r.seedId) ?: return shape("unknown seed id")

        // 4. re-run
        sim.reset(seed, mode, start?.startIndex ?: 0, start?.startScore ?: 0)
        var ti = 0
        var ri = 0
        while (true) {
            if (sim.state == Sim.DEAD) {
                if (ri < r.rev.size && r.rev[ri] == sim.tick) {
                    if (!sim.revive()) return mismatch("revive refused at tick ${sim.tick}")
                    ri++
                    continue
                }
                break
            }
            if (sim.tick >= r.endTick) break
            val due = ti < r.taps.size && r.taps[ti] == sim.tick
            val before = sim.tapCount
            sim.step(due)
            onStep?.invoke(sim)
            if (due) {
                if (sim.tapCount != before + 1) return mismatch("tap at tick ${r.taps[ti]} refused by the sim")
                ti++
            }
        }
        if (ti != r.taps.size) return mismatch("unused taps")
        if (ri != r.rev.size) return mismatch("unused revive")

        // 5. result
        if (sim.state != Sim.DEAD) return mismatch("run not over at end.tick")
        if (sim.tick != r.endTick) return mismatch("ended at tick ${sim.tick}, claimed ${r.endTick}")
        if (Sim.whyName(sim.endWhy) != r.endWhy) return mismatch("end reason ${Sim.whyName(sim.endWhy)}, claimed ${r.endWhy}")
        if (sim.score != r.endScore) return mismatch("score ${sim.score}, claimed ${r.endScore}")
        if (sim.maxStreak != r.endStreak) return mismatch("streak ${sim.maxStreak}, claimed ${r.endStreak}")
        if (sim.catches != r.endCatches) return mismatch("catches ${sim.catches}, claimed ${r.endCatches}")
        if (sim.stateHash() != r.endHash) return mismatch("state hash differs")
        return Result(Status.ACCEPTED, "ok")
    }
}
