package app.arcskip.boards

import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** QUEUED: waiting to upload. UPLOADED: the server accepted it; the Play Games submission is still to do. DONE and DEAD are final. */
enum class EntryState { QUEUED, UPLOADED, DONE, DEAD }

enum class Outcome { PENDING, RANKED, SAVED, UNVERIFIED, INVALID, EXPIRED, REJECTED }

/** One run waiting to be uploaded. [payload] is the canonical replay JSON exactly as it will be hashed and sent. */
data class OutboxEntry(
    val runId: String,
    val mode: String,
    val payload: String,
    val score: Int,
    val streak: Int,
    val createdUtc: Long,
    val state: EntryState = EntryState.QUEUED,
    val outcome: Outcome = Outcome.PENDING,
    val attempts: Int = 0,
    val nextTryUtc: Long = 0,
    val receiptTag: String? = null,
    val receiptExpUtcSec: Long = 0,
    val pgsAllTime: Boolean = false,
    val pgsDaily: Boolean = false,
    val note: String = "",
    val finishedUtc: Long = 0,
)

/** Keyed by run id so a retry never creates a second entry. The Android app backs this with a file or database store. */
interface OutboxStore {
    /** False (and nothing stored) if the run id is already present. */
    fun insertIfAbsent(e: OutboxEntry): Boolean
    fun get(runId: String): OutboxEntry?
    fun update(e: OutboxEntry)
    /** Oldest first. */
    fun all(): List<OutboxEntry>
    fun delete(runId: String)
}

class InMemoryOutboxStore : OutboxStore {
    private val m = LinkedHashMap<String, OutboxEntry>()
    override fun insertIfAbsent(e: OutboxEntry): Boolean {
        if (m.containsKey(e.runId)) return false
        m[e.runId] = e
        return true
    }
    override fun get(runId: String) = m[runId]
    override fun update(e: OutboxEntry) { if (m.containsKey(e.runId)) m[e.runId] = e }
    override fun all(): List<OutboxEntry> = m.values.sortedBy { it.createdUtc }
    override fun delete(runId: String) { m.remove(runId) }
}

/**
 * One small file per run, written to a temporary name and renamed over the real one, so a crash or a power cut leaves
 * either the old entry or the new one and never half of each. A partly written or corrupt file is skipped on load.
 */
class FileOutboxStore(private val dir: File) : OutboxStore {
    init { dir.mkdirs() }

    private fun file(id: String) = File(dir, "$id.run")

    override fun insertIfAbsent(e: OutboxEntry): Boolean {
        require(app.arcskip.wire.RunIds.isValid(e.runId)) { "bad run id" }
        if (file(e.runId).exists()) return false
        write(e)
        return true
    }

    override fun get(runId: String): OutboxEntry? {
        if (!app.arcskip.wire.RunIds.isValid(runId)) return null
        return read(file(runId))
    }

    override fun update(e: OutboxEntry) { if (file(e.runId).exists()) write(e) }

    override fun all(): List<OutboxEntry> =
        (dir.listFiles { f -> f.name.endsWith(".run") } ?: emptyArray()).mapNotNull { read(it) }.sortedWith(compareBy({ it.createdUtc }, { it.runId }))

    override fun delete(runId: String) {
        if (app.arcskip.wire.RunIds.isValid(runId)) file(runId).delete()
    }

    private fun write(e: OutboxEntry) {
        val tmp = File(dir, "${e.runId}.tmp")
        tmp.writeText(encode(e), StandardCharsets.UTF_8)
        Files.move(tmp.toPath(), file(e.runId).toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }

    private fun read(f: File): OutboxEntry? = try {
        if (f.exists()) decode(f.readText(StandardCharsets.UTF_8)) else null
    } catch (t: Exception) {
        null
    }

    companion object {
        private fun esc(s: String): String = s.replace("\\", "\\\\").replace("\n", "\\n").replace("\r", "\\r")
        private fun unesc(s: String): String {
            val sb = StringBuilder(s.length)
            var i = 0
            while (i < s.length) {
                val c = s[i++]
                if (c != '\\') { sb.append(c); continue }
                if (i >= s.length) throw IllegalArgumentException("dangling escape")
                when (val n = s[i++]) {
                    '\\' -> sb.append('\\')
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    else -> throw IllegalArgumentException("bad escape \\$n")
                }
            }
            return sb.toString()
        }

        fun encode(e: OutboxEntry): String {
            val sb = StringBuilder("arcskip-outbox 1\n")
            fun kv(k: String, v: Any?) { sb.append(k).append('=').append(esc(v?.toString() ?: "")).append('\n') }
            kv("runId", e.runId); kv("mode", e.mode); kv("score", e.score); kv("streak", e.streak); kv("created", e.createdUtc)
            kv("state", e.state); kv("outcome", e.outcome); kv("attempts", e.attempts); kv("next", e.nextTryUtc)
            kv("tag", e.receiptTag); kv("tagExp", e.receiptExpUtcSec); kv("pgsAll", e.pgsAllTime); kv("pgsDaily", e.pgsDaily)
            kv("note", e.note); kv("finished", e.finishedUtc)
            kv("payload", e.payload)
            sb.append("end\n") // a truncated file has no end marker and is rejected
            return sb.toString()
        }

        fun decode(text: String): OutboxEntry {
            val lines = text.split('\n')
            require(lines[0] == "arcskip-outbox 1") { "unknown file" }
            require(lines.size >= 2 && lines[lines.size - 2] == "end" && lines.last().isEmpty()) { "truncated" }
            val m = HashMap<String, String>()
            for (i in 1 until lines.size - 2) {
                val l = lines[i]
                val eq = l.indexOf('=')
                require(eq > 0) { "bad line" }
                m[l.substring(0, eq)] = unesc(l.substring(eq + 1))
            }
            fun s(k: String) = m[k] ?: throw IllegalArgumentException("missing $k")
            return OutboxEntry(
                runId = s("runId"), mode = s("mode"), payload = s("payload"), score = s("score").toInt(), streak = s("streak").toInt(),
                createdUtc = s("created").toLong(), state = EntryState.valueOf(s("state")), outcome = Outcome.valueOf(s("outcome")),
                attempts = s("attempts").toInt(), nextTryUtc = s("next").toLong(), receiptTag = s("tag").ifEmpty { null },
                receiptExpUtcSec = s("tagExp").toLong(), pgsAllTime = s("pgsAll").toBoolean(), pgsDaily = s("pgsDaily").toBoolean(),
                note = s("note"), finishedUtc = s("finished").toLong(),
            )
        }
    }
}

/** The client-side upload rule: every Daily run goes up; free play only when it ties or beats the personal best, at most 20 a day. */
object UploadPlanner {
    const val MAX_FREE_PER_DAY = 20

    fun shouldUpload(mode: String, score: Int, bestFreeScore: Int, freeUploadsToday: Int): Boolean = when (mode) {
        "DAILY" -> score > 0
        "FREE" -> score > 0 && score >= bestFreeScore && freeUploadsToday < MAX_FREE_PER_DAY
        else -> false
    }
}

object Percentile {
    /** "Top 3.4%": (rank0 + 1) / total, rounded UP so nobody is flattered; one decimal below 10%, whole percent above. */
    fun label(rank0: Long, total: Long): String {
        if (total <= 0 || rank0 < 0) return ""
        val r = minOf(rank0 + 1, total)
        val tenths = (r * 1000 + total - 1) / total // ceil of tenths of a percent
        if (tenths >= 1000) return "Top 100%"
        if (tenths < 100) return "Top ${tenths / 10}.${tenths % 10}%"
        return "Top ${(tenths + 9) / 10}%"
    }
}
