package app.arcskip.boards

import app.arcskip.integrity.IntegrityTokens
import app.arcskip.integrity.TokenResult
import app.arcskip.testkit.Harness
import app.arcskip.wire.Json
import app.arcskip.wire.PgsScore
import app.arcskip.wire.ReceiptTag
import app.arcskip.wire.RequestHash
import app.arcskip.wire.UploadReply
import app.arcskip.wire.UploadStatus
import java.io.File
import java.nio.file.Files

fun main(): Unit = kotlin.system.exitProcess(BoardsTests.run())

object BoardsTests {
    private val h = Harness("boards tests")
    private val secret = ByteArray(32) { it.toByte() }
    private const val T0 = 1_800_000_000_000L
    private const val PAYLOAD = "{\"end\":{\"score\":42},\"mode\":\"DAILY\",\"v\":1}"

    private fun tag(rid: Int = 1, exp: Long = (T0 / 1000) + 86_400, score: Int = 42, streak: Int = 5) =
        ReceiptTag.issue(secret, ByteArray(8) { rid.toByte() }, exp, PgsScore.pack(score, streak), "p1")

    private fun ranked(id: String, score: Int = 42, streak: Int = 5, exp: Long = (T0 / 1000) + 86_400) =
        TransportReply(200, UploadReply(id, UploadStatus.RANKED, score, streak, tag(1, exp, score, streak), exp).toJson())

    private fun status(id: String, s: UploadStatus, retryAfter: Int? = null) =
        TransportReply(200, UploadReply(id, s, 42, 5, retryAfterSec = retryAfter).toJson())

    private class FakeTransport : UploadTransport {
        val replies = ArrayDeque<TransportReply>()
        val refresh = ArrayDeque<TransportReply>()
        val envelopes = ArrayList<String>()
        var refreshCalls = 0
        override fun upload(runId: String, envelopeJson: String): TransportReply { envelopes.add(envelopeJson); return replies.removeFirstOrNull() ?: TransportReply(0, null) }
        override fun refreshReceipt(runId: String): TransportReply { refreshCalls++; return refresh.removeFirstOrNull() ?: TransportReply(0, null) }
    }

    private class FakePgs : PgsPort {
        val calls = ArrayList<Triple<String, Long, String>>()
        val failBoards = HashSet<String>()
        override fun submit(boardId: String, packedScore: Long, scoreTag: String): Boolean {
            calls.add(Triple(boardId, packedScore, scoreTag))
            return boardId !in failBoards
        }
    }

    private class Rig(val store: OutboxStore = InMemoryOutboxStore(), token: TokenResult = TokenResult.Token("integrity-token-abc")) {
        val transport = FakeTransport()
        val pgs = FakePgs()
        val hashes = ArrayList<String>()
        val tokens = IntegrityTokens { hh -> hashes.add(hh); token }
        val worker = OutboxWorker(store, transport, tokens, pgs, PgsBoards("lb_alltime", "lb_daily"), ClientInfo("1.0.3", 10003, "arm64-v8a", "phone"))
    }

    private fun entry(r: Rig, id: String = "run-00000001") = r.store.get(id)!!

    init {
        h.test("league standing: the server's answer parses; an unplaced player has a division and no rank; garbage is refused") {
            val a = LeagueParser.parse("{\"division\":2,\"division_name\":\"Moon\",\"rank\":3,\"total\":30,\"week\":\"2026W49\"}")!!
            h.eq(a.division, 2, "division"); h.eq(a.divisionName, "Moon", "name"); h.eq(a.rank, 3, "rank"); h.eq(a.total, 30, "total")
            val b = LeagueParser.parse("{\"division\":1,\"division_name\":\"Asteroid\",\"week\":\"2026W49\"}")!!
            h.check(b.rank == null && b.total == null, "unplaced")
            h.check(LeagueParser.parse("{\"division\":1}") == null, "missing fields")
            h.check(LeagueParser.parse("not json") == null && LeagueParser.parse(null) == null, "garbage")
        }

        h.test("enqueue is idempotent and refuses anything the server could not accept") {
            val r = Rig()
            h.check(r.worker.enqueue("run-00000001", "DAILY", PAYLOAD, 42, 5, T0), "first enqueue")
            h.check(!r.worker.enqueue("run-00000001", "DAILY", PAYLOAD, 42, 5, T0 + 1), "same run id again is ignored")
            h.eq(r.store.all().size, 1, "one entry")
            h.check(!r.worker.enqueue("../bad", "DAILY", PAYLOAD, 1, 1, T0), "bad id")
            h.check(!r.worker.enqueue("run-00000002", "DUEL", PAYLOAD, 1, 1, T0), "duels are never uploaded")
            h.check(!r.worker.enqueue("run-00000003", "FREE", "x".repeat(5000), 1, 1, T0), "over the 4 KB cap")
            h.check(!r.worker.enqueue("run-00000004", "FREE", "", 1, 1, T0), "empty payload")
        }

        h.test("happy path: envelope is canonical and byte-exact, token bound to the payload hash, receipt goes to both boards") {
            val r = Rig()
            r.worker.enqueue("run-00000001", "DAILY", PAYLOAD, 42, 5, T0)
            r.transport.replies.add(ranked("run-00000001"))
            val rep = r.worker.pump(T0 + 10)
            h.check(rep.attempted == 1 && rep.ranked == 1 && rep.pgsSubmitted == 2, "report ${rep.attempted}/${rep.ranked}/${rep.pgsSubmitted}")
            val env = r.transport.envelopes.single()
            val p = Json.parseObject(env)
            h.eq(p.raw(env, "replay"), PAYLOAD, "the replay is sent byte for byte, so the server hashes what the phone hashed")
            h.eq(p.root["run_id"], "run-00000001", "run id")
            h.eq((p.root["integrity"] as Map<*, *>)["token"], "integrity-token-abc", "token")
            val client = p.root["client"] as Map<*, *>
            h.check(client["app"] == "1.0.3" && client["build"] == 10003L && client["abi"] == "arm64-v8a" && client["form"] == "phone", "client block")
            h.eq(r.hashes.single(), RequestHash.of(PAYLOAD), "the token was requested for this payload's hash")
            h.check(env.indexOf("\"client\"") < env.indexOf("\"integrity\"") && env.indexOf("\"integrity\"") < env.indexOf("\"replay\"") && env.indexOf("\"replay\"") < env.indexOf("\"run_id\""), "keys sorted")
            val e = entry(r)
            h.check(e.state == EntryState.DONE && e.outcome == Outcome.RANKED && e.pgsAllTime && e.pgsDaily, "done and ranked")
            h.eq(r.pgs.calls.map { it.first }, listOf("lb_alltime", "lb_daily"), "both boards")
            h.check(r.pgs.calls.all { it.second == 42_005L && ReceiptTag.isValidScoreTag(it.third) && it.third.length <= 64 }, "packed score and a legal score tag")
        }

        h.test("a free-play run goes to the all-time board only") {
            val r = Rig()
            r.worker.enqueue("run-00000005", "FREE", PAYLOAD, 42, 5, T0)
            r.transport.replies.add(ranked("run-00000005"))
            r.worker.pump(T0)
            h.eq(r.pgs.calls.map { it.first }, listOf("lb_alltime"), "all-time only")
            h.eq(entry(r, "run-00000005").state, EntryState.DONE, "done")
        }

        h.test("offline: back-off steps 30 s, 2 min, 10 min ...; nothing is sent before the retry time; gives up after 72 h") {
            val r = Rig()
            r.worker.enqueue("run-00000001", "DAILY", PAYLOAD, 42, 5, T0)
            var now = T0
            val waits = longArrayOf(30_000, 120_000, 600_000, 1_800_000, 7_200_000, 21_600_000, 21_600_000)
            for ((i, w) in waits.withIndex()) {
                r.worker.pump(now)
                h.eq(r.transport.envelopes.size, i + 1, "attempt ${i + 1} sent")
                h.eq(entry(r).nextTryUtc, now + w, "wait after attempt ${i + 1}")
                r.worker.pump(now + w - 1)
                h.eq(r.transport.envelopes.size, i + 1, "not sent before the retry time")
                now += w
            }
            h.eq(entry(r).state, EntryState.QUEUED, "still queued")
            r.worker.pump(T0 + 72L * 3_600_000 + 1_000)
            h.check(entry(r).state == EntryState.DEAD && entry(r).outcome == Outcome.EXPIRED, "expired after 72 hours")
        }

        h.test("HTTP codes: throttling and server errors retry, bad requests are final, Retry-After is honoured") {
            val r = Rig()
            r.worker.enqueue("run-00000001", "DAILY", PAYLOAD, 42, 5, T0)
            r.transport.replies.add(TransportReply(429, null, 900))
            r.worker.pump(T0)
            h.eq(entry(r).nextTryUtc, T0 + 900_000, "429 with Retry-After 900 s")
            r.transport.replies.add(TransportReply(503, null))
            r.worker.pump(T0 + 900_000)
            h.eq(entry(r).state, EntryState.QUEUED, "503 retries")
            r.transport.replies.add(TransportReply(401, null))
            r.worker.pump(entry(r).nextTryUtc)
            h.eq(entry(r).state, EntryState.QUEUED, "401 retries (the transport refreshes the login)")
            r.transport.replies.add(TransportReply(400, "bad"))
            r.worker.pump(entry(r).nextTryUtc)
            h.check(entry(r).state == EntryState.DEAD && entry(r).outcome == Outcome.REJECTED, "400 is final")
            val before = r.transport.envelopes.size
            r.worker.pump(T0 + 10_000_000)
            h.eq(r.transport.envelopes.size, before, "dead entries are never sent again")
            val r2 = Rig()
            r2.worker.enqueue("run-00000001", "DAILY", PAYLOAD, 42, 5, T0)
            r2.transport.replies.add(TransportReply(200, "<html>captive portal</html>"))
            r2.worker.pump(T0)
            h.eq(r2.store.get("run-00000001")!!.state, EntryState.QUEUED, "an unreadable 200 is retried, not trusted")
            r2.transport.replies.add(TransportReply(200, UploadReply("some-other-run", UploadStatus.RANKED, 1, 1, tag(), 1).toJson()))
            r2.worker.pump(r2.store.get("run-00000001")!!.nextTryUtc)
            h.eq(r2.store.get("run-00000001")!!.state, EntryState.QUEUED, "a reply for another run is not accepted")
        }

        h.test("final server answers other than RANKED end the entry and never touch Play Games") {
            for ((i, st) in listOf(UploadStatus.SAVED to Outcome.SAVED, UploadStatus.UNVERIFIED to Outcome.UNVERIFIED, UploadStatus.INVALID to Outcome.INVALID).withIndex()) {
                val r = Rig()
                val id = "run-1000000$i"
                r.worker.enqueue(id, "DAILY", PAYLOAD, 42, 5, T0)
                r.transport.replies.add(status(id, st.first))
                r.worker.pump(T0)
                h.check(entry(r, id).state == EntryState.DONE && entry(r, id).outcome == st.second, "${st.first}")
                h.eq(r.pgs.calls.size, 0, "no Play Games call for ${st.first}")
            }
            val r = Rig()
            r.worker.enqueue("run-00000001", "DAILY", PAYLOAD, 42, 5, T0)
            r.transport.replies.add(TransportReply(200, UploadReply("run-00000001", UploadStatus.RANKED, 42, 5).toJson()))
            r.worker.pump(T0)
            h.eq(entry(r).state, EntryState.QUEUED, "RANKED without a receipt is treated as a protocol error")
            h.eq(r.pgs.calls.size, 0, "and submits nothing")
        }

        h.test("extra-attempt pending: waits for the grant, honours retry_after, stops after 48 hours") {
            val r = Rig()
            r.worker.enqueue("run-00000001", "DAILY", PAYLOAD, 42, 5, T0)
            r.transport.replies.add(status("run-00000001", UploadStatus.LIMIT_PENDING, 600))
            r.worker.pump(T0)
            h.check(entry(r).state == EntryState.QUEUED && entry(r).nextTryUtc == T0 + 600_000, "retry in 10 minutes")
            r.transport.replies.add(ranked("run-00000001"))
            r.worker.pump(T0 + 600_000)
            h.eq(entry(r).outcome, Outcome.RANKED, "accepted once the grant arrived")
            val r2 = Rig()
            r2.worker.enqueue("run-00000001", "DAILY", PAYLOAD, 42, 5, T0)
            r2.transport.replies.add(status("run-00000001", UploadStatus.LIMIT_PENDING))
            r2.worker.pump(T0 + 49L * 3_600_000)
            h.check(r2.store.get("run-00000001")!!.state == EntryState.DEAD && r2.store.get("run-00000001")!!.outcome == Outcome.EXPIRED, "expired")
        }

        h.test("no integrity token: the run still uploads, with the reason in the envelope so the server can quarantine it") {
            val r = Rig(token = TokenResult.Unavailable("API_NOT_AVAILABLE", false))
            r.worker.enqueue("run-00000001", "DAILY", PAYLOAD, 42, 5, T0)
            r.transport.replies.add(status("run-00000001", UploadStatus.RANKED).let { ranked("run-00000001") })
            r.worker.pump(T0)
            val env = r.transport.envelopes.single()
            val integ = Json.parseObject(env).root["integrity"] as Map<*, *>
            h.check(integ["token"] == null && integ["error"] == "API_NOT_AVAILABLE", "error recorded, no token")
            val r2 = Rig()
            val w2 = OutboxWorker(r2.store, r2.transport, IntegrityTokens { error("boom") }, r2.pgs, PgsBoards("a", "b"), ClientInfo("1", 1, "x", "phone"))
            w2.enqueue("run-00000001", "DAILY", PAYLOAD, 1, 1, T0)
            r2.transport.replies.add(ranked("run-00000001", 1, 1))
            w2.pump(T0)
            h.eq(r2.transport.envelopes.size, 1, "a throwing token source does not stop the upload")
        }

        h.test("Play Games trouble: the run stays UPLOADED, only the missing board is retried, nothing is sent twice") {
            val r = Rig()
            r.worker.enqueue("run-00000001", "DAILY", PAYLOAD, 42, 5, T0)
            r.transport.replies.add(ranked("run-00000001"))
            r.pgs.failBoards.add("lb_daily")
            r.worker.pump(T0)
            var e = entry(r)
            h.check(e.state == EntryState.UPLOADED && e.pgsAllTime && !e.pgsDaily, "all-time done, daily pending")
            h.eq(r.transport.envelopes.size, 1, "one upload")
            r.pgs.failBoards.clear(); r.pgs.calls.clear()
            r.worker.pump(e.nextTryUtc)
            e = entry(r)
            h.eq(r.pgs.calls.map { it.first }, listOf("lb_daily"), "only the missing board is resubmitted")
            h.check(e.state == EntryState.DONE && e.outcome == Outcome.RANKED, "complete")
            h.eq(r.transport.envelopes.size, 1, "the run was never uploaded again")
            val r2 = Rig()
            r2.worker.enqueue("run-00000001", "FREE", PAYLOAD, 42, 5, T0)
            r2.transport.replies.add(ranked("run-00000001"))
            r2.pgs.failBoards.add("lb_alltime")
            r2.worker.pump(T0)
            r2.worker.pump(T0 + 80L * 3_600_000)
            h.check(r2.store.get("run-00000001")!!.state == EntryState.DONE && r2.store.get("run-00000001")!!.note.contains("skipped"), "closed as ranked after 72 hours without Play Games")
        }

        h.test("an expired receipt is refreshed from the server before it is submitted") {
            val r = Rig()
            r.worker.enqueue("run-00000001", "FREE", PAYLOAD, 42, 5, T0)
            r.transport.replies.add(ranked("run-00000001", exp = (T0 / 1000) + 10))
            r.pgs.failBoards.add("lb_alltime")
            r.worker.pump(T0)
            val old = entry(r).receiptTag
            r.pgs.failBoards.clear(); r.pgs.calls.clear()
            val fresh = tag(9, (T0 / 1000) + 999_999)
            r.transport.refresh.add(TransportReply(200, UploadReply("run-00000001", UploadStatus.RANKED, 42, 5, fresh, (T0 / 1000) + 999_999).toJson()))
            r.worker.pump(T0 + 3_600_000)
            h.eq(r.transport.refreshCalls, 1, "refreshed once")
            h.eq(r.pgs.calls.single().third, fresh, "the new receipt is the one submitted")
            h.check(fresh != old, "different tag")
            val r2 = Rig()
            r2.worker.enqueue("run-00000001", "FREE", PAYLOAD, 42, 5, T0)
            r2.transport.replies.add(ranked("run-00000001", exp = (T0 / 1000) + 10))
            r2.pgs.failBoards.add("lb_alltime")
            r2.worker.pump(T0)
            r2.pgs.failBoards.clear(); r2.pgs.calls.clear()
            r2.worker.pump(T0 + 3_600_000)
            h.eq(r2.pgs.calls.size, 0, "if the refresh fails nothing is submitted with a stale receipt")
        }

        h.test("finished entries are pruned after a week; pending ones never are") {
            val r = Rig()
            r.worker.enqueue("run-00000001", "FREE", PAYLOAD, 42, 5, T0)
            r.transport.replies.add(status("run-00000001", UploadStatus.SAVED))
            r.worker.pump(T0)
            r.worker.enqueue("run-00000002", "FREE", PAYLOAD, 42, 5, T0)
            r.worker.pump(T0 + 6L * 86_400_000)
            h.check(r.store.get("run-00000001") != null, "kept for a week")
            r.worker.pump(T0 + 8L * 86_400_000)
            h.check(r.store.get("run-00000001") == null, "pruned")
            h.check(r.store.get("run-00000002") != null, "the pending one is still there")
        }

        h.test("file store: round trip with awkward text, idempotent insert, survives a restart, ignores torn and corrupt files") {
            val dir = Files.createTempDirectory("outbox").toFile()
            try {
                val s = FileOutboxStore(dir)
                val nasty = "line1\nline2\\n=\r\nend\n=x"
                val e = OutboxEntry("run-00000001", "DAILY", PAYLOAD, 42, 5, T0, note = nasty, receiptTag = tag())
                h.check(s.insertIfAbsent(e), "insert")
                h.check(!s.insertIfAbsent(e.copy(score = 1)), "second insert refused")
                h.eq(s.get("run-00000001"), e, "exact round trip, newlines and backslashes included")
                val e2 = e.copy(state = EntryState.UPLOADED, outcome = Outcome.RANKED, attempts = 3, pgsAllTime = true)
                s.update(e2)
                h.eq(FileOutboxStore(dir).get("run-00000001"), e2, "a new store instance (app restart) sees the update")
                s.update(e2.copy(runId = "run-00000009"))
                h.eq(s.get("run-00000009"), null, "update never creates")
                File(dir, "run-00000002.run").writeText("arcskip-outbox 1\nrunId=run-00000002\nmode=FREE\n")
                File(dir, "run-00000003.run").writeText("garbage")
                File(dir, "run-00000004.tmp").writeText("half written")
                h.eq(s.all().map { it.runId }, listOf("run-00000001"), "torn and corrupt files are skipped, tmp files ignored")
                h.eq(s.get("../../etc/passwd"), null, "path tricks do nothing")
                val enc = FileOutboxStore.encode(e)
                var torn = false
                try { FileOutboxStore.decode(enc.substring(0, enc.length - 6)) } catch (x: IllegalArgumentException) { torn = true }
                h.check(torn, "a file cut short is rejected")
                s.delete("run-00000001")
                h.eq(s.all().size, 0, "delete")
                // a worker resumes where the last process stopped
                val r = Rig(FileOutboxStore(dir))
                r.worker.enqueue("run-00000011", "FREE", PAYLOAD, 42, 5, T0)
                r.transport.replies.add(TransportReply(503, null))
                r.worker.pump(T0)
                val r2 = Rig(FileOutboxStore(dir))
                r2.transport.replies.add(ranked("run-00000011"))
                r2.worker.pump(T0 + 30_000)
                h.eq(r2.store.get("run-00000011")!!.outcome, Outcome.RANKED, "the second process finished the job")
            } finally {
                dir.deleteRecursively()
            }
        }

        h.test("upload planner and percentile label") {
            h.check(UploadPlanner.shouldUpload("DAILY", 1, 999, 99), "every Daily run goes up")
            h.check(!UploadPlanner.shouldUpload("DAILY", 0, 0, 0), "a zero score is not worth sending")
            h.check(UploadPlanner.shouldUpload("FREE", 30, 30, 0), "ties the best")
            h.check(!UploadPlanner.shouldUpload("FREE", 29, 30, 0), "below the best")
            h.check(!UploadPlanner.shouldUpload("FREE", 99, 30, UploadPlanner.MAX_FREE_PER_DAY), "daily free cap")
            h.check(!UploadPlanner.shouldUpload("DUEL", 99, 0, 0), "duel never")
            h.eq(Percentile.label(33, 1000), "Top 3.4%", "rank 34 of 1000")
            h.eq(Percentile.label(0, 1000), "Top 0.1%", "first of 1000 rounds up to 0.1")
            h.eq(Percentile.label(0, 1), "Top 100%", "alone")
            h.eq(Percentile.label(99, 1000), "Top 10%", "ten percent")
            h.eq(Percentile.label(104, 1000), "Top 11%", "10.5 rounds up")
            h.eq(Percentile.label(5, 0), "", "empty board")
            h.eq(Percentile.label(5000, 1000), "Top 100%", "rank beyond the total is capped")
        }

        h.test("session manager: caches, refreshes near expiry, survives a server outage, forgets on invalidate, parses replies strictly") {
            var now = 1_000_000L
            var logins = 0
            var serverUp = true
            var codeOk = true
            val login: (String) -> LoginReply? = { c -> logins++; if (serverUp) LoginReply("tok-$c-$logins", 10 * 86_400L) else null }
            val store = InMemorySessionStore()
            val m = SessionManager({ if (codeOk) "code" else null }, login, store, { now })
            h.eq(m.token(), "tok-code-1", "first sign-in"); h.eq(m.token(), "tok-code-1", "cached"); h.eq(logins, 1, "one login")
            now += 8 * 86_400L
            h.eq(m.token(), "tok-code-1", "two days left: used as is"); h.eq(logins, 1, "no login yet")
            now += 86_400L + 1
            h.eq(m.token(), "tok-code-2", "under a day left: replaced"); h.eq(logins, 2, "second login")
            now += 9 * 86_400L + 100
            serverUp = false
            h.eq(m.token(), "tok-code-2", "server down, token still valid for a few hours: kept"); 
            now += 86_400L
            h.eq(m.token(), null, "server down and the token has expired: signed out")
            serverUp = true; codeOk = false
            h.eq(m.token(), null, "no Play Games auth code: nothing to log in with")
            codeOk = true
            h.eq(m.token(), "tok-code-5", "signed in again once possible (logins 3 and 4 were refused while the server was down)")
            m.invalidate(); h.eq(store.load(), null, "invalidate forgets the token")
            h.eq(SessionManager({ throw IllegalStateException("x") }, login, InMemorySessionStore(), { now }).token(), null, "a throwing code source is 'not signed in'")
            h.eq(SessionManager({ "c" }, { throw IllegalStateException("x") }, InMemorySessionStore(), { now }).token(), null, "a throwing login is 'not signed in'")
            h.check(LoginParser.parse("{\"expires_in\":5,\"token\":\"t\"}") != null, "good reply")
            h.eq(LoginParser.parse("{\"expires_in\":5,\"player_id\":\"p9\",\"token\":\"t\"}")!!.playerId, "p9", "player id carried")
            h.eq(LoginParser.parse("{\"expires_in\":5,\"player_id\":\"\",\"token\":\"t\"}")!!.playerId, null, "empty player id ignored")
            val withId = SessionManager({ "c" }, { LoginReply("t", 10 * 86_400L, "p9") }, InMemorySessionStore(), { now })
            withId.token(); h.eq(withId.playerId(), "p9", "the manager remembers whose session it is")
            for (bad in listOf(null, "", "{", "{}", "{\"token\":\"t\"}", "{\"token\":\"\",\"expires_in\":5}", "{\"token\":\"t\",\"expires_in\":0}", "{\"token\":3,\"expires_in\":5}"))
                h.check(LoginParser.parse(bad) == null, "rejects ${bad ?: "null"}")
        }

        h.test("http transport: refuses cleartext and trailing slashes, and never sends a bad run id to the server") {
            val none = object : SessionSource { override fun token(): String? = null; override fun invalidate() {} }
            h.check(runCatching { HttpUploadTransport("http://x.test", none) }.isFailure, "cleartext")
            h.check(runCatching { HttpUploadTransport("https://x.test/", none) }.isFailure, "trailing slash")
            h.check(runCatching { HttpLogin("http://x.test") }.isFailure, "cleartext login")
            h.eq(HttpUploadTransport("https://x.test", none).refreshReceipt("../x").code, 400, "path-like run id")
            h.eq(HttpUploadTransport("https://x.test", none).upload("a-run-0001", "{}").code, 401, "no session")
        }

        h.test("run recorder: Daily always uploads, free play only at or above the personal best and at most 20 a day, ids are made once") {
            val store = InMemoryOutboxStore()
            val worker = OutboxWorker(store, FakeTransport(), IntegrityTokens { TokenResult.Unavailable("none", false) }, object : PgsPort { override fun submit(boardId: String, packedScore: Long, scoreTag: String) = true }, PgsBoards("A", "D"), ClientInfo("app.arcskip", 1, "x", "phone"))
            var n = 0
            val stats = InMemoryUploadStatsStore()
            val rec = RunRecorder(worker, stats, { "run-%06d".format(++n) })
            val day = 86_400_000L * 20_000
            fun free(score: Int, t: Long = day) = rec.onRunFinished("FREE", score, 3, PAYLOAD, t)
            h.eq(free(10), "run-000001", "first free run uploads"); h.eq(stats.stats.bestFree, 10, "best remembered")
            h.eq(free(7), null, "below the best: not uploaded"); h.eq(free(10), "run-000002", "a tie uploads"); h.eq(free(12), "run-000003", "a new best uploads")
            h.eq(free(0), null, "score 0 never uploads"); h.eq(rec.onRunFinished("DAILY", 0, 0, PAYLOAD, day), null, "daily score 0")
            h.eq(rec.onRunFinished("DAILY", 4, 1, PAYLOAD, day), "run-000004", "daily runs always upload, even a bad one")
            h.eq(rec.onRunFinished("DUEL", 50, 5, PAYLOAD, day), null, "unknown mode")
            var up = 4
            for (i in 1..30) { val id = free(13 + i); if (id != null) up++ }
            h.eq(stats.stats.freeToday, UploadPlanner.MAX_FREE_PER_DAY, "the day's free uploads are capped"); h.eq(store.all().count { it.mode == "FREE" }, UploadPlanner.MAX_FREE_PER_DAY, "queued free runs")
            h.eq(free(999), null, "over the cap even for a record"); h.eq(stats.stats.bestFree, 999, "the record is still remembered")
            h.eq(free(1000, day + 86_400_000L), "run-%06d".format(n), "the next UTC day starts a new count"); h.eq(stats.stats.freeToday, 1, "count restarted")
            h.eq(rec.onRunFinished("FREE", 2000, 1, "x".repeat(5000), day + 86_400_000L), null, "an oversized replay is refused and not counted"); h.eq(stats.stats.freeToday, 1, "not counted")
            h.check(store.all().all { app.arcskip.wire.RunIds.isValid(it.runId) }, "every id is valid on the wire")
            h.eq(store.all().map { it.runId }.toSet().size, store.all().size, "ids are unique")
            h.check(app.arcskip.wire.RunIds.isValid(RunRecorder(worker, InMemoryUploadStatsStore()).let { r -> r.onRunFinished("DAILY", 1, 0, PAYLOAD, 5L)!! }), "the default id generator makes valid ids")
        }
        h.test("public board: the feedback body is valid JSON, clamps stars and the comment length, and escapes quotes and newlines") {
            val root = Json.parseObject(PublicBoardClient.feedbackBody("p1", 9, "Great \"game\"\nmore levels " + "x".repeat(700), 5)).root
            h.eq(root["stars"], 5L, "stars are clamped to 5")
            h.eq((root["comment"] as String).length <= 600, true, "the comment is cut to 600 characters")
            h.check((root["comment"] as String).startsWith("Great \"game\"\nmore"), "quotes and newlines survive the round trip")
            h.eq(Json.parseObject(PublicBoardClient.feedbackBody("p1", 0, "", 5)).root["stars"], 1L, "stars are at least 1")
            h.eq(root["build"], 5L, "the build is sent")
        }

        h.test("public board client: reads a board and the player's own line, sends a score body, and sorts failures into rejected, retry and offline") {
            val posted = ArrayList<String>()
            var scoreCode = 200
            var queries = ArrayList<String>()
            val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
            server.createContext("/api/leaderboard") { x ->
                queries.add(x.requestURI.rawQuery ?: "")
                val body = "{\"entries\":[{\"rank\":1,\"name\":\"Nova\",\"score\":120},{\"rank\":2,\"name\":\"Kite\",\"score\":98}],\"me\":{\"rank\":57,\"name\":\"Me\",\"score\":12},\"total\":812}".toByteArray()
                x.sendResponseHeaders(200, body.size.toLong()); x.responseBody.use { it.write(body) }
            }
            server.createContext("/api/score") { x ->
                posted.add(x.requestBody.readBytes().toString(Charsets.UTF_8))
                val body = "{\"ok\":true}".toByteArray()
                x.sendResponseHeaders(scoreCode, body.size.toLong()); x.responseBody.use { it.write(body) }
            }
            server.start()
            try {
                val c = PublicBoardClient("http://127.0.0.1:" + server.address.port, allowCleartext = true)
                val r = c.top("week", "p 1", 10)
                h.check(r is BoardFetch.Ok, "a board came back")
                val b = (r as BoardFetch.Ok).board
                h.eq(b.rows.size, 2, "two rows")
                h.eq(b.rows[0].name, "Nova", "first row")
                h.eq(b.rows[0].score, 120, "its score")
                h.eq(b.me?.rank, 57, "my line")
                h.eq(b.total, 812, "total pilots")
                h.check(queries[0].contains("scope=week") && queries[0].contains("limit=10") && queries[0].contains("player=p+1"), "the query is encoded")
                val body = PublicBoardClient.scoreBody("p1", "Nova \"X\"", 12, 3, 4000, "s2", "Gabc", 5, "{\"v\":1}")
                h.eq(c.submit(body), SubmitResult.ACCEPTED, "accepted")
                h.eq(Json.parseObject(posted[0]).root["name"], "Nova \"X\"", "the body is valid JSON and quotes survive")
                h.eq(Json.parseObject(posted[0]).root["replay"], "{\"v\":1}", "the replay travels as a string")
                scoreCode = 400
                h.eq(c.submit(body), SubmitResult.REJECTED, "a 400 is final")
                scoreCode = 503
                h.eq(c.submit(body), SubmitResult.RETRY, "a 503 is tried again later")
                scoreCode = 429
                h.eq(c.submit(body), SubmitResult.RETRY, "so is a 429")
            } finally {
                server.stop(0)
            }
            val dead = PublicBoardClient("http://127.0.0.1:1", allowCleartext = true, connectMs = 500, readMs = 500)
            h.check(dead.top("all", "p1") is BoardFetch.Failed, "an unreachable server is a failure, not a crash")
            h.eq(dead.submit("{}"), SubmitResult.RETRY, "and a submit is retried later")
            h.check(try { PublicBoardClient("http://example.com"); false } catch (e: IllegalArgumentException) { true }, "cleartext is refused by default")
            h.check(try { BoardFetch.Ok(PublicBoardClient.parse("{\"entries\":3}")); false } catch (e: IllegalArgumentException) { true }, "a malformed board is rejected")
            val plain = PublicBoardClient.scoreBody("p1", "Nova", 12, 3, 4000, "s8", "Gabc", 5, "")
            h.check(Json.parseObject(plain).root["rev"] == null, "a clean run sends no continue count")
            h.eq(Json.parseObject(PublicBoardClient.scoreBody("p1", "Nova", 12, 3, 4000, "s8", "Gabc", 5, "", 2)).root["rev"], 2L, "a run that used continues says how many")
            h.eq(Json.parseObject(PublicBoardClient.scoreBody("p1", "Nova", 12, 3, 4000, "s8", "Gabc", 5, "", 9)).root["rev"], 9L, "Rubies allow many continues, so the count is sent as it is")
            h.eq(Json.parseObject(PublicBoardClient.scoreBody("p1", "Nova", 12, 3, 4000, "s8", "Gabc", 5, "", 999)).root["rev"], 200L, "but never past the game's ceiling")
            val marked = PublicBoardClient.parse("{\"entries\":[{\"rank\":1,\"name\":\"A\",\"score\":9,\"assisted\":true},{\"rank\":2,\"name\":\"B\",\"score\":8}],\"me\":null,\"total\":2}")
            h.check(marked.rows[0].assisted && !marked.rows[1].assisted, "the assisted mark is read, and absent means clean")
            val gold = PublicBoardClient.parse("{\"entries\":[{\"rank\":1,\"name\":\"A\",\"score\":9,\"founder\":true},{\"rank\":2,\"name\":\"B\",\"score\":8},{\"rank\":3,\"name\":\"C\",\"score\":7,\"founder\":\"yes\"}],\"me\":{\"rank\":2,\"name\":\"B\",\"score\":8,\"founder\":true},\"total\":3}")
            h.check(gold.rows[0].founder && !gold.rows[1].founder && !gold.rows[2].founder, "the Founder mark is read; absent or not a real boolean means no glow")
            h.check(gold.me!!.founder, "the player's own line carries it too")
            h.check(Json.parseObject(plain).root["late"] == null, "a fresh run is not late")
            h.eq(Json.parseObject(PublicBoardClient.scoreBody("p1", "Nova", 12, 3, 4000, "s11", "Gabc", 5, "", 0, true)).root["late"], 1L, "a run that waited for a connection says so")
        }

        h.test("wallet: the request signature is the same on both sides (vector computed by the Worker's own code)") {
            val key = "00112233445566778899aabbccddeeff00112233445566778899aabbccddeeff"
            val sig = Wallet.sign(key, "POST", "/api/wallet/sync", "1800000000000", "0123456789abcdef0123456789abcdef", "{\"player\":\"p\",\"ops\":[]}")
            h.eq(sig, "1e1c2961eb14fc8a129d370d5282bc9db4bc6c571a45c88fd8733f70373f8480", "HMAC matches the JavaScript implementation")
            h.eq(Wallet.sha256Hex("abc"), "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", "SHA-256")
            val other = Wallet.sign(key, "POST", "/api/wallet/sync", "1800000000001", "0123456789abcdef0123456789abcdef", "{\"player\":\"p\",\"ops\":[]}")
            h.check(other != sig, "a different time stamp gives a different signature")
        }

        h.test("wallet: register once, sign every sync, queue until the server confirms, never charge twice") {
            class Store : WalletStorage { override var key: String? = null; override var pendingJson: String = ""; override var offeredKey: String? = null; override var opened: Boolean = false }
            class Fake : WalletTransport {
                val calls = ArrayList<Triple<String, Map<String, String>, String>>()
                var online = true
                var syncReply = "{\"ok\":true,\"balance\":7,\"applied\":[],\"rejected\":[],\"play\":true}"
                var registerCode = 200
                override fun post(path: String, headers: Map<String, String>, body: String): WalletHttp {
                    calls.add(Triple(path, headers, body))
                    if (!online) return WalletHttp(0, "")
                    return if (path.endsWith("register")) WalletHttp(registerCode, "{\"ok\":true,\"key\":\"" + "ab".repeat(32) + "\"}") else WalletHttp(200, syncReply)
                }
            }
            val st = Store()
            val t = Fake()
            var n = 0
            val w = WalletSync(t, st, "player-0000000000000001", { 1_800_000_000_000L }, { "%032x".format(++n) })
            w.enqueue(WalletOp.spend("sp:1", 3, "continue"))
            w.enqueue(WalletOp.spend("sp:1", 3, "continue"))
            w.enqueue(WalletOp.earn("coach"))
            h.eq(w.pendingCount(), 2, "the same id is queued once")
            t.online = false
            h.check(w.flush() is WalletOutcome.Offline, "no connection: offline")
            h.eq(w.pendingCount(), 2, "and nothing is lost")
            t.online = true
            t.syncReply = "{\"ok\":true,\"balance\":2,\"applied\":[\"sp:1\",\"coach\"],\"rejected\":[],\"play\":true}"
            val out = w.flush()
            h.check(out is WalletOutcome.Synced && out.balance == 2L && out.play, "the server's balance comes back")
            h.eq(w.pendingCount(), 0, "confirmed operations leave the queue")
            h.eq(st.key, "ab".repeat(32), "the key is kept")
            val syncs = t.calls.filter { it.first.endsWith("sync") }
            val first = syncs.last()
            h.eq(first.second["x-sig"], Wallet.sign("ab".repeat(32), "POST", "/api/wallet/sync", first.second["x-ts"]!!, first.second["x-nonce"]!!, first.third), "the signature covers the exact body that was sent")
            h.check(syncs.map { it.second["x-nonce"] }.toSet().size == syncs.size, "a fresh nonce for every request")
            h.eq(t.calls.count { it.first.endsWith("register") }, 2, "registered once for real (the first try was lost offline); every later sync reuses the key")
            h.check(Json.parseObject(first.third).root["ops"].toString().contains("sp:1"), "the spend travelled with its id")
            // a refused operation is final; a switched-off wallet keeps its queue
            w.enqueue(WalletOp.spend("sp:2", 99, "continue"))
            t.syncReply = "{\"ok\":true,\"balance\":2,\"applied\":[],\"rejected\":[{\"id\":\"sp:2\",\"why\":\"insufficient\"}],\"play\":true}"
            val bad = w.flush() as WalletOutcome.Synced
            h.eq(bad.rejected["sp:2"], "insufficient", "the reason is reported")
            h.eq(w.pendingCount(), 0, "and it is not retried forever")
            w.enqueue(WalletOp.claim("play:1", "rubies_50", "tok-0123456789"))
            t.syncReply = "{\"ok\":true,\"balance\":2,\"applied\":[],\"rejected\":[{\"id\":\"play:1\",\"why\":\"wallet off\"}],\"play\":false}"
            val off = w.flush() as WalletOutcome.Synced
            h.check(!off.play, "a server that cannot check purchases says so")
            h.eq(w.pendingCount(), 1, "the claim stays queued while the wallet is off")
            // a second registration is refused by the server: the app reports it instead of looping
            val st2 = Store(); val t2 = Fake(); t2.registerCode = 409
            h.check(WalletSync(t2, st2, "player-0000000000000002").flush() is WalletOutcome.Failed, "a taken id is a failure, not a retry")
            t2.registerCode = 503
            h.check(WalletSync(t2, st2, "player-0000000000000002").flush() is WalletOutcome.Offline, "a busy server is retried later")
        }

        h.test("wallet: the Founder claim carries the purchase token, and the server's founder answer is read") {
            class Store : WalletStorage { override var key: String? = "ab".repeat(32); override var pendingJson: String = ""; override var offeredKey: String? = null; override var opened: Boolean = false }
            var sent = ""
            val t = object : WalletTransport {
                override fun post(path: String, headers: Map<String, String>, body: String): WalletHttp {
                    sent = body
                    return WalletHttp(200, "{\"ok\":true,\"balance\":0,\"applied\":[\"fd:1\"],\"rejected\":[],\"play\":true,\"founder\":true}")
                }
            }
            val w = WalletSync(t, Store(), "player-0000000000000001", { 1_800_000_000_000L }, { "%032x".format(1) })
            val out = w.flush(listOf(WalletOp.founder("fd:1", "founders_pack", "tok-0123456789")))
            val op = ((Json.parseObject(sent).root["ops"] as List<*>)[0]) as Map<*, *>
            h.check(op["k"] == "founder" && op["product"] == "founders_pack" && op["token"] == "tok-0123456789" && op["id"] == "fd:1", "the operation names the product and carries the token")
            h.check(out is WalletOutcome.Synced && out.founder && "fd:1" in out.applied, "the server confirms the Founder")
            h.eq(w.pendingCount(), 0, "an extra operation is never queued; the caller retries it")
            h.check(!(WalletSync(object : WalletTransport { override fun post(path: String, headers: Map<String, String>, body: String) = WalletHttp(200, "{\"ok\":true,\"balance\":1,\"applied\":[],\"rejected\":[],\"play\":true}") }, Store(), "player-0000000000000001").flush() as WalletOutcome.Synced).founder, "no founder field means not a Founder")
        }

        h.test("score store: a score that beats everything is queued; offline it waits and the best one is sent later, late runs say so") {
            var online = false
            val sent = ArrayList<String>()
            var clock = T0
            val store = InMemoryScoreStore()
            val outbox = ScoreOutbox(store, { s, late -> s.runId + ":" + s.score + (if (late) ":late" else "") }, { b -> if (!online) SubmitResult.RETRY else { sent.add(b); SubmitResult.ACCEPTED } }, { clock })
            fun run(id: String, score: Int, mode: String = "FREE", at: Long = clock) = SavedScore(id, mode, score, 1, score * 10, "s11", "Gabc", 0, at)
            h.check(outbox.record(run("run-00000001", 12)), "a first score is queued")
            h.check(outbox.record(run("run-00000002", 20)), "a higher one is queued and takes the first one's place")
            h.check(!outbox.record(run("run-00000003", 15)), "a lower one is only kept for the history")
            h.check(!outbox.record(run("run-00000002", 99)), "the same run id twice is ignored")
            h.check(!outbox.record(run("run-00000004", 50, "DAILY")), "a Daily run never goes to this board")
            h.check(!outbox.record(run("run-00000005", 0)), "a zero is not queued")
            h.eq(outbox.waiting(), 1, "one score waits: the best")
            h.eq(outbox.flush(), FlushResult.LATER, "no connection: it stays")
            h.eq(outbox.waiting(), 1, "and is still there")
            clock = T0 + 3_600_000
            online = true
            h.eq(outbox.flush(), FlushResult.SENT, "back online: it goes")
            h.eq(sent, listOf("run-00000002:20:late"), "only the best one was sent, and it was an hour old, so it is late")
            h.eq(outbox.waiting(), 0, "nothing waits any more")
            h.eq(outbox.flush(), FlushResult.NOTHING, "an empty outbox does nothing")
            clock += 1000
            h.check(!outbox.record(run("run-00000006", 20)), "a tie with the sent best is not queued again")
            h.check(outbox.record(run("run-00000007", 21)), "a new best is")
            h.eq(outbox.flush(), FlushResult.SENT, "sent at once")
            h.eq(sent.last(), "run-00000007:21", "a run sent within minutes is not late")
            h.eq(outbox.best(3).map { it.score }, listOf(21, 20, 20), "the pilot's best Free runs on this phone, highest first (the Daily 50 is not one of them)")
        }

        h.test("score store: a refusal is final, a busy server is retried, the number an older version kept is respected, the history stays small") {
            val store = InMemoryScoreStore()
            var answer = SubmitResult.REJECTED
            val outbox = ScoreOutbox(store, { s, _ -> s.runId }, { answer }, { T0 }, { 30 })
            fun run(id: String, score: Int, at: Long = T0) = SavedScore(id, "FREE", score, 1, score * 10, "s11", "Gabc", 0, at)
            h.check(outbox.record(run("run-00000001", 30)), "the day's best is queued even when the all-time best is higher")
            h.check(outbox.record(run("run-00000002", 31)), "a better one takes its place")
            h.eq(store.pendingCount(), 1, "one waits")
            h.eq(outbox.flush(), FlushResult.NOTHING, "the server refused it for good")
            h.eq(store.pendingCount(), 0, "it is not retried")
            h.eq(store.top(5).first { it.runId == "run-00000002" }.state, ScoreState.REFUSED, "and is marked refused")
            h.check(outbox.record(run("run-00000003", 32)), "a later best is queued as usual")
            answer = SubmitResult.RETRY
            h.eq(outbox.flush(), FlushResult.LATER, "a busy server keeps it")
            h.eq(store.pendingCount(), 1, "waiting")
            // many local runs: the history is capped, the waiting one is never dropped
            for (i in 0 until 150) outbox.record(run("hist-%04d".format(i), 1 + i % 5, T0 + i))
            h.check(store.top(1000).size <= ScoreOutbox.KEEP_HISTORY + 3, "the history is capped near " + ScoreOutbox.KEEP_HISTORY)
            h.eq(store.pending().firstOrNull()?.runId, "run-00000003", "the waiting score survives the clean-up")
        }

        h.test("score store: each day's best is sent, a continue never blocks a clean run, and old runs go out only if they still count") {
            var clock = T0 // midday or not does not matter: only UTC days do
            val day = 86_400_000L
            clock = BoardPeriods.weekStart(T0) + day + 3_600_000 // a Tuesday, 01:00
            var online = true
            val sent = ArrayList<String>()
            val outbox = ScoreOutbox(InMemoryScoreStore(), { s, late -> s.runId + (if (late) ":late" else "") }, { b -> if (!online) SubmitResult.RETRY else { sent.add(b); SubmitResult.ACCEPTED } }, { clock })
            fun play(id: String, score: Int, revives: Int = 0): FlushResult { outbox.record(SavedScore(id, "FREE", score, 1, score * 60, "s12", "Gabc", revives, clock)); return outbox.flush() }
            play("tue-100", 100); clock += day
            play("wed-90", 90)
            h.eq(sent, listOf("tue-100", "wed-90"), "today's best counts for today although yesterday's was higher")
            play("wed-80", 80)
            h.eq(sent.size, 2, "a lower run of the same day is not sent")
            play("wed-200x", 200, 1); play("wed-95", 95)
            h.eq(sent.takeLast(2), listOf("wed-200x", "wed-95"), "a run with a continue has its own board and does not hide a clean one")
            online = false
            play("wed-120", 120); clock += day
            play("thu-110", 110); play("thu-105", 105)
            h.eq(outbox.waiting(), 2, "offline: the best of each day waits")
            clock += 7 * day
            online = true
            h.eq(outbox.flush(), FlushResult.SENT, "a week later")
            h.eq(sent.last(), "wed-120:late", "only the all-time best still matters")
            h.eq(outbox.waiting(), 0, "the other one is let go")
            h.eq(BoardPeriods.weekStart(0L), -3 * day, "1970 began on a Thursday")
        }

        h.test("held run: what waits on the Game Over card can be read back") {
            val s = SavedScore("r1", "FREE", 77, 5, 9000, "s12", "F3UYE4U4QTQPG", 1, T0, "{\"v\":1}\nx")
            val back = HeldRunCodec.decode(HeldRunCodec.encode(HeldRun(s, 41)))!!
            h.eq(back.run, s, "every field")
            h.eq(back.endIdx, 41, "and where it ended")
            h.check(HeldRunCodec.decode(null) == null && HeldRunCodec.decode("junk") == null && HeldRunCodec.decode("1|a|b\n") == null, "a broken text gives nothing")
        }

        h.test("wallet: the phone's Rubies are handed over once before the server's balance counts, and a purchase after that") {
            class Store : WalletStorage { override var key: String? = null; override var pendingJson: String = ""; override var offeredKey: String? = null; override var opened: Boolean = false }
            class Server : WalletTransport { // a tiny model of wallet.js
                var play = false; var balance = 0L; var failOpen = false; val seen = HashSet<String>(); val kinds = ArrayList<String>(); val keys = ArrayList<String>(); var loseRegister = false
                override fun post(path: String, headers: Map<String, String>, body: String): WalletHttp {
                    val root = Json.parseObject(body).root
                    if (path.endsWith("register")) { keys.add(root["key"] as String); return if (loseRegister) WalletHttp(0, "") else WalletHttp(200, "{\"ok\":true,\"key\":\"" + root["key"] + "\"}") }
                    val applied = ArrayList<String>(); val off = ArrayList<String>()
                    for (o in root["ops"] as List<*>) {
                        val m = o as Map<*, *>; val id = m["id"] as String; val k = m["k"] as String
                        kinds.add(k)
                        if (!play && (k == "claim" || k == "open")) { off.add(id); continue }
                        if (k == "open" && failOpen) return WalletHttp(0, "")
                        if (seen.add(id)) when (k) { "open" -> balance = maxOf(balance, m["amt"] as Long); "claim" -> balance += 50; "spend" -> balance -= m["amt"] as Long; "earn" -> balance += 5 }
                        applied.add(id)
                    }
                    return WalletHttp(200, "{\"ok\":true,\"balance\":$balance,\"applied\":[" + applied.joinToString(",") { "\"$it\"" } + "],\"rejected\":[" + off.joinToString(",") { "{\"id\":\"$it\",\"why\":\"wallet off\"}" } + "],\"play\":$play}")
                }
            }
            val st = Store(); val sv = Server(); var local = 650L; var n = 0
            val w = WalletSync(sv, st, "player-0000000000000001", { 1_800_000_000_000L }, { "%032x".format(++n) })
            sv.loseRegister = true
            h.check(w.flush { local } is WalletOutcome.Offline, "the answer to the registration is lost")
            sv.loseRegister = false
            w.enqueue(WalletOp.earn("coach"))
            val off = w.flush { local } as WalletOutcome.Synced
            h.eq(sv.keys.toSet().size, 1, "the second try offers the same key, so the server can say yes")
            h.check(!off.adopt && "open" !in sv.kinds, "a server that cannot check purchases never replaces the phone's Rubies")
            sv.play = true; sv.failOpen = true
            val claim = listOf(WalletOp.claim("play:1", "rubies_50", "tok-0123456789"))
            h.check(w.flush(claim) { local } is WalletOutcome.Offline && "claim" !in sv.kinds, "the hand-over failed: no purchase is claimed before it")
            sv.failOpen = false
            val on = w.flush(claim) { local } as WalletOutcome.Synced
            h.check(on.adopt && "play:1" in on.applied, "handed over, then claimed")
            h.eq(on.balance, 700L, "650 on the phone and 50 bought: nothing lost")
            local = on.balance
            w.enqueue(WalletOp.spend("sp:1", 100, "item"))
            h.eq((w.flush { local } as WalletOutcome.Synced).balance, 600L, "from then on the server counts")
            h.eq(sv.kinds.count { it == "open" }, 2, "and is never asked to take over again")
        }

        h.test("pinning: only a chain with a pinned public key passes; no pins means the system check alone") {
            val pem = """-----BEGIN CERTIFICATE-----
MIIDBzCCAe+gAwIBAgIUGBy/i3dMXJbfhSckN0WR582IPC0wDQYJKoZIhvcNAQEL
BQAwEzERMA8GA1UEAwwIcGluLnRlc3QwHhcNMjYxMjA3MDM0NjU5WhcNMzYxMjA0
MDM0NjU5WjATMREwDwYDVQQDDAhwaW4udGVzdDCCASIwDQYJKoZIhvcNAQEBBQAD
ggEPADCCAQoCggEBAKxJU6w/5PmeCanI9z4cjYIVDY37KnfQ+OGmy9y81OBGto5X
kkPoStXecT4KtMmrOG3EX3U4o+ElaFBkJ1/On8iq0J+fhgUEC/E7H7gDucF544eA
TKqzPcv6YJGWpQiiJJAFV7/aC9mqdSeIa69sT5l0Vr7CsZZQhpmiLg2A8tMrCA6y
wTeC6YsNVjhTu55T5SxNzCLqZqMwJzInevEFyado7Hvu342N8EE6OGT0+Cj7GYdU
KRFXd8sn0iyjoHaBXRVAVvj07XF6BboOPNA7TzHNJLcAJj+0iDWbAT2trEQkt6W3
sHx5jIH+/ROOHmIqVkny7F7jV4taGQqjIpP5sFUCAwEAAaNTMFEwHQYDVR0OBBYE
FJyg4/Oj+XN7T5toSg/9uK0gaFiyMB8GA1UdIwQYMBaAFJyg4/Oj+XN7T5toSg/9
uK0gaFiyMA8GA1UdEwEB/wQFMAMBAf8wDQYJKoZIhvcNAQELBQADggEBABbxSK0N
0Kgq5wS/73dp2KnIWH3oQbDmImugS56RDFNEbkrt0tc6DMIO7LQGgKiF9+KlFbsD
NPOMm/RQukKDw/XtfOFFSxSyQHK8ZJ8vOk1IxTIaX/v2rvHVtZ1CrwKV2Y71Skvs
t7gktLWA+r+Qj7uLU1GPs52UqbEAuDjcknlNcuDxTYm0qEJWleBeVTC+UaTvZ5Sk
YfFUvw35r36x7TW9Ab4pETLxEdCK5P9xb2aSSQnVdLfcBIY63KaniIbmKoLxebUm
uik1CIEUHlLvtzWK3ArlQ8Sofwy+RHyAxfribBtTSk4ZQzmyq37XYfnNNmoFiCrN
gGUOCMmtHFZXTI4=
-----END CERTIFICATE-----"""
            val cert = java.security.cert.CertificateFactory.getInstance("X.509").generateCertificate(pem.byteInputStream()) as java.security.cert.X509Certificate
            h.eq(PinnedTls.pinOf(cert), "sha256/Vk8Kei/aij38t2LcH5pRn8B8eMfs1fxmqWt26gCGhZo=", "same pin as openssl computes")
            h.check(PinnedTls.chainAllowed(arrayOf(cert), setOf("sha256/Vk8Kei/aij38t2LcH5pRn8B8eMfs1fxmqWt26gCGhZo=")), "the pinned key passes")
            h.check(!PinnedTls.chainAllowed(arrayOf(cert), setOf("sha256/AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=")), "another key is refused")
            h.check(PinnedTls.chainAllowed(arrayOf(cert), emptySet()), "an empty set pins nothing")
            h.eq(PinnedTls.parsePins("sha256/Vk8Kei/aij38t2LcH5pRn8B8eMfs1fxmqWt26gCGhZo=, junk ;sha256/short").size, 1, "only well-formed pins are read")
        }

    }

    fun run(): Int = h.run()

}
