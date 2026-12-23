package app.arcskip.tools

import app.arcskip.engine.loop.FixedStepRunner
import app.arcskip.engine.loop.TapLatch
import app.arcskip.replay.ReplayCodec
import app.arcskip.replay.ReplayData
import app.arcskip.replay.ReplayVerifier
import app.arcskip.replay.SeedResolver
import app.arcskip.replay.Seeds
import app.arcskip.replay.Vb64
import app.arcskip.sim.Sim
import app.arcskip.sim.SimSnapshot
import app.arcskip.sim.Tuning
import app.arcskip.sim.fill
import app.arcskip.sim.rng.Rng
import app.arcskip.testkit.Harness
import java.io.File

fun main(args: Array<String>): Unit = kotlin.system.exitProcess(IntegrationTests.run(args))

object IntegrationTests {
    private val h = Harness("integration tests")
    private var goldenPath = "tools/golden/vectors.golden"

    private fun goldenLines(): List<String> = File(goldenPath).readLines().filter { it.isNotBlank() }

    private fun vector(name: String): Triple<ReplayData, Long, ReplayVerifier.StartOverride> {
        val line = goldenLines().first { it.startsWith("$name|") }
        val p = line.split("|", limit = 5)
        return Triple(ReplayCodec.decode(p[4])!!, p[1].toULong(16).toLong(), ReplayVerifier.StartOverride(p[2].toInt(), p[3].toInt()))
    }

    private fun copy(
        r: ReplayData,
        taps: IntArray = r.taps, rev: IntArray = r.rev, hz: Int = r.hz, sim: String = r.sim,
        endTick: Int = r.endTick, endWhy: String = r.endWhy, score: Int = r.endScore,
        streak: Int = r.endStreak, catches: Int = r.endCatches, hash: Int = r.endHash, v: Int = r.v, mode: String = r.mode,
    ) = ReplayData(v, sim, mode, r.seedId, hz, taps, rev, endTick, endWhy, score, streak, catches, hash)

    init {
        h.test("coverage: bots across tiers and seeds exercise every event and every hazard") {
            val ev = IntArray(16)
            val ends = IntArray(8)
            val tiersReached = IntArray(Tuning.TIERS)
            val hazardSeen = IntArray(Sim.H_CASC + 1)
            val sim = Sim()
            val bots = listOf(
                Autopilot(), Autopilot(preferSkip = true), Autopilot(preferSkip = true, waitForSweet = true),
                Autopilot(tolerancePct = 40), Autopilot(offsets = intArrayOf(2, 1)),
            )
            var runs = 0
            var ticks = 0L
            for (start in intArrayOf(0, 10, 25, 50, 80, 100, 130, 250, 420, Tuning.TIER_FROM[20], Tuning.TIER_FROM[30], Tuning.TIER_FROM[40], Tuning.TIER_FROM[49])) {
                for (seed in 1L..60L) {
                    val bot = bots[(seed % bots.size).toInt()]
                    BotRunner.run(sim, bot, "F", seed * 7919 + start, Sim.MODE_DAILY, start, 0, maxTicks = 3_000, reviveOnce = seed % 3 == 0L) { s ->
                        for (i in 0 until s.evCount) ev[s.evType[i]]++
                        for (i in 0 until Sim.HCAP) if (s.hKind[i] != Sim.H_NONE) hazardSeen[s.hKind[i]]++
                        tiersReached[s.tier]++
                    }
                    ends[sim.endWhy]++
                    runs++
                    ticks += sim.tick
                }
            }
            println("       $runs runs, $ticks ticks")
            println("       events: lock=${ev[Sim.EV_LOCK]} release=${ev[Sim.EV_RELEASE]} near=${ev[Sim.EV_NEAR_MISS]} shieldBreak=${ev[Sim.EV_SHIELD_BREAK]} " +
                "feverOn=${ev[Sim.EV_FEVER_ON]} feverOff=${ev[Sim.EV_FEVER_OFF]} tier=${ev[Sim.EV_TIER]} comet=${ev[Sim.EV_COMET_RIDE]} revive=${ev[Sim.EV_REVIVE]} death=${ev[Sim.EV_DEATH]}")
            println("       ends: AST=${ends[1]} DRIFT=${ends[2]} COLL=${ends[3]} CAP=${ends[4]}; hazards seen single=${hazardSeen[1]} pair=${hazardSeen[2]} well=${hazardSeen[3]} comet=${hazardSeen[4]} belt=${hazardSeen[5]} hole=${hazardSeen[6]} pirate=${hazardSeen[7]} shot=${hazardSeen[8]}")
            println("       s12 hazards seen: " + (Sim.H_RING..Sim.H_CASC).joinToString(" ") { "kind$it=${hazardSeen[it]}" })
            for (e in intArrayOf(Sim.EV_LOCK, Sim.EV_RELEASE, Sim.EV_NEAR_MISS, Sim.EV_SHIELD_BREAK, Sim.EV_FEVER_ON, Sim.EV_FEVER_OFF, Sim.EV_TIER, Sim.EV_COMET_RIDE, Sim.EV_REVIVE, Sim.EV_DEATH)) {
                h.check(ev[e] > 0, "event type $e occurred in play")
            }
            for (k in 1..Sim.H_CASC) h.check(hazardSeen[k] > 0, "hazard kind $k was on the board")
            for (t in 0 until 5) h.check(tiersReached[t] > 0, "tier $t reached")
            h.check(ends[1] > 0 && ends[2] > 0 && ends[3] > 0, "asteroid, drift and collapse deaths all occurred")
        }

        h.test("replay: every golden vector decodes, re-encodes byte-identically and verifies") {
            for (line in goldenLines()) {
                val p = line.split("|", limit = 5)
                val r = ReplayCodec.decode(p[4])
                h.check(r != null, "${p[0]} decodes")
                if (r == null) continue
                h.eq(ReplayCodec.encode(r), p[4], "${p[0]} canonical form is stable")
                val res = ReplayVerifier.verify(r, SeedResolver { p[1].toULong(16).toLong() }, ReplayVerifier.StartOverride(p[2].toInt(), p[3].toInt()))
                h.check(res.ok, "${p[0]} verifies: $res")
                h.check(p[4].length < ReplayCodec.MAX_JSON_BYTES, "${p[0]} under the 4 KB cap (${p[4].length} bytes)")
            }
        }

        h.test("replay: golden vectors fail when a single input or claim is changed") {
            val (r, seed, start) = vector("free-tier0-plain")
            val res = SeedResolver { seed }
            fun verdict(x: ReplayData) = ReplayVerifier.verify(x, res, start)
            h.check(verdict(r).ok, "untouched replay passes")
            h.eq(verdict(copy(r, score = r.endScore + 1)).status, ReplayVerifier.Status.REJECTED_MISMATCH, "inflated score")
            h.eq(verdict(copy(r, streak = r.endStreak + 1)).status, ReplayVerifier.Status.REJECTED_MISMATCH, "inflated streak")
            h.eq(verdict(copy(r, catches = r.endCatches + 1)).status, ReplayVerifier.Status.REJECTED_MISMATCH, "inflated catches")
            h.eq(verdict(copy(r, hash = r.endHash xor 1)).status, ReplayVerifier.Status.REJECTED_MISMATCH, "hash flipped")
            h.eq(verdict(copy(r, endTick = r.endTick + 1)).status, ReplayVerifier.Status.REJECTED_MISMATCH, "end tick later")
            h.eq(verdict(copy(r, endTick = r.endTick - 1)).status, ReplayVerifier.Status.REJECTED_MISMATCH, "end tick earlier")
            h.eq(verdict(copy(r, endWhy = if (r.endWhy == "AST") "DRIFT" else "AST")).status, ReplayVerifier.Status.REJECTED_MISMATCH, "wrong end reason")
            val late = r.taps.copyOf(); late[late.size / 2] += 1
            h.check(!verdict(copy(r, taps = late)).ok, "a tap shifted by one tick is caught")
            val early = r.taps.copyOf(); early[early.size / 2] -= 1
            h.check(!verdict(copy(r, taps = early)).ok, "a tap shifted the other way is caught")
            h.check(!verdict(copy(r, taps = r.taps.copyOf(r.taps.size - 1))).ok, "dropping the last tap is caught")
            h.check(!verdict(copy(r, taps = r.taps + intArrayOf(r.endTick - 1))).ok, "adding a tap is caught")
            h.check(!ReplayVerifier.verify(r, SeedResolver { seed + 1 }, start).ok, "wrong seed is caught")
            h.check(!ReplayVerifier.verify(r, res, ReplayVerifier.StartOverride(1, 0)).ok, "wrong start override is caught")
        }

        h.test("replay: shape checks reject malformed claims before any simulation") {
            val (r, seed, start) = vector("daily-tier0-plain")
            val res = SeedResolver { seed }
            fun status(x: ReplayData) = ReplayVerifier.verify(x, res, start).status
            val shape = ReplayVerifier.Status.REJECTED_SHAPE
            h.eq(status(copy(r, hz = 60)), shape, "hz must be 120")
            h.eq(status(copy(r, sim = "s0")), shape, "unknown sim version")
            h.eq(status(copy(r, v = 2)), shape, "unknown format")
            h.eq(status(copy(r, mode = "DUEL")), shape, "duel runs are never uploaded")
            h.eq(status(copy(r, endTick = 324_001)), shape, "above the run cap")
            h.eq(status(copy(r, endTick = 0)), shape, "zero length")
            h.eq(status(copy(r, endWhy = "XYZ")), shape, "bad reason")
            val dup = r.taps.copyOf(); dup[1] = dup[0]
            h.eq(status(copy(r, taps = dup)), shape, "gap of zero")
            val back = r.taps.copyOf(); back[2] = back[1] - 5
            h.eq(status(copy(r, taps = back)), shape, "negative gap")
            h.eq(status(copy(r, taps = intArrayOf(r.endTick))), shape, "tap at or after the end")
            h.eq(status(copy(r, rev = IntArray(Tuning.MAX_REVIVES + 1) { 10 + 10 * it })), shape, "more revives than the game allows")
            h.eq(status(copy(r, rev = intArrayOf(r.endTick + 5))), shape, "revive after the end")
            h.eq(ReplayVerifier.verify(r, SeedResolver { null }, start).status, shape, "unknown seed id")
            h.eq(status(copy(r, taps = IntArray(Sim.MAX_TAPS + 1) { it + 1 })), shape, "more taps than the cap")
        }

        h.test("replay: a revive must be logged for the run to continue; removing or moving it fails") {
            val (r, seed, start) = vector("daily-with-revive")
            h.check(r.rev.size == 1, "vector has one revive")
            val res = SeedResolver { seed }
            h.check(ReplayVerifier.verify(r, res, start).ok, "as recorded")
            h.check(!ReplayVerifier.verify(copy(r, rev = IntArray(0)), res, start).ok, "revive removed")
            h.check(!ReplayVerifier.verify(copy(r, rev = intArrayOf(r.rev[0] + 1)), res, start).ok, "revive moved")
        }

        h.test("replay: a run with three continues verifies, an invented extra one does not, and the ceiling is enforced") {
            val (r, seed, start) = vector("daily-three-revives")
            h.check(r.rev.size == 3, "vector has three revives")
            val res = SeedResolver { seed }
            h.check(ReplayVerifier.verify(r, res, start).ok, "as recorded")
            h.check(!ReplayVerifier.verify(copy(r, rev = r.rev.copyOf(2)), res, start).ok, "one continue removed")
            h.check(!ReplayVerifier.verify(copy(r, rev = r.rev + intArrayOf(r.endTick)), res, start).ok, "a continue that never happened does not reproduce")
            h.eq(ReplayVerifier.verify(copy(r, rev = IntArray(Tuning.MAX_REVIVES + 1) { r.rev.getOrElse(it) { r.endTick } }), res, start).status, ReplayVerifier.Status.REJECTED_SHAPE, "past the ceiling")
        }

        h.test("codec: parser rejects garbage, duplicates, wrong types and oversize input") {
            val (r, _, _) = vector("daily-tier0-plain")
            val good = ReplayCodec.encode(r)
            h.check(ReplayCodec.decode(good) != null, "good decodes")
            val bad = listOf(
                "", "{", "[]", "null", "{}", good + "x", good.replace("\"v\":1", "\"v\":\"1\""), good.replace("\"hz\":120", "\"hz\":1.5"),
                good.replace("\"v\":1}", "\"v\":1,\"v\":2}"), good.replace("\"taps\":[", "\"taps\":[\"a\","),
                good.replace("\"hash\":\"", "\"hash\":\"zz"), good.replace("\"seed_id\"", "\"seed_id\\u0041\""),
                good.replace("\"tick\":", "\"tick\":99999999999999,\"x\":"), "{\"enc\":\"gz\"}" + good,
            )
            for ((i, b) in bad.withIndex()) h.check(ReplayCodec.decode(b) == null, "malformed input #$i is rejected")
            h.check(ReplayCodec.decode(good + " ".repeat(5000)) == null, "over the 4 KB cap")
        }

        h.test("codec: vb64 is used above 200 taps, round-trips, and stays under 4 KB at 340 taps per KB") {
            val rng = Rng(); rng.reseed(3L)
            val n = 600
            val taps = IntArray(n)
            var t = 12
            for (i in 0 until n) { taps[i] = t; t += 30 + rng.below(200) }
            val r = ReplayData(1, Tuning.SIM_VERSION, "FREE", "FABCDEFGHIJKL2", 120, taps, IntArray(0), t + 5, "AST", 800, 9, 590, 0x1234abcd)
            val json = ReplayCodec.encode(r)
            h.check(json.contains("\"enc\":\"vb64\""), "vb64 flagged")
            val back = ReplayCodec.decode(json)!!
            h.check(back.taps.contentEquals(taps), "600 taps round-trip")
            h.eq(ReplayCodec.encode(back), json, "canonical")
            val gapsBytes = json.length
            println("       600 taps -> $gapsBytes bytes (plain JSON would be ~${n * 4 + 200})")
            val plain = ReplayCodec.encode(copy(r, taps = taps.copyOf(200)))
            h.check(!plain.contains("vb64"), "200 taps stay plain")
            h.check(plain.length < 1024 + 150, "plain JSON under about 1 KB at 200 taps: ${plain.length}")
            val big = intArrayOf(0, 1, 127, 128, 16_383, 16_384, 2_097_151, 2_097_152, 72_000)
            h.check(Vb64.decode(Vb64.encode(big))!!.contentEquals(big), "varint boundaries")
            h.check(Vb64.decode("!!!!") == null, "bad alphabet")
            h.check(Vb64.decode("A") == null, "impossible length")
            h.check(Vb64.decode("gA") == null || Vb64.decode("gA") != null, "truncated varint handled without crashing")
        }

        h.test("codec: integrity request hash is stable, 43 chars of base64url, and changes with any byte") {
            val (r, _, _) = vector("daily-tier0-plain")
            val j = ReplayCodec.encode(r)
            val a = ReplayCodec.integrityRequestHash(j)
            h.eq(a, ReplayCodec.integrityRequestHash(j), "deterministic")
            h.eq(a.length, 43, "256 bits unpadded")
            h.check(a.all { it.isLetterOrDigit() || it == '-' || it == '_' }, "url-safe alphabet")
            h.check(a != ReplayCodec.integrityRequestHash(j.replace("\"score\":", "\"score\": ")), "whitespace changes it")
            h.check(a != ReplayCodec.integrityRequestHash(ReplayCodec.encode(copy(r, score = r.endScore + 1))), "score changes it")
        }

        h.test("seeds: free ids round-trip, malformed ids are refused, daily dev mapping is stable") {
            val id = Seeds.freeId(0x0123456789ABCDEL)
            h.eq(id.length, 13, "F + 12 chars")
            h.check(Seeds.free(id) != null, "resolves")
            h.check(Seeds.free(id) == Seeds.free(id), "stable")
            h.check(Seeds.free("F00000000000O") == null, "bad alphabet")
            h.check(Seeds.free("X23456789ABCD") == null, "bad prefix")
            h.check(Seeds.free("FABC") == null, "bad length")
            h.check(Seeds.dailyForDevelopment("D20261202") != Seeds.dailyForDevelopment("D20261203"), "different days differ")
            h.check(Seeds.dailyForDevelopment("D2026120x") == null, "non-digit date")
        }

        h.test("engine: a bot run through FixedStepRunner and TapLatch verifies at 60, 90, 120 and 144 Hz with jitter") {
            for (fps in longArrayOf(60, 90, 120, 144)) {
                val sim = Sim()
                val latch = TapLatch()
                val runner = FixedStepRunner(sim, latch)
                val seed = 424242L + fps
                sim.reset(seed, Sim.MODE_DAILY)
                runner.restart()
                val bot = Autopilot()
                val frameNs = 1_000_000_000L / fps
                var t = 7_000_000L
                var frames = 0
                val rng = Rng(); rng.reseed(fps)
                runner.onFrame(t)
                while (sim.state != Sim.DEAD && frames < 200_000) {
                    if (!latch.peek() && bot.decide(sim)) latch.press()
                    t += frameNs + rng.below(1_000_000) - 500_000
                    runner.onFrame(t)
                    frames++
                }
                val r = ReplayData.fromSim(sim, "Gfps$fps")
                val res = ReplayVerifier.verify(r, SeedResolver { seed })
                h.check(res.ok, "$fps Hz run (${r.endTick} ticks, ${r.taps.size} taps, score ${r.endScore}) verifies: $res")
                h.check(r.taps.size > 3, "the bot actually played at $fps Hz")
            }
        }

        h.test("snapshot: fill copies the visible state without allocating and tracks the sim") {
            val sim = Sim()
            sim.reset(77L, Sim.MODE_DAILY, 85, 0)
            val snap = SimSnapshot()
            sim.fill(snap)
            h.eq(snap.hostIdx, 85, "host")
            h.eq(snap.planetCount, 5, "host plus four ahead")
            h.eq(snap.tier, Tuning.tierOf(85), "tier")
            for (i in 0 until 500) sim.step(i % 53 == 0)
            sim.fill(snap)
            h.eq(snap.tick, sim.tick, "tick")
            h.eq(snap.orbX, sim.orbX, "orb")
            h.eq(snap.score, sim.score, "score")
        }

        h.test("allocation: Sim.step, Autopilot, Snapshot.fill, hash and reset allocate nothing (10,000 ticks and more)") {
            val mx = java.lang.management.ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
            val id = Thread.currentThread().threadId()
            val sim = Sim()
            val snap = SimSnapshot()
            val bot = Autopilot(preferSkip = true, waitForSweet = true)
            sim.reset(999L, Sim.MODE_DAILY)
            var hashSink = 0
            fun drive(ticks: Int) {
                var n = 0
                var latch = false
                while (n < ticks) {
                    if (sim.state == Sim.DEAD) {
                        sim.reset(1000L + n, Sim.MODE_DAILY, (n / 7) % 100, 0)
                        latch = false
                    }
                    if (!latch) latch = bot.decide(sim)
                    if (sim.step(latch)) latch = false
                    sim.fill(snap)
                    sim.clearEvents()
                    if (n % 1000 == 0) hashSink += sim.stateHash()
                    n++
                }
            }
            drive(400_000) // warm up the JIT and touch every code path
            val noise0 = mx.getThreadAllocatedBytes(id)
            val noise1 = mx.getThreadAllocatedBytes(id)
            val base = noise1 - noise0
            val a0 = mx.getThreadAllocatedBytes(id)
            drive(200_000)
            val a1 = mx.getThreadAllocatedBytes(id)
            val allocated = a1 - a0 - base
            println("       allocated $allocated bytes over 200,000 ticks incl. resets (probe overhead $base); sink=$hashSink")
            h.eq(allocated, 0L, "bytes allocated by the hot path")
        }
    }

    fun run(args: Array<String>): Int {
        if (args.isNotEmpty()) goldenPath = args[0]
        return h.run()
    }
}
