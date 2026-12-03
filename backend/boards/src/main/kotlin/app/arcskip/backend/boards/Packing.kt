package app.arcskip.backend.boards

import java.time.DateTimeException
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * Tie-break packing (design doc 6.3). A higher packed value ranks higher: score first, then streak, then the earlier time.
 * Daily, weekly and league boards: 25 / 8 / 20 bits for score / streak / time, where time is seconds since the window
 * opened (a window is at most 604,800 s, below 2^20). All-time: 16 / 8 / 29, with time counted from 2026-01-01.
 */
object Packing {
    const val SCORE_BITS_W = 25
    const val STREAK_BITS = 8
    const val TIME_BITS_W = 20
    const val SCORE_BITS_A = 16
    const val TIME_BITS_A = 29
    const val MAX_SCORE_W = (1 shl SCORE_BITS_W) - 1
    const val MAX_SCORE_A = (1 shl SCORE_BITS_A) - 1
    const val MAX_STREAK = (1 shl STREAK_BITS) - 1
    private const val T_MAX_W = (1L shl TIME_BITS_W) - 1
    private const val T_MAX_A = (1L shl TIME_BITS_A) - 1

    /** 2026-01-01T00:00:00Z. */
    const val ALLTIME_EPOCH_SEC = 1_767_225_600L

    fun window(score: Int, streak: Int, secondsSinceOpen: Long): Long {
        val s = score.coerceIn(0, MAX_SCORE_W).toLong()
        val k = streak.coerceIn(0, MAX_STREAK).toLong()
        val t = secondsSinceOpen.coerceIn(0, T_MAX_W)
        return (s shl (STREAK_BITS + TIME_BITS_W)) or (k shl TIME_BITS_W) or (T_MAX_W - t)
    }

    fun windowScore(p: Long): Int = (p ushr (STREAK_BITS + TIME_BITS_W)).toInt()
    fun windowStreak(p: Long): Int = ((p ushr TIME_BITS_W) and MAX_STREAK.toLong()).toInt()
    fun windowSecondsSinceOpen(p: Long): Long = T_MAX_W - (p and T_MAX_W)

    fun allTime(score: Int, streak: Int, utcSec: Long): Long {
        val s = score.coerceIn(0, MAX_SCORE_A).toLong()
        val k = streak.coerceIn(0, MAX_STREAK).toLong()
        val t = (utcSec - ALLTIME_EPOCH_SEC).coerceIn(0, T_MAX_A)
        return (s shl (STREAK_BITS + TIME_BITS_A)) or (k shl TIME_BITS_A) or (T_MAX_A - t)
    }

    fun allTimeScore(p: Long): Int = (p ushr (STREAK_BITS + TIME_BITS_A)).toInt()
    fun allTimeStreak(p: Long): Int = ((p ushr TIME_BITS_A) and MAX_STREAK.toLong()).toInt()
    fun allTimeUtcSec(p: Long): Long = ALLTIME_EPOCH_SEC + (T_MAX_A - (p and T_MAX_A))
}

/** "D" + yyyymmdd as a UTC day. */
object DayIds {
    fun parse(seedId: String): LocalDate? {
        if (seedId.length != 9 || seedId[0] != 'D' || (1..8).any { seedId[it] !in '0'..'9' }) return null
        return try { LocalDate.of(seedId.substring(1, 5).toInt(), seedId.substring(5, 7).toInt(), seedId.substring(7, 9).toInt()) } catch (e: DateTimeException) { null }
    }

    fun startUtcSec(seedId: String): Long? = parse(seedId)?.atStartOfDay(ZoneOffset.UTC)?.toEpochSecond()
}
