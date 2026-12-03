package app.arcskip.boards

import java.util.UUID

/** What the upload rule needs to remember between runs. [freeDay] is the UTC day number [freeToday] counts. */
data class UploadStats(val bestFree: Int = 0, val freeDay: Long = -1, val freeToday: Int = 0)

interface UploadStatsStore {
    fun load(): UploadStats
    fun save(s: UploadStats)
}

class InMemoryUploadStatsStore(var stats: UploadStats = UploadStats()) : UploadStatsStore {
    override fun load() = stats
    override fun save(s: UploadStats) { stats = s }
}

/**
 * Where a finished run enters the upload pipeline: applies the client-side upload rule (Daily always; free play only when it
 * ties or beats the personal best, at most 20 a day), gives the run its id, and queues it. The id is made once, here, and
 * stored with the entry, so every retry of the upload carries the same id. Call from a background thread.
 */
class RunRecorder(
    private val worker: OutboxWorker,
    private val stats: UploadStatsStore,
    private val newRunId: () -> String = { UUID.randomUUID().toString() },
) {
    /** The queued run id, or null when the run is not uploaded. */
    @Synchronized
    fun onRunFinished(mode: String, score: Int, streak: Int, canonicalReplayJson: String, nowMs: Long): String? {
        val day = Math.floorDiv(nowMs, 86_400_000L)
        var s = stats.load()
        if (s.freeDay != day) s = s.copy(freeDay = day, freeToday = 0)
        val upload = UploadPlanner.shouldUpload(mode, score, s.bestFree, s.freeToday)
        if (mode == "FREE" && score > s.bestFree) s = s.copy(bestFree = score)
        var id: String? = null
        if (upload) {
            val candidate = newRunId()
            if (worker.enqueue(candidate, mode, canonicalReplayJson, score, streak, nowMs)) {
                id = candidate
                if (mode == "FREE") s = s.copy(freeToday = s.freeToday + 1)
            }
        }
        stats.save(s)
        return id
    }
}
