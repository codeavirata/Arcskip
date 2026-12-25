package app.arcskip.hud

import app.arcskip.sim.Sim
import app.arcskip.sim.SimSnapshot
import app.arcskip.sim.Tuning
import app.arcskip.sim.fill
import app.arcskip.testkit.Harness
import java.util.Random

fun main(): Unit = kotlin.system.exitProcess(HudTests.run())

object HudTests {
    private val h = Harness("hud math tests")

    init {
        h.test("ringLeft: 1.0 at the start of an orbit, falls to 0 at collapse, never leaves [0,1]") {
            val sim = Sim()
            sim.reset(77L, Sim.MODE_DAILY)
            val s = SimSnapshot()
            sim.fill(s)
            h.check(HudMath.ringLeft(s) > 0.99f, "starts full: ${HudMath.ringLeft(s)}")
            var prev = 1f
            var mono = true
            var n = 0
            while (sim.state == Sim.ORBITING && n < 5000) {
                sim.step(false)
                sim.clearEvents()
                sim.fill(s)
                val f = HudMath.ringLeft(s)
                if (f > prev + 1e-6f) mono = false
                h.check(f in 0f..1f, "in range at tick $n: $f")
                prev = f
                n++
            }
            h.check(mono, "never grows while orbiting")
            h.eq(sim.state, Sim.DEAD, "idled to collapse")
            h.check(prev < 0.05f, "nearly empty at collapse: $prev")
            s.ringR0 = 0; s.ringCore = 0
            h.eq(HudMath.ringLeft(s), 0f, "degenerate ring")
        }

        h.test("sweetOffset and inSweet: centre, edges, outside, and wrap-around") {
            val s = SimSnapshot()
            s.sweetOn = true
            s.state = Sim.ORBITING
            val half = Tuning.SWEET_HALF.toInt()
            s.sweetCentre = 0; s.theta = 0
            h.eq(HudMath.sweetOffset(s), 0f, "centre"); h.check(HudMath.inSweet(s), "centre is in")
            s.theta = half
            h.check(HudMath.inSweet(s), "edge is in"); h.check(Math.abs(HudMath.sweetOffset(s) - 1f) < 1e-4f, "edge is +1")
            s.theta = half + 1
            h.check(!HudMath.inSweet(s), "one past the edge is out")
            s.theta = -half
            h.check(HudMath.inSweet(s), "negative edge is in"); h.check(HudMath.sweetOffset(s) < -0.99f, "negative edge is -1")
            // across the wrap: centre just below Int.MAX, orb just above Int.MIN: 21 Brad apart
            s.sweetCentre = Int.MAX_VALUE - 10; s.theta = Int.MIN_VALUE + 10
            h.check(HudMath.inSweet(s), "wraps round the circle")
            h.check(HudMath.sweetOffset(s) > 0f && HudMath.sweetOffset(s) < 0.001f, "and is slightly positive")
            s.sweetOn = false
            h.check(!HudMath.inSweet(s), "arc off")
            s.sweetOn = true; s.state = Sim.FLYING
            h.check(!HudMath.inSweet(s), "only while orbiting")
        }

        h.test("the Sweet Spot readout predicts the sim: a tap well inside the arc earns the shield, well outside does not") {
            val live = Sim()
            val probe = Sim()
            val s = SimSnapshot()
            var inside = 0
            var outside = 0
            for (seed in 1L..80L) {
                val start = 30 // deep enough for the arc
                live.reset(seed * 7919L, Sim.MODE_DAILY, start, 0)
                var tIn = -1
                var tOut = -1
                var t = 0
                while (live.state == Sim.ORBITING && t < 3000 && (tIn < 0 || tOut < 0)) {
                    live.fill(s)
                    if (s.sweetOn) {
                        val off = Math.abs(HudMath.sweetOffset(s))
                        if (tIn < 0 && off < 0.6f) tIn = t
                        if (tOut < 0 && off > 1.6f) tOut = t
                    }
                    live.step(false)
                    live.clearEvents()
                    t++
                }
                for (target in intArrayOf(tIn, tOut)) {
                    if (target < 0) continue
                    probe.reset(seed * 7919L, Sim.MODE_DAILY, start, 0)
                    for (k in 0 until target) { probe.step(false); probe.clearEvents() }
                    val before = probe.shield
                    probe.step(true)
                    probe.clearEvents()
                    val gained = probe.shield > before
                    if (target == tIn) { inside++; h.check(gained, "seed $seed tick $target: well inside the arc, a tap should earn the shield") }
                    else { outside++; h.check(!gained, "seed $seed tick $target: well outside the arc, a tap should not") }
                }
            }
            h.check(inside >= 20 && outside >= 20, "enough cases on both sides: $inside inside, $outside outside")
        }

        h.test("phase and multiplier") {
            val s = SimSnapshot()
            h.eq(HudMath.phase(s), 0, "orbit")
            s.state = Sim.FLYING; h.eq(HudMath.phase(s), 1, "flight")
            s.state = Sim.RIDING; h.eq(HudMath.phase(s), 2, "ride")
            s.slowmo = 3; h.eq(HudMath.phase(s), 5, "slow-mo")
            s.hitStop = 2; h.eq(HudMath.phase(s), 4, "hit-stop wins over slow-mo")
            s.state = Sim.DEAD; h.eq(HudMath.phase(s), 3, "dead wins over everything")
            h.eq(HudMath.scoreMultiplier(s), 1, "no fever"); s.fever = true; h.eq(HudMath.scoreMultiplier(s), 2, "fever")
        }

        h.test("history: samples every 15 ticks, keeps the newest 96, oldest first, restarts on a new run") {
            val g = MultiplierHistory()
            for (t in 0..14) g.update(t, t, false)
            h.eq(g.count, 1, "one sample in the first 15 ticks")
            g.update(15, 4, true)
            h.eq(g.count, 2, "second at tick 15")
            h.eq(g.streakAt(0), 0, "oldest first"); h.eq(g.streakAt(1), 4, "newest last"); h.check(g.feverAt(1) && !g.feverAt(0), "fever flags")
            for (k in 2 until 300) g.update(k * 15, k, k % 2 == 0)
            h.eq(g.count, 96, "capped")
            h.eq(g.streakAt(95), 299, "newest is the last sample"); h.eq(g.streakAt(0), 204, "oldest is 96 back")
            h.eq(g.peak(), 299, "peak is the biggest streak in view")
            g.update(3, 1, false) // tick went backwards: new run
            h.eq(g.count, 1, "cleared and re-sampled"); h.eq(g.peak(), 5, "floor applies")
            g.reset(); h.eq(g.count, 0, "reset")
        }

        h.test("history: calling it every frame at any rate gives the same samples") {
            val a = MultiplierHistory(); val b = MultiplierHistory()
            for (t in 0 until 3000) a.update(t, t / 10, false)       // every tick
            for (t in 0 until 3000 step 7) b.update(t, t / 10, false) // every 7th tick
            h.check(Math.abs(a.count - b.count) <= 1, "counts agree: ${a.count} vs ${b.count}")
        }

        h.test("ring glide: matches the sim in orbit, keeps shrinking in flight at the same pace, never passes the core") {
            for (every in 1..4) { // ticks per frame: 120, 60, 40 and 30 Hz
                val sim = Sim(); sim.reset(7L, Sim.MODE_FREE)
                val s = SimSnapshot(); val g = RingGlide()
                for (k in 0 until 120) { sim.step(false); if (k % every == 0) { sim.fill(s); h.eq(g.update(s), s.ringR.toFloat(), "orbit") } }
                sim.fill(s); g.update(s)
                val pace = g.perTick
                h.check(Math.abs(pace - sim.hostKappa) < 1f, "measured pace $pace, sim ${sim.hostKappa}")
                sim.step(true); sim.fill(s)
                val simRing = s.ringR
                h.eq(s.state, Sim.FLYING, "released")
                var last = g.update(s)
                var n = 0
                val host = s.hostIdx
                while (n < 40) {
                    val clock = s.worldTicks
                    repeat(every) { sim.step(false) }
                    sim.fill(s)
                    if (s.state != Sim.FLYING || s.hostIdx != host) break
                    val now = g.update(s)
                    h.eq(s.ringR, simRing, "the sim's own ring stays put")
                    h.check(now >= s.ringCore && (now < last || s.worldTicks == clock), "still closing: $last to $now")
                    h.check(Math.abs(last - now - pace * (s.worldTicks - clock)) < 2f, "same pace, slowed only when the world is")
                    last = now; n++
                }
                h.check(n > 5, "flew $n frames")
                s.worldTicks += 5000; g.update(s)
                h.eq(g.ring, s.ringCore.toFloat(), "stops at the core")
                val held = g.ring; g.update(s); h.eq(g.ring, held, "a still world clock holds it")
            }
        }

        h.test("ring glide: a continue and a new host start from the full ring") {
            val s = SimSnapshot(); val g = RingGlide()
            s.ringCore = 100; s.ringR = 1000; g.update(s)
            s.tick = 10; s.worldTicks = 10; s.ringR = 900; g.update(s)
            s.state = Sim.FLYING; s.tick = 40; s.worldTicks = 40; g.update(s)
            h.eq(g.ring, 600f, "30 ticks at 10 a tick")
            s.state = Sim.DEAD; g.update(s); h.eq(g.ring, 600f, "held after a crash")
            s.state = Sim.ORBITING; s.ringR = 1000; g.update(s); h.eq(g.ring, 1000f, "full after a continue")
            s.hostIdx = 1; s.ringR = 800; s.tick = 50; s.worldTicks = 50; g.update(s); h.eq(g.ring, 800f, "new host")
        }

        h.test("placeholder data source has three well-formed slots") {
            h.eq(PlaceholderHudData.missionCount, 3, "slots")
            for (i in 0 until 3) h.check(PlaceholderHudData.missionTarget(i) > 0 && PlaceholderHudData.missionTitle(i).isNotEmpty(), "slot $i")
        }
    }

    fun run(): Int = h.run()
}
