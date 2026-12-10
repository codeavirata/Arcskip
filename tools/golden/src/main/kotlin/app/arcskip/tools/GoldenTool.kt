package app.arcskip.tools

import app.arcskip.replay.ReplayCodec
import app.arcskip.replay.ReplayData
import app.arcskip.replay.ReplayVerifier
import app.arcskip.replay.SeedResolver
import app.arcskip.sim.Sim
import app.arcskip.sim.Tuning
import app.arcskip.sim.rng.hashN
import java.io.File

/**
 * Golden vectors: (seed, start override, tap list) tuples with the expected result and state hash.
 * Every platform (JVM, ARM64 device, x86_64 emulator) must reproduce them exactly; CI fails otherwise.
 *
 * File format, one vector per line:  name|seedHex|startIndex|startScore|canonicalReplayJson
 *
 * Usage:  GoldenTool generate <file>   |   GoldenTool verify <file>
 */
object GoldenTool {
    class Spec(
        val name: String,
        val mode: Int,
        val seedMaterial: Int,
        val startIndex: Int,
        val startScore: Int,
        val bot: Autopilot,
        val reviveOnce: Boolean = false,
        val revives: Int = if (reviveOnce) 1 else 0,
        val noTaps: Boolean = false,
    )

    private val specs = listOf(
        Spec("free-tier0-plain", Sim.MODE_FREE, 1, 0, 0, Autopilot()),
        Spec("daily-tier0-plain", Sim.MODE_DAILY, 2, 0, 0, Autopilot()),
        Spec("daily-skipper", Sim.MODE_DAILY, 3, 0, 0, Autopilot(preferSkip = true)),
        Spec("daily-tier2-sweet", Sim.MODE_DAILY, 4, 25, 0, Autopilot(preferSkip = true, waitForSweet = true)),
        Spec("daily-tier3-wells-pulse", Sim.MODE_DAILY, 5, 50, 0, Autopilot()),
        Spec("daily-tier4-comets", Sim.MODE_DAILY, 6, 80, 0, Autopilot(preferSkip = true)),
        Spec("free-score-tier2", Sim.MODE_FREE, 7, 0, 30, Autopilot(preferSkip = true)),
        Spec("daily-with-revive", Sim.MODE_DAILY, 8, 10, 0, Autopilot(), reviveOnce = true),
        Spec("daily-no-taps-collapse", Sim.MODE_DAILY, 9, 0, 0, Autopilot(), noTaps = true),
        Spec("daily-long-run", Sim.MODE_DAILY, 10, 0, 0, Autopilot(tolerancePct = 40)),
        Spec("daily-tier6-doubles", Sim.MODE_DAILY, 11, 170, 0, Autopilot(preferSkip = true, tolerancePct = 60)),
        Spec("daily-tier10-endless", Sim.MODE_DAILY, 12, 420, 0, Autopilot(tolerancePct = 60)),
        Spec("daily-three-revives", Sim.MODE_DAILY, 13, 30, 0, Autopilot(tolerancePct = 25), revives = 3),
        Spec("daily-sector21-triads", Sim.MODE_DAILY, 14, Tuning.TIER_FROM[20], 0, Autopilot(preferSkip = true, tolerancePct = 60)),
        Spec("daily-sector31-twin-comets", Sim.MODE_DAILY, 15, Tuning.TIER_FROM[30], 0, Autopilot(tolerancePct = 60)),
        Spec("daily-sector41-storm", Sim.MODE_DAILY, 16, Tuning.TIER_FROM[40], 0, Autopilot(preferSkip = true, tolerancePct = 60)),
        Spec("daily-sector50-endless", Sim.MODE_DAILY, 17, Tuning.TIER_FROM[49], 0, Autopilot(tolerancePct = 60)),
        // s12: one vector per world feature, started inside the sector that introduces it
        Spec("daily-sector4-debris-ring", Sim.MODE_DAILY, 18, Tuning.TIER_FROM[3], 0, Autopilot(tolerancePct = 60)),
        Spec("daily-sector8-mine-flare", Sim.MODE_DAILY, 19, Tuning.TIER_FROM[5], 0, Autopilot(preferSkip = true, tolerancePct = 60)),
        Spec("daily-sector11-tether-belt", Sim.MODE_DAILY, 20, Tuning.TIER_FROM[10], 0, Autopilot(tolerancePct = 60)),
        Spec("daily-sector15-beacon-gate", Sim.MODE_DAILY, 21, Tuning.TIER_FROM[14], 0, Autopilot(preferSkip = true, tolerancePct = 60)),
        Spec("daily-sector25-emp-ricochet-pirates", Sim.MODE_DAILY, 22, Tuning.TIER_FROM[24], 0, Autopilot(tolerancePct = 60)),
        Spec("daily-sector35-ion-phase-repulsor", Sim.MODE_DAILY, 23, Tuning.TIER_FROM[34], 0, Autopilot(preferSkip = true, tolerancePct = 60)),
        Spec("daily-sector44-cascade-hole", Sim.MODE_DAILY, 24, Tuning.TIER_FROM[43], 0, Autopilot(tolerancePct = 60)),
    )

    fun seedFor(material: Int): Long = hashN(0x41726353L, material, 99)

    private fun seedId(s: Spec): String = "G" + s.name

    fun generate(): List<String> {
        val lines = ArrayList<String>()
        for (s in specs) {
            // a fresh Sim per vector: vectors must not depend on what an earlier run left behind
            val sim = Sim()
            val seed = seedFor(s.seedMaterial)
            val bot = if (s.noTaps) Autopilot(tolerancePct = 0, offsets = IntArray(0)) else s.bot
            val out = BotRunner.run(
                sim, bot, seedId(s), seed, s.mode, s.startIndex, s.startScore,
                reviveOnce = s.reviveOnce, revives = s.revives,
            )
            val json = ReplayCodec.encode(out.replay)
            lines.add("${s.name}|${seed.toULong().toString(16).padStart(16, '0')}|${s.startIndex}|${s.startScore}|$json")
        }
        return lines
    }

    class VerifyReport(val name: String, val result: ReplayVerifier.Result, val ticks: Int, val score: Int, val taps: Int)

    fun verify(lines: List<String>): List<VerifyReport> {
        val out = ArrayList<VerifyReport>()
        for (line in lines) {
            if (line.isBlank()) continue
            val sim = Sim()
            val p = line.split("|", limit = 5)
            val seed = p[1].toULong(16).toLong()
            val replay = ReplayCodec.decode(p[4])
            val result = if (replay == null) {
                ReplayVerifier.Result(ReplayVerifier.Status.REJECTED_SHAPE, "undecodable")
            } else {
                ReplayVerifier.verify(
                    replay,
                    SeedResolver { seed },
                    ReplayVerifier.StartOverride(p[2].toInt(), p[3].toInt()),
                    sim,
                )
            }
            out.add(VerifyReport(p[0], result, replay?.endTick ?: -1, replay?.endScore ?: -1, replay?.taps?.size ?: -1))
        }
        return out
    }

    @JvmStatic
    fun main(args: Array<String>) {
        if (args.size != 2) {
            System.err.println("usage: GoldenTool generate|verify|check-replay <file>")
            kotlin.system.exitProcess(2)
        }
        val f = File(args[1])
        when (args[0]) {
            "generate" -> {
                val lines = generate()
                f.writeText(lines.joinToString("\n") + "\n")
                println("wrote ${lines.size} vectors to ${f.path} (sim ${Tuning.SIM_VERSION})")
            }
            "verify" -> {
                val reports = verify(f.readLines())
                var bad = 0
                for (r in reports) {
                    println((if (r.result.ok) "  ok   " else "  FAIL ") + "${r.name}: ${r.ticks} ticks, score ${r.score}, ${r.taps} taps" +
                        (if (r.result.ok) "" else " -> ${r.result}"))
                    if (!r.result.ok) bad++
                }
                println("${reports.size} vectors, $bad failed")
                kotlin.system.exitProcess(if (bad == 0 && reports.isNotEmpty()) 0 else 1)
            }
            "check-replay" -> {
                // Re-verify a replay file written by the app (free-play ids carry their own seed bits)
                val r = ReplayCodec.decode(f.readText().trim())
                if (r == null) {
                    println("undecodable replay")
                    kotlin.system.exitProcess(1)
                }
                val res = ReplayVerifier.verify(r, app.arcskip.replay.Seeds.development)
                println("${r.seedId}: ${r.endTick} ticks, score ${r.endScore}, ${r.taps.size} taps -> $res")
                kotlin.system.exitProcess(if (res.ok) 0 else 1)
            }
            else -> kotlin.system.exitProcess(2)
        }
    }
}
