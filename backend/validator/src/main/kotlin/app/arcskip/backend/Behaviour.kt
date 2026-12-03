package app.arcskip.backend

import app.arcskip.sim.Sim

/*
 * Behavioural heuristics (design doc 6.2 step 5). A replay that re-runs exactly is a legal run; these checks look for
 * legal runs that a finger is unlikely to have produced. They only ever QUARANTINE a run (hidden from others, visible to
 * its owner), never reject it, and every threshold below is a provisional guess that has not been calibrated against
 * human play: it has only been checked against bots in tests.
 */

class BehaviourConfig(
    /** Fewer taps than this and the tap-gap checks stay silent. */
    val minTapsForGapChecks: Int = 30,
    /** A gap this short or shorter is about 20 taps a second or faster (50 ms at 120 Hz). */
    val fastGapTicks: Int = 6,
    /** More than this share of fast gaps is not a finger. */
    val maxFastGapShare: Double = 0.20,
    /** Coefficient of variation of the gaps below this is metronomic. */
    val minGapCv: Double = 0.08,
    /** One exact gap value making up more than this share of all gaps. */
    val maxModalGapShare: Double = 0.60,
    /** Sweet-spot releases are only judged once there were this many chances. */
    val minSweetChances: Int = 20,
    val maxSweetRate: Double = 0.97,
    val patternLen: Int = 5,
    val patternRepeats: Int = 3,
    val minTapsForPattern: Int = 40,
)

/** Counts what the sim reports while the verifier re-runs a replay. Reads events and clears them; never touches sim state. */
class BehaviourCollector {
    var releases = 0; private set
    var sweetChances = 0; private set
    var sweetHits = 0; private set
    var locks = 0; private set
    var skips = 0; private set
    private var sweetWasOn = false

    /** One release of the host planet; [sweetAvailable] when that planet had a sweet-spot arc, [hit] when the release was inside it. */
    fun release(sweetAvailable: Boolean, hit: Boolean) {
        releases++
        if (sweetAvailable) { sweetChances++; if (hit) sweetHits++ }
    }

    fun onStep(s: Sim) {
        for (k in 0 until s.evCount) {
            when (s.evType[k]) {
                Sim.EV_RELEASE -> release(sweetWasOn, s.evA[k] == 1)
                Sim.EV_LOCK -> { locks++; if (s.evB[k] == 1) skips++ }
            }
        }
        s.clearEvents()
        sweetWasOn = s.hostSweetOn
    }
}

class BehaviourReport(val flags: List<String>, val sweetRate: Double, val gapCv: Double, val modalGapShare: Double, val fastGapShare: Double)

object Behaviour {
    const val TAP_RATE = "tap_rate"
    const val GAP_REGULAR = "gap_regular"
    const val SWEET_PERFECT = "sweet_perfect"
    const val PATTERN_REPEAT = "pattern_repeat"

    fun evaluate(cfg: BehaviourConfig, taps: IntArray, c: BehaviourCollector): BehaviourReport {
        val flags = ArrayList<String>(2)
        val n = taps.size
        var cv = Double.NaN
        var modal = Double.NaN
        var fast = Double.NaN
        if (n >= cfg.minTapsForGapChecks) {
            val gaps = IntArray(n - 1) { taps[it + 1] - taps[it] }
            var sum = 0.0
            for (g in gaps) sum += g
            val mean = sum / gaps.size
            var sq = 0.0
            for (g in gaps) sq += (g - mean) * (g - mean)
            cv = if (mean > 0) Math.sqrt(sq / gaps.size) / mean else 0.0
            val counts = HashMap<Int, Int>()
            for (g in gaps) counts.merge(g, 1, Int::plus)
            modal = (counts.values.maxOrNull() ?: 0).toDouble() / gaps.size
            fast = gaps.count { it <= cfg.fastGapTicks }.toDouble() / gaps.size
            if (fast > cfg.maxFastGapShare) flags += TAP_RATE
            if (cv < cfg.minGapCv || modal > cfg.maxModalGapShare) flags += GAP_REGULAR
            if (n >= cfg.minTapsForPattern && repeatsPattern(gaps, cfg.patternLen, cfg.patternRepeats)) flags += PATTERN_REPEAT
        }
        val rate = if (c.sweetChances > 0) c.sweetHits.toDouble() / c.sweetChances else Double.NaN
        if (c.sweetChances >= cfg.minSweetChances && rate > cfg.maxSweetRate) flags += SWEET_PERFECT
        return BehaviourReport(flags, rate, cv, modal, fast)
    }

    /** True when some window of [len] consecutive gaps occurs at least [times] times (overlapping occurrences count). */
    fun repeatsPattern(gaps: IntArray, len: Int, times: Int): Boolean {
        if (gaps.size < len) return false
        val seen = HashMap<List<Int>, Int>()
        for (i in 0..gaps.size - len) {
            val w = ArrayList<Int>(len)
            for (k in 0 until len) w.add(gaps[i + k])
            val c = (seen[w] ?: 0) + 1
            if (c >= times) return true
            seen[w] = c
        }
        return false
    }
}
