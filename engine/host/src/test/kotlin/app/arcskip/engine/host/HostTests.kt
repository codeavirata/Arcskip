package app.arcskip.engine.host

import app.arcskip.adaptive.Insets
import app.arcskip.adaptive.LayoutInput
import app.arcskip.adaptive.LayoutPlan
import app.arcskip.adaptive.LayoutPlanner
import app.arcskip.adaptive.LayoutTuning
import app.arcskip.adaptive.Mode
import app.arcskip.adaptive.ResumeGate
import app.arcskip.duel.DuelSession
import app.arcskip.engine.loop.FixedStepRunner
import app.arcskip.engine.loop.SoloSession
import app.arcskip.engine.loop.TapLatch
import app.arcskip.replay.Seeds
import app.arcskip.sim.Sim
import app.arcskip.sim.Tuning
import app.arcskip.testkit.Harness
import app.arcskip.tools.Autopilot

fun main(): Unit = kotlin.system.exitProcess(HostTests.run())

object HostTests {
    private val h = Harness("game host tests")
    private const val DT = 16_666_667L

    private val phone = LayoutPlanner.plan(LayoutInput(1080, 2400, 2.625f, Insets(0, 110, 0, 72)))
    private val phoneJitter = LayoutPlanner.plan(LayoutInput(1080, 2400, 2.625f, Insets(0, 112, 0, 72)))
    private val phoneLand = LayoutPlanner.plan(LayoutInput(2400, 1080, 2.625f))
    private val tablet = LayoutPlanner.plan(LayoutInput(2560, 1600, 2.0f))
    private val tabletSplit = LayoutPlanner.plan(LayoutInput(2560, 1600, 2.0f, wantSplitOrbit = true))
    private val tiny = LayoutPlanner.plan(LayoutInput(120, 200, 2.0f))

    private class Rec : GameHost.Events {
        var soloEnded = 0
        var duelEnded = 0
        val wants = ArrayList<Boolean>()
        override fun onSoloRunEnded(solo: SoloSession) { soloEnded++ }
        override fun onDuelRunEnded(duel: DuelSession) { duelEnded++ }
        override fun onWantSplitChanged(want: Boolean) { wants.add(want) }
    }

    private class Rig(first: LayoutPlan? = null, menu: Boolean = false, tapRestarts: Boolean = true) {
        val rec = Rec()
        private var n = 0L
        val host = GameHost({ n++ * 7919L + 0x1234_5678L }, rec, menu, tapRestarts)
        var t = 1_000_000_000L

        init { if (first != null) host.submitPlan(first) }

        fun frame(): Boolean {
            t += DT
            return host.onFrame(t, t)
        }

        fun frames(k: Int) { for (i in 0 until k) frame() }

        /** Run frames until [cond] holds or [max] frames pass; returns the number run. */
        fun until(max: Int, cond: () -> Boolean): Int {
            var i = 0
            while (i < max && !cond()) { frame(); i++ }
            return i
        }

        val sim: Sim get() = host.solo.sim
        val phase: ResumeGate.Phase get() = host.gate.phase
    }

    init {
        h.test("fixtures: the plans mean what these tests assume") {
            h.eq(phone.mode, Mode.SOLO, "phone solo")
            h.check(!phone.splitOrbitAvailable, "phone has no Split-Orbit")
            h.check(tablet.splitOrbitAvailable, "tablet has Split-Orbit")
            h.eq(tabletSplit.mode, Mode.SPLIT_ORBIT, "tablet duel plan")
            h.eq(tabletSplit.corridors.size, 2, "two corridors")
            h.check(tiny.tooSmall, "tiny window is too small")
            val tol = (LayoutTuning.SIGNIFICANT_DP * phone.density).toInt()
            h.check(phoneLand.differsSignificantly(phone, tol), "rotation is significant")
            h.check(!phoneJitter.differsSignificantly(phone, tol), "2 px of inset jitter is not")
        }

        h.test("nothing runs before the first plan; the first plan starts a run") {
            val r = Rig()
            h.check(!r.frame(), "no plan, nothing to draw")
            h.check(!r.frame(), "still none")
            h.eq(r.host.solo.seedId, "", "no run yet")
            r.host.submitPlan(phone)
            h.check(r.frame(), "a plan arrives")
            h.check(r.host.solo.seedId.isNotEmpty(), "run started")
            h.eq(r.phase, ResumeGate.Phase.RUNNING, "straight into play")
            r.frames(120)
            h.near(r.sim.tick.toLong(), 120L * Tuning.HZ / 60, 4L, "the sim ticks at Tuning.HZ regardless of the display")
        }

        h.test("the host does not perturb the sim: a bot run through the host equals the same taps on a bare Sim") {
            val r = Rig(phone)
            r.frame()
            val bot = Autopilot(preferSkip = true, waitForSweet = true)
            val tapFrames = ArrayList<Int>()
            val times = ArrayList<Long>()
            var f = 0
            while (r.host.session.inProgress && f < 6000) {
                if (bot.decide(r.sim)) { r.host.tap(0); tapFrames.add(f) }
                r.frame()
                times.add(r.t)
                f++
            }
            h.check(f > 600, "the run lasted long enough to mean something ($f frames)")
            // Replay the same frame times and taps on a bare Sim + runner. The host's first frame (before the loop) set the
            // runner's clock, so the reference sets its clock one frame before times[0], then follows the loop frame by frame.
            val sim2 = Sim()
            val latch2 = TapLatch()
            val runner2 = FixedStepRunner(sim2, latch2)
            sim2.reset(Seeds.free(r.host.solo.seedId)!!, Sim.MODE_FREE)
            runner2.onFrame(times[0] - DT)
            var ti = 0
            for (k in 0 until f) {
                if (ti < tapFrames.size && tapFrames[ti] == k) { latch2.press(); ti++ }
                runner2.onFrame(times[k])
                sim2.clearEvents()
            }
            h.eq(sim2.tick, r.sim.tick, "same tick")
            h.eq(sim2.score, r.sim.score, "same score")
            h.eq(sim2.tapCount, r.sim.tapCount, "same accepted taps")
            h.eq(sim2.stateHash(), r.sim.stateHash(), "same state hash")
        }

        h.test("a tap while running reaches the sim; the sim sees exactly one") {
            val r = Rig(phone)
            r.frames(3)
            r.host.tap(0)
            r.frames(3)
            h.eq(r.sim.tapCount, 1, "accepted taps")
        }

        h.test("fold or rotation mid-flight: sim stops, 3 second countdown, resumes without a catch-up burst") {
            val r = Rig(phone)
            r.frames(120)
            r.host.submitPlan(phoneLand)
            r.frame()
            h.eq(r.phase, ResumeGate.Phase.COUNTDOWN, "countdown begins on the first frame with the new plan")
            h.eq(r.host.gate.secondsLeft, 3, "from 3")
            h.check(r.host.plan === phoneLand, "the new plan is in force while the countdown runs")
            val frozen = r.sim.tick
            r.frames(170)
            h.eq(r.phase, ResumeGate.Phase.COUNTDOWN, "2.8 s in, still counting")
            h.eq(r.sim.tick, frozen, "tick count did not move: the replay is untouched")
            // watch every frame from here to a few frames past the end of the countdown: none may tick more than the normal rate
            var prev = r.sim.tick
            var worst = 0
            var guard = 0
            while (r.phase != ResumeGate.Phase.RUNNING && guard++ < 400) {
                r.frame()
                worst = maxOf(worst, r.sim.tick - prev)
                prev = r.sim.tick
            }
            h.eq(r.phase, ResumeGate.Phase.RUNNING, "running again")
            for (i in 0 until 5) {
                r.frame()
                worst = maxOf(worst, r.sim.tick - prev)
                prev = r.sim.tick
            }
            h.check(worst <= Tuning.HZ / 60 + 1, "worst single-frame tick burst around the resume was $worst")
            val at = r.sim.tick
            r.frames(60)
            val d = r.sim.tick - at
            val expect = 60 * Tuning.HZ / 60
            h.check(d in expect - 4..expect + 4, "60 frames after resume advanced $d ticks, expected about $expect (no catch-up)")
        }

        h.test("a tiny layout change (bar jitter) does not pause") {
            val r = Rig(phone)
            r.frames(60)
            r.host.submitPlan(phoneJitter)
            r.frames(5)
            h.eq(r.phase, ResumeGate.Phase.RUNNING, "still running")
        }

        h.test("a layout change after death does not start a countdown, and the run ends exactly once") {
            val r = Rig(phone)
            val n = r.until(6000) { !r.host.session.inProgress }
            h.check(n < 6000, "an untouched orb dies by itself")
            h.eq(r.rec.soloEnded, 1, "ended once")
            r.host.submitPlan(phoneLand)
            r.frames(10)
            h.eq(r.phase, ResumeGate.Phase.RUNNING, "nothing to resume")
            r.frames(100)
            h.eq(r.rec.soloEnded, 1, "still once")
        }

        h.test("leaving the app: paused at once, countdown on return; a lost surface counts as leaving") {
            val r = Rig(phone)
            r.frames(60)
            r.host.hostActive = false
            r.frame()
            h.eq(r.phase, ResumeGate.Phase.PAUSED_HOST, "paused")
            val t0 = r.sim.tick
            r.frames(300)
            h.eq(r.sim.tick, t0, "frozen for five seconds")
            r.host.hostActive = true
            r.frame()
            h.eq(r.phase, ResumeGate.Phase.COUNTDOWN, "countdown on return")
            r.until(240) { r.phase == ResumeGate.Phase.RUNNING }
            h.eq(r.phase, ResumeGate.Phase.RUNNING, "back in play")
            // surface lost: the game thread stops, the UI thread tells the host, a new thread starts
            r.frames(30)
            r.host.onSurfaceLost()
            h.eq(r.phase, ResumeGate.Phase.PAUSED_HOST, "surface lost")
            r.host.onThreadStart()
            r.frame()
            h.eq(r.phase, ResumeGate.Phase.COUNTDOWN, "counts down when the surface returns")
        }

        h.test("user pause: any tap resumes into a countdown; taps during a countdown do nothing") {
            val r = Rig(phone)
            r.frames(60)
            r.host.pause()
            r.frame()
            h.eq(r.phase, ResumeGate.Phase.PAUSED_USER, "paused")
            val t0 = r.sim.tick
            r.frames(30)
            h.eq(r.sim.tick, t0, "frozen")
            r.host.tap(0)
            r.frame()
            h.eq(r.phase, ResumeGate.Phase.COUNTDOWN, "the tap that resumes only starts the countdown")
            val taps = r.sim.tapCount
            r.host.tap(0)
            r.frames(5)
            h.eq(r.sim.tapCount, taps, "a tap during the countdown is ignored")
            h.check(!r.host.solo.latch.peek(), "and does not wait in the latch to fire on resume")
            r.host.pause()
            r.frame()
            h.eq(r.phase, ResumeGate.Phase.PAUSED_USER, "pausing during a countdown pauses")
            r.host.pause()
            r.frame()
            h.eq(r.phase, ResumeGate.Phase.COUNTDOWN, "the button resumes too")
        }

        h.test("Back pauses a live run, and is left to the system when there is nothing to pause") {
            val r = Rig(phone)
            h.check(!r.host.handleBack(), "before the first frame there is nothing to pause")
            r.frames(30)
            h.check(r.host.handleBack(), "live run: Back is consumed")
            r.frame()
            h.eq(r.phase, ResumeGate.Phase.PAUSED_USER, "paused by Back")
            h.check(!r.host.handleBack(), "already paused: Back leaves the app")
            val d = Rig(phone)
            d.until(6000) { !d.host.session.inProgress }
            d.frame()
            h.check(!d.host.handleBack(), "after death Back leaves the app")
        }

        h.test("death is skippable after 120 ms, not before; the next run is a fresh seed") {
            val r = Rig(phone)
            r.until(6000) { !r.host.session.inProgress }
            val seed1 = r.host.solo.seedId
            r.host.tap(0)
            r.frame() // ~17 ms after death
            h.check(!r.host.session.inProgress, "a tap right after death is ignored")
            r.frames(9) // > 150 ms
            r.host.tap(0)
            r.frame()
            h.check(r.host.session.inProgress, "a later tap starts the next run")
            h.check(r.host.solo.seedId != seed1, "new seed")
            h.check(r.sim.tick < 5, "fresh sim")
            h.eq(r.phase, ResumeGate.Phase.RUNNING, "no countdown for a restart")
        }

        h.test("menu: nothing runs until Play; Play starts a fresh run; Menu stops it and Back leaves the app") {
            val r = Rig(phone, menu = true)
            r.frames(120)
            h.check(r.host.inMenu, "starts in the menu")
            h.eq(r.sim.tick, 0, "the sim does not tick in the menu")
            h.eq(r.rec.soloEnded, 0, "no run ended")
            r.host.tap(0)
            r.host.pause()
            r.frames(5)
            h.eq(r.sim.tapCount, 0, "taps are ignored in the menu")
            h.eq(r.phase, ResumeGate.Phase.RUNNING, "pause does nothing in the menu")
            r.host.start()
            r.frames(30)
            h.check(!r.host.inMenu, "left the menu")
            h.check(r.sim.tick > 0 && r.host.session.inProgress, "a run is live")
            h.check(r.host.handleBack(), "Back pauses a live run")
            r.frames(3)
            h.eq(r.phase, ResumeGate.Phase.PAUSED_USER, "paused")
            r.host.toMenu()
            r.frames(3)
            h.check(r.host.inMenu, "back on the menu")
            val tick = r.sim.tick
            r.frames(60)
            h.eq(r.sim.tick, tick, "frozen")
            h.check(!r.host.handleBack(), "Back on the menu leaves the app")
            h.eq(r.rec.soloEnded, 0, "an abandoned run is not recorded")
            r.host.start()
            r.frames(5)
            h.check(r.host.session.inProgress && r.sim.tick in 1..20, "Play again gives a fresh run")
            h.eq(r.phase, ResumeGate.Phase.RUNNING, "and no countdown")
        }

        h.test("menu: Start while a run is live restarts it with a new seed (the pause screen's Restart)") {
            val r = Rig(phone, menu = true)
            r.host.start()
            r.frames(40)
            val seed = r.host.solo.seedId
            r.host.start()
            r.frames(2)
            h.check(r.host.solo.seedId != seed, "new seed")
            h.check(r.sim.tick < 5, "fresh sim")
        }

        h.test("menu: a duel is chosen from the menu, and Menu returns to solo") {
            val r = Rig(tablet, menu = true)
            r.frames(10)
            r.host.toggleMode()
            r.frame()
            h.eq(r.rec.wants.toList(), listOf(true), "wish announced")
            r.host.submitPlan(tabletSplit)
            r.frame()
            h.check(r.host.session === r.host.duel, "duel session is selected")
            h.check(r.host.inMenu, "but still on the menu")
            h.eq(r.host.duel.match.a.tick, 0, "and nothing ticks")
            r.host.start()
            r.frames(20)
            h.check(!r.host.inMenu && r.host.duel.inProgress && r.host.duel.match.a.tick > 0, "the duel is live")
            r.host.toMenu()
            r.frame()
            h.eq(r.rec.wants.toList(), listOf(true, false), "the wish is dropped")
            r.host.submitPlan(tablet)
            r.frame()
            h.check(r.host.session === r.host.solo && r.host.inMenu, "solo again, still on the menu")
        }

        h.test("a screen with its own Retry button: tapping after death does not restart") {
            val r = Rig(phone, tapRestarts = false)
            r.until(6000) { !r.host.session.inProgress }
            h.check(!r.host.session.inProgress, "the run ended on its own")
            r.frames(20)
            r.host.tap(0)
            r.frames(3)
            h.check(!r.host.session.inProgress, "a tap does not restart")
            r.host.start()
            r.frames(2)
            h.check(r.host.session.inProgress, "the Retry button does")
        }

        h.test("a window that is too small does not run the sim and ignores taps") {
            val r = Rig(tiny)
            r.frames(10)
            h.eq(r.sim.tick, 0, "no ticks")
            r.host.tap(0)
            r.frames(5)
            h.eq(r.sim.tapCount, 0, "no taps")
            r.host.submitPlan(phone)
            r.frames(200)
            h.check(r.sim.tick > 0, "runs once the window is usable (after the countdown)")
        }

        h.test("Split-Orbit: toggle, switch to a duel on the same seed, and fall back when the window can't host it") {
            val r = Rig(tablet)
            r.frames(30)
            r.host.toggleMode()
            r.frame()
            h.eq(r.rec.wants.toList(), listOf(true), "wish announced")
            val soloSeed = r.host.solo.seedId
            r.host.submitPlan(tabletSplit)
            r.frame()
            h.check(r.host.session === r.host.duel, "duel session")
            h.eq(r.host.session.playerCount, 2, "two players")
            r.frames(120)
            val a = r.host.duel.match.a
            val b = r.host.duel.match.b
            h.eq(a.stateHash(), b.stateHash(), "same seed, no taps: the two sides are identical")
            h.check(r.host.duel.seedId != soloSeed, "a fresh run")
            h.eq(r.phase, ResumeGate.Phase.RUNNING, "a mode switch starts play at once")
            // fold to a phone-sized window: Split-Orbit is gone, the wish is dropped, play is solo again
            r.host.submitPlan(phone)
            r.frame()
            h.check(r.host.session === r.host.solo, "back to solo")
            h.eq(r.rec.wants.toList(), listOf(true, false), "wish withdrawn")
            // and the toggle on a window that cannot host a duel does nothing
            r.host.toggleMode()
            r.frames(3)
            h.eq(r.rec.wants.size, 2, "refused")
        }

        h.test("Split-Orbit: P1 and P2 taps reach their own sim; a finished duel reports once and restarts on a late tap") {
            val r = Rig(tabletSplit)
            r.frames(3)
            r.host.tap(1)
            r.frames(3)
            val m = r.host.duel.match
            h.eq(m.a.tapCount, 0, "P1 untouched by a P2 tap")
            h.eq(m.b.tapCount, 1, "P2 tapped")
            r.host.tap(0)
            r.frames(3)
            h.eq(m.a.tapCount, 1, "P1 tapped")
            h.eq(m.b.tapCount, 1, "P2 unchanged")
            val n = r.until(8000) { !r.host.session.inProgress }
            h.check(n < 8000, "both sides die")
            h.eq(r.rec.duelEnded, 1, "reported once")
            h.eq(r.rec.soloEnded, 0, "a duel never produces a solo replay")
            r.frames(60)
            h.eq(r.rec.duelEnded, 1, "still once")
            h.check(r.host.outcomeCode() in 1..3, "an outcome is available for the banner")
            r.host.tap(1)
            r.frame()
            h.check(r.host.session.inProgress, "rematch on a late tap")
            h.eq(r.host.outcomeCode(), 0, "banner cleared")
        }

        h.test("revive offer: the run is held open at death, continues after a revive, and is recorded once when it ends for good") {
            val r = Rig(phone)
            r.host.reviveOffer = { it.sim.reviveCount == 0 }
            val n = r.until(40000) { !r.host.session.inProgress }
            h.check(n < 40000, "the run ends")
            h.check(r.host.reviveHeld, "held open for the offer")
            r.frames(30)
            h.eq(r.rec.soloEnded, 0, "not recorded while the offer is open")
            r.host.revive()
            r.frame()
            h.check(r.host.session.inProgress && !r.host.reviveHeld, "the orb is back and the offer is settled")
            h.eq(r.host.solo.sim.reviveCount, 1, "one revive on the sim")
            val m = r.until(40000) { !r.host.session.inProgress }
            h.check(m < 40000, "the revived run ends again")
            r.frames(5)
            h.check(!r.host.reviveHeld, "a second offer is not made")
            h.eq(r.rec.soloEnded, 1, "recorded once")
        }

        h.test("daily: a queued Daily Seed runs once in Daily mode with that exact seed, and the next run is Free again") {
            val a = Rig(phone, menu = true)
            a.frame()
            a.host.startDaily(GameHost.DailyPick("D20261203", 987654321L))
            a.frame()
            h.eq(a.host.solo.sim.mode, Sim.MODE_DAILY, "daily mode")
            h.eq(a.host.solo.seedId, "D20261203", "seed id")
            h.check(a.host.runIsDaily, "flag")
            a.host.start()
            a.frame()
            h.eq(a.host.solo.sim.mode, Sim.MODE_FREE, "the next run is Free")
            h.check(!a.host.runIsDaily, "flag cleared")
        }

        h.test("revive offer: declining records the run, and a held run is also recorded when the player leaves or restarts") {
            val a = Rig(phone, menu = false)
            a.host.reviveOffer = { true }
            a.until(40000) { !a.host.session.inProgress }
            h.check(a.host.reviveHeld, "held")
            a.host.declineRevive()
            a.frame()
            h.check(!a.host.reviveHeld, "settled")
            h.eq(a.rec.soloEnded, 1, "recorded on decline")
            a.host.revive()
            a.frame()
            h.check(!a.host.session.inProgress, "a late revive does nothing")

            val b = Rig(phone)
            b.host.reviveOffer = { true }
            b.until(40000) { !b.host.session.inProgress }
            b.host.toMenu()
            b.frame()
            h.eq(b.rec.soloEnded, 1, "leaving to the menu records the run")
            h.check(!b.host.reviveHeld, "and clears the hold")

            val c = Rig(phone)
            c.host.reviveOffer = { true }
            c.until(40000) { !c.host.session.inProgress }
            c.host.start()
            c.frame()
            h.eq(c.rec.soloEnded, 1, "restarting records the run")
            h.check(c.host.session.inProgress, "and a new run is live")
        }

        h.test("zero allocation: the whole game-thread frame (commands, gate, ticks, snapshots) allocates nothing") {
            val mx = java.lang.management.ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
            val id = Thread.currentThread().threadId()
            val r = Rig(phone)
            val bot = Autopilot(preferSkip = true, waitForSweet = true)
            r.frames(30)
            val probe = -mx.getThreadAllocatedBytes(id) + mx.getThreadAllocatedBytes(id)

            /** Plays [frames] bot frames; returns bytes allocated by `host.onFrame` outside run starts and run ends. */
            fun play(frames: Int, measure: Boolean): Long {
                var leaked = 0L
                var measured = 0
                while (measured < frames) {
                    if (!r.host.session.inProgress) {
                        r.frames(10) // let the 120 ms rule pass, then restart with a tap; a run start builds a seed id and is excluded
                        r.host.tap(0)
                        r.frame()
                        continue
                    }
                    if (bot.decide(r.sim)) r.host.tap(0)
                    val a0 = mx.getThreadAllocatedBytes(id)
                    r.frame()
                    val a1 = mx.getThreadAllocatedBytes(id)
                    if (r.host.session.inProgress) { // the frame a run ends in calls the Events hook; not steady state
                        if (measure) leaked += a1 - a0 - probe
                        measured++
                    }
                }
                return leaked
            }
            // The first execution of a rare path (a new tier, a comet, an enum `when`) loads a class once; warm those up
            // the way the sim's own allocation test does, then measure steady state.
            play(150_000, measure = false)
            val a = play(50_000, measure = true)
            val b = play(50_000, measure = true)
            println("       allocated $a and $b bytes over two 50,000-frame passes (probe $probe)")
            h.eq(a, 0L, "bytes allocated, first pass")
            h.eq(b, 0L, "bytes allocated, second pass")
        }
    }

    fun run(): Int = h.run()
}
