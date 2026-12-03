package app.arcskip.engine.loop

import app.arcskip.testkit.Harness
import app.arcskip.sim.Sim
import app.arcskip.sim.Tuning
import app.arcskip.sim.fx.fx

fun main(): Unit = kotlin.system.exitProcess(LoopTests.run())

object LoopTests {
    private val h = Harness("engine loop tests")

    private fun newRig(): Triple<Sim, TapLatch, FixedStepRunner> {
        val sim = Sim()
        sim.reset(2024L, Sim.MODE_DAILY)
        val latch = TapLatch()
        return Triple(sim, latch, FixedStepRunner(sim, latch))
    }

    /** Feed frames at a fixed display rate for [seconds]; returns total steps. */
    private fun runAt(fps: Long, seconds: Int, jitterNs: Long = 0L): Long {
        val (sim, _, runner) = newRig()
        val frameNs = 1_000_000_000L / fps
        var t = 1_000_000L
        runner.onFrame(t)
        val frames = fps * seconds
        var rng = 12345L
        for (i in 0 until frames) {
            rng = rng * 6364136223846793005L + 1442695040888963407L
            val j = if (jitterNs == 0L) 0L else ((rng ushr 33) % (2 * jitterNs + 1)) - jitterNs
            t += frameNs + j
            runner.onFrame(t)
            if (sim.state == Sim.DEAD) sim.reset(2024L, Sim.MODE_DAILY)
        }
        return runner.totalSteps
    }

    init {
        h.test("input queue: FIFO, wrap-around, overflow drops, empty polls EMPTY") {
            val q = InputQueue(8)
            h.eq(q.poll(), InputQueue.EMPTY, "empty")
            for (i in 0 until 8) h.check(q.offer(i), "offer $i")
            h.check(!q.offer(99), "full queue refuses")
            for (i in 0 until 8) h.eq(q.poll(), i, "fifo $i")
            h.eq(q.poll(), InputQueue.EMPTY, "drained")
            for (round in 0 until 50) {
                for (i in 0 until 5) q.offer(round * 10 + i)
                for (i in 0 until 5) h.eq(q.poll(), round * 10 + i, "wrap round $round item $i")
            }
            h.check(runCatching { InputQueue(6) }.isFailure, "capacity must be a power of two")
        }

        h.test("input queue: one producer thread and one consumer thread never reorder or lose values") {
            val q = InputQueue(64)
            val total = 400_000
            var bad = 0
            val producer = Thread {
                var i = 0
                while (i < total) if (q.offer(i)) i++ else Thread.onSpinWait()
            }
            producer.start()
            var expect = 0
            while (expect < total) {
                val v = q.poll()
                if (v == InputQueue.EMPTY) { Thread.onSpinWait(); continue }
                if (v != expect) bad++
                expect++
            }
            producer.join()
            h.eq(bad, 0, "out-of-order or lost values")
        }

        h.test("stepper: the runner drives any Stepper, and the Sim form still behaves as before") {
            val sim = Sim()
            sim.reset(5L, Sim.MODE_DAILY)
            val latch = TapLatch()
            var steps = 0
            val counting = object : Stepper {
                override fun stepOnce() { steps++ }
                override val finished: Boolean get() = steps >= 10
                override fun clearInput() { latch.clear() }
            }
            val r = FixedStepRunner(counting)
            var t = 1_000_000L
            r.onFrame(t)
            for (f in 0 until 100) { t += 16_666_667L; r.onFrame(t) }
            h.eq(steps, 10, "stops asking the stepper once it is finished")
            latch.press(); r.restart()
            h.check(!latch.peek(), "restart clears the stepper's input")
            val solo = FixedStepRunner(sim, latch)
            h.eq(solo.onFrame(2_000_000L), 0, "first frame only sets the clock")
        }

        h.test("pacing: 60, 72, 90, 120 and 144 Hz displays all run 120 ticks per second") {
            for (fps in longArrayOf(60, 72, 90, 120, 144)) {
                val steps = runAt(fps, 10)
                h.check(steps in 1198L..1201L, "$fps Hz: $steps ticks in 10 s")
            }
        }

        h.test("pacing: frame jitter does not change the long-run tick rate") {
            val steps = runAt(60, 20, jitterNs = 4_000_000L)
            h.check(steps in 2398L..2402L, "jittery 60 Hz: $steps ticks in 20 s")
        }

        h.test("pacing: a hitch is clamped to 100 ms and the step cap drops the backlog") {
            val (sim, _, runner) = newRig()
            var t = 1_000_000L
            runner.onFrame(t)
            t += 16_666_667L
            runner.onFrame(t)
            t += 500_000_000L // a 500 ms stall
            val steps = runner.onFrame(t)
            h.eq(steps, 6, "at most 6 ticks run after a stall")
            h.check(runner.droppedNs >= 400_000_000L, "dropped time accounted: ${runner.droppedNs}")
            t += 16_666_667L
            val next = runner.onFrame(t)
            h.check(next in 1..3, "normal pacing resumes: $next")
            h.check(runner.alpha >= 0f && runner.alpha < 1f, "alpha in [0,1)")
            h.check(sim.state != Sim.DEAD, "still alive")
        }

        h.test("pacing: a clock that steps backwards is treated as zero elapsed time") {
            val (_, _, runner) = newRig()
            runner.onFrame(10_000_000L)
            runner.onFrame(30_000_000L)
            val before = runner.totalSteps
            val steps = runner.onFrame(20_000_000L)
            h.eq(steps, 0, "no ticks on a backwards clock")
            h.eq(runner.totalSteps, before, "nothing added")
        }

        h.test("input: a tap is consumed at the next tick boundary and stamped with that tick") {
            val (sim, latch, runner) = newRig()
            var t = 1_000_000L
            runner.onFrame(t)
            for (i in 0 until 3) { t += 8_333_333L; runner.onFrame(t) }
            val tickBefore = sim.tick
            latch.press()
            h.check(latch.peek(), "latched")
            t += 8_333_333L
            runner.onFrame(t)
            h.check(!latch.peek(), "latch cleared once the sim took the tap")
            h.eq(sim.tapCount, 1, "one accepted tap")
            h.eq(sim.tapTicks[0], tickBefore, "stamped with the first tick after the press")
            h.eq(sim.state, Sim.FLYING, "released")
        }

        h.test("input: presses while one is waiting merge, and a tap in flight is swallowed without a log entry") {
            val (sim, latch, runner) = newRig()
            var t = 1_000_000L
            runner.onFrame(t)
            t += 8_333_333L; runner.onFrame(t)
            latch.press(); latch.press(); latch.press()
            t += 8_333_333L; runner.onFrame(t)
            h.eq(sim.tapCount, 1, "three presses, one release")
            latch.press()
            t += 8_333_333L; runner.onFrame(t)
            h.check(!latch.peek(), "tap during flight is consumed as a no-op")
            h.eq(sim.tapCount, 1, "and not logged")
        }

        h.test("input: a tap during hit-stop stays latched and fires on the first tick after it") {
            val (sim, latch, runner) = newRig()
            val slot = (sim.hostIdx + 2) and 7
            sim.state = Sim.FLYING
            sim.orbX = sim.pX[slot] + sim.pRg[slot] - fx(5)
            sim.orbY = sim.pY[slot]
            sim.velX = 0; sim.velY = 0
            var t = 1_000_000L
            runner.onFrame(t)
            t += 8_333_333L; runner.onFrame(t) // the skip catch happens on this tick
            h.eq(sim.hitStop, 5, "hit-stop armed")
            latch.press()
            for (i in 0 until 5) {
                t += 8_333_333L
                runner.onFrame(t)
                h.check(latch.peek(), "still latched during hit-stop tick ${i + 1}")
            }
            h.eq(sim.tapCount, 0, "nothing accepted yet")
            val tickAfter = sim.tick
            t += 8_333_333L
            runner.onFrame(t)
            h.check(!latch.peek(), "consumed after hit-stop")
            h.eq(sim.tapTicks[0], tickAfter, "stamped with the first tick after hit-stop")
        }

        h.test("restart: clears the clock and a stale tap so a new run cannot start with a ghost press") {
            val (sim, latch, runner) = newRig()
            latch.press()
            runner.restart()
            h.check(!latch.peek(), "latch cleared")
            sim.reset(5L, Sim.MODE_FREE)
            var t = 5_000_000L
            h.eq(runner.onFrame(t), 0, "first frame only sets the clock")
            t += 8_333_333L
            runner.onFrame(t)
            h.eq(sim.tapCount, 0, "no phantom release")
        }

        h.test("death: no ticks run after the run ends and the backlog is discarded") {
            val (sim, _, runner) = newRig()
            sim.state = Sim.DEAD
            runner.onFrame(1_000_000L)
            val steps = runner.onFrame(60_000_000L)
            h.eq(steps, 0, "dead sim is not stepped")
            h.eq(sim.tick, 0, "tick frozen")
        }

        h.test("budget: one tick of the sim is far under the 0.15 ms budget on this JVM (after warm-up)") {
            val sim = Sim()
            sim.reset(1L, Sim.MODE_DAILY, 40, 0)
            var n = 0
            // warm up the JIT, resetting whenever the run ends
            while (n < 300_000) { if (sim.state == Sim.DEAD) sim.reset(1L, Sim.MODE_DAILY, 40, 0); sim.step(n % 97 == 0); n++ }
            val t0 = System.nanoTime()
            var steps = 0
            while (steps < 600_000) { if (sim.state == Sim.DEAD) sim.reset(1L, Sim.MODE_DAILY, 40, 0); sim.step(steps % 97 == 0); steps++ }
            val perTickNs = (System.nanoTime() - t0) / steps
            println("       sim.step: $perTickNs ns per tick on this JVM (budget 150,000 ns on a mid-range phone)")
            h.check(perTickNs < 20_000L, "per tick $perTickNs ns")
        }
    }

    fun run(): Int = h.run()
}
