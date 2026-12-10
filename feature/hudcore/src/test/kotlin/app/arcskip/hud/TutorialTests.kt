package app.arcskip.hud

import app.arcskip.sim.Sim
import app.arcskip.sim.SimSnapshot
import app.arcskip.sim.fill
import app.arcskip.testkit.Harness

fun main(): Unit = kotlin.system.exitProcess(TutorialTests.run())

/** FlightPreview and TutorialCoach against a real Sim: the preview must agree with what the sim then does. */
object TutorialTests {
    private val h = Harness("tutorial tests")

    private fun fresh(seed: Long): Pair<Sim, SimSnapshot> {
        val sim = Sim()
        sim.reset(seed, Sim.MODE_FREE)
        return sim to SimSnapshot()
    }

    /** Steps [n] ticks, feeding the preview every second tick like a 60 Hz display over a 120 Hz sim. */
    private fun run(sim: Sim, s: SimSnapshot, pv: FlightPreview, n: Int) {
        for (i in 0 until n) {
            sim.step(false)
            sim.clearEvents()
            if (i % 2 == 1) { sim.fill(s); pv.observe(s) }
        }
        sim.fill(s)
        pv.observe(s)
    }

    init {
        h.test("preview: a release this instant ends where the sim's real flight ends") {
            var compared = 0
            for (seed in longArrayOf(11L, 12L, 13L, 14L, 15L, 16L, 17L, 18L)) {
                val (sim, s) = fresh(seed)
                val pv = FlightPreview()
                sim.fill(s); pv.observe(s)
                run(sim, s, pv, 40)
                if (sim.state != Sim.ORBITING || !pv.ready) continue
                val predicted = pv.trace(s, 0)
                val startHost = sim.hostIdx
                sim.step(true) // release now
                sim.clearEvents()
                var guard = 0
                while (sim.state == Sim.FLYING && guard++ < 600) { sim.step(false); sim.clearEvents() }
                val actual = if (sim.state == Sim.ORBITING && sim.hostIdx > startHost) sim.hostIdx else -1
                h.eq(predicted, actual, "seed $seed: predicted catch vs real catch")
                compared++
            }
            h.check(compared >= 5, "enough seeds were comparable: $compared")
        }

        h.test("preview: tapping at the found window locks onto the planet it named") {
            var tried = 0
            var good = 0
            for (seed in longArrayOf(21L, 22L, 23L, 24L, 25L, 26L, 27L, 28L, 29L, 30L)) {
                val (sim, s) = fresh(seed)
                val pv = FlightPreview()
                sim.fill(s); pv.observe(s)
                run(sim, s, pv, 12)
                if (sim.state != Sim.ORBITING || !pv.ready) continue
                pv.startSearch(s, 1, TutorialCoach.SEARCH_HORIZON_TICKS)
                var done = false
                var spins = 0
                while (!done && spins++ < 200) done = pv.continueSearch(s, 8)
                if (pv.winFromTick < 0) continue
                tried++
                val mid = (pv.winFromTick + pv.winToTick) / 2
                val target = pv.winTarget
                while (sim.tick < mid && sim.state == Sim.ORBITING) { sim.step(false); sim.clearEvents() }
                if (sim.state != Sim.ORBITING) continue
                val host = sim.hostIdx
                sim.step(true)
                sim.clearEvents()
                var guard = 0
                while (sim.state == Sim.FLYING && guard++ < 600) { sim.step(false); sim.clearEvents() }
                if (sim.state == Sim.ORBITING && sim.hostIdx == target && target > host) good++
            }
            h.check(tried >= 6, "enough windows found: $tried")
            h.check(good >= tried - 1, "tapping mid-window caught the named planet: $good of $tried")
        }

        h.test("preview: skip search only accepts a planet two or more ahead") {
            var found = 0
            for (seed in longArrayOf(31L, 32L, 33L, 34L, 35L, 36L)) {
                val (sim, s) = fresh(seed)
                val pv = FlightPreview()
                sim.fill(s); pv.observe(s)
                run(sim, s, pv, 12)
                if (!pv.ready) continue
                pv.startSearch(s, 2, TutorialCoach.SEARCH_HORIZON_TICKS)
                var done = false
                var spins = 0
                while (!done && spins++ < 200) done = pv.continueSearch(s, 8)
                if (pv.winFromTick >= 0) {
                    found++
                    h.check(pv.winTarget >= s.hostIdx + 2, "skip target ${pv.winTarget} is at least two past host ${s.hostIdx}")
                }
            }
            h.check(found >= 1, "at least one seed offers a skip window in the horizon: $found")
        }

        h.test("preview: a lesson window is the next planet only when asked, and prefers a window a thumb can hit") {
            var checked = 0
            var wide = 0
            for (seed in longArrayOf(4242L, 4243L, 4244L, 61L, 62L, 63L, 64L, 65L)) {
                val (sim, s) = fresh(seed)
                val pv = FlightPreview()
                sim.fill(s); pv.observe(s)
                run(sim, s, pv, 12)
                if (!pv.ready) continue
                pv.startSearch(s, 1, TutorialCoach.SEARCH_HORIZON_TICKS, 1, TutorialCoach.MIN_WINDOW_TICKS)
                var done = false
                var spins = 0
                while (!done && spins++ < 300) done = pv.continueSearch(s, 8)
                if (pv.winFromTick < 0) continue
                checked++
                h.eq(pv.winTarget, s.hostIdx + 1, "seed $seed: only the next planet is accepted")
                if (pv.winToTick - pv.winFromTick + FlightPreview.STEP >= TutorialCoach.MIN_WINDOW_TICKS) wide++
            }
            h.check(checked >= 5, "windows found: $checked")
            h.check(wide >= checked - 1, "the next-planet windows are wide enough: $wide of $checked")
        }

        h.test("preview: does nothing before the orbit is measured, after a host change, or off the orbit") {
            val (sim, s) = fresh(41L)
            val pv = FlightPreview()
            sim.fill(s); pv.observe(s)
            h.check(!pv.ready, "not ready after one frame")
            h.eq(pv.trace(s, 0), -1, "no trace without a measured orbit"); h.eq(pv.count, 0, "no points")
            run(sim, s, pv, 10)
            h.check(pv.ready, "ready after a few frames")
            s.state = Sim.FLYING
            h.eq(pv.trace(s, 0), -1, "no trace while flying")
            s.state = Sim.ORBITING
            s.hostIdx += 1
            pv.observe(s)
            h.check(!pv.ready, "a new host has its own speed: not ready until measured again")
        }

        h.test("coach: a bot that taps in the window walks all four throws and completes") {
            var completed = 0
            var stagesSeen = 0
            for (seed in longArrayOf(51L, 52L, 53L, 54L, 55L, 56L)) {
                val (sim, s) = fresh(seed)
                val coach = TutorialCoach()
                var frame = 0
                var tickGuard = 0
                var lastStage = 0
                var finished = false
                while (!finished && tickGuard++ < 120_000) {
                    val tap = coach.inWindow && sim.state == Sim.ORBITING
                    sim.step(tap)
                    sim.clearEvents()
                    if (sim.state == Sim.DEAD) { sim.reset(seed + 1000L + tickGuard, Sim.MODE_FREE); coach.onNewRun() }
                    if (++frame % 2 == 0) {
                        sim.fill(s)
                        coach.update(s, tickGuard * 8L)
                        if (coach.stage > lastStage) lastStage = coach.stage
                        if (coach.complete) finished = true
                    }
                }
                if (finished) completed++
                stagesSeen = maxOf(stagesSeen, lastStage)
            }
            h.check(completed >= 4, "the bot completes the tutorial on most seeds: $completed of 6")
            h.eq(stagesSeen, TutorialCoach.DONE, "stages advance in order up to done")
        }

        h.test("coach: stages only advance on the right lock, and a restart keeps the stage") {
            val coach = TutorialCoach()
            val s = SimSnapshot()
            s.state = Sim.ORBITING
            s.hostIdx = 0; s.tick = 10
            coach.update(s, 0L)
            h.eq(coach.stage, 0, "starts at lesson 1")
            s.hostIdx = 1; s.tick = 400; s.score = 1
            coach.update(s, 100L)
            h.eq(coach.stage, 1, "one lock passes lesson 1"); h.eq(coach.toastPts, 1, "worth +1")
            s.hostIdx = 2; s.tick = 800; s.score = 2
            coach.update(s, 200L)
            h.eq(coach.stage, 2, "a second lock passes lesson 2")
            s.hostIdx = 3; s.tick = 1200; s.score = 3
            coach.update(s, 300L)
            h.eq(coach.stage, 2, "a plain lock does not pass the skip lesson")
            s.hostIdx = 5; s.tick = 1600; s.score = 6
            coach.update(s, 400L)
            h.eq(coach.stage, 3, "a two-planet jump is a skip"); h.eq(coach.toastPts, 3, "skip is worth +3")
            s.state = Sim.DEAD; s.tick = 1700
            coach.update(s, 500L)
            h.check(coach.died, "death is reported")
            s.state = Sim.ORBITING; s.hostIdx = 0; s.tick = 5; s.score = 0
            coach.update(s, 600L)
            h.check(!coach.died, "the new run clears it")
            h.eq(coach.stage, 3, "the lesson reached is kept")
            coach.jumpTo(TutorialCoach.DONE, 700L)
            h.check(coach.complete, "complete")
        }

        h.test("coach: lesson four never traps the player: a second plain lock passes it") {
            val coach = TutorialCoach()
            val s = SimSnapshot()
            s.state = Sim.ORBITING
            coach.jumpTo(3, 0L)
            s.hostIdx = 0; s.tick = 1
            coach.update(s, 0L)
            s.hostIdx = 1; s.tick += 300; s.score = 1
            coach.update(s, 100L)
            h.check(!coach.complete, "one plain lock does not pass the last lesson")
            s.hostIdx = 2; s.tick += 300; s.score = 2
            coach.update(s, 200L)
            h.check(coach.complete, "complete after ${TutorialCoach.MAX_LOCKS_SKIP_STAGE} locks")
        }

        h.test("coach: a skip passes the last lesson at once, so a walkthrough is four throws") {
            val coach = TutorialCoach()
            val s = SimSnapshot()
            s.state = Sim.ORBITING
            coach.jumpTo(3, 0L)
            s.hostIdx = 0; s.tick = 1
            coach.update(s, 0L)
            s.hostIdx = 2; s.tick += 300; s.score = 3
            coach.update(s, 100L)
            h.check(coach.complete, "one skip completes it")
        }

        h.test("coach: the orb is held at each window until the tap, then not again until the next lock") {
            var held = 0
            var bad = 0
            for (seed in longArrayOf(51L, 52L, 53L, 54L, 55L, 56L, 57L, 58L)) {
                val (sim, s) = fresh(seed)
                val coach = TutorialCoach()
                var tick = 0
                var throws = 0
                var frame = 0
                var guard = 0
                while (!coach.complete && guard++ < 60_000) {
                    if (coach.holding) {
                        // frozen: the run does not move while the player has not tapped
                        val t0 = sim.tick
                        coach.update(s.also { sim.fill(it) }, tick * 8L)
                        h.check(sim.tick == t0, "nothing steps while held")
                        held++
                        // the player taps: the orb is let go and is not held again at this window
                        coach.release()
                        h.check(!coach.holding, "release clears the hold")
                        coach.update(s.also { sim.fill(it) }, tick * 8L)
                        h.check(!coach.holding, "no second hold at the same window")
                        throws++
                        sim.step(true); sim.clearEvents(); tick++
                        continue
                    }
                    sim.step(false); sim.clearEvents(); tick++
                    if (sim.state == Sim.DEAD) { bad++; sim.reset(seed + 7000L + tick, Sim.MODE_FREE); coach.onNewRun() }
                    if (++frame % 2 == 0) { sim.fill(s); coach.update(s, tick * 8L) }
                }
                h.check(coach.complete, "seed $seed completes")
                h.check(throws <= TutorialCoach.STAGES + 2, "seed $seed took $throws throws")
            }
            h.check(held >= 20, "held at most windows: $held")
            h.check(bad <= 2, "a held walkthrough almost never dies: $bad")
        }
    }

    fun run(): Int = h.run()
}
