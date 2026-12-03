package app.arcskip.backend.boards

import app.arcskip.wire.RankedRun
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.temporal.IsoFields

enum class Division(val level: Int, val label: String) {
    ASTEROID(1, "Asteroid"), LUNAR(2, "Lunar"), PLANETARY(3, "Planetary"), SOLAR(4, "Solar"),
    NEBULA(5, "Nebula"), SUPERNOVA(6, "Supernova"), SINGULARITY(7, "Singularity");

    fun up(): Division = if (this == SINGULARITY) this else values()[ordinal + 1]
    fun down(): Division = if (this == ASTEROID) this else values()[ordinal - 1]
}

/** ISO weeks, Monday 00:00 UTC to the next Monday. */
object WeekIds {
    fun of(date: LocalDate): String = "%04d-W%02d".format(date.get(IsoFields.WEEK_BASED_YEAR), date.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR))
    fun ofUtcSec(sec: Long): String = of(LocalDate.ofEpochDay(Math.floorDiv(sec, 86_400L)))

    fun startUtcSec(weekId: String): Long? {
        val m = Regex("(\\d{4})-W(\\d{2})").matchEntire(weekId) ?: return null
        val y = m.groupValues[1].toInt(); val w = m.groupValues[2].toInt()
        if (w < 1 || w > 53) return null
        val monday = LocalDate.of(y, 1, 4).with(DayOfWeek.MONDAY).plusWeeks(w - 1L)
        if (of(monday) != weekId) return null
        return monday.atStartOfDay(ZoneOffset.UTC).toEpochSecond()
    }

    fun endUtcSec(weekId: String): Long? = startUtcSec(weekId)?.plus(7 * 86_400L)
}

class LeagueConfig(
    val podSize: Int = 30,
    val podOpenSec: Long = 36 * 3600L,
    /** Uploads stop counting this long before the week ends (Sunday 23:59:00). */
    val closeBeforeEndSec: Long = 60,
    /** The settlement job may run this long before the week ends (Sunday 23:59:30). */
    val settleBeforeEndSec: Long = 30,
    val bestDays: Int = 5,
)

class Member(val playerId: String, val shadow: Boolean)
class Movement(val playerId: String, val from: Division, val to: Division, val rank: Int, val badge: Boolean)
class PodResult(val podId: String, val division: Division, val size: Int, val k: Int, val movements: List<Movement>)
class Settlement(val weekId: String, val pods: List<PodResult>)

/** The movement rule of design doc 6.3, as a function of one pod's final order. */
object LeagueRules {
    fun quota(n: Int, maxPerSide: Int = 5): Int = minOf(maxPerSide, n / 6)

    /** [ranked] is the pod's final order, best first, with hidden members already at the end. */
    fun move(division: Division, ranked: List<Member>): List<Movement> {
        val n = ranked.size
        val k = quota(n)
        val out = ArrayList<Movement>(n)
        for ((i, m) in ranked.withIndex()) {
            var to = division
            var badge = false
            if (k > 0 && i < k && !m.shadow) {
                if (division == Division.SINGULARITY) badge = true else to = division.up()
            } else if (k > 0 && i >= n - k) {
                to = division.down() // Asteroid stays: down() of the lowest division is itself
            }
            out.add(Movement(m.playerId, division, to, i + 1, badge))
        }
        return out
    }
}

/**
 * Weekly league pods (design doc 6.3). A player is placed lazily, on their first Daily run of the week, into an open pod of
 * their division; the member's score is the sum of their best five daily scores. State lives in Redis keys that can be
 * rebuilt from the run tables; settlement is idempotent by week id.
 */
class League(private val r: RedisLike, private val cfg: LeagueConfig = LeagueConfig()) {
    fun divisionOf(playerId: String): Division = r.get("league:division:$playerId")?.toIntOrNull()?.let { l -> Division.values().firstOrNull { it.level == l } } ?: Division.ASTEROID

    /** Counts a validated Daily run toward the week its seed day belongs to. Returns false when the run does not count. */
    fun onDailyRun(run: RankedRun): Boolean {
        if (run.mode != "DAILY") return false
        if (run.shadow && !run.playerShadowed) return false
        val day = DayIds.parse(run.seedId) ?: return false
        val weekId = WeekIds.of(day)
        val weekStart = WeekIds.startUtcSec(weekId) ?: return false
        val weekEnd = weekStart + 7 * 86_400L
        if (run.finishedUtcSec >= weekEnd - cfg.closeBeforeEndSec) return false
        if (r.get("league:settled:$weekId") != null) return false

        val podId = ensurePod(weekId, run.playerId, run.finishedUtcSec)
        val dayKey = run.seedId.substring(1)
        val daysKey = "league:days:$weekId:${run.playerId}"
        val metaKey = "league:meta:$weekId:${run.playerId}"
        // a day's score is the best run of that UTC day; the week score is the sum of the best five days
        val prevDay = r.hget(daysKey, dayKey)?.toIntOrNull() ?: -1
        if (run.score > prevDay) r.hset(daysKey, mapOf(dayKey to run.score.toString()))
        val total = r.hgetall(daysKey).values.map { it.toInt() }.sortedDescending().take(cfg.bestDays).sum()
        val meta = r.hgetall(metaKey)
        val oldTotal = meta["total"]?.toIntOrNull() ?: -1
        val streak = maxOf(meta["streak"]?.toIntOrNull() ?: 0, run.streak)
        val reachedAt = if (total != oldTotal) run.finishedUtcSec - weekStart else (meta["t"]?.toLongOrNull() ?: (run.finishedUtcSec - weekStart))
        r.hset(metaKey, mapOf("total" to total.toString(), "t" to reachedAt.toString(), "streak" to streak.toString()))
        val packed = Packing.window(total, streak, reachedAt)
        val hidden = run.playerShadowed
        r.zset(if (hidden) Keys.leagueShadow(weekId, podId) else Keys.league(weekId, podId), run.playerId, packed)
        r.zrem(if (hidden) Keys.league(weekId, podId) else Keys.leagueShadow(weekId, podId), run.playerId)
        return true
    }

    /** The pod the player belongs to this week, creating or joining one on first use. */
    fun ensurePod(weekId: String, playerId: String, nowUtcSec: Long): String {
        r.get("league:player:$weekId:$playerId")?.let { return it }
        val div = divisionOf(playerId)
        val ptrKey = "league:open:$weekId:${div.level}"
        var podId = r.get(ptrKey)
        if (podId != null) {
            val opened = r.hget("league:pod:$weekId:$podId", "opened")?.toLongOrNull() ?: 0L
            if (r.scard("league:members:$weekId:$podId") >= cfg.podSize || nowUtcSec >= opened + cfg.podOpenSec) { r.del(ptrKey); podId = null }
        }
        if (podId == null) {
            podId = "${div.level}-${r.incr("league:seq:$weekId:${div.level}")}"
            r.hset("league:pod:$weekId:$podId", mapOf("division" to div.level.toString(), "opened" to nowUtcSec.toString()))
            r.sadd("league:pods:$weekId", podId)
            r.set(ptrKey, podId)
        }
        r.sadd("league:members:$weekId:$podId", playerId)
        r.set("league:player:$weekId:$playerId", podId)
        if (r.scard("league:members:$weekId:$podId") >= cfg.podSize) r.del(ptrKey)
        return podId
    }

    fun podOf(weekId: String, playerId: String): String? = r.get("league:player:$weekId:$playerId")

    /** The pod table as its members see it: public members in order. A hidden member sees themselves placed after the public ones. */
    fun standing(weekId: String, playerId: String): Standing? {
        val podId = podOf(weekId, playerId) ?: return null
        val key = Keys.league(weekId, podId)
        val rank = r.zrevrank(key, playerId)
        if (rank != null) return Standing(rank + 1, r.scard("league:members:$weekId:$podId"), r.zscore(key, playerId) ?: 0, false)
        val sh = r.zscore(Keys.leagueShadow(weekId, podId), playerId) ?: return null
        return Standing(r.zcountAbove(key, sh) + 1, r.scard("league:members:$weekId:$podId"), sh, true)
    }

    fun settled(weekId: String): Boolean = r.get("league:settled:$weekId") != null

    /**
     * Applies the movement rule to every pod of [weekId]. Idempotent: a settled week returns the stored result, and a crash
     * before the marker is written is repaired by running again, because every write is an absolute division taken from
     * the pod's own record, never relative to the player's current one. Null when called too early.
     */
    fun settle(weekId: String, nowUtcSec: Long): Settlement? {
        val end = WeekIds.endUtcSec(weekId) ?: return null
        if (nowUtcSec < end - cfg.settleBeforeEndSec) return null
        r.get("league:settled:$weekId")?.let { return load(weekId) }
        val results = ArrayList<PodResult>()
        for (podId in r.smembers("league:pods:$weekId").sortedWith(compareBy({ it.substringBefore('-').toInt() }, { it.substringAfter('-').toInt() }))) {
            val div = Division.values().first { it.level == r.hget("league:pod:$weekId:$podId", "division")!!.toInt() }
            val pub = r.zrevrange(Keys.league(weekId, podId), 0, -1).map { Member(it.first, false) }
            val shadow = r.zrevrange(Keys.leagueShadow(weekId, podId), 0, -1).map { Member(it.first, true) }
            val scored = (pub + shadow).map { it.playerId }.toSet()
            // members who were placed but never scored (their only runs were quarantined) rank after everyone
            val silent = r.smembers("league:members:$weekId:$podId").filter { it !in scored }.sorted().map { Member(it, true) }
            val ranked = pub + shadow + silent
            val moves = LeagueRules.move(div, ranked)
            for (m in moves) r.set("league:division:${m.playerId}", m.to.level.toString())
            val res = PodResult(podId, div, ranked.size, LeagueRules.quota(ranked.size), moves)
            r.hset("league:result:$weekId", mapOf(podId to encode(res)))
            results.add(res)
        }
        r.set("league:settled:$weekId", nowUtcSec.toString())
        return Settlement(weekId, results)
    }

    fun load(weekId: String): Settlement {
        val pods = r.hgetall("league:result:$weekId").map { (id, v) -> decode(id, v) }
            .sortedWith(compareBy({ it.podId.substringBefore('-').toInt() }, { it.podId.substringAfter('-').toInt() }))
        return Settlement(weekId, pods)
    }

    private fun encode(p: PodResult): String =
        "${p.division.level},${p.size},${p.k};" + p.movements.joinToString(";") { "${it.playerId},${it.from.level},${it.to.level},${it.rank},${if (it.badge) 1 else 0}" }

    private fun decode(podId: String, s: String): PodResult {
        val parts = s.split(';')
        val head = parts[0].split(',')
        val div = Division.values().first { it.level == head[0].toInt() }
        val moves = parts.drop(1).filter { it.isNotEmpty() }.map {
            val f = it.split(',')
            Movement(f[0], Division.values().first { d -> d.level == f[1].toInt() }, Division.values().first { d -> d.level == f[2].toInt() }, f[3].toInt(), f[4] == "1")
        }
        return PodResult(podId, div, head[1].toInt(), head[2].toInt(), moves)
    }
}
