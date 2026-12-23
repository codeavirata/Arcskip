package app.arcskip.boards

/*
 * The scores this phone keeps for itself (an SQLite database in the app, see ScoreDb). Two jobs:
 *
 *   1. Offline. A run that ends with no connection is not lost: it waits here and is sent the next time the app can reach the server.
 *      The server keeps one score per pilot for each day, week and all time, once for clean runs and once for runs that used a continue, so a
 *      run is worth sending when it is the best of its UTC day among runs of its own kind; what a better one of the same day covers is dropped.
 *   2. The Ranks screen has something true to show without a connection: the pilot's own best runs.
 *
 * Nothing here knows about Android or HTTP: the database and the network are passed in, so the rules below are tested on a desktop JVM.
 */

/**
 * PENDING: the best of its day and waits for a connection. SENT: the server has it. REFUSED: the server said no for good (4xx).
 * SUPERSEDED: it was waiting, then a higher score covered it. LOCAL: kept for the history only (Daily runs, or a Free run below the day's best).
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
) {
    /** True for a run that used a continue: it is ranked on its own board and never competes with the clean ones. */
    val assisted: Boolean get() = revives > 0
}

interface ScoreStore {
    /** False (and nothing stored) when [s] has the same run id as a stored score. */
    fun insert(s: SavedScore): Boolean
    /** Every PENDING score, highest first, oldest first on a tie. */
    fun pending(): List<SavedScore>
    /** The highest score of this kind ([assisted] or clean) the server has accepted among runs finished at or after [sinceUtc], 0 if none. */
    fun sentBest(assisted: Boolean, sinceUtc: Long): Int
    fun setState(runId: String, state: ScoreState)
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

    override fun pending(): List<SavedScore> =
        rows.filter { it.state == ScoreState.PENDING }.sortedWith(compareBy({ -it.score }, { it.createdUtc }))

    override fun sentBest(assisted: Boolean, sinceUtc: Long): Int =
        rows.filter { it.state == ScoreState.SENT && it.assisted == assisted && it.createdUtc >= sinceUtc }.maxOfOrNull { it.score } ?: 0

    override fun setState(runId: String, state: ScoreState) {
        val i = rows.indexOfFirst { it.runId == runId }
        if (i >= 0) rows[i] = rows[i].copy(state = state)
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

/** The boards' periods, the same way the server counts them: UTC days, and weeks that start on Monday. */
object BoardPeriods {
    private const val DAY_MS = 86_400_000L

    fun dayStart(utc: Long): Long = Math.floorDiv(utc, DAY_MS) * DAY_MS

    /** 1 January 1970 was a Thursday, so the Monday of a day is (day + 3) mod 7 days before it. */
    fun weekStart(utc: Long): Long {
        val day = Math.floorDiv(utc, DAY_MS)
        return (day - Math.floorMod(day + 3, 7L)) * DAY_MS
    }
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
    /** An all-time best the app sent before this database existed (older versions kept only that number). */
    private val sentFloor: () -> Int = { 0 },
) {
    /**
     * Keeps a finished run. Returns true when it is queued for the server: a Free run that beats every run of its own kind (clean, or with a
     * continue) sent or waiting from the same UTC day. The best of a day is the least a run must be to matter on any board, so one test covers
     * the day, the week and the all-time board. Daily runs have their own board and never go to this one.
     */
    fun record(run: SavedScore): Boolean {
        val day = BoardPeriods.dayStart(run.createdUtc)
        val sameDay = store.pending().filter { it.assisted == run.assisted && BoardPeriods.dayStart(it.createdUtc) == day }
        val beat = maxOf(store.sentBest(run.assisted, day), sameDay.maxOfOrNull { it.score } ?: 0)
        val queue = run.mode == "FREE" && run.score > beat
        val stored = run.copy(state = if (queue) ScoreState.PENDING else ScoreState.LOCAL)
        if (!store.insert(stored)) return false
        if (queue) for (p in sameDay) store.setState(p.runId, ScoreState.SUPERSEDED)
        store.prune(KEEP_HISTORY)
        return queue
    }

    /** Would [p] still change a board if it was sent at [now]? A day or a week that is over is closed; the all-time board never is. */
    private fun worthSending(p: SavedScore, now: Long): Boolean {
        val day = BoardPeriods.dayStart(now)
        val week = BoardPeriods.weekStart(now)
        val all = maxOf(store.sentBest(p.assisted, 0L), if (p.assisted) 0 else sentFloor())
        return p.score > all ||
            (p.createdUtc >= week && p.score > store.sentBest(p.assisted, week)) ||
            (p.createdUtc >= day && p.score > store.sentBest(p.assisted, day))
    }

    /** Sends the waiting scores, best first. A refusal drops one and the next is tried; no connection stops here. Blocking, call from a worker thread. */
    fun flush(): FlushResult {
        var sent = false
        var tries = 0
        for (p in store.pending()) {
            val now = nowUtc()
            if (!worthSending(p, now)) {
                store.setState(p.runId, ScoreState.SUPERSEDED)
                continue
            }
            if (tries++ >= MAX_PER_FLUSH) return FlushResult.LATER
            when (submit(body(p, now - p.createdUtc > LATE_AFTER_MS))) {
                SubmitResult.ACCEPTED -> { store.setState(p.runId, ScoreState.SENT); sent = true }
                SubmitResult.REJECTED -> store.setState(p.runId, ScoreState.REFUSED)
                SubmitResult.RETRY -> return FlushResult.LATER
            }
        }
        return if (sent) FlushResult.SENT else FlushResult.NOTHING
    }

    fun waiting(): Int = store.pendingCount()

    /** The pilot's best Free runs on this phone, highest first (what the Ranks screen shows with no connection). */
    fun best(limit: Int): List<SavedScore> = store.top(limit, "FREE")

    companion object {
        /** Runs kept for the history beyond the best and the unsent ones. */
        const val KEEP_HISTORY = 100
        /** A score older than this when it is finally sent is "late": the server then looks at when it was played, so it never lands on a day or a week it was not played in. */
        const val LATE_AFTER_MS = 10L * 60_000
        private const val MAX_PER_FLUSH = 6
    }
}
