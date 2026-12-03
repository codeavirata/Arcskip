package app.arcskip.sim.rng

/** Golden-ratio increment of SplitMix64 (0x9E3779B97F4A7C15 as a signed Long). */
const val GOLDEN: Long = -0x61c8864680b583ebL

/** Standard SplitMix64 output function applied to (x + GOLDEN). */
fun splitmix64(x0: Long): Long {
    var z = x0 + GOLDEN
    z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
    z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
    return z xor (z ushr 31)
}

/** Counter-based hash: the value for item `n` and purpose `salt` depends only on (seed, n, salt). */
fun hashN(seed: Long, n: Int, salt: Int): Long =
    splitmix64(seed xor (((n.toLong() shl 8) or salt.toLong()) * GOLDEN))

/**
 * Small stateful stream used while generating one item. One instance is reused for the whole run,
 * so generation allocates nothing.
 */
class Rng {
    private var s: Long = 0L

    fun reseed(h: Long) {
        s = h
    }

    fun nextLong(): Long {
        s += GOLDEN
        var z = s
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        return z xor (z ushr 31)
    }

    /** Uniform-ish value in [0, bound), bound > 0. */
    fun below(bound: Int): Int = ((nextLong() ushr 33).toInt()) % bound

    /** Inclusive range. */
    fun range(lo: Int, hi: Int): Int = lo + below(hi - lo + 1)

    fun chance(percent: Int): Boolean = below(100) < percent

    fun sign(): Int = if ((nextLong() ushr 63) == 0L) 1 else -1
}
