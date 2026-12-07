package app.arcskip.backend.server

import app.arcskip.backend.DecodeResult
import app.arcskip.backend.IntegrityDecoder
import app.arcskip.backend.IntegrityPayload
import app.arcskip.backend.ServerSeeds
import app.arcskip.backend.boards.PgsAudit
import app.arcskip.backend.boards.PgsEntry
import app.arcskip.backend.boards.AuditReason
import app.arcskip.boards.ClientInfo
import app.arcskip.boards.InMemoryOutboxStore
import app.arcskip.boards.Outcome
import app.arcskip.boards.OutboxWorker
import app.arcskip.boards.Percentile
import app.arcskip.boards.PgsBoards
import app.arcskip.boards.PgsPort
import app.arcskip.boards.TransportReply
import app.arcskip.boards.UploadTransport
import app.arcskip.integrity.IntegrityTokens
import app.arcskip.integrity.TokenResult
import app.arcskip.monetization.RewardCustomData
import app.arcskip.replay.ReplayCodec
import app.arcskip.replay.ReplayData
import app.arcskip.sim.Sim
import app.arcskip.testkit.Harness
import app.arcskip.tools.Autopilot
import app.arcskip.tools.BotRunner
import app.arcskip.wire.Json
import app.arcskip.wire.ManifestCodec
import app.arcskip.wire.PgsScore
import app.arcskip.wire.RequestHash
import app.arcskip.wire.UploadReply
import app.arcskip.wire.UploadStatus
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

fun main(): Unit = kotlin.system.exitProcess(ServerTests.run())

object ServerTests {
    private val h = Harness("server tests")
    private const val PKG = "app.arcskip"
    private const val T0 = 1_796_000_000L
    private const val EVENT_KEY = "event-key-for-tests"
    private val daily = ByteArray(32) { (it * 5 + 1).toByte() }
    private val receiptSecret = ByteArray(32) { (it * 11 + 2).toByte() }
    private val sessionSecret = ByteArray(32) { (it * 13 + 3).toByte() }

    class FakeDecoder(private val nowMs: () -> Long) : IntegrityDecoder {
        private val table = HashMap<String, DecodeResult>()
        var unavailable = false
        private var n = 0
        @Synchronized override fun decode(token: String): DecodeResult = if (unavailable) DecodeResult.Unavailable("down") else (table[token] ?: DecodeResult.Invalid("unknown"))
        @Synchronized fun tokenFor(hash: String, device: Set<String> = setOf("MEETS_DEVICE_INTEGRITY")): String {
            val t = "tok" + (n++)
            table[t] = DecodeResult.Ok(IntegrityPayload(PKG, hash, nowMs(), "PLAY_RECOGNIZED", PKG, emptyList(), 7, device, "LICENSED"))
            return t
        }
    }

    class Resp(val code: Int, val body: String, val retryAfter: String?)

    class Env(ttlSec: Long = 72 * 3600L, uploadsPerHour: Int = 60) {
        @Volatile var now = T0
        val decoder = FakeDecoder { now * 1000 }
        val keys = ManifestCodec.newKeyPair()
        private var ridN = 0L
        val be = Backend(
            BackendConfig(PKG, daily, receiptSecret, sessionSecret, EVENT_KEY, keys.private,
                app.arcskip.backend.ServiceConfig(app.arcskip.backend.TrustConfig(PKG), receiptTtlSec = ttlSec, uploadsPerHour = uploadsPerHour)),
            { now }, decoder, newRid = { synchronized(this) { ridN++; ByteArray(8) { k -> (ridN shr (8 * k)).toByte() } } },
            exchanger = DevAuthExchanger,
        )
        val http = ArcSkipHttp(be).also { it.start() }
        private val client = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY).build()
        val today: String get() = ServerSeeds.dailyId(ServerSeeds.todayUtc(now))

        fun login(player: String) = be.sessions.issue(player)

        fun call(method: String, path: String, bearer: String? = null, body: String? = null): Resp {
            val b = HttpRequest.newBuilder(URI.create("http://127.0.0.1:${http.port}$path"))
            if (bearer != null) b.header("Authorization", "Bearer $bearer")
            b.method(method, if (body == null) HttpRequest.BodyPublishers.noBody() else HttpRequest.BodyPublishers.ofString(body))
            val r = client.send(b.build(), HttpResponse.BodyHandlers.ofString())
            return Resp(r.statusCode(), r.body(), r.headers().firstValue("Retry-After").orElse(null))
        }

        fun replay(seedId: String, bot: Autopilot = Autopilot()): ReplayData {
            val mode = if (seedId.startsWith("D")) Sim.MODE_DAILY else Sim.MODE_FREE
            return BotRunner.run(Sim(), bot, seedId, be.seeds.resolve(seedId)!!, mode).replay
        }

        fun envelope(runId: String, raw: String, token: String?): String {
            val integ = if (token != null) "{\"token\":" + Json.quote(token) + "}" else "{\"error\":\"none\"}"
            return "{\"client\":{\"abi\":\"arm64-v8a\",\"app\":\"$PKG\",\"build\":7,\"form\":\"phone\"},\"integrity\":$integ,\"replay\":$raw,\"run_id\":" + Json.quote(runId) + "}"
        }

        fun upload(player: String, runId: String, r: ReplayData, withToken: Boolean = true): Resp {
            val raw = ReplayCodec.encode(r)
            return call("POST", "/v1/runs", login(player), envelope(runId, raw, if (withToken) decoder.tokenFor(RequestHash.of(raw)) else null))
        }

        fun close() = http.stop()
    }

    private inline fun <T> withEnv(env: Env = Env(), body: (Env) -> T): T = try { body(env) } finally { env.close() }

    private fun parse(r: Resp): UploadReply = UploadReply.fromJson(r.body) ?: error("not an upload reply: ${r.code} ${r.body}")
    private fun keysOf(json: String): List<String> = Json.parseObject(json).root.keys.sorted()

    private fun eventId(n: Int) = "%040x".format(n.toLong() * 7919 + 12345)
    private fun rewardUrl(env: Env, user: String, event: String, custom: String, placement: String? = "daily_attempt", token: String = app.arcskip.backend.server.RewardCallbacks.sha1Hex(event + EVENT_KEY)): String {
        fun e(s: String) = URLEncoder.encode(s, Charsets.UTF_8)
        return "/v1/ads/reward?user_id=${e(user)}&event=${e(event)}&token=${e(token)}" + (if (placement != null) "&placement=${e(placement)}" else "") + "&custom_data=${e(custom)}"
    }

    /** The phone's real HTTP transport (boards/core) pointed at the real server; `offline` stands in for no network. */
    class HttpTransport(private val env: Env, private val bearer: String, var offline: Boolean = false) : UploadTransport {
        private val real = app.arcskip.boards.HttpUploadTransport("http://127.0.0.1:${env.http.port}", object : app.arcskip.boards.SessionSource {
            override fun token(): String? = bearer
            override fun invalidate() {}
        }, allowCleartext = true)
        override fun upload(runId: String, envelopeJson: String): TransportReply = if (offline) TransportReply(0, null) else real.upload(runId, envelopeJson)
        override fun refreshReceipt(runId: String): TransportReply = if (offline) TransportReply(0, null) else real.refreshReceipt(runId)
    }

    class FakePgs(private val player: String) : PgsPort {
        val entries = ArrayList<PgsEntry>()
        var up = true
        override fun submit(boardId: String, packedScore: Long, scoreTag: String): Boolean { if (!up) return false; entries.add(PgsEntry(boardId, player, packedScore, scoreTag)); return true }
    }

    class Phone(val env: Env, val player: String, tokens: IntegrityTokens? = null) {
        val transport = HttpTransport(env, env.login(player))
        val pgs = FakePgs(player)
        val store = InMemoryOutboxStore()
        val worker = OutboxWorker(store, transport, tokens ?: IntegrityTokens { TokenResult.Token(env.decoder.tokenFor(it)) }, pgs, PgsBoards("ALL", "DAILY"), ClientInfo(PKG, 7, "arm64-v8a", "phone"))
        fun enqueue(runId: String, r: ReplayData, nowMs: Long = env.now * 1000) =
            worker.enqueue(runId, r.mode, ReplayCodec.encode(r), r.endScore, r.endStreak, nowMs)
    }

    init {
        h.test("login: every /v1 route except the manifest and the ad callback needs a valid session") {
            withEnv { env ->
                h.eq(env.call("GET", "/healthz").code, 200, "health is open")
                h.eq(env.call("POST", "/v1/runs", null, "{}").code, 401, "no bearer")
                h.eq(env.call("POST", "/v1/runs", "garbage", "{}").code, 401, "garbage")
                h.eq(env.call("POST", "/v1/runs", env.login("alice").dropLast(2) + "xx", "{}").code, 401, "edited signature")
                h.eq(env.call("POST", "/v1/runs", env.login("alice"), "{").code, 400, "valid session, bad body")
                val t = env.login("alice")
                env.now += 31 * 86_400
                h.eq(env.call("POST", "/v1/runs", t, "{").code, 401, "expired session")
                h.eq(env.call("GET", "/v1/nowhere", env.login("alice")).code, 404, "unknown route"); h.eq(env.call("GET", "/nothing").code, 404, "unknown path")
                h.eq(env.call("GET", "/v1/runs", env.login("alice")).code, 404, "wrong method on a known path")
                val other = SessionTokens(ByteArray(32) { 1 }, { env.now }).issue("alice")
                h.eq(env.call("POST", "/v1/runs", other, "{").code, 401, "token from another secret")
            }
        }

        h.test("upload over http: ranked with a receipt, then rank and rivals come back, and a repeat is answered from the store") {
            withEnv { env ->
                val r = env.replay(env.today)
                val x = env.upload("alice", "http-0001", r)
                h.eq(x.code, 200, "http"); val rep = parse(x)
                h.eq(rep.status, UploadStatus.RANKED, "ranked"); h.eq(rep.score, r.endScore, "server's score"); h.check(rep.receiptTag != null, "receipt")
                val st = env.call("GET", "/v1/daily/${env.today}/standing", env.login("alice"))
                h.eq(st.code, 200, "standing"); val m = Json.parseObject(st.body).root
                h.eq(m["rank"], 1L, "rank 1"); h.eq(m["total"], 1L, "of 1"); h.eq(m["score"], r.endScore.toLong(), "score"); h.eq(m["top_permille"], 1000L, "alone on the board")
                h.eq(env.upload("alice", "http-0001", r).body, x.body, "a repeat returns the stored answer")
                h.eq(env.call("GET", "/v1/daily/${env.today}/standing", env.login("nobody")).code, 404, "no score yet")
                val lg = Json.parseObject(env.call("GET", "/v1/league/standing", env.login("alice")).body).root
                h.eq(lg["division"], 1L, "Asteroid"); h.eq(lg["rank"], 1L, "rank in the pod"); h.eq(lg["total"], 1L, "alone in the pod")
                val lg2 = Json.parseObject(env.call("GET", "/v1/league/standing", env.login("zed")).body).root
                h.check(lg2["rank"] == null && lg2["division"] == 1L, "an unplaced player gets a division and no rank")
            }
        }

        h.test("rivals: three ghosts from the board above the player, with where they crashed") {
            withEnv { env ->
                val bots = listOf(Autopilot(), Autopilot(preferSkip = true), Autopilot(preferSkip = true, tolerancePct = 45), Autopilot(tolerancePct = 30))
                // distinct players, distinct replays: the best score wins the top rank
                val results = ArrayList<Pair<String, Int>>()
                for ((i, b) in bots.withIndex()) { val r = env.replay(env.today, b); env.upload("p$i", "riv-000$i", r); results.add("p$i" to r.endScore) }
                val worst = results.minByOrNull { it.second }!!.first
                val m = Json.parseObject(env.call("GET", "/v1/daily/${env.today}/standing", env.login(worst)).body).root
                h.eq(m["rank"], 4L, "the lowest scorer is fourth (scores ${results.map { it.second }})")
                @Suppress("UNCHECKED_CAST") val rivals = m["rivals"] as List<Map<String, Any?>>
                h.eq(rivals.size, 3, "three ghosts"); h.eq(rivals.map { it["rank"] }, listOf(3L, 2L, 1L), "nearest first")
                h.check(rivals.all { it.containsKey("planet") && !it.containsKey("player") && !it.containsKey("player_id") }, "planet only, no identity")
            }
        }

        h.test("a hidden score looks exactly like a public one on the wire") {
            withEnv { env ->
                env.upload("pub", "hid-pub-01", env.replay("D" + env.today.substring(1)))
                env.upload("hid", "hid-hid-01", env.replay(env.today, Autopilot(preferSkip = true)), withToken = false)
                h.eq(env.be.runs.get("hid", "hid-hid-01")!!.status, app.arcskip.backend.RunStatus.QUARANTINED, "second player is quarantined")
                val a = env.call("GET", "/v1/daily/${env.today}/standing", env.login("pub")); val b = env.call("GET", "/v1/daily/${env.today}/standing", env.login("hid"))
                h.eq(a.code, 200, "public"); h.eq(b.code, 200, "hidden player still gets a standing")
                h.eq(keysOf(a.body), keysOf(b.body), "same fields")
                h.check(!b.body.contains("hidden") && !b.body.contains("shadow") && !b.body.contains("quarantin"), "nothing that says so")
                val rep = parse(env.upload("hid", "hid-hid-01", env.replay(env.today, Autopilot(preferSkip = true))))
                h.eq(rep.status, UploadStatus.RANKED, "the upload reply says ranked")
                h.eq(Json.parseObject(env.call("GET", "/v1/daily/${env.today}/standing", env.login("pub")).body).root["total"], 1L, "the public board has one entry")
            }
        }

        h.test("limits and failures: oversize body, rate limit with Retry-After, integrity service down") {
            withEnv(Env(uploadsPerHour = 4)) { env ->
                h.eq(env.call("POST", "/v1/runs", env.login("big"), "x".repeat(20_000)).code, 413, "20 KB body")
                val r = env.replay("F2345ABCDEFGH")
                env.decoder.unavailable = true
                val down = env.upload("dn", "down-0001", r)
                h.eq(down.code, 503, "503 while Google is down"); h.eq(down.retryAfter, "30", "Retry-After")
                env.decoder.unavailable = false
                h.eq(parse(env.upload("dn", "down-0001", r)).status, UploadStatus.RANKED, "the same run is accepted afterwards")
                repeat(2) { env.call("POST", "/v1/runs", env.login("dn"), "{") }
                val limited = env.call("POST", "/v1/runs", env.login("dn"), "{")
                h.eq(limited.code, 429, "fifth call in the hour"); h.check((limited.retryAfter?.toIntOrNull() ?: 0) in 1..3600, "Retry-After ${limited.retryAfter}")
            }
        }

        h.test("seed manifest: public, signed, served from midnight, never early or after the window") {
            withEnv { env ->
                val today = env.call("GET", "/v1/manifest/${env.today}")
                h.eq(today.code, 200, "today")
                val m = ManifestCodec.verify(today.body, env.keys.public)!!
                h.eq(m.seed, env.be.seeds.resolve(env.today), "the seed the validator derives"); h.eq(m.seedId, env.today, "id")
                val tomorrow = ServerSeeds.dailyId(ServerSeeds.todayUtc(env.now).plusDays(1))
                h.eq(env.call("GET", "/v1/manifest/$tomorrow").code, 404, "tomorrow is not served")
                h.eq(env.call("GET", "/v1/manifest/${ServerSeeds.dailyId(ServerSeeds.todayUtc(env.now).minusDays(5))}").code, 404, "five days ago")
                h.eq(env.call("GET", "/v1/manifest/F2345ABCDEFGH").code, 404, "free ids have no manifest"); h.eq(env.call("GET", "/v1/manifest/zzz").code, 404, "garbage")
                env.now = (env.now / 86_400 + 1) * 86_400
                h.eq(env.call("GET", "/v1/manifest/$tomorrow").code, 200, "served once the day begins")
                h.eq(env.call("GET", "/v1/manifest/${env.today}").body, env.call("GET", "/v1/manifest/$tomorrow").body, "same manifest again")
            }
        }

        h.test("sign-in: the phone's session manager logs in with an auth code over HTTP and the token works on the real routes") {
            withEnv { env ->
                val base = "http://127.0.0.1:${env.http.port}"
                val login = app.arcskip.boards.HttpLogin(base, allowCleartext = true)
                val r = login("dev:alice")
                h.check(r != null && r.expiresInSec == 30L * 86_400, "login reply")
                h.eq(env.be.sessions.playerOf("Bearer " + r!!.token), "alice", "the token names the player the code stood for"); h.eq(r.playerId, "alice", "and the reply says so")
                h.check(login("dev:") == null && login("nonsense") == null && login("dev:bad id") == null, "bad codes are refused")
                h.eq(env.call("POST", "/v1/login", null, "{").code, 401, "malformed body")
                h.eq(env.call("POST", "/v1/login", null, "{\"auth_code\":\"" + "x".repeat(3000) + "\"}").code, 401, "oversized code")
                var codes = 0
                val mgr = app.arcskip.boards.SessionManager({ codes++; "dev:bob" }, login, app.arcskip.boards.InMemorySessionStore(), { env.now })
                val t1 = mgr.token()
                h.check(t1 != null && env.be.sessions.playerOf("Bearer $t1") == "bob", "manager signs in")
                h.eq(mgr.token(), t1, "cached"); h.eq(codes, 1, "one sign-in")
                // a real upload through the real transport with a manager-issued token
                val tr = app.arcskip.boards.HttpUploadTransport(base, mgr, allowCleartext = true)
                h.eq(tr.upload("sign-in-run-1", "{}").code, 400, "authorised: the server judged the (empty) envelope as malformed, not unauthorised")
                // the server refuses a stale token: invalidate and sign in again
                env.now += 31L * 86_400
                h.eq(tr.upload("sign-in-run-2", "{}").code, 400, "a fresh sign-in happened because the old token was close to expiry")
                h.eq(codes, 2, "second sign-in")
                h.eq(tr.refreshReceipt("not a run id").code, 400, "bad run id never reaches the server")
                val dead = app.arcskip.boards.HttpUploadTransport("http://127.0.0.1:1", mgr, allowCleartext = true)
                h.eq(dead.upload("sign-in-run-3", "{}").code, 0, "connection refused is 'no answer'")
                val nobody = app.arcskip.boards.HttpUploadTransport(base, object : app.arcskip.boards.SessionSource { override fun token(): String? = null; override fun invalidate() {} }, allowCleartext = true)
                h.eq(nobody.upload("sign-in-run-4", "{}").code, 401, "not signed in is reported as 401, which the worker retries later")
                h.eq(runCatching { app.arcskip.boards.HttpUploadTransport("http://example.com", mgr) }.isFailure, true, "cleartext refused by default")
            }
        }

        h.test("sign-in: login is rate limited per address") {
            withEnv { env ->
                var last = 0
                for (i in 1..31) last = env.call("POST", "/v1/login", null, "{\"auth_code\":\"dev:p$i\"}").code
                h.eq(last, 429, "the 31st login within the hour")
            }
        }

        h.test("ad callback: a genuine token grants one Daily attempt once; forgeries, strangers and other placements do nothing") {
            withEnv { env ->
                val seed = env.today
                val custom = RewardCustomData.dailyAttempt("alice", seed)
                val first = env.call("GET", rewardUrl(env, "alice", eventId(1), custom))
                h.eq(first.code, 200, "http"); h.eq(Json.parseObject("{\"x\":${first.body}}").root["x"], "granted", "granted")
                h.eq(Json.parseObject("{\"x\":${env.call("GET", rewardUrl(env, "alice", eventId(1), custom)).body}}").root["x"], "duplicate", "network retry")
                h.eq(env.call("GET", rewardUrl(env, "alice", eventId(2), custom, token = "0".repeat(40))).code, 403, "wrong token")
                h.eq(env.call("GET", rewardUrl(env, "alice", "nothex", custom)).code, 400, "bad event id")
                h.eq(env.call("GET", "/v1/ads/reward?user_id=alice").code, 400, "missing parts")
                fun said(r: Resp) = Json.parseObject("{\"x\":${r.body}}").root["x"] as String
                h.check(said(env.call("GET", rewardUrl(env, "alice", eventId(3), RewardCustomData.dailyAttempt("bob", seed)))).startsWith("ignored"), "custom data names someone else")
                h.check(said(env.call("GET", rewardUrl(env, "alice", eventId(4), custom, placement = "revive"))).startsWith("ignored"), "another placement")
                h.check(said(env.call("GET", rewardUrl(env, "alice", eventId(5), "junk"))).startsWith("ignored"), "unparseable custom data")
                h.check(said(env.call("GET", rewardUrl(env, "alice", eventId(6), RewardCustomData.dailyAttempt("alice", "F2345ABCDEFGH")))).startsWith("ignored"), "a free seed")
                // The Android MAX docs show no custom data for rewarded ads: an empty value credits today's seed, once per event.
                h.eq(said(env.call("GET", rewardUrl(env, "dave", eventId(30), ""))), "granted", "no custom data: today's seed")
                h.eq(said(env.call("GET", rewardUrl(env, "dave", eventId(30), ""))), "duplicate", "retry of the same event")
                h.eq(said(env.call("GET", "/v1/ads/reward?user_id=dave&event=${eventId(31)}&token=${app.arcskip.backend.server.RewardCallbacks.sha1Hex(eventId(31) + EVENT_KEY)}&placement=daily_attempt")), "granted", "custom_data missing altogether")
                h.eq(said(env.call("GET", "/v1/ads/reward?user_id=dave&event=${eventId(32)}&token=${app.arcskip.backend.server.RewardCallbacks.sha1Hex(eventId(32) + EVENT_KEY)}&placement=revive")).startsWith("ignored"), true, "other placement without custom data")
                h.check(env.be.validation.grantAdAttempt("dave", env.today, eventId(33)) == app.arcskip.backend.GrantResult.GRANTED, "dave had exactly two grants so far, a third is still possible")
                h.check(said(env.call("GET", rewardUrl(env, "alice", eventId(7), RewardCustomData.dailyAttempt("alice", "D20200101")))).startsWith("ignored"), "an expired day")
                // only the first genuine event counted: one free run plus one ad = two ranked runs
                val r = env.replay(seed); val r2 = env.replay(seed, Autopilot(preferSkip = true))
                h.eq(parse(env.upload("alice", "ad-run-001", r)).status, UploadStatus.RANKED, "free run")
                h.eq(parse(env.upload("alice", "ad-run-002", r2)).status, UploadStatus.RANKED, "extra run bought with the ad")
                h.eq(parse(env.upload("alice", "ad-run-003", r)).status, UploadStatus.LIMIT_PENDING, "nothing else was granted")
                // the cap: five ads a day
                for (k in 10..20) env.call("GET", rewardUrl(env, "alice", eventId(k), custom))
                h.eq(parse(env.upload("alice", "ad-run-004", r)).status, UploadStatus.RANKED, "more ads, more runs")
                var granted = 0
                for (k in 21..25) if (env.call("GET", rewardUrl(env, "carol", eventId(k), RewardCustomData.dailyAttempt("carol", seed))).body.contains("granted")) granted++
                h.eq(granted, 5, "five distinct events granted for carol")
                h.check(env.call("GET", rewardUrl(env, "carol", eventId(26), RewardCustomData.dailyAttempt("carol", seed))).body.contains("daily cap"), "the sixth is over the cap")
            }
        }

        h.test("phone to server: the real upload worker, receipts into Play Games, and an audit that finds only the cheats") {
            withEnv { env ->
                val seed = env.today
                val phone = Phone(env, "alice")
                val good = env.replay(seed)
                h.check(phone.enqueue("loop-0001", good), "queued")
                val rep = phone.worker.pump(env.now * 1000)
                h.eq(rep.ranked, 1, "ranked"); h.eq(rep.pgsSubmitted, 2, "all-time and daily submitted")
                h.eq(phone.store.get("loop-0001")!!.outcome, Outcome.RANKED, "outbox outcome")
                val clean = PgsAudit.audit(phone.pgs.entries, receiptSecret, env.be.receiptLookup)
                h.eq(clean.hidePlayers, emptyList<String>(), "honest submissions pass the audit")
                h.eq(phone.pgs.entries.map { it.packedScore }.toSet(), setOf(PgsScore.pack(good.endScore, good.endStreak)), "packed score on both boards")
                // a forged score: the server refuses it, so the phone never gets a receipt to submit
                val bad = Phone(env, "mallory")
                val forged = env.replay(seed, Autopilot(preferSkip = true)).let { r -> ReplayData(r.v, r.sim, r.mode, r.seedId, r.hz, r.taps, r.rev, r.endTick, r.endWhy, r.endScore + 500, r.endStreak, r.endCatches, r.endHash) }
                bad.enqueue("loop-0002", forged); bad.worker.pump(env.now * 1000)
                h.eq(bad.store.get("loop-0002")!!.outcome, Outcome.INVALID, "invalid"); h.eq(bad.pgs.entries.size, 0, "nothing reaches Play Games")
                // a modified phone skips the server and submits a huge score with a receipt from a lower one
                val tag = phone.pgs.entries[0].scoreTag
                val cheat = listOf(
                    PgsEntry("ALL", "mallory", PgsScore.pack(99_999, 9), tag),
                    PgsEntry("ALL", "mallory", PgsScore.pack(99_999, 9), null),
                    PgsEntry("ALL", "alice", PgsScore.pack(good.endScore + 1, good.endStreak), tag),
                )
                val rpt = PgsAudit.audit(phone.pgs.entries + cheat, receiptSecret, env.be.receiptLookup)
                h.eq(rpt.hidePlayers, listOf("alice", "mallory"), "alice for the inflated copy of her own receipt; mallory for both")
                h.eq(rpt.reasonsFor("mallory"), setOf(AuditReason.BAD_RECEIPT, AuditReason.NO_RECEIPT), "mallory: someone else's receipt, and none")
                // a quarantined run: the phone is told ranked, submits, and the audit removes it
                val weak = Phone(env, "weak", IntegrityTokens { TokenResult.Unavailable("no play services", false) })
                weak.enqueue("loop-0003", env.replay(seed, Autopilot(tolerancePct = 30)))
                weak.worker.pump(env.now * 1000)
                h.eq(weak.store.get("loop-0003")!!.outcome, Outcome.RANKED, "the phone believes it is ranked"); h.eq(weak.pgs.entries.size, 2, "and submits")
                val sh = PgsAudit.audit(weak.pgs.entries, receiptSecret, env.be.receiptLookup)
                h.eq(sh.reasonsFor("weak"), setOf(AuditReason.SHADOW_RECEIPT), "the audit hides it")
                h.eq(Json.parseObject(env.call("GET", "/v1/daily/$seed/standing", env.login("weak")).body).root["rank"] != null, true, "while its owner still sees a rank")
            }
        }

        h.test("phone to server: offline retry, a run that waits for its ad, and a receipt refreshed after it expired") {
            withEnv(Env(ttlSec = 3600)) { env ->
                val seed = env.today
                val phone = Phone(env, "dora")
                val r1 = env.replay(seed); val r2 = env.replay(seed, Autopilot(preferSkip = true))
                phone.enqueue("off-0001", r1)
                phone.transport.offline = true
                var ms = env.now * 1000
                h.eq(phone.worker.pump(ms).retried, 1, "offline: queued for retry"); h.eq(phone.store.get("off-0001")!!.attempts, 1, "attempt counted")
                phone.transport.offline = false
                h.eq(phone.worker.pump(ms + 1000).attempted, 0, "not before the backoff")
                ms += 40_000; env.now += 40
                h.eq(phone.worker.pump(ms).ranked, 1, "online again")
                // a second run needs an ad
                phone.enqueue("off-0002", r2, ms)
                ms += 1_000
                phone.worker.pump(ms)
                h.eq(phone.store.get("off-0002")!!.state, app.arcskip.boards.EntryState.QUEUED, "waiting for the extra attempt")
                env.call("GET", rewardUrl(env, "dora", eventId(90), RewardCustomData.dailyAttempt("dora", seed)))
                ms += 301_000; env.now += 301
                phone.worker.pump(ms)
                h.eq(phone.store.get("off-0002")!!.outcome, Outcome.RANKED, "ranked once the ad was confirmed")
                // Play Games unreachable, receipt (1 hour) runs out, the worker asks for a fresh one
                val p2 = Phone(env, "eli")
                p2.pgs.up = false
                p2.enqueue("exp-0001", env.replay(seed, Autopilot(preferSkip = true, tolerancePct = 45)), env.now * 1000)
                p2.worker.pump(env.now * 1000)
                h.eq(p2.pgs.entries.size, 0, "play games was down")
                val old = p2.store.get("exp-0001")!!
                h.check(old.receiptTag != null, "the receipt is held")
                env.now += 2 * 3600; p2.pgs.up = true
                ms = env.now * 1000
                p2.worker.pump(ms + 4 * 3_600_000L)
                val after = p2.store.get("exp-0001")!!
                h.check(p2.pgs.entries.isNotEmpty(), "submitted after all (${after.note})")
                h.check(p2.pgs.entries[0].scoreTag != old.receiptTag, "with a refreshed receipt")
                h.eq(PgsAudit.audit(p2.pgs.entries, receiptSecret, env.be.receiptLookup).hidePlayers, emptyList<String>(), "which the audit accepts")
            }
        }

        h.test("concurrency: eight players upload at once and every one is ranked exactly once") {
            withEnv { env ->
                // free-play runs on eight different seeds: identical replays from two players would (rightly) be flagged as copies
                val runs = (0 until 8).map { env.replay(app.arcskip.replay.Seeds.freeId(0x3131_0000L + it * 7919L), if (it % 2 == 0) Autopilot() else Autopilot(preferSkip = true)) }
                h.eq(runs.map { it.seedId }.toSet().size, 8, "eight distinct seeds")
                val pool = Executors.newFixedThreadPool(8)
                val gate = CountDownLatch(1)
                val futures = (0 until 8).map { i -> pool.submit<UploadStatus> { gate.await(); parse(env.upload("c$i", "conc-%04d".format(i), runs[i])).status } }
                gate.countDown()
                val statuses = futures.map { it.get() }
                pool.shutdown()
                h.eq(statuses.toSet(), setOf(UploadStatus.RANKED), "all ranked")
                h.eq(env.be.redis.zcard("lb:alltime"), 8L, "eight entries on the all-time board")
                h.eq(env.be.validation.counter("accepted"), 8L, "eight clean verdicts")
                h.eq(env.be.validation.counter("quarantined"), 0L, "none quarantined")
            }
        }

        h.test("phone and server agree: reward custom data, percentile text, run ids, receipt tag, request hash") {
            for (p in listOf("alice", "a&b", "x|y", "p-1", "üser")) for (s in listOf("D20261202", "D20261201")) {
                val cd = RewardCustomData.dailyAttempt(p, s)
                h.eq(RewardCallbacks.parseDailyAttempt(cd), RewardCustomData.parseDailyAttempt(cd), "parse of $cd")
                h.check('&' !in cd, "no ampersand in the custom data")
            }
            for (bad in listOf("", "daily", "daily|x", "daily||p", "daily|s|", "revive|s|p", "daily|s|p|q")) h.eq(RewardCallbacks.parseDailyAttempt(bad), RewardCustomData.parseDailyAttempt(bad), "malformed '$bad'")
            for (total in longArrayOf(1, 2, 7, 30, 999, 1000, 54_321, 1_000_000)) for (rank in longArrayOf(1, 2, total / 2 + 1, total)) {
                if (rank < 1 || rank > total) continue
                val p = app.arcskip.backend.boards.Standing(rank, total, 0, false).topPermille
                val server = if (p >= 1000) "Top 100%" else if (p < 100) "Top ${p / 10}.${p % 10}%" else "Top ${(p + 9) / 10}%"
                h.eq(Percentile.label(rank - 1, total), server, "percentile text for $rank of $total")
            }
        }
    }

    fun run() = h.run()
}
