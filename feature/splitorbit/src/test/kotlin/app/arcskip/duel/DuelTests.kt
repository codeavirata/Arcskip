package app.arcskip.duel

import app.arcskip.engine.loop.FixedStepRunner
import app.arcskip.replay.ReplayCodec
import app.arcskip.replay.ReplayData
import app.arcskip.replay.ReplayVerifier
import app.arcskip.replay.Seeds
import app.arcskip.sim.Sim
import app.arcskip.testkit.Harness
import app.arcskip.tools.Autopilot
import app.arcskip.tools.BotRunner

fun main(): Unit = kotlin.system.exitProcess(DuelTests.run())

object DuelTests {
    private val h = Harness("split-orbit tests")

    private fun seedFor(n: Int): Pair<String, Long> {
        val id = Seeds.freeId(0x1234_5678_9ABCL + n * 7919L)
        return id to Seeds.free(id)!!
    }

    /** Plays a whole duel with two bots, one decision per tick, the same latch discipline BotRunner uses. */
    private fun playDuel(m: DuelMatch, seed: Long, botA: Autopilot?, botB: Autopilot?, hashesA: IntArray? = null): Int {
        m.reset(seed)
        var la = false
        var lb = false
        var n = 0
        while (!m.over && n < 72_100) {
            if (!la && botA != null && m.a.state != Sim.DEAD) la = botA.decide(m.a)
            if (!lb && botB != null && m.b.state != Sim.DEAD) lb = botB.decide(m.b)
            val took = m.step(la, lb)
            if (took and 1 != 0) la = false
            if (took and 2 != 0) lb = false
            m.a.clearEvents(); m.b.clearEvents()
            if (hashesA != null && n < hashesA.size) hashesA[n] = m.a.stateHash()
            n++
        }
        return n
    }

    init {
        h.test("rules: both must be dead; score, then best streak, then draw") {
            h.eq(DuelRules.decide(false, 9, 5, true, 1, 1), Outcome.ONGOING, "one still flying, even if ahead")
            h.eq(DuelRules.decide(true, 9, 5, false, 1, 1), Outcome.ONGOING, "same, other way")
            h.eq(DuelRules.decide(true, 10, 1, true, 9, 9), Outcome.P1_WINS, "score beats streak")
            h.eq(DuelRules.decide(true, 9, 1, true, 10, 0), Outcome.P2_WINS, "score, P2")
            h.eq(DuelRules.decide(true, 7, 4, true, 7, 3), Outcome.P1_WINS, "equal score: streak, P1")
            h.eq(DuelRules.decide(true, 7, 3, true, 7, 4), Outcome.P2_WINS, "equal score: streak, P2")
            h.eq(DuelRules.decide(true, 0, 0, true, 0, 0), Outcome.DRAW, "all equal")
            h.eq(DuelRules.decide(true, 7, 3, true, 7, 3), Outcome.DRAW, "all equal, non-zero")
        }

        h.test("same seed, same inputs: both corridors are tick-for-tick identical, planets included") {
            val m = DuelMatch()
            val (_, seed) = seedFor(1)
            m.reset(seed)
            for (t in 0 until 3000) {
                m.step(t % 211 == 5, t % 211 == 5)
                m.a.clearEvents(); m.b.clearEvents()
                if (t % 50 == 0) {
                    h.eq(m.a.stateHash(), m.b.stateHash(), "state hash at tick $t")
                    for (i in 0 until Sim.PCAP) h.check(m.a.pX[i] == m.b.pX[i] && m.a.pY[i] == m.b.pY[i] && m.a.pIdx[i] == m.b.pIdx[i], "planet $i at tick $t")
                }
            }
        }

        h.test("sides are independent: what P2 does never changes P1's run") {
            val ma = DuelMatch()
            val mb = DuelMatch()
            for (n in 0 until 12) {
                val (_, seed) = seedFor(n)
                val ha = IntArray(4000)
                val hb = IntArray(4000)
                playDuel(ma, seed, Autopilot(), Autopilot(preferSkip = true), ha)
                playDuel(mb, seed, Autopilot(), null, hb)
                val upto = minOf(ma.a.tick, mb.a.tick, 4000)
                var same = true
                for (i in 0 until upto) if (ha[i] != hb[i]) { same = false; break }
                h.check(same, "seed $n: P1's trace differs when P2 plays differently")
                h.eq(ma.a.tick, mb.a.tick, "seed $n: P1 died at the same tick")
                h.eq(ma.a.score, mb.a.score, "seed $n: P1 final score")
                h.check(ma.a.stateHash() == mb.a.stateHash(), "seed $n: P1 final hash")
            }
        }

        h.test("each side's tap log is exactly the solo run, and the server would accept it") {
            val m = DuelMatch()
            val solo = Sim()
            var accepted = 0
            for (n in 0 until 40) {
                val (id, seed) = seedFor(100 + n)
                val botA = Autopilot(preferSkip = n % 2 == 0, waitForSweet = n % 3 == 0)
                val botB = Autopilot(preferSkip = n % 2 == 1, tolerancePct = 40)
                playDuel(m, seed, botA, botB)
                val ra = ReplayData.fromSim(m.a, id)
                val rb = ReplayData.fromSim(m.b, id)
                val soloA = BotRunner.run(solo, Autopilot(preferSkip = n % 2 == 0, waitForSweet = n % 3 == 0), id, seed, Sim.MODE_FREE).replay
                h.eq(ReplayCodec.encode(ra), ReplayCodec.encode(soloA), "seed $n: P1 equals the solo run")
                val soloB = BotRunner.run(solo, Autopilot(preferSkip = n % 2 == 1, tolerancePct = 40), id, seed, Sim.MODE_FREE).replay
                h.eq(ReplayCodec.encode(rb), ReplayCodec.encode(soloB), "seed $n: P2 equals the solo run")
                val va = ReplayVerifier.verify(ra, Seeds.development)
                val vb = ReplayVerifier.verify(rb, Seeds.development)
                h.check(va.ok, "seed $n P1 replay: $va")
                h.check(vb.ok, "seed $n P2 replay: $vb")
                if (va.ok && vb.ok) accepted += 2
            }
            h.eq(accepted, 80, "replays accepted")
        }

        h.test("outcome follows the rules on real matches, and both players can win") {
            val m = DuelMatch()
            var p1 = 0; var p2 = 0; var draw = 0
            for (n in 0 until 60) {
                val (_, seed) = seedFor(300 + n)
                playDuel(m, seed, Autopilot(preferSkip = true), Autopilot())
                h.check(m.over, "match $n ended")
                val expect = DuelRules.decide(true, m.a.score, m.a.maxStreak, true, m.b.score, m.b.maxStreak)
                h.eq(m.outcome(), expect, "match $n outcome")
                when (m.outcome()) {
                    Outcome.P1_WINS -> p1++
                    Outcome.P2_WINS -> p2++
                    Outcome.DRAW -> draw++
                    Outcome.ONGOING -> h.check(false, "match $n still ongoing after both died")
                }
            }
            println("       60 bot duels: P1 wins $p1, P2 wins $p2, draws $draw")
            h.check(p1 > 0 && p2 > 0, "both sides win sometimes")
        }

        h.test("a dead side stops ticking while the other flies on; both share one clock until then") {
            val ds = DuelSession()
            var found = false
            var n = 0
            while (n < 30 && !found) {
                n++
                val (id, seed) = seedFor(500 + n)
                ds.newRun(id, seed)
                val runner = FixedStepRunner(ds.stepper)
                var t = 1_000_000L
                runner.onFrame(t)
                var sawLockstep = true
                var deadAt = -1
                for (f in 0 until 900) { // 15 s at 60 Hz
                    t += 16_666_667L
                    if (f % 3 == 0) ds.tap(0) // P1 spams, P2 never taps
                    runner.onFrame(t)
                    ds.clearEvents()
                    val aDead = ds.match.a.state == Sim.DEAD
                    val bDead = ds.match.b.state == Sim.DEAD
                    if (!aDead && !bDead && ds.match.a.tick != ds.match.b.tick) sawLockstep = false
                    if (deadAt < 0 && aDead && !bDead) deadAt = ds.match.a.tick
                    if (deadAt >= 0) h.eq(ds.match.a.tick, deadAt, "seed $n frame $f: A's tick count is frozen at its death")
                }
                h.check(sawLockstep, "seed $n: ticks equal while both alive")
                if (deadAt >= 0 && ds.match.b.tick > deadAt) found = true
            }
            h.check(found, "found a seed where P1 dies first")
        }

        h.test("runner: 60, 90, 120 and 144 Hz displays run both sims the same number of ticks") {
            val (id, seed) = seedFor(900)
            for (fps in longArrayOf(60, 90, 120, 144)) {
                val ds = DuelSession()
                ds.newRun(id, seed)
                val runner = FixedStepRunner(ds.stepper)
                var t = 1_000_000L
                runner.onFrame(t)
                val frame = 1_000_000_000L / fps
                for (f in 0 until fps * 4) { t += frame; runner.onFrame(t) }
                h.check(ds.match.a.tick == ds.match.b.tick, "$fps Hz: ticks equal")
                h.check(ds.match.a.tick in 478..482, "$fps Hz: 4 s is about 480 ticks, was ${ds.match.a.tick}")
            }
        }

        h.test("stepper: each latch is consumed by its own sim and nobody else's") {
            val (_, seed) = seedFor(11)
            val m = DuelMatch()
            val la = app.arcskip.engine.loop.TapLatch()
            val lb = app.arcskip.engine.loop.TapLatch()
            val st = DuelStepper(m, la, lb)

            m.reset(seed); la.press(); lb.press(); st.stepOnce()
            h.check(!la.peek() && !lb.peek(), "both taps accepted on the same tick are both consumed")
            h.eq(m.a.tapCount, 1, "A logged its tap")
            h.eq(m.b.tapCount, 1, "B logged its tap")

            m.reset(seed); lb.clear(); la.clear(); lb.press(); st.stepOnce()
            h.check(!la.peek(), "A never pressed")
            h.eq(m.a.tapCount, 0, "A did not tap"); h.eq(m.b.tapCount, 1, "B did")

            // A dead, B alive: A's waiting press must stay put (nobody consumes it), B's must be consumed
            m.reset(seed)
            var guard = 0
            while (!m.over && guard++ < 5000) m.step(false, false)
            h.check(m.a.state == Sim.DEAD, "A idled to death")
            m.b.reset(seed, Sim.MODE_FREE)
            la.clear(); lb.clear(); la.press(); lb.press(); st.stepOnce()
            h.check(la.peek(), "a dead player's press is not consumed by the other side")
            h.check(!lb.peek(), "the live player's press was consumed")
            st.clearInput()
            h.check(!la.peek() && !lb.peek(), "clearInput clears both")
            h.check(!st.finished, "not finished while B lives")
        }

        h.test("session: taps go to the right player, a new run clears everything") {
            val ds = DuelSession()
            val (id, seed) = seedFor(7)
            ds.newRun(id, seed)
            h.eq(ds.playerCount, 2, "two players")
            h.check(ds.inProgress, "in progress")
            h.eq(ds.seedId, id, "seed id kept")
            ds.tap(1)
            ds.stepper.stepOnce()
            ds.fillSnapshots()
            h.eq(ds.match.a.tapCount, 0, "P1 never tapped")
            h.eq(ds.match.b.tapCount, 1, "P2's tap was consumed by P2's sim only")
            h.check(ds.snapshot(0) !== ds.snapshot(1), "separate snapshots")
            h.check(ds.snapshot(1).state != ds.snapshot(0).state, "P2 is flying, P1 still orbiting")
            ds.tap(0); ds.tap(1)
            ds.newRun(id, seed)
            ds.stepper.stepOnce()
            h.eq(ds.match.a.tapCount + ds.match.b.tapCount, 0, "pending taps did not survive the new run")
            h.eq(ds.match.a.stateHash(), ds.match.b.stateHash(), "both sides back in step")
        }

        h.test("zero allocation: 100,000 lockstep ticks with snapshots and resets allocate nothing") {
            val mx = java.lang.management.ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
            val id = Thread.currentThread().threadId()
            val ds = DuelSession()
            val botA = Autopilot(preferSkip = true, waitForSweet = true)
            val botB = Autopilot()
            ds.newRun("F", 999L) // a Sim must be reset before it is stepped
            var n = 0
            var sink = 0
            fun drive(ticks: Int) {
                val end = n + ticks
                while (n < end) {
                    if (!ds.inProgress) ds.newRun("F", 1000L + n)
                    if (ds.match.a.state != Sim.DEAD && botA.decide(ds.match.a)) ds.tap(0)
                    if (ds.match.b.state != Sim.DEAD && botB.decide(ds.match.b)) ds.tap(1)
                    ds.stepper.stepOnce()
                    ds.fillSnapshots()
                    ds.clearEvents()
                    if (n % 1000 == 0) sink += ds.match.a.stateHash() + ds.match.b.stateHash()
                    n++
                }
            }
            drive(300_000)
            val b0 = mx.getThreadAllocatedBytes(id)
            val b1 = mx.getThreadAllocatedBytes(id)
            val probe = b1 - b0
            val a0 = mx.getThreadAllocatedBytes(id)
            drive(100_000)
            val a1 = mx.getThreadAllocatedBytes(id)
            val allocated = a1 - a0 - probe
            println("       allocated $allocated bytes over 100,000 duel ticks (probe $probe); sink=$sink")
            h.eq(allocated, 0L, "bytes allocated")
        }
    }

    fun run(): Int = h.run()
}
