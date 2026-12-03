package app.arcskip.duel

import app.arcskip.engine.loop.GameSession
import app.arcskip.engine.loop.Stepper
import app.arcskip.engine.loop.TapLatch
import app.arcskip.sim.Sim
import app.arcskip.sim.SimSnapshot
import app.arcskip.sim.fill

enum class Outcome { ONGOING, P1_WINS, P2_WINS, DRAW }

object DuelRules {
    /**
     * The match ends when both orbs are dead. The higher score wins; equal scores go to the higher best streak;
     * equal on both is a draw. While anyone is still flying the match is ONGOING, even if the live player is
     * already ahead, so nobody is cut off mid-flight.
     */
    fun decide(aDead: Boolean, aScore: Int, aStreak: Int, bDead: Boolean, bScore: Int, bStreak: Int): Outcome {
        if (!(aDead && bDead)) return Outcome.ONGOING
        if (aScore != bScore) return if (aScore > bScore) Outcome.P1_WINS else Outcome.P2_WINS
        if (aStreak != bStreak) return if (aStreak > bStreak) Outcome.P1_WINS else Outcome.P2_WINS
        return Outcome.DRAW
    }
}

/**
 * Two independent [Sim]s on the same seed. They share nothing but the seed and the clock: each has its own
 * hit-stop, slow-mo, planets and tap log, so one player's run can never change the other's. That is what keeps
 * each side's tap log a valid solo replay. Duel runs are never uploaded; there is no revive and no ads here.
 */
class DuelMatch {
    @JvmField val a = Sim()
    @JvmField val b = Sim()

    fun reset(seed: Long) {
        a.reset(seed, Sim.MODE_FREE)
        b.reset(seed, Sim.MODE_FREE)
    }

    /** One lockstep tick. A dead side is skipped. Returns a bit set: 1 if A took its tap, 2 if B did. */
    fun step(tapA: Boolean, tapB: Boolean): Int {
        var r = 0
        if (a.state != Sim.DEAD && a.step(tapA)) r = r or 1
        if (b.state != Sim.DEAD && b.step(tapB)) r = r or 2
        return r
    }

    val over: Boolean get() = a.state == Sim.DEAD && b.state == Sim.DEAD

    fun outcome(): Outcome =
        DuelRules.decide(a.state == Sim.DEAD, a.score, a.maxStreak, b.state == Sim.DEAD, b.score, b.maxStreak)
}

/** Drives a [DuelMatch] from two latches under one fixed-step clock. */
class DuelStepper(private val match: DuelMatch, val latchA: TapLatch, val latchB: TapLatch) : Stepper {
    override fun stepOnce() {
        val took = match.step(latchA.peek(), latchB.peek())
        if (took and 1 != 0) latchA.consume()
        if (took and 2 != 0) latchB.consume()
    }

    override val finished: Boolean get() = match.over

    override fun clearInput() {
        latchA.clear()
        latchB.clear()
    }
}

/** Split-Orbit as a [GameSession]: player 0 is P1 (left corridor), player 1 is P2 (right corridor). */
class DuelSession : GameSession {
    val match = DuelMatch()
    private val latchA = TapLatch()
    private val latchB = TapLatch()
    private val snapA = SimSnapshot()
    private val snapB = SimSnapshot()
    override val stepper: Stepper = DuelStepper(match, latchA, latchB)
    override val playerCount = 2
    override var seedId: String = ""
        private set

    override fun snapshot(i: Int): SimSnapshot = if (i == 0) snapA else snapB

    override fun fillSnapshots() {
        match.a.fill(snapA)
        match.b.fill(snapB)
    }

    override fun newRun(seedId: String, seed: Long) {
        this.seedId = seedId
        match.reset(seed)
        latchA.clear()
        latchB.clear()
    }

    override fun tap(player: Int) {
        if (player == 0) latchA.press() else latchB.press()
    }

    override val inProgress: Boolean get() = !match.over

    override fun clearEvents() {
        match.a.clearEvents()
        match.b.clearEvents()
    }

    fun outcome(): Outcome = match.outcome()
}
