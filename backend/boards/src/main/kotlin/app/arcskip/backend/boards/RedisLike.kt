package app.arcskip.backend.boards

/**
 * The slice of Redis the boards use. Scores are Longs below 2^53 (Redis stores doubles, exact for such integers), so the
 * score / streak / time tie-break is packed into one number (design doc 6.3). [InMemoryRedis] is the test and dev
 * implementation; a Jedis- or Lettuce-backed one is the production adapter and is not part of this repository.
 */
interface RedisLike {
    /** ZADD key GT: set the score if the member is new or the new score is higher. True when something changed. */
    fun zaddGt(key: String, member: String, score: Long): Boolean

    /** ZADD key: set the score unconditionally. */
    fun zset(key: String, member: String, score: Long)
    fun zrem(key: String, member: String): Boolean
    fun zscore(key: String, member: String): Long?

    /** 0-based rank from the top, or null. Ties rank by member, higher member first, as Redis does. */
    fun zrevrank(key: String, member: String): Long?
    fun zcard(key: String): Long

    /** ZREVRANGE ... WITHSCORES. Negative indices count from the end, as in Redis. */
    fun zrevrange(key: String, start: Long, stop: Long): List<Pair<String, Long>>

    /** ZCOUNT key (score +inf: members scoring strictly more than [score]. */
    fun zcountAbove(key: String, score: Long): Long

    fun hset(key: String, fields: Map<String, String>)
    fun hget(key: String, field: String): String?
    fun hgetall(key: String): Map<String, String>
    fun sadd(key: String, member: String): Boolean
    fun srem(key: String, member: String): Boolean
    fun smembers(key: String): Set<String>
    fun scard(key: String): Long
    fun incr(key: String): Long
    fun get(key: String): String?
    fun set(key: String, value: String)

    /** SET key value NX. */
    fun setNx(key: String, value: String): Boolean
    fun del(key: String)
    fun expireAt(key: String, utcSec: Long)
}

class InMemoryRedis(private val nowUtcSec: () -> Long = { 0L }) : RedisLike {
    private val zsets = HashMap<String, HashMap<String, Long>>()
    private val hashes = HashMap<String, HashMap<String, String>>()
    private val sets = HashMap<String, HashSet<String>>()
    private val strings = HashMap<String, String>()
    private val expiry = HashMap<String, Long>()

    private fun alive(key: String): Boolean {
        val e = expiry[key] ?: return true
        if (nowUtcSec() < e) return true
        zsets.remove(key); hashes.remove(key); sets.remove(key); strings.remove(key); expiry.remove(key)
        return false
    }

    private fun check(score: Long) = require(score in 0 until (1L shl 53)) { "score must be an integer below 2^53" }

    private fun sorted(key: String): List<Map.Entry<String, Long>> {
        if (!alive(key)) return emptyList()
        val z = zsets[key] ?: return emptyList()
        return z.entries.sortedWith(compareBy<Map.Entry<String, Long>>({ -it.value }).thenByDescending { it.key })
    }

    @Synchronized override fun zaddGt(key: String, member: String, score: Long): Boolean {
        check(score); alive(key)
        val z = zsets.getOrPut(key) { HashMap() }
        val old = z[member]
        if (old != null && old >= score) return false
        z[member] = score
        return true
    }

    @Synchronized override fun zset(key: String, member: String, score: Long) { check(score); alive(key); zsets.getOrPut(key) { HashMap() }[member] = score }
    @Synchronized override fun zrem(key: String, member: String): Boolean { alive(key); return zsets[key]?.remove(member) != null }
    @Synchronized override fun zscore(key: String, member: String): Long? { alive(key); return zsets[key]?.get(member) }
    @Synchronized override fun zrevrank(key: String, member: String): Long? {
        val i = sorted(key).indexOfFirst { it.key == member }
        return if (i < 0) null else i.toLong()
    }
    @Synchronized override fun zcard(key: String): Long { alive(key); return (zsets[key]?.size ?: 0).toLong() }
    @Synchronized override fun zrevrange(key: String, start: Long, stop: Long): List<Pair<String, Long>> {
        val all = sorted(key)
        val n = all.size
        var a = if (start < 0) n + start else start
        var b = if (stop < 0) n + stop else stop
        if (a < 0) a = 0
        if (b >= n) b = (n - 1).toLong()
        if (a > b || a >= n) return emptyList()
        return all.subList(a.toInt(), b.toInt() + 1).map { Pair(it.key, it.value) }
    }
    @Synchronized override fun zcountAbove(key: String, score: Long): Long { alive(key); return (zsets[key]?.values?.count { it > score } ?: 0).toLong() }

    @Synchronized override fun hset(key: String, fields: Map<String, String>) { alive(key); hashes.getOrPut(key) { HashMap() }.putAll(fields) }
    @Synchronized override fun hget(key: String, field: String): String? { alive(key); return hashes[key]?.get(field) }
    @Synchronized override fun hgetall(key: String): Map<String, String> { alive(key); return HashMap(hashes[key] ?: emptyMap()) }
    @Synchronized override fun sadd(key: String, member: String): Boolean { alive(key); return sets.getOrPut(key) { HashSet() }.add(member) }
    @Synchronized override fun srem(key: String, member: String): Boolean { alive(key); return sets[key]?.remove(member) ?: false }
    @Synchronized override fun smembers(key: String): Set<String> { alive(key); return HashSet(sets[key] ?: emptySet()) }
    @Synchronized override fun scard(key: String): Long { alive(key); return (sets[key]?.size ?: 0).toLong() }
    @Synchronized override fun incr(key: String): Long { alive(key); val v = (strings[key]?.toLong() ?: 0L) + 1; strings[key] = v.toString(); return v }
    @Synchronized override fun get(key: String): String? { alive(key); return strings[key] }
    @Synchronized override fun set(key: String, value: String) { alive(key); strings[key] = value }
    @Synchronized override fun setNx(key: String, value: String): Boolean { alive(key); if (strings.containsKey(key)) return false; strings[key] = value; return true }
    @Synchronized override fun del(key: String) { zsets.remove(key); hashes.remove(key); sets.remove(key); strings.remove(key); expiry.remove(key) }
    @Synchronized override fun expireAt(key: String, utcSec: Long) { expiry[key] = utcSec }
    @Synchronized fun keys(): Set<String> = (zsets.keys + hashes.keys + sets.keys + strings.keys).filter { alive(it) }.toSet()
}
