package app.arcskip.boards

import app.arcskip.integrity.IntegrityTokens
import app.arcskip.integrity.TokenResult
import app.arcskip.wire.Json
import app.arcskip.wire.PgsScore
import app.arcskip.wire.ReceiptTag
import app.arcskip.wire.RequestHash
import app.arcskip.wire.RunIds
import app.arcskip.wire.UploadReply
import app.arcskip.wire.UploadStatus

class ClientInfo(val app: String, val build: Int, val abi: String, val form: String)

/** [code] 0 means the request never got an answer (offline, timeout). */
class TransportReply(val code: Int, val body: String?, val retryAfterSec: Int? = null)

interface UploadTransport {
    fun upload(runId: String, envelopeJson: String): TransportReply
    /** Asks the server to re-issue the receipt of an already accepted run (the first one expired before the phone got online). */
    fun refreshReceipt(runId: String): TransportReply
}

interface PgsPort {
    fun submit(boardId: String, packedScore: Long, scoreTag: String): Boolean
}

class PgsBoards(val allTime: String, val daily: String)

class PumpReport(val attempted: Int, val ranked: Int, val retried: Int, val dead: Int, val pgsSubmitted: Int)

/**
 * Drains the outbox (design doc 6.1: "Offline retry, idempotent on the server"). Run it from a background worker on a
 * network constraint; it blocks. Every step is safe to repeat: the server returns the stored result for a repeated
 * run id, and Play Games keeps only the best score per board.
 */
class OutboxWorker(
    private val store: OutboxStore,
    private val transport: UploadTransport,
    private val tokens: IntegrityTokens,
    private val pgs: PgsPort,
    private val boards: PgsBoards,
    private val client: ClientInfo,
) {
    companion object {
        const val MAX_AGE_MS = 72L * 3_600_000
        const val LIMIT_MAX_AGE_MS = 48L * 3_600_000
        const val KEEP_FINISHED_MS = 7L * 86_400_000
        const val MAX_PER_PUMP = 20
        const val MAX_PAYLOAD = 4096
        private val BACKOFF_MS = longArrayOf(30_000, 120_000, 600_000, 1_800_000, 7_200_000, 21_600_000)

        fun backoffMs(attempts: Int): Long = BACKOFF_MS[minOf(maxOf(attempts, 0), BACKOFF_MS.size - 1)]
    }

    /** False if the run was already queued, or the input is not something the server could accept. */
    fun enqueue(runId: String, mode: String, canonicalReplayJson: String, score: Int, streak: Int, nowUtc: Long): Boolean {
        if (!RunIds.isValid(runId) || (mode != "DAILY" && mode != "FREE")) return false
        if (canonicalReplayJson.isEmpty() || canonicalReplayJson.length > MAX_PAYLOAD) return false
        return store.insertIfAbsent(OutboxEntry(runId, mode, canonicalReplayJson, score, streak, nowUtc))
    }

    fun pump(nowUtc: Long): PumpReport {
        var attempted = 0; var ranked = 0; var retried = 0; var dead = 0; var pgsDone = 0
        for (e0 in store.all()) {
            if ((e0.state == EntryState.DONE || e0.state == EntryState.DEAD)) {
                if (nowUtc - e0.finishedUtc > KEEP_FINISHED_MS) store.delete(e0.runId)
                continue
            }
            if (attempted >= MAX_PER_PUMP) break
            if (nowUtc < e0.nextTryUtc) continue
            attempted++
            var e = e0
            if (e.state == EntryState.QUEUED) {
                e = upload(e, nowUtc)
                store.update(e)
                when {
                    e.state == EntryState.DEAD -> dead++
                    e.state == EntryState.QUEUED -> retried++
                    e.state == EntryState.UPLOADED -> ranked++
                }
            }
            if (e.state == EntryState.UPLOADED) {
                val before = e
                e = pgsStep(e, nowUtc)
                store.update(e)
                if (e.pgsAllTime && !before.pgsAllTime) pgsDone++
                if (e.pgsDaily && !before.pgsDaily) pgsDone++
                if (e.state == EntryState.DEAD) dead++
            }
        }
        return PumpReport(attempted, ranked, retried, dead, pgsDone)
    }

    private fun envelope(e: OutboxEntry, tok: TokenResult): String {
        val integrity = when (tok) {
            is TokenResult.Token -> "{\"token\":" + Json.quote(tok.value) + "}"
            is TokenResult.Unavailable -> "{\"error\":" + Json.quote(tok.reason.take(80)) + "}"
        }
        return "{\"client\":{\"abi\":" + Json.quote(client.abi) + ",\"app\":" + Json.quote(client.app) + ",\"build\":" + client.build +
            ",\"form\":" + Json.quote(client.form) + "},\"integrity\":" + integrity + ",\"replay\":" + e.payload + ",\"run_id\":" + Json.quote(e.runId) + "}"
    }

    private fun upload(e: OutboxEntry, now: Long): OutboxEntry {
        val reply = try {
            val tok = try { tokens.token(RequestHash.of(e.payload)) } catch (t: Exception) { TokenResult.Unavailable("token error", true) }
            transport.upload(e.runId, envelope(e, tok))
        } catch (t: Exception) {
            TransportReply(0, null)
        }
        val code = reply.code
        if (code == 200) {
            val r = reply.body?.let { UploadReply.fromJson(it) }
            if (r == null || r.runId != e.runId) return retry(e, now, null, MAX_AGE_MS, "unreadable reply")
            return when (r.status) {
                UploadStatus.RANKED -> {
                    val tag = r.receiptTag
                    if (tag == null || !ReceiptTag.isValidScoreTag(tag)) retry(e, now, null, MAX_AGE_MS, "ranked reply without a usable receipt")
                    else e.copy(state = EntryState.UPLOADED, outcome = Outcome.RANKED, attempts = 0, nextTryUtc = now, receiptTag = tag, receiptExpUtcSec = r.receiptExpiresUtcSec ?: 0, note = "")
                }
                UploadStatus.SAVED -> finish(e, Outcome.SAVED, now, "")
                UploadStatus.UNVERIFIED -> finish(e, Outcome.UNVERIFIED, now, "")
                UploadStatus.INVALID -> finish(e, Outcome.INVALID, now, "")
                UploadStatus.LIMIT_PENDING -> retry(e, now, r.retryAfterSec ?: reply.retryAfterSec, LIMIT_MAX_AGE_MS, "waiting for the extra attempt to be confirmed")
            }
        }
        // Not answered, throttled, server trouble, or an expired login the transport will refresh: try again later.
        if (code == 0 || code == 401 || code == 408 || code == 429 || code in 500..599) return retry(e, now, reply.retryAfterSec, MAX_AGE_MS, "http $code")
        return e.copy(state = EntryState.DEAD, outcome = Outcome.REJECTED, finishedUtc = now, note = "http $code")
    }

    private fun retry(e: OutboxEntry, now: Long, retryAfterSec: Int?, maxAgeMs: Long, note: String): OutboxEntry {
        if (now - e.createdUtc > maxAgeMs) return e.copy(state = EntryState.DEAD, outcome = Outcome.EXPIRED, finishedUtc = now, note = "gave up: $note")
        val wait = maxOf(backoffMs(e.attempts), (retryAfterSec ?: 0).coerceIn(0, 86_400) * 1000L)
        return e.copy(attempts = e.attempts + 1, nextTryUtc = now + wait, note = note)
    }

    private fun finish(e: OutboxEntry, o: Outcome, now: Long, note: String) =
        e.copy(state = EntryState.DONE, outcome = o, finishedUtc = now, note = note)

    /** Submits the packed score with the receipt as the score tag, to the all-time board and, for a Daily run, the daily one. */
    private fun pgsStep(e0: OutboxEntry, now: Long): OutboxEntry {
        var e = e0
        if (e.receiptExpUtcSec in 1..(now / 1000)) {
            val reply = try { transport.refreshReceipt(e.runId) } catch (t: Exception) { TransportReply(0, null) }
            val r = if (reply.code == 200) reply.body?.let { UploadReply.fromJson(it) } else null
            val tag = r?.receiptTag
            if (r != null && r.status == UploadStatus.RANKED && tag != null && ReceiptTag.isValidScoreTag(tag)) {
                e = e.copy(receiptTag = tag, receiptExpUtcSec = r.receiptExpiresUtcSec ?: 0)
            } else {
                return retry(e, now, reply.retryAfterSec, MAX_AGE_MS, "receipt refresh failed").let {
                    if (it.state == EntryState.DEAD) it.copy(state = EntryState.DONE, outcome = Outcome.RANKED, note = "play games submission skipped") else it
                }
            }
        }
        val tag = e.receiptTag ?: return finish(e, Outcome.RANKED, now, "no receipt")
        val packed = PgsScore.pack(e.score, e.streak)
        if (!e.pgsAllTime) e = e.copy(pgsAllTime = safeSubmit(boards.allTime, packed, tag))
        if (e.mode == "DAILY" && !e.pgsDaily) e = e.copy(pgsDaily = safeSubmit(boards.daily, packed, tag))
        val complete = e.pgsAllTime && (e.mode != "DAILY" || e.pgsDaily)
        if (complete) return finish(e, Outcome.RANKED, now, "")
        val r = retry(e, now, null, MAX_AGE_MS, "play games not reachable")
        // The server already has the run; after three days without a Play Games sign-in the entry is closed as ranked.
        return if (r.state == EntryState.DEAD) r.copy(state = EntryState.DONE, outcome = Outcome.RANKED, note = "play games submission skipped") else r
    }

    private fun safeSubmit(board: String, packed: Long, tag: String): Boolean = try { pgs.submit(board, packed, tag) } catch (t: Exception) { false }
}
