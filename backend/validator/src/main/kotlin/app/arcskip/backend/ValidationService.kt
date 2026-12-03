package app.arcskip.backend

import app.arcskip.replay.ReplayCodec
import app.arcskip.replay.ReplayData
import app.arcskip.replay.ReplayVerifier
import app.arcskip.sim.Sim
import app.arcskip.wire.Json
import app.arcskip.wire.JsonException
import app.arcskip.wire.PgsScore
import app.arcskip.wire.RankedRun
import app.arcskip.wire.ReceiptTag
import app.arcskip.wire.RequestHash
import app.arcskip.wire.RunIds
import app.arcskip.wire.RunSink
import app.arcskip.wire.UploadReply
import app.arcskip.wire.UploadStatus
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.LongAdder

class ServiceConfig(
    val trust: TrustConfig,
    val behaviour: BehaviourConfig = BehaviourConfig(),
    val minBuild: Int = 1,
    val maxBodyBytes: Int = 16_384,
    val maxTokenChars: Int = 8_192,
    val receiptTtlSec: Long = 72 * 3600L,
    val uploadsPerHour: Int = 60,
    /** A re-run that does not reproduce the claim. Two of these inside the decay window shadow-ban a player (threshold 4). */
    val strikeMismatch: Int = 2,
    /** A verdict that is about some other request (wrong hash, package or age) or a token Google calls invalid. */
    val strikeBinding: Int = 1,
    val strikeBehaviour: Int = 1,
    val strikeDuplicate: Int = 1,
    /** Identical replays from two players are only suspicious above this score (empty runs are identical for everyone). */
    val duplicateMinScore: Int = 15,
    val limitRetrySec: Int = 300,
    val integrityRetrySec: Int = 30,
)

/** One HTTP-shaped answer. Run outcomes are always 200 with an [UploadReply]; 4xx/5xx mean "not judged". */
class UploadResponse(val http: Int, val reply: UploadReply?, val error: String? = null, val retryAfterSec: Int? = null) {
    fun body(): String = reply?.toJson() ?: ("{\"error\":" + Json.quote(error ?: "error") + "}")
}

/**
 * The upload pipeline (design doc 6.2): rate limit and shape, seed window, attempt check, integrity verdict, exact
 * re-run, behavioural checks, then status, receipt and hand-off to the boards. Nothing here trusts the phone: the score
 * a player sees ranked is the score this server computed itself.
 */
class ValidationService(
    private val cfg: ServiceConfig,
    private val nowUtcSec: () -> Long,
    private val seeds: HmacSeedResolver,
    private val integrity: IntegrityDecoder,
    private val runs: RunStore,
    private val shadow: ShadowStore,
    private val attempts: AttemptLedger,
    private val receipts: ReceiptBook,
    private val receiptSecret: ByteArray,
    private val sink: RunSink = RunSink { },
    private val newRid: () -> ByteArray = { ByteArray(8).also { SecureRandom().nextBytes(it) } },
) {
    init { require(receiptSecret.size >= 16) { "receipt secret too short" } }

    private val limiter = FixedWindowLimiter(cfg.uploadsPerHour, 3600)
    private val sims = ThreadLocal.withInitial { Sim() }
    private val counters = ConcurrentHashMap<String, LongAdder>()
    private val undelivered = java.util.ArrayDeque<RankedRun>()

    fun counter(name: String): Long = counters[name]?.sum() ?: 0L
    private fun count(name: String) { counters.computeIfAbsent(name) { LongAdder() }.increment() }

    fun handleUpload(playerId: String, body: String): UploadResponse {
        val now = nowUtcSec()
        limiter.tryAcquire(playerId, now)?.let { count("rate_limited"); return UploadResponse(429, null, "rate_limited", it) }
        if (body.length > cfg.maxBodyBytes) return bad(413, "too_large")
        val parsed = try { Json.parseObject(body) } catch (e: JsonException) { return bad(400, "bad_json") }
        val root = parsed.root
        val runId = root["run_id"] as? String
        if (runId == null || !RunIds.isValid(runId)) return bad(400, "bad_run_id")

        runs.get(playerId, runId)?.let { count("replayed_upload"); return UploadResponse(200, replyFor(it)) }

        @Suppress("UNCHECKED_CAST")
        val client = root["client"] as? Map<String, Any?> ?: return bad(400, "no_client")
        if (client["app"] != cfg.trust.expectedPackage) return bad(400, "wrong_app")
        val build = client["build"] as? Long ?: return bad(400, "no_build")
        if (build < cfg.minBuild) return reject(playerId, runId, now, RunStatus.REJECTED_SHAPE, "build_too_old", null)

        val raw = parsed.raw(body, "replay") ?: return bad(400, "no_replay")
        val r = ReplayCodec.decode(raw) ?: return reject(playerId, runId, now, RunStatus.REJECTED_SHAPE, "undecodable", null)
        if (ReplayCodec.encode(r) != raw) return reject(playerId, runId, now, RunStatus.REJECTED_SHAPE, "not_canonical", r)
        val hash = RequestHash.of(raw)
        check(hash == ReplayCodec.integrityRequestHash(raw)) { "request hash implementations disagree" }

        when (seeds.check(r.seedId)) {
            SeedCheck.OK -> {}
            SeedCheck.MALFORMED -> return reject(playerId, runId, now, RunStatus.REJECTED_SHAPE, "bad_seed", r)
            SeedCheck.FUTURE -> return reject(playerId, runId, now, RunStatus.REJECTED_SHAPE, "seed_not_yet_valid", r)
            SeedCheck.EXPIRED -> return reject(playerId, runId, now, RunStatus.REJECTED_SHAPE, "seed_expired", r)
        }
        val daily = r.mode == ReplayData.MODE_DAILY
        if (daily != r.seedId.startsWith("D")) return reject(playerId, runId, now, RunStatus.REJECTED_SHAPE, "mode_seed_mismatch", r)
        if (daily && !attempts.available(playerId, r.seedId, runId)) return limitPending(runId, r)

        val integ = integrity.let { dec ->
            val integrityObj = root["integrity"] as? Map<*, *>
            val token = integrityObj?.get("token") as? String
            if (token != null && token.length > cfg.maxTokenChars) return bad(413, "token_too_large")
            IntegrityClassifier.classify(cfg.trust, dec, token, integrityObj?.get("error") as? String, hash, now * 1000)
        }
        if (integ is Trust.Retry) { count("integrity_unavailable"); return UploadResponse(503, null, "integrity_unavailable", cfg.integrityRetrySec) }

        val collector = BehaviourCollector()
        val res = ReplayVerifier.verify(r, seeds, null, sims.get(), collector::onStep)
        when (res.status) {
            ReplayVerifier.Status.REJECTED_SHAPE -> return reject(playerId, runId, now, RunStatus.REJECTED_SHAPE, "shape: " + res.reason, r)
            ReplayVerifier.Status.REJECTED_MISMATCH -> {
                shadow.strike(playerId, cfg.strikeMismatch, "mismatch", now)
                return reject(playerId, runId, now, RunStatus.REJECTED_MISMATCH, res.reason, r)
            }
            ReplayVerifier.Status.ACCEPTED -> {}
        }

        val flags = ArrayList<String>(4)
        if (integ is Trust.Weak) {
            for (w in integ.reasons) flags += "i:$w"
            if (integ.bindingBroken) shadow.strike(playerId, cfg.strikeBinding, "integrity_binding", now)
        }
        val report = Behaviour.evaluate(cfg.behaviour, r.taps, collector)
        if (report.flags.isNotEmpty()) {
            for (f in report.flags) flags += "b:$f"
            shadow.strike(playerId, cfg.strikeBehaviour, "behaviour", now)
        }
        if (r.endScore >= cfg.duplicateMinScore && runs.claimReplay(hash, playerId) != playerId) {
            flags += "dup_replay"
            shadow.strike(playerId, cfg.strikeDuplicate, "duplicate_replay", now)
        }
        val banned = shadow.isShadowed(playerId, now)
        if (banned) flags += "shadowed"

        if (daily && !attempts.consume(playerId, r.seedId, runId)) return limitPending(runId, r)

        val quarantined = flags.isNotEmpty()
        val status = if (quarantined) RunStatus.QUARANTINED else RunStatus.ACCEPTED
        val rid = if (r.endScore > 0) newRid() else null
        val exp = now + cfg.receiptTtlSec
        val rec = runs.putIfAbsent(
            RunRecord(playerId, runId, status, if (quarantined) flags.joinToString(",") else "ok", flags, r.seedId, r.mode, r.endScore, r.endStreak, rid, if (rid != null) exp else 0, now),
        )
        if (rec.receiptRid === rid && rid != null) {
            receipts.put(ReceiptRecord(hex(rid), playerId, runId, PgsScore.pack(r.endScore, r.endStreak), r.seedId, r.mode, quarantined))
            deliver(RankedRun(playerId, runId, r.mode, r.seedId, r.endScore, r.endStreak, now, quarantined, banned, sims.get().hostIdx))
        }
        count(if (quarantined) "quarantined" else "accepted")
        return UploadResponse(200, replyFor(rec))
    }

    /** A fresh receipt for a run this player already uploaded (the old one expired before Play Games was reachable). */
    fun refreshReceipt(playerId: String, runId: String): UploadResponse {
        val now = nowUtcSec()
        limiter.tryAcquire(playerId, now)?.let { return UploadResponse(429, null, "rate_limited", it) }
        if (!RunIds.isValid(runId)) return bad(400, "bad_run_id")
        val rec = runs.get(playerId, runId) ?: return bad(404, "unknown_run")
        if (!rec.ranked || rec.receiptRid == null) return UploadResponse(200, replyFor(rec))
        val exp = now + cfg.receiptTtlSec
        val fresh = RunRecord(rec.playerId, rec.runId, rec.status, rec.reason, rec.flags, rec.seedId, rec.mode, rec.score, rec.streak, rec.receiptRid, exp, rec.receivedUtcSec)
        return UploadResponse(200, replyFor(fresh))
    }

    /** Server-to-server confirmation of a watched rewarded ad that grants one more Daily attempt. */
    fun grantAdAttempt(playerId: String, seedId: String, eventId: String): GrantResult {
        if (seeds.check(seedId) != SeedCheck.OK || !seedId.startsWith("D")) { count("ad_grant_rejected"); return GrantResult.REJECTED }
        val g = attempts.grantAdAttempt(playerId, seedId, eventId)
        count("ad_grant_" + g.name.lowercase())
        return g
    }

    /** Retries runs the boards sink refused earlier. Returns how many are still waiting. */
    fun redeliver(): Int {
        synchronized(undelivered) {
            val n = undelivered.size
            repeat(n) {
                val run = undelivered.poll() ?: return@repeat
                try { sink.onRun(run) } catch (e: Exception) { undelivered.add(run) }
            }
            return undelivered.size
        }
    }

    private fun deliver(run: RankedRun) {
        try { sink.onRun(run) } catch (e: Exception) { count("sink_failed"); synchronized(undelivered) { undelivered.add(run) } }
    }

    private fun replyFor(rec: RunRecord): UploadReply {
        if (!rec.ranked) return UploadReply(rec.runId, UploadStatus.INVALID, 0, 0)
        val rid = rec.receiptRid ?: return UploadReply(rec.runId, UploadStatus.SAVED, rec.score, rec.streak)
        // Quarantined runs are answered exactly like ranked ones, with a receipt that verifies; only the book knows.
        val tag = ReceiptTag.issue(receiptSecret, rid, rec.receiptExpUtcSec, PgsScore.pack(rec.score, rec.streak), rec.playerId)
        return UploadReply(rec.runId, UploadStatus.RANKED, rec.score, rec.streak, tag, rec.receiptExpUtcSec)
    }

    private fun limitPending(runId: String, r: ReplayData): UploadResponse {
        count("limit_pending")
        return UploadResponse(200, UploadReply(runId, UploadStatus.LIMIT_PENDING, r.endScore, r.endStreak, retryAfterSec = cfg.limitRetrySec))
    }

    private fun reject(playerId: String, runId: String, now: Long, status: RunStatus, reason: String, r: ReplayData?): UploadResponse {
        val rec = runs.putIfAbsent(RunRecord(playerId, runId, status, reason, emptyList(), r?.seedId ?: "", r?.mode ?: "", 0, 0, null, 0, now))
        count(if (status == RunStatus.REJECTED_MISMATCH) "rejected_mismatch" else "rejected_shape")
        return UploadResponse(200, replyFor(rec))
    }

    private fun bad(code: Int, error: String): UploadResponse { count("http_$code"); return UploadResponse(code, null, error) }

    companion object {
        fun hex(b: ByteArray): String {
            val sb = StringBuilder(b.size * 2)
            for (x in b) { sb.append("0123456789abcdef"[(x.toInt() shr 4) and 15]); sb.append("0123456789abcdef"[x.toInt() and 15]) }
            return sb.toString()
        }
    }
}
