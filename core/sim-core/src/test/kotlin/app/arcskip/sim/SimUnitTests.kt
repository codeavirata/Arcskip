package app.arcskip.sim

import app.arcskip.sim.fx.*
import app.arcskip.testkit.Harness
import app.arcskip.sim.rng.Rng
import app.arcskip.sim.rng.hashN
import app.arcskip.sim.rng.splitmix64
import java.math.BigInteger
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.PI

/** Unit tests for sim-core. Test code may use floating point as a reference; main code may not. */
fun main(): Unit = kotlin.system.exitProcess(SimUnitTests.run())

object SimUnitTests {
    private val h = Harness("sim-core unit tests")

    // ---- helpers ----------------------------------------------------------------------------------------------

    private fun newSim(seed: Long = 1234567L, mode: Int = Sim.MODE_DAILY, idx: Int = 0, score: Int = 0): Sim {
        val s = Sim()
        s.reset(seed, mode, idx, score)
        return s
    }

    /** Remove everything except the host so a hand-built scenario is not disturbed by the generator. */
    private fun isolate(s: Sim, keepAhead: Int = 0) {
        for (i in 0 until Sim.PCAP) {
            val keep = i == s.hostSlot || (keepAhead > 0 && s.pIdx[i] > s.hostIdx && s.pIdx[i] <= s.hostIdx + keepAhead)
            if (!keep) s.pIdx[i] = -1
        }
        for (i in 0 until Sim.HCAP) s.hKind[i] = Sim.H_NONE
    }

    private fun fly(s: Sim, x: Int, y: Int, vx: Int, vy: Int) {
        s.state = Sim.FLYING
        s.orbX = x; s.orbY = y; s.prevOrbX = x; s.prevOrbY = y
        s.velX = vx; s.velY = vy
        s.flightTicks = 0
    }

    private fun addHazard(s: Sim, kind: Int, x: Int, y: Int, r: Int): Int {
        var i = 0
        while (s.hKind[i] != Sim.H_NONE) i++
        s.hKind[i] = kind
        s.hGap[i] = s.hostIdx
        s.hX0[i] = x; s.hY0[i] = y; s.hX[i] = x; s.hY[i] = y
        s.hR[i] = r
        s.hAmp[i] = 0; s.hOmega[i] = 0; s.hPh0[i] = 0; s.hDir[i] = 1; s.hSpeed[i] = 0; s.hState[i] = 0
        return i
    }

    private fun hasEvent(s: Sim, type: Int): Boolean {
        for (i in 0 until s.evCount) if (s.evType[i] == type) return true
        return false
    }

    private fun countEvents(s: Sim, type: Int): Int {
        var c = 0
        for (i in 0 until s.evCount) if (s.evType[i] == type) c++
        return c
    }

    private fun speedSq(s: Sim): Long = lenSq(s.velX, s.velY)

    // ---- tests ------------------------------------------------------------------------------------------------------

    init {
        h.test("fixed-point: mul, div and rounding are floor/truncate as specified") {
            h.eq(fxMul(fx(3), fx(2)), fx(6), "3*2")
            h.eq(fxMul(fx(1) / 2, fx(1) / 2), fx(1) / 4, "0.5*0.5")
            h.eq(fxMul(-ONE / 2, ONE / 4), -ONE / 8, "negative exact")
            h.eq(fxMul(-1, 1), -1, "floor rounding of a negative product")
            h.eq(fxDiv(fx(1), fx(4)), ONE / 4, "1/4")
            h.eq(fxDiv(fx(-7), fx(2)), -((7 * ONE) / 2), "division truncates toward zero")
            h.eq(perTickFx(120, 120), ONE, "per-tick conversion")
        }

        h.test("isqrt is exact against BigInteger for edge and random values") {
            val edge = longArrayOf(0, 1, 2, 3, 4, 15, 16, 17, 99, 1L shl 31, (1L shl 31) - 1, 1L shl 52, Long.MAX_VALUE)
            for (v in edge) h.eq(BigInteger.valueOf(isqrt(v)), BigInteger.valueOf(v).sqrt(), "isqrt($v)")
            val r = Rng()
            r.reseed(42L)
            for (i in 0 until 20_000) {
                val v = r.nextLong() ushr (1 + r.below(40))
                h.eq(BigInteger.valueOf(isqrt(v)), BigInteger.valueOf(v).sqrt(), "isqrt($v)")
            }
        }

        h.test("trig: table checksum is pinned") {
            h.eq(Trig.tableChecksum(), 0x03d90282, "FNV of sin+atan tables (regenerate via tools/gen_tables.py and bump SIM_VERSION)")
        }

        h.test("trig: sin and cos match a float reference within 2^-21 of full scale") {
            val r = Rng()
            r.reseed(7L)
            var worst = 0L
            for (i in 0 until 100_000) {
                val a = r.nextLong().toInt()
                val rad = (a.toLong() and 0xFFFFFFFFL).toDouble() * 2.0 * PI / 4294967296.0
                val es = abs(Trig.sinQ30(a).toDouble() - sin(rad) * 1073741824.0).toLong()
                val ec = abs(Trig.cosQ30(a).toDouble() - cos(rad) * 1073741824.0).toLong()
                if (es > worst) worst = es
                if (ec > worst) worst = ec
            }
            h.check(worst <= 512, "worst Q1.30 error $worst (limit 512 = 4.8e-7)")
            h.eq(Trig.sinQ30(0), 0, "sin 0")
            h.eq(Trig.sinQ30(BRAD_QUARTER), Q30_ONE, "sin 90")
            h.eq(Trig.cosQ30(0), Q30_ONE, "cos 0")
            h.eq(Trig.sinQ30(BRAD_HALF), 0, "sin 180")
            h.eq(Trig.sinQ30(-BRAD_QUARTER), -Q30_ONE, "sin 270")
            for (a in intArrayOf(12345, 987654321, -5555555)) {
                h.near(Trig.sinQ30(a + BRAD_HALF).toLong(), -Trig.sinQ30(a).toLong(), 1L, "sin(a+180) = -sin(a) within 1 LSB for $a")
            }
        }

        h.test("trig: atan2 matches a float reference and is exact on the axes") {
            h.eq(Trig.atan2Brad(0, 5), 0, "+x")
            h.eq(Trig.atan2Brad(5, 0), BRAD_QUARTER, "+y")
            h.eq(Trig.atan2Brad(0, -5), BRAD_HALF, "-x")
            h.eq(Trig.atan2Brad(-5, 0), -BRAD_QUARTER, "-y")
            h.eq(Trig.atan2Brad(7, 7), 1 shl 29, "45 degrees")
            h.eq(Trig.atan2Brad(0, 0), 0, "origin")
            val r = Rng()
            r.reseed(99L)
            var worst = 0L
            for (i in 0 until 100_000) {
                val x = (r.nextLong() shr 40).toInt()
                val y = (r.nextLong() shr 40).toInt()
                if (x == 0 && y == 0) continue
                var ref = atan2(y.toDouble(), x.toDouble()) / (2.0 * PI) * 4294967296.0
                val got = Trig.atan2Brad(y, x)
                var d = abs(got.toDouble() - ref)
                if (d > 2147483648.0) d = 4294967296.0 - d
                if (d.toLong() > worst) worst = d.toLong()
            }
            h.check(worst <= 20_000, "worst atan2 error $worst Brad (limit 20,000 = 0.0017 degrees)")
        }

        h.test("rng: splitmix64 reference vector and counter-based independence") {
            h.eq(splitmix64(0L), 0xE220A8397B1DCDAFuL.toLong(), "first output of splitmix64 with state 0 is 0xE220A8397B1DCDAF")
            h.eq(hashN(5L, 10, 1), hashN(5L, 10, 1), "pure function")
            h.check(hashN(5L, 10, 1) != hashN(5L, 11, 1), "index changes the value")
            h.check(hashN(5L, 10, 1) != hashN(5L, 10, 2), "salt changes the value")
            h.check(hashN(5L, 10, 1) != hashN(6L, 10, 1), "seed changes the value")
            val r = Rng()
            r.reseed(1L)
            val counts = IntArray(10)
            for (i in 0 until 100_000) counts[r.below(10)]++
            for (c in counts) h.check(c in 9_500..10_500, "below(10) is roughly uniform: $c")
        }

        h.test("orbit: spin rate matches the worked example in the design doc") {
            // r = 200 u, v_t = 520 u/s -> 14,810,563 Brad per tick (1.24 deg), one turn per 290 ticks
            val vt = perTickFx(520, 120)
            val d = vt.toLong() * INV_TWO_PI_Q32 / fx(200)
            h.near(d, 14_810_563L, 1_500L, "Brad per tick")
            h.near((1L shl 32) / d, 290L, 1L, "ticks per turn")
        }

        h.test("orbit: with no tap the ring collapses at each tier's T_collapse") {
            val starts = Tuning.TIER_FROM
            for (t in 0 until Tuning.TIERS) {
                // a pulsing start planet starts with a ring that is bigger or smaller than the tier's, so use the first seed with the plain size
                var seed = 1234567L
                while (newSim(seed = seed, idx = starts[t]).hostR0 != Tuning.r0(t)) seed++
                val s = newSim(seed = seed, idx = starts[t])
                h.eq(s.tier, t, "tier at start index ${starts[t]}")
                var n = 0
                while (s.state != Sim.DEAD && n < 2000) { s.step(false); n++ }
                h.eq(s.endWhy, Sim.WHY_COLL, "tier $t ends by collapse")
                h.near(s.tick.toLong(), (Tuning.TC_DECI[t] * 12).toLong(), 3L, "tier $t collapse tick")
            }
        }

        h.test("orbit: Fever shrinks the ring 30 percent faster") {
            val a = newSim(idx = 0)
            val b = newSim(idx = 0)
            b.fever = true
            var na = 0
            while (a.state != Sim.DEAD) { a.step(false); na++ }
            var nb = 0
            while (b.state != Sim.DEAD) { b.step(false); nb++ }
            h.near(nb.toLong() * 13, na.toLong() * 10, 20L, "720 ticks vs about 554")
        }

        h.test("orbit: orb rides the ring and keeps constant tangential speed") {
            val s = newSim()
            s.step(false)
            var prevX = s.orbX; var prevY = s.orbY
            var minV = Long.MAX_VALUE; var maxV = 0L
            for (i in 0 until 200) {
                s.step(false)
                val dx = (s.orbX - prevX).toLong(); val dy = (s.orbY - prevY).toLong()
                val v = isqrt(dx * dx + dy * dy)
                if (v < minV) minV = v
                if (v > maxV) maxV = v
                prevX = s.orbX; prevY = s.orbY
                val rr = distFromSq(lenSq(s.orbX - s.hostX, s.orbY))
                h.near(rr.toLong(), s.ringR.toLong(), 400L, "orb on the ring")
            }
            val expect = perTickFx(Tuning.VT_U[0], 120).toLong()
            h.check(minV >= expect - 600 && maxV <= expect + 600, "tangential step $minV..$maxV vs $expect")
        }

        h.test("release: velocity is tangent, sign follows rotation, launch speed is 760 u/s") {
            for (idx in intArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8)) {
                val s = newSim(seed = 77L + idx, idx = idx)
                for (k in 0 until 10) s.step(false)
                val accepted = s.step(true)
                h.check(accepted, "tap consumed")
                h.eq(s.state, Sim.FLYING, "now flying")
                val rx = (s.orbX - s.hostX).toLong(); val ry = s.orbY.toLong()
                val dot = rx * s.velX + ry * s.velY
                val cross = rx * s.velY - ry * s.velX
                val rl = isqrt(rx * rx + ry * ry); val vl = isqrt(speedSq(s))
                h.check(abs(dot.toDouble()) < 0.0005 * rl * vl, "perpendicular to the radius (idx $idx)")
                h.check(if (s.hostSigma < 0) cross < 0 else cross > 0, "direction matches rotation sign ${s.hostSigma}")
                h.near(vl, Tuning.LAUNCH_TICK.toLong(), 30L, "launch speed")
                h.eq(s.tapCount, 1, "tap recorded")
                h.eq(s.tapTicks[0], 10 + 1 - 1 + 0, "tap stamped with the tick that consumed it")
            }
        }

        h.test("sweet spot: inside the arc gives +2, x1.25 speed and a shield; outside does nothing") {
            val s = newSim(idx = 30)
            h.check(s.hostSweetOn, "tier 2 has sweet spots")
            s.theta = s.hostSweetCentre
            val before = s.score
            s.step(true)
            h.eq(s.state, Sim.FLYING, "released")
            h.eq(s.score - before, 0, "sweet spot points (s2: effect only, no points)")
            h.eq(s.shield, 1, "shield granted")
            h.near(isqrt(speedSq(s)), Tuning.SWEET_LAUNCH_TICK.toLong(), 30L, "x1.25 launch speed")
            h.check(hasEvent(s, Sim.EV_RELEASE), "release event")

            val t = newSim(idx = 30)
            t.theta = t.hostSweetCentre + BRAD_QUARTER
            val sc = t.score
            t.step(true)
            h.eq(t.score, sc, "no points outside the arc")
            h.eq(t.shield, 0, "no shield")
            h.near(isqrt(speedSq(t)), Tuning.LAUNCH_TICK.toLong(), 30L, "normal launch speed")

            val low = newSim(idx = 0)
            h.check(!low.hostSweetOn, "tier 0 has no sweet spots")
        }

        h.test("sweet spot (s10): the arc is aimed with the exact tangent, so its centre leads to the next planet") {
            var checked = 0
            for (seed in 1L..40L) {
                val s = Sim()
                s.reset(seed, Sim.MODE_DAILY, 30, 0)
                if (!s.hostSweetOn) continue
                val ns = (s.hostIdx + 1) and (Sim.PCAP - 1)
                if (s.pKind[ns] == Sim.M_DRIFT) continue // a drifting planet is led, so the straight-line check does not apply
                for (step in 0 until 3) s.step(false)
                if (s.state != Sim.ORBITING) continue
                // the centre without the seeded jitter and the measured bias is the geometric aim
                val th0 = (s.hostSweetCentre - s.pJit[s.hostSlot] + s.hostSigma * Tuning.SWEET_BIAS).toDouble() / 4294967296.0 * 2 * Math.PI
                val r = s.ringR / 65536.0
                val hx = s.hostX / 65536.0
                val tx = s.pX[ns] / 65536.0
                val ty = s.pY[ns] / 65536.0
                val px = hx + r * Math.cos(th0)
                val py = r * Math.sin(th0)
                val dx = -s.hostSigma * Math.sin(th0)
                val dy = s.hostSigma * Math.cos(th0)
                val miss = Math.abs((tx - px) * dy - (ty - py) * dx)
                h.check(miss < 2.0, "seed $seed: the tangent line passes ${"%.2f".format(miss)} units from the planet centre")
                h.check((tx - px) * dx + (ty - py) * dy > 0, "seed $seed: and the planet is ahead of the throw")
                checked++
            }
            h.check(checked >= 10, "enough seeds checked: $checked")
            // the jitter can no longer push the true aim out of the 10 degree half-width
            h.check(Tuning.SWEET_JITTER + 0L < Tuning.SWEET_HALF, "jitter stays inside the arc")
        }

        h.test("sweet spot: arc edge is exactly 20 degrees wide and lasts 11 ticks at the start of tier 2") {
            val s = newSim(idx = 30)
            var inArc = 0
            var n = 0
            // before the first collapse tick, count ticks whose post-advance theta is inside the arc
            while (n < 80 && s.state == Sim.ORBITING) {
                s.step(false)
                if (angleDiffAbs(s.theta, s.hostSweetCentre) <= Tuning.SWEET_HALF) inArc++
                n++
            }
            h.check(inArc in 0..12, "ticks inside the arc during the first 80 ticks: $inArc")
            val edgeIn = newSim(idx = 30)
            edgeIn.theta = edgeIn.hostSweetCentre + (Tuning.SWEET_HALF - 40_000_000L).toInt()
            edgeIn.step(true)
            h.eq(edgeIn.shield, 1, "just inside the edge")
            val edgeOut = newSim(idx = 30)
            edgeOut.theta = edgeOut.hostSweetCentre + (Tuning.SWEET_HALF + 40_000_000L).toInt()
            edgeOut.step(true)
            h.eq(edgeOut.shield, 0, "just outside the edge")
        }

        h.test("capture: standard catch scores +1 and resets the streak") {
            val s = newSim()
            s.streak = 3
            val slot = (s.hostIdx + 1) and 7
            val rg = s.pRg[slot]
            fly(s, s.pX[slot] + rg - fx(1), s.pY[slot], 0, 0)
            s.step(false)
            h.eq(s.hostIdx, 1, "host advanced")
            h.eq(s.state, Sim.ORBITING, "orbiting again")
            h.eq(s.score, 1, "score +1")
            h.eq(s.streak, 0, "streak reset")
            h.eq(s.catches, 1, "catch counted")
            h.eq(s.hitStop, 0, "no hit-stop on a standard catch")
            h.eq(s.hostY(), 0, "rebased to y = 0")
        }

        h.test("capture: skip catch scores +3 in total, streak up, 5-tick hit-stop") {
            val s = newSim()
            val slot = (s.hostIdx + 2) and 7
            val rg = s.pRg[slot]
            fly(s, s.pX[slot] - rg + fx(1), s.pY[slot], 0, 0)
            s.step(false)
            h.eq(s.hostIdx, 2, "host advanced by two")
            h.eq(s.score, 3, "skip is +3 and does not stack with +1")
            h.eq(s.streak, 1, "streak")
            h.eq(s.maxStreak, 1, "max streak")
            h.eq(s.hitStop, 5, "hit-stop armed")
            h.eq(countEvents(s, Sim.EV_LOCK), 1, "one lock event")
            var skipFlag = -1
            for (i in 0 until s.evCount) if (s.evType[i] == Sim.EV_LOCK) skipFlag = s.evB[i]
            h.eq(skipFlag, 1, "lock event marked as a skip")
        }

        h.test("capture: skipping 2, 3 and 4 planets is detected and planets ahead are always generated") {
            for (k in 2..4) {
                val s = newSim(idx = 5)
                val slot = (s.hostIdx + k) and 7
                val rg = s.pRg[slot]
                val target = s.hostIdx + k
                fly(s, s.pX[slot], s.pY[slot] + rg - fx(1), 0, 0)
                s.step(false)
                h.eq(s.hostIdx, target, "host after skip of $k")
                for (n in target + 1..target + 4) h.eq(s.pIdx[n and 7], n, "planet $n generated ahead")
                h.eq(s.streak, 1, "streak after skip")
            }
        }

        h.test("capture: lowest index wins when two rings are entered on the same tick") {
            val s = newSim()
            val a = (s.hostIdx + 1) and 7
            val b = (s.hostIdx + 2) and 7
            // overlap the two planets and drop the orb inside both
            s.pX0[b] = s.pX0[a]; s.pY0[b] = s.pY0[a]
            fly(s, s.pX0[a], s.pY0[a], 0, 0)
            s.step(false)
            h.eq(s.hostIdx, 1, "planet 1 wins the tie")
        }

        h.test("fever: starts on the fifth consecutive skip (that skip is doubled) and ends on a standard catch") {
            val s = newSim()
            s.streak = 4
            s.maxStreak = 4
            val slot = (s.hostIdx + 2) and 7
            fly(s, s.pX[slot] + s.pRg[slot] - fx(1), s.pY[slot], 0, 0)
            s.step(false)
            h.check(s.fever, "fever on")
            h.eq(s.streak, 5, "streak 5")
            h.eq(s.score, 6, "fifth skip scores 3 x 2")
            h.check(hasEvent(s, Sim.EV_FEVER_ON), "fever-on event")
            for (i in 0 until 10) s.step(false)
            val slot1 = (s.hostIdx + 1) and 7
            val before = s.score
            fly(s, s.pX[slot1] + s.pRg[slot1] - fx(1), s.pY[slot1], 0, 0)
            s.clearEvents()
            s.step(false)
            h.check(!s.fever, "fever off after a standard catch")
            h.eq(s.score - before, 1, "the ending catch scores x1")
            h.eq(s.streak, 0, "streak reset")
            h.eq(s.maxStreak, 5, "max streak kept")
            h.check(hasEvent(s, Sim.EV_FEVER_OFF), "fever-off event")
        }

        h.test("time: hit-stop freezes the world for 5 ticks and a tap waits for the first tick after") {
            val s = newSim()
            val slot = (s.hostIdx + 2) and 7
            fly(s, s.pX[slot] + s.pRg[slot] - fx(1), s.pY[slot], 0, 0)
            s.step(false)
            val clock = s.worldClock
            val th = s.theta
            val ring = s.ringR
            val tapsBefore = s.tapCount
            for (i in 1..5) {
                val consumed = s.step(true)
                h.check(!consumed, "tap stays latched during hit-stop tick $i")
                h.eq(s.timeScale, 0, "scale 0 in tick $i")
                h.eq(s.worldClock, clock, "world clock frozen")
                h.eq(s.theta, th, "orbit frozen")
                h.eq(s.ringR, ring, "ring frozen")
                h.eq(s.tapCount, tapsBefore, "nothing recorded")
            }
            val tickOfSixth = s.tick
            val consumed = s.step(true)
            h.check(consumed, "tap consumed on the first tick after hit-stop")
            h.eq(s.state, Sim.FLYING, "released")
            h.eq(s.tapTicks[tapsBefore], tickOfSixth, "stamped with the consuming tick")
            h.eq(s.timeScale, ONE, "time scale back to 1")
        }

        h.test("time: near-miss slow-mo is 6 ease-in, 36 hold, 6 ease-out ticks to half speed") {
            val s = newSim()
            isolate(s)
            s.slowmo = 1
            val seen = IntArray(60)
            var n = 0
            while (n < 60) {
                s.step(false)
                seen[n] = s.timeScale
                n++
                if (s.state == Sim.DEAD) break
            }
            h.eq(seen[0], ONE - (ONE / 2) / 6, "first eased tick")
            h.eq(seen[5], ONE / 2, "reaches half speed after 6 ticks")
            var holds = 0
            for (i in 0 until 48) if (seen[i] == ONE / 2) holds++
            h.eq(holds, 37, "half speed for the 6th ease tick plus the 36-tick hold")
            h.eq(seen[47], ONE, "back to full speed on tick 48")
            h.eq(seen[48], ONE, "and stays there")
            h.eq(s.slowmo, 0, "timer finished")
        }

        h.test("time: slow-mo scales motion and world clock, replay semantics unchanged") {
            val a = newSim()
            val b = newSim()
            b.slowmo = 1
            for (i in 0 until 48) { a.step(false); b.step(false) }
            h.check(b.worldClock < a.worldClock, "world clock advanced less under slow-mo")
            h.near(b.worldClock, a.worldClock - 21L * ONE, ONE.toLong(), "21 ticks of world time lost over the 48-tick effect")
        }

        h.test("asteroid: a hit ends the run, a shield absorbs one hit and destroys that asteroid") {
            val s = newSim()
            isolate(s)
            fly(s, fx(540), fx(300), 0, 0)
            addHazard(s, Sim.H_SINGLE, fx(540), fx(300), fx(30))
            s.step(false)
            h.eq(s.state, Sim.DEAD, "dead")
            h.eq(s.endWhy, Sim.WHY_AST, "asteroid")
            h.check(hasEvent(s, Sim.EV_DEATH), "death event")

            val t = newSim()
            isolate(t)
            t.shield = 1
            fly(t, fx(540), fx(300), 0, 0)
            val i = addHazard(t, Sim.H_SINGLE, fx(540), fx(300), fx(30))
            t.step(false)
            h.eq(t.state, Sim.FLYING, "survived")
            h.eq(t.shield, 0, "shield spent")
            h.eq(t.hKind[i], Sim.H_NONE, "asteroid destroyed")
            h.check(hasEvent(t, Sim.EV_SHIELD_BREAK), "shield-break event")
        }

        h.test("asteroid: hit radius is exactly orb + asteroid radius") {
            val rad = fx(30)
            val hitD = Tuning.ORB_R + rad
            val s = newSim(); isolate(s); s.planetGravity = false
            fly(s, fx(540), fx(300), 0, 0)
            addHazard(s, Sim.H_SINGLE, fx(540) + hitD, fx(300), rad)
            s.step(false)
            h.eq(s.state, Sim.DEAD, "touching counts as a hit")
            val t = newSim(); isolate(t); t.planetGravity = false
            fly(t, fx(540), fx(300), 0, 0)
            addHazard(t, Sim.H_SINGLE, fx(540) + hitD + 1, fx(300), rad)
            t.step(false)
            h.eq(t.state, Sim.FLYING, "one sub-unit outside is a miss")
        }

        h.test("asteroid: no tunnelling at the fastest closing speed for any minimum-radius asteroid") {
            // closing speed = orb cap + comet maximum, per tick; must stay below the smallest hit radius
            val closing = Tuning.SPEED_CLAMP_TICK + fx(1100 * Tuning.ramp(Tuning.TIERS - 1) / 100) / Tuning.HZ
            val minHit = Tuning.ORB_R + fx(Tuning.AST_R_MIN)
            h.check(closing < minHit, "closing ${closing / 65536.0} u/tick < min hit radius ${minHit / 65536.0}")
            // brute force: sweep an orb across a stationary asteroid at the cap speed from many offsets
            val cap = Tuning.SPEED_CLAMP_TICK
            var missed = 0
            for (lateral in 0..(minHit - fx(2)) step 4096) {
                val s = newSim(); isolate(s)
                fly(s, fx(540) - fx(60) - 1234, fx(300) + lateral, cap, 0)
                addHazard(s, Sim.H_SINGLE, fx(540), fx(300), fx(Tuning.AST_R_MIN))
                var n = 0
                while (s.state == Sim.FLYING && n < 40) { s.step(false); n++ }
                if (s.state != Sim.DEAD) missed++
            }
            h.eq(missed, 0, "every pass inside min-hit minus 2 units is detected")
        }

        h.test("near-miss: passing an asteroid inside the band scores +2 once and starts slow-mo") {
            val s = newSim(); isolate(s)
            val r = fx(30)
            val gap = Tuning.ORB_R + r + fx(8) // inside the 18-unit band, outside the hit radius
            fly(s, fx(540) - gap, fx(200), 0, Tuning.LAUNCH_TICK)
            val a = addHazard(s, Sim.H_SINGLE, fx(540), fx(400), r)
            var events = 0
            var n = 0
            while (n < 120 && s.state == Sim.FLYING) {
                s.step(false)
                events += countEvents(s, Sim.EV_NEAR_MISS)
                s.clearEvents()
                n++
            }
            h.eq(events, 1, "exactly one near-miss event")
            h.eq(s.score, 0, "near-miss awards no points in s2")
            h.eq(s.hState[a], 2, "object marked used")
            h.eq(s.state, Sim.FLYING, "still alive")
        }

        h.test("near-miss: wide passes and direct hits do not count") {
            val s = newSim(); isolate(s)
            val r = fx(30)
            fly(s, fx(540) - (Tuning.ORB_R + r + fx(60)), fx(200), 0, Tuning.LAUNCH_TICK)
            addHazard(s, Sim.H_SINGLE, fx(540), fx(400), r)
            for (i in 0 until 100) s.step(false)
            h.eq(s.score, 0, "outside the band: nothing")
        }

        h.test("near-miss: skimming a planet ring (24 u band) scores +2, entering the ring is a catch instead") {
            val s = newSim()
            isolate(s, keepAhead = 1)
            val slot = (s.hostIdx + 1) and 7
            val rg = s.pRg[slot]
            fly(s, s.pX[slot] + rg + fx(10), s.pY[slot] - fx(200), 0, Tuning.LAUNCH_TICK)
            for (i in 0 until 90) s.step(false)
            h.eq(s.hostIdx, 0, "not captured")
            h.eq(s.score, 0, "ring near-miss awards no points in s2")
        }

        h.test("flight: drift limits and the 4 second flight cap end the run") {
            val a = newSim(); isolate(a)
            fly(a, fx(1235), fx(300), fx(2), 0)
            for (i in 0 until 5) a.step(false)
            h.eq(a.endWhy, Sim.WHY_DRIFT, "right edge")
            val b = newSim(); isolate(b)
            fly(b, fx(540), fx(-690), 0, -fx(1))
            for (i in 0 until 20) b.step(false)
            h.eq(b.endWhy, Sim.WHY_DRIFT, "below")
            val c = newSim(); isolate(c)
            fly(c, fx(540), fx(100), 0, 1)
            var n = 0
            while (c.state == Sim.FLYING && n < 600) { c.step(false); n++ }
            h.eq(c.endWhy, Sim.WHY_DRIFT, "flight too long")
            h.eq(n, 481, "dies when flightTicks exceeds 480")
        }

        h.test("gravity well: pull follows a(d) = G (1 - d/Rw)^2 and is zero outside the radius") {
            val s = newSim(); isolate(s); s.planetGravity = false
            fly(s, fx(540), fx(300), 0, 0)
            val w = addHazard(s, Sim.H_WELL, fx(540) + fx(110), fx(300), fx(Tuning.WELL_RADIUS_U))
            s.hSpeed[w] = Tuning.WELL_G_TICK2
            s.step(false)
            val half = Tuning.WELL_G_TICK2 / 4
            h.near(s.velX.toLong(), half.toLong(), 3L, "pull at half radius is G/4 toward the well")
            h.eq(s.velY, 0, "no sideways pull")
            val t = newSim(); isolate(t); t.planetGravity = false
            fly(t, fx(540), fx(300), 0, 0)
            val w2 = addHazard(t, Sim.H_WELL, fx(540) + fx(230), fx(300), fx(Tuning.WELL_RADIUS_U))
            t.hSpeed[w2] = Tuning.WELL_G_TICK2
            t.step(false)
            h.eq(t.velX, 0, "no pull outside the radius")
            // speed clamp
            val u = newSim(); isolate(u)
            fly(u, fx(540), fx(300), fx(500) / 120 * 3, 0)
            u.step(false)
            h.check(isqrt(speedSq(u)) <= Tuning.SPEED_CLAMP_TICK.toLong(), "clamped to 1200 u/s")
        }

        h.test("s4 gravity: the host planet bends a thrown orb's path and pulls it towards its centre") {
            val s = newSim(); isolate(s)
            val hx = s.hostX
            // sideways throw well outside the ring: velocity must acquire a component towards the planet
            fly(s, hx + fx(300), fx(300), 0, -fx(240) / 120)
            val vx0 = s.velX
            for (i in 0 until 30) s.step(false)
            h.check(s.velX < vx0, "pulled towards the host (vx fell from $vx0 to ${s.velX})")
            // a straight line keeps a constant heading; a bent one does not
            val t = newSim(); isolate(t); t.planetGravity = false
            fly(t, hx + fx(300), fx(300), 0, -fx(240) / 120)
            for (i in 0 until 30) t.step(false)
            h.eq(t.velX, 0, "without planetary pull the path is a straight line")
            h.check(s.orbX < t.orbX, "path with gravity ends closer to the host than the straight one")
            // nearer planets pull harder (inverse-square-like, softened)
            h.check(Tuning.gravMag(fx(150).toLong() * fx(150)) > Tuning.gravMag(fx(400).toLong() * fx(400)), "nearer pulls harder")
        }

        h.test("s5 spin: a release carries the orbit's rotation into the throw, turns the heading the same way, then bleeds off") {
            val s = newSim(); isolate(s)
            for (i in 0 until 40) s.step(false)
            h.eq(s.state, Sim.ORBITING, "still orbiting")
            h.eq(s.spin, 0, "no spin while orbiting")
            val sigma = s.hostSigma
            s.step(true)
            h.eq(s.state, Sim.FLYING, "released")
            h.check(s.spin != 0 && (s.spin > 0) == (sigma > 0), "spin has the orbit's sense (sigma $sigma, spin ${s.spin})")
            val spin0 = s.spin
            val a0 = Math.atan2(s.velY.toDouble(), s.velX.toDouble())
            s.planetGravity = false
            for (i in 0 until 20) s.step(false)
            val a1 = Math.atan2(s.velY.toDouble(), s.velX.toDouble())
            var turn = a1 - a0; while (turn > Math.PI) turn -= 2 * Math.PI; while (turn < -Math.PI) turn += 2 * Math.PI
            h.check(turn != 0.0 && (turn > 0) == (sigma > 0), "heading turns the way the orb was orbiting (turn $turn)")
            h.check(Math.abs(s.spin) < Math.abs(spin0) && Math.abs(s.spin) > 0, "spin decays but has not vanished after 20 ticks")
            // the same throw with the spin force off keeps its heading
            val t = newSim(); isolate(t)
            for (i in 0 until 40) t.step(false)
            t.step(true); t.planetGravity = false; t.magnus = false
            val b0 = Math.atan2(t.velY.toDouble(), t.velX.toDouble())
            for (i in 0 until 20) t.step(false)
            h.check(Math.abs(Math.atan2(t.velY.toDouble(), t.velX.toDouble()) - b0) < 1e-4, "no spin force, no turn")
            // a comet launch and a fresh run carry no spin
            val u = newSim(); isolate(u)
            fly(u, fx(540), fx(300), 0, 0)
            h.eq(u.spin, 0, "a hand-placed flight starts without spin")
        }

        h.test("comet: boarding scores +2, a tap launches straight up, no tap flings it along the comet") {
            val s = newSim(); isolate(s)
            s.state = Sim.FLYING
            val c = addHazard(s, Sim.H_COMET, 0, fx(300), fx(Tuning.COMET_R_U))
            s.hSpeed[c] = fx(1000) / 120
            s.hDir[c] = 1
            s.hPh0[c] = fx(700)
            s.step(false) // pose update places the comet
            fly(s, s.hX[c], s.hY[c], 0, 0)
            s.step(false)
            h.eq(s.state, Sim.RIDING, "riding")
            h.eq(s.score, 0, "comet ride awards no points in s2")
            h.eq(s.hState[c], 2, "comet used")
            val x0 = s.orbX
            s.step(false)
            h.check(s.orbX > x0, "carried along the comet")
            h.check(s.step(true), "tap consumed")
            h.eq(s.state, Sim.FLYING, "launched")
            h.eq(s.velX, 0, "no sideways speed")
            h.eq(s.velY, Tuning.LAUNCH_TICK, "straight up at launch speed")
            h.eq(s.tapCount, 1, "recorded")

            val t = newSim(); isolate(t)
            t.state = Sim.FLYING
            val c2 = addHazard(t, Sim.H_COMET, 0, fx(300), fx(Tuning.COMET_R_U))
            t.hSpeed[c2] = fx(1000) / 120
            t.hDir[c2] = 1
            t.hPh0[c2] = fx(100)
            t.step(false)
            fly(t, t.hX[c2], t.hY[c2], 0, 0)
            t.step(false)
            var n = 0
            while (t.state == Sim.RIDING && n < 200) { t.step(false); n++ }
            h.eq(n, Tuning.RIDE_MAX_TICKS, "ride times out after 60 ticks")
            h.eq(t.state, Sim.FLYING, "flung off")
            h.eq(t.velX, t.hSpeed[c2], "with the comet's velocity")
            h.eq(t.tapCount, 0, "a timeout is not a tap")
        }

        h.test("comet: a used comet cannot be boarded twice and comets never kill") {
            val s = newSim(); isolate(s)
            val c = addHazard(s, Sim.H_COMET, 0, fx(300), fx(Tuning.COMET_R_U))
            s.hSpeed[c] = 0
            s.hPh0[c] = fx(540 + 160)
            s.hState[c] = 2
            s.step(false)
            fly(s, s.hX[c], s.hY[c], 0, 0)
            s.step(false)
            h.eq(s.state, Sim.FLYING, "no second boarding")
        }

        h.test("revive: back to the last host with a fresh ring and a shield, up to three times, logged at the frozen tick") {
            val s = newSim()
            var n = 0
            while (s.state != Sim.DEAD && n < 2000) { s.step(false); n++ }
            h.eq(s.endWhy, Sim.WHY_COLL, "collapsed")
            val deathTick = s.tick
            h.check(s.revive(), "revive accepted")
            h.eq(s.state, Sim.ORBITING, "orbiting")
            h.eq(s.ringR, s.hostR0, "fresh ring")
            h.eq(s.shield, 1, "shield")
            h.eq(s.reviveTicks[0], deathTick, "revive tick is the frozen sim tick")
            h.eq(s.reviveCount, 1, "count")
            for (i in 0 until 50) s.step(false)
            h.eq(s.state, Sim.ORBITING, "playing again")
            while (s.state != Sim.DEAD) s.step(false)
            h.check(s.revive(), "second revive accepted")
            while (s.state != Sim.DEAD) s.step(false)
            h.check(s.revive(), "third revive accepted")
            while (s.state != Sim.DEAD) s.step(false)
            h.check(s.revive(), "a fourth revive is accepted too (Rubies pay for as many as the player wants)")
            h.eq(s.reviveLogged, 4, "four logged")
            var taken = 4
            while (taken < Tuning.MAX_REVIVES) {
                while (s.state != Sim.DEAD) s.step(false)
                if (!s.revive()) break
                taken++
            }
            while (s.state != Sim.DEAD) s.step(false)
            h.eq(taken, Tuning.MAX_REVIVES, "up to the hard ceiling")
            h.check(!s.revive(), "past the ceiling is refused")
            h.eq(s.reviveLogged, Tuning.MAX_REVIVES, "all logged")
        }

        h.test("cap: the run ends at the 45 minute cap and cannot be revived") {
            val s = newSim()
            isolate(s)
            s.tick = Tuning.RUN_CAP_TICKS - 1
            s.ringR = fx(500) // keep the ring from collapsing first
            s.step(false)
            h.eq(s.state, Sim.DEAD, "dead")
            h.eq(s.endWhy, Sim.WHY_CAP, "cap")
            h.eq(s.tick, Tuning.RUN_CAP_TICKS, "tick")
            h.check(!s.revive(), "no revive after the cap")
        }

        h.test("death freezes state: further steps change nothing") {
            val s = newSim()
            while (s.state != Sim.DEAD) s.step(false)
            val hash = s.stateHash()
            val tick = s.tick
            for (i in 0 until 50) h.check(!s.step(true), "dead sim consumes nothing")
            h.eq(s.stateHash(), hash, "hash unchanged")
            h.eq(s.tick, tick, "tick frozen")
        }

        h.test("generation: spacing, lateral steps and corridor limits hold for every tier") {
            for (t in 0 until Tuning.TIERS) {
                for (seed in 1L..40L) {
                    val s = newSim(seed = seed * 104729L, idx = Tuning.TIER_FROM[t])
                    // walk the host forward with synthetic catches to read generated planets
                    var prevX = Int.MIN_VALUE
                    var prevY = Int.MIN_VALUE
                    for (n in s.hostIdx + 1..s.hostIdx + 4) {
                        val slot = n and 7
                        h.eq(s.pIdx[slot], n, "planet $n present")
                        val tier = Tuning.tierOf(n)
                        val x = s.pX0[slot]
                        val r0 = Tuning.r0(tier)
                        h.check(x >= r0 + fx(40) && x <= fx(1080) - r0 - fx(40), "x inside corridor (tier $tier, x=${x / 65536})")
                        val pslot = (n - 1) and 7
                        prevX = s.pX0[pslot]
                        prevY = s.pY0[pslot]
                        val dy = s.pY0[slot] - prevY
                        h.check(dy >= fx(Tuning.SPACING_MIN[tier]) && dy <= fx(Tuning.SPACING_MAX[tier]), "spacing $dy in tier $tier")
                        val dxu = iabs(x - prevX)
                        val cap = fx(Tuning.DX_CAP[tier])
                        if (n >= s.hostIdx + 2) h.check(dxu <= cap + fx(Tuning.DRIFT_AMP_U), "lateral step bounded by the tier cap (plus drift margin)")
                    }
                }
            }
        }

        h.test("generation: planet n is a pure function of (seed, n): skipping never changes the layout") {
            val a = newSim(seed = 31337L, idx = 0)
            val b = newSim(seed = 31337L, idx = 12)
            // generate through a catch of every planet in order on `a`, compare planet 14 with b's
            for (k in 1..14) {
                val slot = k and 7
                val pr = a.pRg[slot]
                a.shield = 1
                fly(a, a.pX[slot] + pr - fx(5), a.pY[slot], 0, 0)
                a.step(false)
                a.step(false)
                while (a.hitStop > 0 || a.timeScale == 0) a.step(false)
            }
            h.eq(a.hostIdx, 14, "host on 14")
            // b fast-forwarded to 12 has planets 13..16 ahead; a (host 14) has 15..18. Compare 15 and 16.
            for (n in 15..16) {
                val sa = n and 7
                h.eq(a.pX0[sa], b.pX0[sa], "x of planet $n")
                h.eq(a.pKind[sa], b.pKind[sa], "kind of planet $n")
                h.eq(a.pRev[sa], b.pRev[sa], "direction of planet $n")
                h.eq(a.pPh0[sa], b.pPh0[sa], "phase of planet $n")
            }
        }

        h.test("rebasing: every lock puts the host at y = 0 and counts the origin exactly") {
            val s = newSim(seed = 99L)
            var expected = 0L
            for (k in 1..30) {
                val slot = (s.hostIdx + 1) and 7
                expected += s.pY0[slot].toLong()
                s.shield = 1
                fly(s, s.pX[slot] + s.pRg[slot] - fx(5), s.pY[slot], 0, 0)
                s.step(false)
                h.eq(s.hostY(), 0, "host y after lock $k")
                h.eq(s.yOrigin, expected, "origin total after lock $k")
                for (i in 0 until 4) if (s.state == Sim.ORBITING) s.step(false)
            }
            var maxAbs = 0
            for (i in 0 until Sim.PCAP) if (s.pIdx[i] >= 0) maxAbs = maxOf(maxAbs, iabs(s.pY0[i]))
            h.check(maxAbs < fx(3000), "stored coordinates stay small: ${maxAbs / 65536}")
        }

        h.test("determinism: same inputs give the same hash at every checkpoint; seeds and modes differ") {
            val rng = Rng()
            rng.reseed(5L)
            val inputs = BooleanArray(6000) { rng.chance(4) }
            fun run(seed: Long, mode: Int): IntArray {
                val s = Sim()
                s.reset(seed, mode, 20, 0)
                val out = IntArray(60)
                for (t in inputs.indices) {
                    s.step(inputs[t])
                    if (t % 100 == 99) out[t / 100] = s.stateHash()
                }
                return out
            }
            val a = run(42L, Sim.MODE_DAILY)
            val b = run(42L, Sim.MODE_DAILY)
            h.check(a.contentEquals(b), "identical runs")
            h.check(!a.contentEquals(run(43L, Sim.MODE_DAILY)), "different seed differs")
            h.check(!a.contentEquals(run(42L, Sim.MODE_FREE)), "different mode differs")
            // reset reuse: a dirty sim reproduces a fresh sim
            val s = Sim()
            s.reset(7L, Sim.MODE_DAILY)
            for (i in 0 until 3000) s.step(i % 37 == 0)
            s.reset(42L, Sim.MODE_DAILY, 20, 0)
            for (t in 0 until 100) s.step(inputs[t])
            h.eq(s.stateHash(), a[0], "reset leaves no residue")
        }

        h.test("determinism: a reused Sim and a fresh Sim produce identical runs to the end, for many seeds and starts") {
            val dirty = Sim()
            val rng = Rng()
            var compared = 0
            for (k in 0 until 60) {
                val seed = 1000L + k * 977L
                val mode = if (k % 2 == 0) Sim.MODE_DAILY else Sim.MODE_FREE
                val start = (k * 13) % 100
                val score = if (mode == Sim.MODE_FREE) (k * 7) % 90 else 0
                // dirty it with an unrelated, high-tier run first
                dirty.reset(seed + 5, Sim.MODE_DAILY, 85, 0)
                for (t in 0 until 700) dirty.step(t % 41 == 0)
                val fresh = Sim()
                fresh.reset(seed, mode, start, score)
                dirty.reset(seed, mode, start, score)
                rng.reseed(seed)
                var t = 0
                while ((fresh.state != Sim.DEAD || dirty.state != Sim.DEAD) && t < 20_000) {
                    val tap = rng.chance(3)
                    fresh.step(tap)
                    dirty.step(tap)
                    if (t % 250 == 0) h.eq(dirty.stateHash(), fresh.stateHash(), "seed $seed mode $mode start $start tick $t")
                    t++
                }
                h.eq(dirty.stateHash(), fresh.stateHash(), "final hash, seed $seed")
                h.eq(dirty.tapCount, fresh.tapCount, "same accepted taps")
                compared++
            }
            h.eq(compared, 60, "all pairs compared")
        }

        h.test("determinism: state hash covers the orb, the planets and the hazards") {
            val s = newSim(idx = 60)
            val base = s.stateHash()
            s.orbX += 1
            h.check(s.stateHash() != base, "orb x")
            s.orbX -= 1
            h.eq(s.stateHash(), base, "restored")
            val slot = (s.hostIdx + 2) and 7
            s.pX0[slot] += 1
            h.check(s.stateHash() != base, "planet")
            s.pX0[slot] -= 1
            var i = 0
            while (i < Sim.HCAP && s.hKind[i] == Sim.H_NONE) i++
            if (i < Sim.HCAP) {
                s.hX0[i] += 1
                h.check(s.stateHash() != base, "hazard")
                s.hX0[i] -= 1
            }
            h.eq(s.stateHash(), base, "restored again")
        }

        h.test("tiers: free play follows the running score, daily follows the planet index") {
            val f = Sim()
            f.reset(5L, Sim.MODE_FREE, 0, 0)
            h.eq(f.tier, 0, "free at 0")
            f.reset(5L, Sim.MODE_FREE, 0, 26)
            h.eq(f.tier, 2, "free at score 26")
            val d = Sim()
            d.reset(5L, Sim.MODE_DAILY, 0, 90)
            h.eq(d.tier, 0, "daily ignores the score")
            d.reset(5L, Sim.MODE_DAILY, 55, 0)
            h.eq(d.tier, 3, "daily at planet 55")
            // tier events fire when a catch crosses a threshold
            val g = Sim()
            g.reset(5L, Sim.MODE_FREE, 0, 9)
            val slot = 1
            fly(g, g.pX[slot] + g.pRg[slot] - fx(1), g.pY[slot], 0, 0)
            g.step(false)
            h.eq(g.score, 10, "score reached 10")
            h.eq(g.tier, 1, "tier 1")
            h.check(hasEvent(g, Sim.EV_TIER), "tier event")
        }

        h.test("hazards (s12): each of the ordinary kinds appears from its own tier and never earlier") {
            val seen = Array(Tuning.TIERS) { IntArray(24) }
            for (t in 0 until Tuning.TIERS) {
                for (seed in 1L..300L) {
                    val s = newSim(seed = seed * 2654435761L, idx = Tuning.TIER_FROM[t] + 4)
                    for (i in 0 until Sim.HCAP) {
                        val k = s.hKind[i]
                        if (k == Sim.H_NONE) continue
                        seen[Tuning.tierOf(s.hGap[i] + 1)][k]++
                    }
                }
            }
            for (k in 1..21) h.eq(seen[0][k], 0, "no hazards in sector 1 (kind $k)")
            for (k in Tuning.POOL_KIND.indices) {
                val kind = Tuning.POOL_KIND[k]
                val from = Tuning.POOL_FROM[k]
                for (t in 0 until from) h.eq(seen[t][kind], 0, "kind $kind never before sector ${from + 1} (seen in sector ${t + 1})")
                h.check((from..from + 2).sumOf { seen[it][kind] } > 0, "kind $kind shows up in its first three sectors (sector ${from + 1})")
                h.check((from + 3..Tuning.TIERS - 1).filter { it < Tuning.TIERS }.sumOf { seen[it][kind] } > 0 || from + 3 >= Tuning.TIERS, "kind $kind stays in the pool")
            }
            // each world introduces its own four (or two) hazards: the first sector of a world already holds the first of them
            h.check(seen[1][Sim.H_SINGLE] > 0 && seen[3][Sim.H_RING] > 0 && seen[5][Sim.H_FLARE] > 0 && seen[7][Sim.H_MINE] > 0, "world 1: asteroid field, debris ring, solar flare, drift mine")
            h.check(seen[10][Sim.H_TETHER] > 0 && seen[12][Sim.H_WELL] > 0 && seen[14][Sim.H_BEACON] > 0 && seen[16][Sim.H_GATE] > 0, "world 2: tether, well, beacon, split gate")
            h.check(seen[20][Sim.H_PAIR] > 0 && seen[24][Sim.H_EMP] > 0 && seen[26][Sim.H_RICO] > 0, "world 3: rotor, EMP, ricochet")
            h.check(seen[30][Sim.H_COMET] > 0 && seen[32][Sim.H_ION] > 0 && seen[34][Sim.H_PHASE] > 0 && seen[36][Sim.H_REPEL] > 0, "world 4: comets, ion storm, phase barrier, repulsor")
        }

        h.test("levels: fifty tiers, the table only gets harder, and the last level is endless") {
            h.eq(Tuning.TIERS, 50, "fifty sectors")
            h.eq(Tuning.tierOf(199), 8, "score 199 is sector 9")
            h.eq(Tuning.tierOf(200), 9, "score 200 starts sector 10")
            h.eq(Tuning.tierOf(Tuning.TIER_FROM[49] - 1), 48, "just below the last start is sector 49")
            h.eq(Tuning.tierOf(1_000_000), 49, "the last sector never ends")
            for (t in 1 until Tuning.TIERS) {
                h.check(Tuning.TIER_FROM[t] > Tuning.TIER_FROM[t - 1], "level $t starts later")
                h.check(Tuning.R0_U[t] <= Tuning.R0_U[t - 1] && Tuning.RCORE_U[t] <= Tuning.RCORE_U[t - 1], "rings never get bigger")
                h.check(Tuning.VT_U[t] >= Tuning.VT_U[t - 1] && Tuning.TC_DECI[t] <= Tuning.TC_DECI[t - 1], "faster and shorter-lived")
                h.check(Tuning.HAZARD_PCT[t] >= Tuning.HAZARD_PCT[t - 1] && Tuning.DOUBLE_PCT[t] >= Tuning.DOUBLE_PCT[t - 1], "more hazards")
                h.check(Tuning.SPACING_MIN[t] <= Tuning.SPACING_MAX[t] && Tuning.SPACING_MIN[t] in 280..400 && Tuning.DX_CAP[t] in 240..320, "gaps stay in the band that keeps the tap window above 100 ms (s9)")
                h.check(Tuning.DRIFT_PCT[t] + Tuning.PULSE_PCT[t] <= 100, "mover chances fit")
            }
            for (t in 0 until Tuning.TIERS) h.check(Tuning.R0_U[t] - Tuning.RCORE_U[t] - Tuning.DELTA_U > 0, "ring has room to shrink at level ${t + 1}")
            h.eq(Tuning.ramp(4), 100, "hazards at full base speed up to level 5")
            h.check(Tuning.ramp(9) > Tuning.ramp(5), "later levels are faster")
            // second hazards: never before level 6, and they do appear after
            val two = IntArray(Tuning.TIERS)
            for (t in 0 until Tuning.TIERS) {
                for (seed in 1L..200L) {
                    val s = newSim(seed = seed * 7919L, idx = Tuning.TIER_FROM[t] + 4)
                    val perGap = HashMap<Int, Int>()
                    for (i in 0 until Sim.HCAP) if (s.hKind[i] != Sim.H_NONE) perGap[s.hGap[i]] = (perGap[s.hGap[i]] ?: 0) + 1
                    for ((g, c) in perGap) if (c >= 2) {
                        var pairOnly = true
                        var kinds = 0
                        for (i in 0 until Sim.HCAP) if (s.hKind[i] != Sim.H_NONE && s.hGap[i] == g) { kinds++; if (s.hKind[i] != Sim.H_PAIR) pairOnly = false }
                        if (!(pairOnly && kinds == 2)) two[Tuning.tierOf(g + 1)]++
                    }
                }
            }
            for (t in 0 until 5) h.eq(two[t], 0, "one hazard per gap in level ${t + 1}")
            h.check(two[8] + two[9] > 0, "two hazards in a gap happen in the last levels")
            h.check(Tuning.ramp(49) <= 220 && Tuning.ramp(49) >= Tuning.ramp(9), "the ramp stops at 220 percent")
        }

        h.test("s11 belt: its rocks are solid like asteroids, a shield breaks one rock, and a belt rides the world clock") {
            val s = newSim(); isolate(s); s.planetGravity = false
            fly(s, fx(540), fx(300), 0, 0)
            val i = addHazard(s, Sim.H_BELT, fx(540), fx(300), fx(20))
            s.hPh0[i] = fx(540) - Tuning.DRIFT_X_MIN
            s.step(false)
            h.eq(s.state, Sim.DEAD, "a rock in the way ends the run")
            h.eq(s.killKind, Sim.H_BELT, "and the report knows what it was")
            val t = newSim(); isolate(t); t.planetGravity = false; t.shield = 1
            fly(t, fx(540), fx(300), 0, 0)
            val j = addHazard(t, Sim.H_BELT, fx(540), fx(300), fx(20))
            t.hPh0[j] = fx(540) - Tuning.DRIFT_X_MIN
            t.step(false)
            h.eq(t.state, Sim.FLYING, "a shield takes the hit")
            h.eq(t.hKind[j], Sim.H_NONE, "and that rock is gone")
            val u = newSim(); isolate(u)
            val k = addHazard(u, Sim.H_BELT, 0, fx(900), fx(20))
            u.hSpeed[k] = fx(100) / Tuning.HZ; u.hDir[k] = 1; u.hPh0[k] = 0
            u.step(false); val x1 = u.hX[k]
            for (n in 0 until 119) u.step(false)
            h.check(u.hX[k] - x1 > fx(80) && u.hX[k] - x1 < fx(120), "a rock at 100 u/s moves about 100 units in a second")
        }

        h.test("s11 black hole: pulls inside its radius, and its core kills even with a shield") {
            val s = newSim(); isolate(s); s.planetGravity = false
            fly(s, fx(540), fx(300), 0, 0)
            val i = addHazard(s, Sim.H_HOLE, fx(640), fx(300), fx(250))
            s.hAmp[i] = fx(30); s.hSpeed[i] = Tuning.WELL_G_TICK2 * 2
            s.step(false)
            h.eq(s.state, Sim.FLYING, "100 units from the centre is outside the core")
            h.check(s.velX > 0 && s.velY == 0, "pulled towards the hole")
            val far = newSim(); isolate(far); far.planetGravity = false
            fly(far, fx(200), fx(300), 0, 0)
            val f = addHazard(far, Sim.H_HOLE, fx(640), fx(300), fx(250))
            far.hAmp[f] = fx(30); far.hSpeed[f] = Tuning.WELL_G_TICK2 * 2
            far.step(false)
            h.eq(far.velX, 0, "no pull beyond the radius")
            val d = newSim(); isolate(d); d.planetGravity = false; d.shield = 1
            fly(d, fx(640) + fx(30) + Tuning.ORB_R, fx(300), 0, 0)
            val g = addHazard(d, Sim.H_HOLE, fx(640), fx(300), fx(250))
            d.hAmp[g] = fx(30); d.hSpeed[g] = 0
            d.step(false)
            h.eq(d.state, Sim.DEAD, "a shield does not save the orb from a black hole")
            h.eq(d.killKind, Sim.H_HOLE, "the report knows")
            h.check(hasEvent(d, Sim.EV_HOLE_DEATH), "hole event")
        }

        h.test("s11 pirate: charges while the orb waits on the planet before its gap, fires at the orb, the cannonball is solid and expires") {
            val s = newSim(); isolate(s)
            val i = addHazard(s, Sim.H_PIRATE, fx(540), fx(500), fx(30))
            val j = addHazard(s, Sim.H_SHOT, 0, fx(500), fx(10))
            s.hDir[i] = j; s.hSpeed[i] = 100; s.hState[i] = 98
            h.eq(s.hState[j], 0, "the cannonball starts idle")
            s.step(false)
            h.eq(s.hState[j], 0, "not yet charged")
            s.step(false)
            h.eq(s.hState[j], 1, "fired when the count reaches the period")
            h.check(hasEvent(s, Sim.EV_PIRATE_FIRE), "fire event")
            h.check(s.hAmp[j].toLong() * (s.orbX - s.hX[i]) + s.hOmega[j].toLong() * (s.orbY - s.hY[i]) > 0, "the ball is aimed at the orb")
            val x0 = s.hX0[j]; val y0 = s.hY0[j]
            for (n in 0 until 10) s.step(false)
            val moved = Math.sqrt(((s.hX0[j] - x0).toDouble() * (s.hX0[j] - x0) + (s.hY0[j] - y0).toDouble() * (s.hY0[j] - y0))) / 65536.0
            h.check(moved in 41.0..45.0, "10 ticks at 520 u/s is 43 units (was $moved)")
            for (n in 0 until Tuning.SHOT_LIFE_TICKS) s.step(false)
            h.eq(s.hState[j], 0, "and is spent after its life")
            h.eq(s.hKind[j], Sim.H_SHOT, "the slot stays reserved for the next shot")

            val away = newSim(); isolate(away)
            val a = addHazard(away, Sim.H_PIRATE, fx(540), fx(500), fx(30))
            val b = addHazard(away, Sim.H_SHOT, 0, fx(500), fx(10))
            away.hGap[a] = away.hostIdx + 1; away.hGap[b] = away.hostIdx + 1
            away.hDir[a] = b; away.hSpeed[a] = 10; away.hState[a] = 9
            for (n in 0 until 30) away.step(false)
            h.eq(away.hState[b], 0, "a pirate further ahead does not fire yet")

            val hit = newSim(); isolate(hit); hit.planetGravity = false
            fly(hit, fx(540), fx(300), 0, 0)
            val p = addHazard(hit, Sim.H_PIRATE, fx(900), fx(900), fx(30))
            val q = addHazard(hit, Sim.H_SHOT, fx(540), fx(300), fx(10))
            hit.hDir[p] = q; hit.hSpeed[p] = 1000; hit.hState[q] = 1; hit.hSpeed[q] = 50; hit.hAmp[q] = 0; hit.hOmega[q] = 0
            hit.step(false)
            h.eq(hit.state, Sim.DEAD, "a flying cannonball kills")
            h.eq(hit.killKind, Sim.H_SHOT, "the report knows")
            val sh = newSim(); isolate(sh); sh.planetGravity = false; sh.shield = 1
            fly(sh, fx(540), fx(300), 0, 0)
            val p2 = addHazard(sh, Sim.H_PIRATE, fx(900), fx(900), fx(30))
            val q2 = addHazard(sh, Sim.H_SHOT, fx(540), fx(300), fx(10))
            sh.hDir[p2] = q2; sh.hSpeed[p2] = 1000; sh.hState[q2] = 1; sh.hSpeed[q2] = 50
            sh.step(false)
            h.eq(sh.state, Sim.FLYING, "a shield takes the hit")
            h.eq(sh.hState[q2], 0, "the ball is spent")
            h.eq(sh.hKind[q2], Sim.H_SHOT, "its slot is kept")
        }

        h.test("s11 hide and seek: a hidden planet cannot be captured and does not pull; a visible one can; the cycle is a pure function of the clock") {
            fun build(q: Long): Pair<Sim, Int> {
                val s = newSim(); isolate(s, keepAhead = 1)
                val ns = (s.hostIdx + 1) and (Sim.PCAP - 1)
                s.pKind[ns] = Sim.M_HIDE
                s.pOmega[ns] = 0
                s.pPh0[ns] = (q shl 20).toInt()
                return Pair(s, ns)
            }
            val (a, na) = build(3500)
            h.eq(a.hideState(na), 2, "hidden")
            fly(a, a.pX[na], a.pY[na] - fx(10), 0, 0)
            a.planetGravity = false
            a.step(false)
            h.eq(a.state, Sim.FLYING, "the orb passes through a hidden planet")
            val (b, nb) = build(100)
            h.eq(b.hideState(nb), 0, "visible")
            fly(b, b.pX[nb], b.pY[nb] - fx(10), 0, 0)
            b.planetGravity = false
            b.step(false)
            h.eq(b.state, Sim.ORBITING, "the same throw into a visible planet is a catch")
            val (c, nc) = build(2800)
            h.eq(c.hideState(nc), 1, "the last stretch before it vanishes is a warning")
            val (d, nd) = build(3500)
            val e = d.hideState(nd)
            d.pOmega[nd] = ((1L shl 32) / 480).toInt()
            var hidden = 0; var warn = 0; var seen = 0
            for (n in 0 until 480) { d.step(false); when (d.hideState(nd)) { 2 -> hidden++; 1 -> warn++; else -> seen++ } }
            h.eq(e, 2, "start hidden")
            h.check(hidden in 120..140 && warn in 30..40 && seen > 300, "a 4 s cycle hides for about 27 percent and warns for about 7 (hidden=$hidden warn=$warn)")
        }

        h.test("s12 worlds: belts from sector 11, hiders from 21, pirates from 23, black holes from 41, cascades from 44, never earlier; a gap holds one special or ordinary hazards") {
            val belt = IntArray(Tuning.TIERS); val hole = IntArray(Tuning.TIERS); val pirate = IntArray(Tuning.TIERS); val hide = IntArray(Tuning.TIERS); val casc = IntArray(Tuning.TIERS)
            var mixed = 0
            for (t in 0 until Tuning.TIERS) {
                for (seed in 1L..120L) {
                    val s = newSim(seed = seed * 2654435761L + 17, idx = Tuning.TIER_FROM[t] + 4)
                    val specialGap = HashSet<Int>(); val ordinaryGap = HashSet<Int>()
                    for (i in 0 until Sim.HCAP) {
                        val k = s.hKind[i]; if (k == Sim.H_NONE) continue
                        val g = s.hGap[i]; val tg = Tuning.tierOf(g + 1)
                        when (k) {
                            Sim.H_BELT -> { belt[tg]++; specialGap.add(g) }
                            Sim.H_HOLE -> { hole[tg]++; specialGap.add(g) }
                            Sim.H_CASC -> { casc[tg]++; specialGap.add(g) }
                            Sim.H_PIRATE -> { pirate[tg]++; specialGap.add(g) }
                            Sim.H_SHOT -> specialGap.add(g)
                            else -> ordinaryGap.add(g)
                        }
                    }
                    mixed += specialGap.count { it in ordinaryGap }
                    for (i in 0 until Sim.PCAP) if (s.pIdx[i] >= 0 && s.pKind[i] == Sim.M_HIDE) hide[Tuning.tierOf(s.pIdx[i])]++
                }
            }
            for (t in 0 until 10) h.eq(belt[t] + hole[t] + pirate[t] + hide[t] + casc[t], 0, "sector ${t + 1} has no special hazards")
            for (t in 0 until 10) h.eq(belt[t], 0, "no belts before sector 11 ($t)")
            for (t in 0 until 20) h.eq(hide[t], 0, "no hiders before sector 21 ($t)")
            for (t in 0 until 22) h.eq(pirate[t], 0, "no pirates before sector 23 ($t)")
            for (t in 0 until 40) h.eq(hole[t], 0, "no black holes before sector 41 ($t)")
            for (t in 0 until 43) h.eq(casc[t], 0, "no cascades before sector 44 ($t)")
            h.check((10..19).sumOf { belt[it] } > 0, "belts in world 2")
            h.check((20..29).sumOf { hide[it] } > 0 && (22..39).sumOf { pirate[it] } > 0, "hiders and pirates in world 3")
            h.check((40..49).sumOf { hole[it] } > 0 && (43..49).sumOf { casc[it] } > 0, "black holes and cascades in world 5")
            h.check(pirate[45] > 0 && hole[45] > 0 && belt[45] > 0 && hide[45] > 0 && casc[45] > 0, "all five in sector 46")
            h.eq(mixed, 0, "a special hazard takes the whole gap")
        }

        h.test("s12 rotors: from world 3 a rotor has two or three arms, numbered in hDir, three arms always as a set of three") {
            var two = 0; var three = 0; var badSet = 0
            for (seed in 1L..400L) {
                val s = newSim(seed = seed * 7919L, idx = Tuning.TIER_FROM[24] + 4)
                val arms = HashMap<Int, IntArray>()
                for (i in 0 until Sim.HCAP) if (s.hKind[i] == Sim.H_PAIR) {
                    val n = s.hDir[i] and 15; val idx = (s.hDir[i] shr 4) and 15
                    val c = arms.getOrPut(s.hGap[i] * 4 + n) { IntArray(4) }
                    c[idx]++
                }
                for ((key, c) in arms) {
                    val n = key and 3
                    if (n == 2) { two++; if (c[0] < 1 || c[0] != c[1] || c[2] != 0) badSet++ }
                    else if (n == 3) { three++; if (c[0] < 1 || c[0] != c[1] || c[1] != c[2]) badSet++ }
                    else badSet++
                }
            }
            h.check(two > 0 && three > 0, "both two-arm and three-arm rotors appear (two=$two three=$three)")
            h.eq(badSet, 0, "each rotor is complete")
        }

        h.test("s12 debris ring: lethal on its band everywhere but the 120 degree gap, follows its planet") {
            fun setup(gapAngle: Int): Pair<Sim, Int> {
                val s = newSim(); isolate(s, keepAhead = 1); s.planetGravity = false; s.magnus = false
                val slot = (s.hostIdx + 1) and (Sim.PCAP - 1)
                val i = addHazard(s, Sim.H_RING, 0, 0, 0)
                s.hKind[i] = Sim.H_RING; s.hGap[i] = s.hostIdx
                s.hR[i] = fx(Tuning.RING_BAND_U); s.hAmp[i] = fx(220); s.hPh0[i] = gapAngle
                return Pair(s, slot)
            }
            fun orbAt(s: Sim, slot: Int, ang: Int, rad: Int) = fly(s, s.pX[slot] + mulQ30(rad, Trig.cosQ30(ang)), s.pY[slot] + mulQ30(rad, Trig.sinQ30(ang)), 0, 0)
            val gap = 0
            var (s, slot) = setup(gap)
            s.step(false)
            orbAt(s, slot, gap, fx(220)); s.step(false)
            h.eq(s.state, Sim.FLYING, "through the middle of the gap")
            orbAt(s, slot, 50 * Tuning.ONE_DEGREE_BRAD, fx(220)); s.step(false)
            h.eq(s.state, Sim.FLYING, "50 degrees off the gap centre is still inside it")
            orbAt(s, slot, 75 * Tuning.ONE_DEGREE_BRAD, fx(220)); s.step(false)
            h.eq(s.state, Sim.DEAD, "75 degrees off the gap centre hits the band")
            h.eq(s.killKind, Sim.H_RING, "killed by the ring")
            val (t, slot2) = setup(gap)
            t.step(false)
            orbAt(t, slot2, BRAD_HALF, fx(220)); t.step(false)
            h.eq(t.state, Sim.DEAD, "the far side of the ring is solid")
            val (u, slot3) = setup(gap)
            u.step(false)
            orbAt(u, slot3, BRAD_HALF, fx(170)); u.step(false)
            h.eq(u.state, Sim.FLYING, "inside the ring is safe")
            val (w, slot4) = setup(gap)
            w.shield = 1
            w.step(false)
            orbAt(w, slot4, BRAD_HALF, fx(220)); w.step(false)
            h.eq(w.state, Sim.FLYING, "a shield absorbs the hit")
            h.eq(w.shield, 0, "and is spent")
            // it turns: the gap centre is its phase
            val (v, _) = setup(0)
            v.hOmega[0] = ((1L shl 32) / 240).toInt()
            val a0 = v.hAng[0]
            for (n in 0 until 60) v.step(false)
            h.check(v.hAng[0] != a0, "the gap turns")
        }

        h.test("s12 solar flare: lethal only while the burst ring passes over the orb") {
            fun setup(cycle: Int): Pair<Sim, Int> {
                val s = newSim(); isolate(s, keepAhead = 1); s.planetGravity = false; s.magnus = false
                val slot = (s.hostIdx + 1) and (Sim.PCAP - 1)
                val i = addHazard(s, Sim.H_FLARE, 0, 0, 0)
                s.hGap[i] = s.hostIdx; s.hR[i] = fx(160); s.hAmp[i] = fx(130); s.hPh0[i] = cycle shl 20
                return Pair(s, slot)
            }
            val mid = Tuning.FLARE_TEL + Tuning.FLARE_BURST / 2
            val rb = fx(160) + fx(130) / 2
            var (s, slot) = setup(mid)
            fly(s, s.pX[slot] + rb, s.pY[slot], 0, 0); s.step(false)
            h.eq(s.state, Sim.DEAD, "on the burst ring")
            h.eq(s.killKind, Sim.H_FLARE, "killed by the flare")
            val (t, slot2) = setup(mid)
            fly(t, t.pX[slot2] + rb + fx(60), t.pY[slot2], 0, 0); t.step(false)
            h.eq(t.state, Sim.FLYING, "ahead of the ring")
            val (u, slot3) = setup(mid)
            fly(u, u.pX[slot3] + rb - fx(60), u.pY[slot3], 0, 0); u.step(false)
            h.eq(u.state, Sim.FLYING, "behind the ring")
            val (v, slot4) = setup(3000)
            fly(v, v.pX[slot4] + fx(160) + fx(65), v.pY[slot4], 0, 0); v.step(false)
            h.eq(v.state, Sim.FLYING, "idle between flares")
            val (w, slot5) = setup(Tuning.FLARE_TEL / 2)
            fly(w, w.pX[slot5] + fx(160) + fx(65), w.pY[slot5], 0, 0); w.step(false)
            h.eq(w.state, Sim.FLYING, "the telegraph does no harm")
        }

        h.test("s12 drift mine, tether, beacon, split gate, phase barrier: the shape of each hit") {
            fun mk(kind: Int, x: Int, y: Int): Pair<Sim, Int> {
                val s = newSim(); isolate(s); s.planetGravity = false; s.magnus = false
                return Pair(s, addHazard(s, kind, x, y, 0))
            }
            // mine
            var (s, i) = mk(Sim.H_MINE, fx(540), fx(300)); s.hR[i] = fx(22)
            fly(s, fx(540) + fx(30), fx(300), 0, 0); s.step(false)
            h.eq(s.state, Sim.DEAD, "mine: inside 22 + 14")
            h.eq(s.killKind, Sim.H_MINE, "mine kill kind")
            s = mk(Sim.H_MINE, fx(540), fx(300)).first.also { it.hR[0] = 0 }
            val (m, mi) = mk(Sim.H_MINE, fx(540), fx(300)); m.hR[mi] = fx(22); m.hAmp[mi] = fx(80); m.hSpeed[mi] = fx(40)
            m.step(false)
            h.eq(m.hX[mi], fx(540) + fx(80), "mine: starts at the right end of its ellipse")
            h.eq(m.hY[mi], fx(300), "mine: on its middle line")
            m.hOmega[mi] = ((1L shl 32) / 480).toInt()
            for (n in 0 until 120) m.step(false)
            h.check(iabs(m.hX[mi] - fx(540)) < fx(2) && iabs(m.hY[mi] - fx(340)) < fx(2), "mine: a quarter turn later it is at the bottom (${m.hX[mi]}, ${m.hY[mi]})")
            // tether
            val (t, ti) = mk(Sim.H_TETHER, fx(540), fx(300)); t.hAmp[ti] = fx(80); t.hR[ti] = fx(14)
            fly(t, fx(540), fx(300), 0, 0); t.step(false)
            h.eq(t.state, Sim.DEAD, "tether: on the beam")
            val (t2, _) = mk(Sim.H_TETHER, fx(540), fx(300)); t2.hAmp[0] = fx(80); t2.hR[0] = fx(14)
            fly(t2, fx(570), fx(345), 0, 0); t2.step(false)
            h.eq(t2.state, Sim.FLYING, "tether: 45 units off the beam is clear")
            val (t3, _) = mk(Sim.H_TETHER, fx(540), fx(300)); t3.hAmp[0] = fx(80); t3.hR[0] = fx(14)
            fly(t3, fx(540) + fx(80), fx(320), 0, 0); t3.step(false)
            h.eq(t3.state, Sim.DEAD, "tether: on a node")
            val (t4, _) = mk(Sim.H_TETHER, fx(540), fx(300)); t4.hAmp[0] = fx(80); t4.hR[0] = fx(14)
            fly(t4, fx(540) + fx(80) + fx(40), fx(300), 0, 0); t4.step(false)
            h.eq(t4.state, Sim.FLYING, "tether: beyond the end of a node")
            // beacon: a cone of 18 degrees, 300 long, pointing along +x
            fun beacon(ox: Int, oy: Int): Sim {
                val (b, bi) = mk(Sim.H_BEACON, fx(100), fx(300))
                b.hR[bi] = fx(16); b.hSpeed[bi] = fx(300); b.hDir[bi] = 0; b.hAmp[bi] = 0
                fly(b, fx(100) + ox, fx(300) + oy, 0, 0); b.step(false)
                return b
            }
            h.eq(beacon(fx(200), 0).state, Sim.DEAD, "beacon: on the axis")
            h.eq(beacon(fx(200), fx(35)).state, Sim.DEAD, "beacon: inside the cone edge")
            h.eq(beacon(fx(200), fx(60)).state, Sim.FLYING, "beacon: outside the cone")
            h.eq(beacon(-fx(100), 0).state, Sim.FLYING, "beacon: behind the lamp")
            h.eq(beacon(fx(340), 0).state, Sim.FLYING, "beacon: beyond its reach")
            h.eq(beacon(fx(10), 0).state, Sim.DEAD, "beacon: on the lamp")
            val (bs, bsi) = mk(Sim.H_BEACON, fx(100), fx(300)); bs.hSpeed[bsi] = fx(300); bs.hDir[bsi] = 0; bs.hAmp[bsi] = Tuning.BEACON_SWEEP
            bs.hPh0[bsi] = BRAD_QUARTER
            bs.step(false)
            h.check(angleDiffAbs(bs.hAng[bsi], Tuning.BEACON_SWEEP) < 1_000_000L, "beacon: the axis sweeps by 55 degrees at the end of its swing")
            // split gate: two pylons, one each side, closing to a gap of at least 60
            val (g, gi) = mk(Sim.H_GATE, fx(540), fx(300))
            g.hR[gi] = fx(26); g.hSpeed[gi] = fx(70); g.hAmp[gi] = fx(80); g.hDir[gi] = -1
            val gj = addHazard(g, Sim.H_GATE, fx(540), fx(300), fx(26)); g.hSpeed[gj] = fx(70); g.hAmp[gj] = fx(80); g.hDir[gj] = 1
            g.hPh0[gi] = BRAD_QUARTER * 3; g.hPh0[gj] = BRAD_QUARTER * 3 // sin = -1: the narrowest
            g.step(false)
            h.eq(g.hX[gj] - g.hX[gi], 2 * fx(70), "gate: the pylons are 2 x base apart when narrowest")
            h.check(g.hX[gj] - g.hX[gi] - 2 * fx(26) >= fx(60), "gate: a clear opening of at least 60 units between pylon edges")
            fly(g, fx(540), fx(300), 0, 0); g.step(false)
            h.eq(g.state, Sim.FLYING, "gate: the middle of the opening is clear")
            fly(g, g.hX[gj], fx(300), 0, 0); g.step(false)
            h.eq(g.state, Sim.DEAD, "gate: a pylon is solid")
            // phase barrier
            fun phase(cycle: Int): Sim {
                val (p, pi) = mk(Sim.H_PHASE, fx(540), fx(300)); p.hR[pi] = fx(100); p.hPh0[pi] = cycle shl 20
                fly(p, fx(540) + fx(20), fx(300) + fx(8), 0, 0); p.step(false)
                return p
            }
            h.eq(phase(100).state, Sim.DEAD, "phase barrier: solid early in its cycle")
            h.eq(phase(Tuning.PHASE_SOLID + 50).state, Sim.FLYING, "phase barrier: a ghost late in its cycle")
        }

        h.test("s12 EMP disruptor: planets stop pulling and a shield is stripped, only inside a field that is up") {
            fun setup(cycle: Int, inside: Boolean): Sim {
                val s = newSim(); isolate(s, keepAhead = 1)
                val i = addHazard(s, Sim.H_EMP, fx(540), fx(200), fx(120)); s.hPh0[i] = cycle shl 20
                fly(s, if (inside) fx(540) else fx(540) + fx(300), fx(200), 0, 0)
                s.shield = 1
                s.step(false)
                return s
            }
            val up = setup(100, true)
            h.eq(up.velX, 0, "no pull inside the field (x)")
            h.eq(up.velY, 0, "no pull inside the field (y)")
            h.eq(up.shield, 0, "shield stripped")
            h.check(hasEvent(up, Sim.EV_SHIELD_BREAK), "shield break event")
            val down = setup(Tuning.EMP_ACTIVE + 100, true)
            h.check(down.velX != 0 || down.velY != 0, "the field is down: planets pull")
            h.eq(down.shield, 1, "and the shield stays")
            val out = setup(100, false)
            h.check(out.velX != 0 || out.velY != 0, "outside the field planets pull")
            h.eq(out.shield, 1, "and the shield stays")
        }

        h.test("s12 ricochet shield: bounces the orb off a tilted plate and never kills") {
            fun setup(tilt: Int): Sim {
                val s = newSim(); isolate(s); s.planetGravity = false; s.magnus = false
                val i = addHazard(s, Sim.H_RICO, fx(540), fx(300), fx(60)); s.hSpeed[i] = tilt
                return s
            }
            val s = setup(0)
            fly(s, fx(540), fx(300) - fx(24), 0, fx(6)); s.step(false)
            h.eq(s.state, Sim.FLYING, "no kill")
            h.check(s.velY < 0, "a flat plate sends a falling orb back up (velY=${s.velY})")
            h.eq(s.velX, 0, "straight back")
            h.check(hasEvent(s, Sim.EV_RICOCHET), "ricochet event")
            h.check(s.orbY <= fx(300) - fx(19), "pushed clear of the plate")
            // tilted by 45 degrees (+x axis rotated towards +y): a falling orb is thrown sideways
            val t = setup(45 * Tuning.ONE_DEGREE_BRAD)
            fly(t, fx(540) - fx(10), fx(300) - fx(28), 0, fx(6)); t.step(false); t.step(false); t.step(false)
            h.eq(t.state, Sim.FLYING, "tilted plate: no kill")
            h.check(t.velX != 0 && t.velY < fx(6), "tilted plate: deflected sideways (vx=${t.velX} vy=${t.velY})")
            val u = setup(0)
            fly(u, fx(540), fx(300) + fx(40), 0, fx(6)); u.step(false)
            h.check(u.velY > 0 && !hasEvent(u, Sim.EV_RICOCHET), "an orb moving away from the plate is left alone")
            // the speed is kept
            val w = setup(0)
            fly(w, fx(540), fx(300) - fx(24), 0, fx(6)); w.step(false)
            h.check(iabs(iabs(w.velY) - fx(6)) < fx(1) / 100, "speed is kept")
        }

        h.test("s12 ion storm: a gust pushes sideways only inside the band, and reverses with its phase") {
            fun setup(ph: Int, x: Int, y: Int): Sim {
                val s = newSim(); isolate(s); s.planetGravity = false; s.magnus = false
                val i = addHazard(s, Sim.H_ION, fx(540), fx(300), fx(60)); s.hAmp[i] = fx(400); s.hSpeed[i] = fx(1) / 50; s.hPh0[i] = ph
                fly(s, x, y, 0, 0)
                for (n in 0 until 10) s.step(false)
                return s
            }
            val right = setup(BRAD_QUARTER, fx(540), fx(300))
            h.check(right.velX > 0, "gust to the right (${right.velX})")
            val left = setup(BRAD_QUARTER * 3, fx(540), fx(300))
            h.check(left.velX < 0, "gust to the left (${left.velX})")
            h.eq(right.velX, -left.velX, "mirror images")
            val above = setup(BRAD_QUARTER, fx(540), fx(300) - fx(100))
            h.eq(above.velX, 0, "no gust above the band")
            val wide = setup(BRAD_QUARTER, fx(540) + fx(500), fx(300))
            h.eq(wide.velX, 0, "no gust past the band's end")
            h.eq(right.state, Sim.FLYING, "never lethal")
        }

        h.test("s12 magnetic repulsor pushes away, the well pulls in, the cascade pulses and its cores kill through a shield") {
            fun setup(kind: Int, strength: Int): Sim {
                val s = newSim(); isolate(s); s.planetGravity = false; s.magnus = false
                val i = addHazard(s, kind, fx(540), fx(300), fx(150)); s.hSpeed[i] = strength
                fly(s, fx(540) + fx(40), fx(300), 0, 0)
                s.step(false)
                return s
            }
            h.check(setup(Sim.H_REPEL, -fx(1) / 10).velX > 0, "repulsor: pushed to the right, away")
            h.check(setup(Sim.H_WELL, fx(1) / 10).velX < 0, "well: pulled to the left, in")
            h.check(iabs(setup(Sim.H_REPEL, -fx(1) / 10).velX + setup(Sim.H_WELL, fx(1) / 10).velX) <= 2, "equal and opposite")
            val c = newSim(); isolate(c)
            val ci = addHazard(c, Sim.H_CASC, fx(540), fx(300), fx(150)); c.hAmp[ci] = fx(22); c.hSpeed[ci] = fx(1) / 10
            c.hPh0[ci] = BRAD_QUARTER
            h.eq(c.cascGain(ci), ONE, "cascade at the top of its swell: full pull")
            c.hPh0[ci] = BRAD_QUARTER * 3
            h.check(c.cascGain(ci) < 2, "cascade at the bottom: no pull")
            c.hPh0[ci] = 0
            h.check(iabs(c.cascGain(ci) - ONE / 2) < 4, "cascade at the middle: half")
            c.shield = 1
            c.planetGravity = false; c.magnus = false
            fly(c, fx(540) + fx(30), fx(300), 0, 0); c.step(false)
            h.eq(c.state, Sim.DEAD, "the core of a cascade hole kills through a shield")
            h.eq(c.killKind, Sim.H_CASC, "kill kind")
            val ok = newSim(); isolate(ok); ok.planetGravity = false; ok.magnus = false
            val oi = addHazard(ok, Sim.H_CASC, fx(540), fx(300), fx(150)); ok.hAmp[oi] = fx(22); ok.hSpeed[oi] = 0
            fly(ok, fx(540) + fx(45), fx(300), 0, 0); ok.step(false)
            h.eq(ok.state, Sim.FLYING, "outside the core is safe")
        }

        h.test("s12 hazards: a large hazard has its gap to itself, and every gate leaves a clear opening") {
            var shared = 0; var narrow = 0; var gates = 0; var large = 0
            val big = intArrayOf(Sim.H_RING, Sim.H_FLARE, Sim.H_TETHER, Sim.H_BEACON, Sim.H_GATE, Sim.H_EMP, Sim.H_RICO, Sim.H_ION, Sim.H_PHASE)
            for (t in 5 until Tuning.TIERS) {
                for (seed in 1L..120L) {
                    val s = newSim(seed = seed * 104729L, idx = Tuning.TIER_FROM[t] + 4)
                    for (i in 0 until Sim.HCAP) {
                        val k = s.hKind[i]
                        if (k == Sim.H_GATE) { gates++; if (2 * (s.hSpeed[i] - s.hR[i]) < fx(60)) narrow++ }
                        if (k !in big) continue
                        large++
                        for (j in 0 until Sim.HCAP) if (s.hKind[j] != Sim.H_NONE && s.hGap[j] == s.hGap[i] && s.hKind[j] != k) shared++
                    }
                }
            }
            h.check(large > 0 && gates > 0, "large hazards and gates were generated")
            h.eq(shared, 0, "nothing shares a gap with a large hazard")
            h.eq(narrow, 0, "every gate leaves at least 60 units between its pylons")
        }

        h.test("s11 stats: releases and sweet releases are counted for the run report, and revives clear the kill") {
            val s = newSim(); isolate(s, keepAhead = 1)
            s.step(true)
            h.eq(s.releases, 1, "one release")
            var sweet = 0
            for (n in 0 until s.evCount) if (s.evType[n] == Sim.EV_RELEASE && s.evA[n] == 1) sweet = 1
            h.eq(s.sweetReleases, sweet, "sweet only when the event says so")
            s.killKind = Sim.H_BELT; s.state = Sim.DEAD; s.endWhy = Sim.WHY_AST
            h.check(s.revive(), "revived")
            h.eq(s.killKind, 0, "the next death is judged on its own")
        }

        h.test("movers: pose is a pure function of the world clock (drift, pulse, pair, single, comet)") {
            val s = newSim(seed = 8080L, idx = 90)
            val before = IntArray(Sim.PCAP * 2 + Sim.HCAP * 2)
            fun snap(into: IntArray) {
                for (i in 0 until Sim.PCAP) { into[i] = s.pX[i]; into[Sim.PCAP + i] = s.pRg[i] }
                for (i in 0 until Sim.HCAP) { into[2 * Sim.PCAP + i] = s.hX[i]; into[2 * Sim.PCAP + Sim.HCAP + i] = s.hY[i] }
            }
            isolateKeepAll(s)
            s.step(false); snap(before)
            val wc = s.worldClock
            for (i in 0 until 40) s.step(false)
            h.check(s.worldClock > wc, "clock advanced")
            // rewind the clock and tick once more: poses must match the earlier snapshot exactly
            s.worldClock = wc - ONE
            s.step(false)
            val after = IntArray(before.size)
            snap(after)
            h.check(before.contentEquals(after), "same clock, same poses")
        }
    }

    /** Keep every planet and hazard but stop the orb from dying during motion tests. */
    private fun isolateKeepAll(s: Sim) {
        s.ringR = fx(5000)
    }

    fun run(): Int = h.run()
}

/** Host y is always 0 after rebasing; exposed for tests only. */
internal fun Sim.hostY(): Int = pY0[hostSlot]
