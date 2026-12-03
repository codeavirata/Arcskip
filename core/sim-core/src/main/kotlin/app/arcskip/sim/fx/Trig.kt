package app.arcskip.sim.fx

/**
 * Table-driven trigonometry on binary angles.
 *
 * sinQ30/cosQ30: 4,096-entry full wave built by exact symmetry from a committed 1,025-entry quarter wave;
 * index = angle ushr 20, linear interpolation on the low 20 bits.
 * atan2Brad: octant reduction plus a committed 1,025-entry atan table.
 * No runtime floating point anywhere.
 */
object Trig {
    private const val QUARTER_N = 1024
    private const val FULL_N = 4096

    private val quarter = IntArray(QUARTER_N + 1)
    private val full = IntArray(FULL_N)
    private val atanTab = IntArray(QUARTER_N + 1)

    init {
        decode(TrigData.SIN_HEX, quarter)
        decode(TrigData.ATAN_HEX, atanTab)
        for (i in 0 until FULL_N) {
            val q = i ushr 10
            val j = i and 1023
            full[i] = when (q) {
                0 -> quarter[j]
                1 -> quarter[QUARTER_N - j]
                2 -> -quarter[j]
                else -> -quarter[QUARTER_N - j]
            }
        }
    }

    private fun decode(hex: String, out: IntArray) {
        for (i in out.indices) {
            var v = 0
            val base = i * 8
            for (k in 0 until 8) {
                val c = hex[base + k].code
                val d = if (c <= '9'.code) c - '0'.code else c - 'a'.code + 10
                v = (v shl 4) or d
            }
            out[i] = v
        }
    }

    /** sin of a binary angle, Q1.30. */
    fun sinQ30(a: Int): Int {
        val idx = a ushr 20
        val frac = a and 0xFFFFF
        val s0 = full[idx]
        val s1 = full[(idx + 1) and (FULL_N - 1)]
        return s0 + (((s1 - s0).toLong() * frac) shr 20).toInt()
    }

    fun cosQ30(a: Int): Int = sinQ30(a + BRAD_QUARTER)

    /** atan(n/d) for 0 <= n <= d, d > 0, as Brad in [0, 2^29]. */
    private fun atanRatio(n: Long, d: Long): Int {
        val r = (n shl 30) / d // Q0.30 in [0, 2^30]
        val idx = (r ushr 20).toInt()
        val frac = (r and 0xFFFFF).toInt()
        val a0 = atanTab[idx]
        val a1 = atanTab[if (idx < QUARTER_N) idx + 1 else QUARTER_N]
        return a0 + (((a1 - a0).toLong() * frac) shr 20).toInt()
    }

    /** Heading of (x, y) as Brad; 0 along +x, counter-clockwise positive. (0,0) gives 0. */
    fun atan2Brad(y: Int, x: Int): Int {
        if (x == 0 && y == 0) return 0
        val ax = if (x < 0) -x.toLong() else x.toLong()
        val ay = if (y < 0) -y.toLong() else y.toLong()
        val a = if (ay <= ax) atanRatio(ay, ax) else BRAD_QUARTER - atanRatio(ax, ay)
        return if (x >= 0) {
            if (y >= 0) a else -a
        } else {
            if (y >= 0) BRAD_HALF - a else BRAD_HALF + a
        }
    }

    /** FNV-1a checksum of the tables, pinned by a test so an edit cannot go unnoticed. */
    fun tableChecksum(): Int {
        var h = -0x7ee3623b // 0x811C9DC5
        for (v in quarter) h = fnv(h, v)
        for (v in atanTab) h = fnv(h, v)
        return h
    }

    private fun fnv(h0: Int, v: Int): Int {
        var h = h0
        for (k in 0 until 4) {
            h = (h xor ((v ushr (8 * k)) and 0xFF)) * 16777619
        }
        return h
    }
}
