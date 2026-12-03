package app.arcskip.backend

/*
 * Storage ports for the validator. The in-memory versions here are what the tests and the dev server run; production
 * swaps them for PostgreSQL (runs, receipts, strikes, ledger) behind the same interfaces. Each is thread-safe.
 */

enum class RunStatus { ACCEPTED, QUARANTINED, REJECTED_MISMATCH, REJECTED_SHAPE }

class RunRecord(
    val playerId: String,
    val runId: String,
    val status: RunStatus,
    val reason: String,
    val flags: List<String>,
    val seedId: String,
    val mode: String,
    val score: Int,
    val streak: Int,
    val receiptRid: ByteArray?,
    val receiptExpUtcSec: Long,
    val receivedUtcSec: Long,
) {
    val ranked: Boolean get() = status == RunStatus.ACCEPTED || status == RunStatus.QUARANTINED
}

interface RunStore {
    fun get(playerId: String, runId: String): RunRecord?

    /** Stores [r] unless the (player, run) pair exists; returns whichever record is now stored. */
    fun putIfAbsent(r: RunRecord): RunRecord

    /** Records the first player to upload a replay with this hash and returns that first player (possibly [playerId] itself). */
    fun claimReplay(replayHash: String, playerId: String): String
}

class InMemoryRunStore : RunStore {
    private val map = HashMap<String, RunRecord>()
    @Synchronized override fun get(playerId: String, runId: String): RunRecord? = map[playerId + "/" + runId]
    @Synchronized override fun putIfAbsent(r: RunRecord): RunRecord = map.getOrPut(r.playerId + "/" + r.runId) { r }
    private val replays = HashMap<String, String>()
    @Synchronized override fun claimReplay(replayHash: String, playerId: String): String = replays.getOrPut(replayHash) { playerId }
    @Synchronized fun size(): Int = map.size
}

class ReceiptRecord(
    val ridHex: String,
    val playerId: String,
    val runId: String,
    val packedScore: Long,
    val seedId: String,
    val mode: String,
    /** True for a quarantined run: the receipt is valid on its face and still marks the score for removal by the audit. */
    val shadow: Boolean,
)

interface ReceiptBook {
    fun put(r: ReceiptRecord)
    fun byRid(ridHex: String): ReceiptRecord?
}

class InMemoryReceiptBook : ReceiptBook {
    private val map = HashMap<String, ReceiptRecord>()
    @Synchronized override fun put(r: ReceiptRecord) { map[r.ridHex] = r }
    @Synchronized override fun byRid(ridHex: String): ReceiptRecord? = map[ridHex]
}

interface ShadowStore {
    fun strike(playerId: String, points: Int, reason: String, nowUtcSec: Long)
    fun isShadowed(playerId: String, nowUtcSec: Long): Boolean
    fun points(playerId: String, nowUtcSec: Long): Int

    /** Operator action: pin a player as shadow-banned (or lift every strike and pin). */
    fun pin(playerId: String)
    fun clear(playerId: String)
}

/** Strikes expire after [decaySec]; at [threshold] points the player is shadow-banned until the strikes age out. */
class InMemoryShadowStore(private val threshold: Int = 4, private val decaySec: Long = 30L * 86_400) : ShadowStore {
    private class Strike(val points: Int, val atUtcSec: Long, val reason: String)
    private val strikes = HashMap<String, MutableList<Strike>>()
    private val pinned = HashSet<String>()

    @Synchronized override fun strike(playerId: String, points: Int, reason: String, nowUtcSec: Long) {
        strikes.getOrPut(playerId) { ArrayList() }.add(Strike(points, nowUtcSec, reason))
    }

    @Synchronized override fun points(playerId: String, nowUtcSec: Long): Int =
        strikes[playerId]?.filter { nowUtcSec - it.atUtcSec < decaySec }?.sumOf { it.points } ?: 0

    @Synchronized override fun isShadowed(playerId: String, nowUtcSec: Long): Boolean =
        playerId in pinned || points(playerId, nowUtcSec) >= threshold

    @Synchronized override fun pin(playerId: String) { pinned.add(playerId) }
    @Synchronized override fun clear(playerId: String) { pinned.remove(playerId); strikes.remove(playerId) }
}

enum class GrantResult { GRANTED, DUPLICATE, OVER_CAP, REJECTED }

/**
 * Daily attempts per (player, seed): the first run is free, each confirmed rewarded ad adds one, up to [maxAdAttempts].
 * Grants come from the ad network's server-to-server callback; a run that arrives before its grant waits (LIMIT_PENDING).
 */
interface AttemptLedger {
    fun grantAdAttempt(playerId: String, seedId: String, eventId: String): GrantResult

    /** True when [runId] already holds an attempt or one is still free. */
    fun available(playerId: String, seedId: String, runId: String): Boolean

    /** Idempotent per run id. False when no attempt is left. */
    fun consume(playerId: String, seedId: String, runId: String): Boolean
}

class InMemoryAttemptLedger(private val maxAdAttempts: Int = 5) : AttemptLedger {
    private class Day { val events = HashSet<String>(); var grants = 0; val runs = LinkedHashSet<String>() }
    private val days = HashMap<String, Day>()
    private fun day(p: String, s: String) = days.getOrPut(p + "|" + s) { Day() }

    @Synchronized override fun grantAdAttempt(playerId: String, seedId: String, eventId: String): GrantResult {
        val d = day(playerId, seedId)
        if (eventId in d.events) return GrantResult.DUPLICATE
        if (d.grants >= maxAdAttempts) return GrantResult.OVER_CAP
        d.events.add(eventId)
        d.grants++
        return GrantResult.GRANTED
    }

    @Synchronized override fun available(playerId: String, seedId: String, runId: String): Boolean {
        val d = day(playerId, seedId)
        return runId in d.runs || d.runs.size < 1 + d.grants
    }

    @Synchronized override fun consume(playerId: String, seedId: String, runId: String): Boolean {
        val d = day(playerId, seedId)
        if (runId in d.runs) return true
        if (d.runs.size >= 1 + d.grants) return false
        d.runs.add(runId)
        return true
    }
}

/** Fixed-window counter per key. [tryAcquire] returns null when allowed, else the seconds until the window ends. */
class FixedWindowLimiter(private val limit: Int, private val windowSec: Long) {
    private class W(var start: Long, var n: Int)
    private val map = HashMap<String, W>()

    @Synchronized fun tryAcquire(key: String, nowUtcSec: Long): Int? {
        val w = map.getOrPut(key) { W(nowUtcSec, 0) }
        if (nowUtcSec - w.start >= windowSec) { w.start = nowUtcSec; w.n = 0 }
        if (w.n >= limit) return (w.start + windowSec - nowUtcSec).toInt().coerceAtLeast(1)
        w.n++
        return null
    }
}
