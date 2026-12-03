package app.arcskip.backend

import app.arcskip.replay.SeedResolver
import app.arcskip.replay.Seeds
import java.time.DateTimeException
import java.time.LocalDate
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Seed ownership on the server (design doc 6.1, 6.2). Daily seeds are HMAC-SHA256(server_secret, seed_id) so that
 * tomorrow's layout cannot be precomputed from a published formula; Free seeds are the player's own 60 bits.
 */
object ServerSeeds {
    fun dailyId(date: LocalDate): String =
        "D" + date.year.toString().padStart(4, '0') + date.monthValue.toString().padStart(2, '0') + date.dayOfMonth.toString().padStart(2, '0')

    /** "D" + yyyymmdd as a real calendar date, or null. */
    fun parseDailyDate(seedId: String): LocalDate? {
        if (seedId.length != 9 || seedId[0] != 'D') return null
        for (k in 1..8) if (seedId[k] !in '0'..'9') return null
        return try {
            LocalDate.of(seedId.substring(1, 5).toInt(), seedId.substring(5, 7).toInt(), seedId.substring(7, 9).toInt())
        } catch (e: DateTimeException) {
            null
        }
    }

    fun dailySeed(secret: ByteArray, seedId: String): Long {
        val m = Mac.getInstance("HmacSHA256")
        m.init(SecretKeySpec(secret, "HmacSHA256"))
        val d = m.doFinal(seedId.toByteArray(Charsets.UTF_8))
        var v = 0L
        for (k in 0 until 8) v = (v shl 8) or (d[k].toLong() and 0xFF)
        return v
    }

    fun todayUtc(nowUtcSec: Long): LocalDate = LocalDate.ofEpochDay(Math.floorDiv(nowUtcSec, 86_400L))
}

enum class SeedCheck { OK, MALFORMED, FUTURE, EXPIRED }

/**
 * The production [SeedResolver]. A Daily id is only resolvable while it is inside the upload window: not after today
 * (UTC) and not older than [graceDays] days, so a phone that was offline for a day or two can still upload.
 */
class HmacSeedResolver(
    private val secret: ByteArray,
    private val nowUtcSec: () -> Long,
    private val graceDays: Int = 2,
) : SeedResolver {
    init { require(secret.size >= 16) { "server secret too short" } }

    fun check(seedId: String): SeedCheck {
        if (seedId.startsWith("F")) return if (Seeds.free(seedId) != null) SeedCheck.OK else SeedCheck.MALFORMED
        val date = ServerSeeds.parseDailyDate(seedId) ?: return SeedCheck.MALFORMED
        val today = ServerSeeds.todayUtc(nowUtcSec())
        if (date.isAfter(today)) return SeedCheck.FUTURE
        if (date.isBefore(today.minusDays(graceDays.toLong()))) return SeedCheck.EXPIRED
        return SeedCheck.OK
    }

    override fun resolve(seedId: String): Long? {
        if (check(seedId) != SeedCheck.OK) return null
        return if (seedId.startsWith("F")) Seeds.free(seedId) else ServerSeeds.dailySeed(secret, seedId)
    }
}
