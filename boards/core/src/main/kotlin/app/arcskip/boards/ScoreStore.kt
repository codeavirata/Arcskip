package app.arcskip.boards

/*
 * The scores this phone keeps for itself (an SQLite database in the app, see ScoreDb). Two jobs:
 *
 *   1. Offline. A run that ends with no connection is not lost: it waits here and is sent the next time the app can reach the server.
 *      Only the best waiting score is worth sending (the board keeps one score per pilot), so a newer, higher one replaces the older.
 *   2. The Ranks screen has something true to show without a connection: the pilot's own best runs.
 *
 * Nothing here knows about Android or HTTP: the database and the network are passed in, so the rules below are tested on a desktop JVM.
 */

/**
 * PENDING: beat everything sent so far and waits for a connection. SENT: the server has it. REFUSED: the server said no for good (4xx).
 * SUPERSEDED: it was waiting, then a higher score took its place. LOCAL: kept for the history only (Daily runs, or a Free run below the best).
 */
enum class ScoreState(val code: Int) {
    PENDING(0), SENT(1), REFUSED(2), SUPERSEDED(3), LOCAL(4);

    companion object {
        fun of(code: Int): ScoreState = values().firstOrNull { it.code == code } ?: LOCAL
    }
}

/** One finished run as the phone keeps it. [replay] is the run's replay JSON ("" when it was too long to keep). */
data class SavedScore(
    val runId: String,
    val mode: String,
    val score: Int,
    val streak: Int,
    val ticks: Int,
    val sim: String,
    val seed: String,
    val revives: Int,
    val createdUtc: Long,
    val replay: String = "",
    val state: ScoreState = ScoreState.LOCAL,
)

interface ScoreStore {
    /** False (and nothing stored) when [s] has the same run id as a stored score. */
    fun insert(s: SavedScore): Boolean
    /** The highest-scoring PENDING score, oldest first on a tie; null when nothing waits. */
    fun pendingBest(): SavedScore?
    /** The highest score the server has accepted from this phone, 0 if none. */
    fun sentBest(): Int
    fun setState(runId: String, state: ScoreState)
    /** Marks every PENDING score except [keepRunId] as SUPERSEDED. */
    fun supersedePending(keepRunId: String)
    /** The best [limit] scores of [mode] (all modes when null), highest first (newest first on a tie). Every state is included except SUPERSEDED. */
    fun top(limit: Int, mode: String? = null): List<SavedScore>
    fun pendingCount(): Int
    /** Keeps the [keep] newest rows that are LOCAL, REFUSED or SUPERSEDED; PENDING and SENT rows are never removed. */
    fun prune(keep: Int)
}

class InMemoryScoreStore : ScoreStore {
    private val rows = ArrayList<SavedScore>()

    override fun insert(s: SavedScore): Boolean {
        if (rows.any { it.runId == s.runId }) return false
        rows.add(s)
        return true
    }

    override fun pendingBest(): SavedScore? =
        rows.filter { it.state == ScoreState.PENDING }.sortedWith(compareBy({ -it.score }, { it.createdUtc })).firstOrNull()

    override fun sentBest(): Int = rows.filter { it.state == ScoreState.SENT }.maxOfOrNull { it.score } ?: 0

    override fun setState(runId: String, state: ScoreState) {
        val i = rows.indexOfFirst { it.runId == runId }
        if (i >= 0) rows[i] = rows[i].copy(state = state)
    }

    override fun supersedePending(keepRunId: String) {
        for (i in rows.indices) if (rows[i].state == ScoreState.PENDING && rows[i].runId != keepRunId) rows[i] = rows[i].copy(state = ScoreState.SUPERSEDED)
    }

    override fun top(limit: Int, mode: String?): List<SavedScore> =
        rows.filter { it.state != ScoreState.SUPERSEDED && (mode == null || it.mode == mode) }.sortedWith(compareBy({ -it.score }, { -it.createdUtc })).take(limit)

    override fun pendingCount(): Int = rows.count { it.state == ScoreState.PENDING }

    override fun prune(keep: Int) {
        val removable = rows.filter { it.state == ScoreState.LOCAL || it.state == ScoreState.REFUSED || it.state == ScoreState.SUPERSEDED }
            .sortedByDescending { it.createdUtc }
        val drop = removable.drop(keep).map { it.runId }.toSet()
        rows.removeAll { it.runId in drop }
    }
}

enum class FlushResult {
    /** Nothing was waiting. */
    NOTHING,
    /** The server took the best waiting score. */
    SENT,
    /** No connection, or the server is busy: the score stays and the next flush tries again. */
    LATER,
}

/**
 * [body] turns a stored score into the request body ([PublicBoardClient.scoreBody] in the app); its second argument says whether the score is
 * late. [submit] sends it. Both are plain functions so the tests need no network.
 */
class ScoreOutbox(
    private val store: ScoreStore,
    private val body: (SavedScore, Boolean) -> String,
    private val submit: (String) -> SubmitResult,
    private val nowUtc: () -> Long = System::currentTimeMillis,
    /** A best the app sent before this database existed (older versions kept only that number). Nothing at or below it is sent again. */
    private val sentFloor: () -> Int = { 0 },
) {
    /**
     * Keeps a finished run. Returns true when it beats every score sent or waiting and so is queued for the server (a Free run only; Daily
     * runs have their own board and never go to this one).
     */
    fun record(run: SavedScore): Boolean {
        val pendingScore = store.pendingBest()?.score ?: 0
        val queue = run.mode == "FREE" && run.score > 0 && run.score > maxOf(store.sentBest(), sentFloor(), pendingScore)
        val stored = run.copy(state = if (queue) ScoreState.PENDING else ScoreState.LOCAL)
        if (!store.insert(stored)) return false
        if (queue) store.supersedePending(run.runId)
        store.prune(KEEP_HISTORY)
        return queue
    }

    /** Sends the best waiting score. A refusal drops it and the next one is tried; no connection stops here. Blocking, call from a worker thread. */
    fun flush(): FlushResult {
        repeat(MAX_PER_FLUSH) {
            val p = store.pendingBest() ?: return FlushResult.NOTHING
            val late = nowUtc() - p.createdUtc > LATE_AFTER_MS
            when (submit(body(p, late))) {
                SubmitResult.ACCEPTED -> {
                    store.setState(p.runId, ScoreState.SENT)
                    store.supersedePending(p.runId)
                    return FlushResult.SENT
                }
                SubmitResult.REJECTED -> store.setState(p.runId, ScoreState.REFUSED)
                SubmitResult.RETRY -> return FlushResult.LATER
            }
        }
        return if (store.pendingCount() > 0) FlushResult.LATER else FlushResult.NOTHING
    }

    fun waiting(): Int = store.pendingCount()

    /** The pilot's best Free runs on this phone, highest first (what the Ranks screen shows with no connection). */
    fun best(limit: Int): List<SavedScore> = store.top(limit, "FREE")

    companion object {
        /** Runs kept for the history beyond the best and the unsent ones. */
        const val KEEP_HISTORY = 100
        /** A score older than this when it is finally sent is "late": it counts for the all-time board only, never for a day or a week it was not played in. */
        const val LATE_AFTER_MS = 10L * 60_000
        private const val MAX_PER_FLUSH = 3
    }
}
