package app.arcskip.backend.boards

import app.arcskip.wire.RankedRun

fun interface RegionLookup {
    /** Two-letter lower-case country code for the player, or null. */
    fun region(playerId: String): String?
}

object Keys {
    fun daily(seedId: String) = "lb:daily:$seedId"
    const val ALL_TIME = "lb:alltime"
    fun region(cc: String) = "lb:region:$cc:alltime"
    fun ghost(seedId: String, playerId: String) = "ghost:$seedId:$playerId"
    fun own(playerId: String) = "own:$playerId"
    fun boardsOf(playerId: String) = "player:$playerId:boards"
    fun ghostsOf(playerId: String) = "player:$playerId:ghosts"
    fun banned(playerId: String) = "banned:$playerId"
    fun league(weekId: String, podId: String) = "lb:league:$weekId:$podId"
    fun leagueShadow(weekId: String, podId: String) = "lb:league:$weekId:$podId:shadow"
}

/** Where a player stands on one board. [shadow] standings are the owner's private view of a hidden score. */
class Standing(val rank: Long, val total: Long, val packed: Long, val shadow: Boolean) {
    /** Share of the board at or above this rank, in tenths of a percent (rank 1 of 1000 is 1). */
    val topPermille: Long get() = if (total <= 0) 1000 else ((rank * 1000 + total - 1) / total).coerceIn(1, 1000)
}

class Ghost(val rank: Long, val score: Int, val streak: Int, val endPlanet: Int)

/**
 * Live boards (design doc 6.3, 7.1): the Daily Seed board, the all-time board and regional boards, kept as sorted sets of
 * packed scores. Quarantined runs never enter a public board; the owner's private best is kept apart, so their own view
 * shows where the score would have ranked while nobody else sees it.
 */
class Boards(
    private val r: RedisLike,
    private val regions: RegionLookup = RegionLookup { null },
    private val ghostTtlSec: Long = 4 * 86_400L,
) {
    fun record(run: RankedRun) {
        val targets = LinkedHashMap<String, Long>()
        val dayStart = if (run.mode == "DAILY") DayIds.startUtcSec(run.seedId) else null
        if (run.mode == "DAILY" && dayStart != null) targets[Keys.daily(run.seedId)] = Packing.window(run.score, run.streak, run.finishedUtcSec - dayStart)
        val allTime = Packing.allTime(run.score, run.streak, run.finishedUtcSec)
        targets[Keys.ALL_TIME] = allTime
        regions.region(run.playerId)?.let { if (it.length == 2 && it.all { c -> c in 'a'..'z' }) targets[Keys.region(it)] = allTime }

        val own = Keys.own(run.playerId)
        for ((key, packed) in targets) {
            val prev = r.hget(own, key)?.toLongOrNull()
            val improved = prev == null || packed > prev
            if (improved) r.hset(own, mapOf(key to packed.toString()))
            if (key.startsWith("lb:daily:") && dayStart != null) r.expireAt(key, dayStart + 86_400L + ghostTtlSec)
        }
        // A banned player's earlier entries come off every board once; when the ban lifts they go back.
        syncBan(run.playerId, run.playerShadowed)
        if (run.shadow || run.playerShadowed) return
        for ((key, packed) in targets) {
            if (r.zaddGt(key, run.playerId, packed)) {
                r.sadd(Keys.boardsOf(run.playerId), key)
                if (key.startsWith("lb:daily:")) {
                    val g = Keys.ghost(run.seedId, run.playerId)
                    r.hset(g, mapOf("planet" to run.endPlanet.toString(), "score" to run.score.toString(), "streak" to run.streak.toString()))
                    if (dayStart != null) r.expireAt(g, dayStart + 86_400L + ghostTtlSec)
                    r.sadd(Keys.ghostsOf(run.playerId), g)
                }
            }
        }
    }

    private fun syncBan(playerId: String, banned: Boolean) {
        val was = r.get(Keys.banned(playerId)) != null
        if (banned && !was) { r.set(Keys.banned(playerId), "1"); hide(playerId) }
        else if (!banned && was) { r.del(Keys.banned(playerId)); restore(playerId) }
    }

    /** Takes the player off every public board and drops their ghosts. Their own private bests stay. */
    fun hide(playerId: String) {
        for (key in r.smembers(Keys.boardsOf(playerId))) r.zrem(key, playerId)
        for (g in r.smembers(Keys.ghostsOf(playerId))) r.del(g)
        r.del(Keys.boardsOf(playerId)); r.del(Keys.ghostsOf(playerId))
    }

    /** Puts the player's private bests back on the public boards (a lifted shadow ban). */
    fun restore(playerId: String) {
        for ((key, v) in r.hgetall(Keys.own(playerId))) {
            val p = v.toLongOrNull() ?: continue
            if (r.zaddGt(key, playerId, p)) r.sadd(Keys.boardsOf(playerId), key)
        }
    }

    /** Rank and size on [key]; a hidden score is ranked as if it were public, for its owner's eyes only. */
    fun standing(key: String, playerId: String): Standing? {
        val rank = r.zrevrank(key, playerId)
        if (rank != null) return Standing(rank + 1, r.zcard(key), r.zscore(key, playerId) ?: 0, false)
        val own = r.hget(Keys.own(playerId), key)?.toLongOrNull() ?: return null
        return Standing(r.zcountAbove(key, own) + 1, r.zcard(key) + 1, own, true)
    }

    fun dailyStanding(seedId: String, playerId: String) = standing(Keys.daily(seedId), playerId)
    fun allTimeStanding(playerId: String) = standing(Keys.ALL_TIME, playerId)
    fun regionStanding(cc: String, playerId: String) = standing(Keys.region(cc), playerId)

    /** The three players just above, nearest first (ZREVRANK - 1 down to ZREVRANK - 3), with where each crashed. */
    fun rivals(seedId: String, playerId: String): List<Ghost> {
        val key = Keys.daily(seedId)
        val st = standing(key, playerId) ?: return emptyList()
        val idx = st.rank - 1
        if (idx <= 0) return emptyList()
        val from = (idx - 3).coerceAtLeast(0)
        val members = r.zrevrange(key, from, idx - 1).filter { it.first != playerId }
        val out = ArrayList<Ghost>(3)
        var rank = idx - members.size + 1
        for ((m, packed) in members) {
            val g = r.hgetall(Keys.ghost(seedId, m))
            out.add(Ghost(rank, Packing.windowScore(packed), Packing.windowStreak(packed), g["planet"]?.toIntOrNull() ?: 0))
            rank++
        }
        return out.asReversed()
    }

    fun top(key: String, n: Int): List<Triple<Long, String, Long>> =
        r.zrevrange(key, 0, n - 1L).mapIndexed { i, (m, p) -> Triple(i + 1L, m, p) }
}
