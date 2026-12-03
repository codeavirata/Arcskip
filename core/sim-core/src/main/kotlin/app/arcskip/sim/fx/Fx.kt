package app.arcskip.sim.fx

/*
 * Fixed-point primitives for the deterministic simulation.
 *
 *  Fx   : Int in Q16.16  (range +-32,768 units, resolution 1/65,536 unit)
 *  Brad : Int used as a wrapping turn fraction, 2^32 = one full turn
 *  Q30  : Int in Q1.30, used for unit vectors and trig results
 *
 * Rounding is always floor (arithmetic shift) except fxDiv, which truncates toward zero
 * (Kotlin Long division). Both are defined by the language, so every device agrees.
 */

const val ONE: Int = 1 shl 16
const val Q30_ONE: Int = 1 shl 30

const val BRAD_QUARTER: Int = 1 shl 30
const val BRAD_HALF: Int = Int.MIN_VALUE // 2^31 wrapped
/** A third of a turn (2^32 / 3), for three-armed rotors. */
const val BRAD_THIRD: Int = 1_431_655_765

/** 1/(2*pi) in Q32, rounded: 683,565,276. */
const val INV_TWO_PI_Q32: Long = 683_565_276L

/** 2*pi in Q16 radians. */
const val TWO_PI_Q16: Long = 411_775L

fun fx(units: Int): Int = units shl 16

fun fxMul(a: Int, b: Int): Int = ((a.toLong() * b.toLong()) shr 16).toInt()

fun fxDiv(a: Int, b: Int): Int = ((a.toLong() shl 16) / b.toLong()).toInt()

/** Multiply a Q16.16 value by a Q1.30 value, result Q16.16. */
fun mulQ30(a: Int, q30: Int): Int = ((a.toLong() * q30.toLong()) shr 30).toInt()

fun iabs(a: Int): Int = if (a < 0) -a else a

fun imin(a: Int, b: Int): Int = if (a < b) a else b

fun imax(a: Int, b: Int): Int = if (a > b) a else b

fun iclamp(v: Int, lo: Int, hi: Int): Int = if (v < lo) lo else if (v > hi) hi else v

/** Floor square root of a non-negative Long (digit-by-digit, exact). */
fun isqrt(v: Long): Long {
    if (v <= 0L) return 0L
    var num = v
    var res = 0L
    var bit = 1L shl 62
    while (bit > num) bit = bit shr 2
    while (bit != 0L) {
        if (num >= res + bit) {
            num -= res + bit
            res = (res shr 1) + bit
        } else {
            res = res shr 1
        }
        bit = bit shr 2
    }
    return res
}

/** Square root of a Q32.32 squared distance, giving a Q16.16 distance. */
fun distFromSq(d2: Long): Int = isqrt(d2).toInt()

/** Squared length of a Q16.16 vector as Q32.32. */
fun lenSq(x: Int, y: Int): Long = x.toLong() * x.toLong() + y.toLong() * y.toLong()

/** |a - b| for binary angles, as a non-negative Long (0 .. 2^31). */
fun angleDiffAbs(a: Int, b: Int): Long {
    val d = (a - b).toLong()
    return if (d < 0) -d else d
}

/** Per-second integer tuning value to a per-tick Q16.16 value: truncating, done once at load. */
fun perTickFx(unitsPerSecond: Int, hz: Int): Int = fx(unitsPerSecond) / hz
