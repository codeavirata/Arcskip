package app.arcskip.backend

import app.arcskip.replay.ReplayCodec
import app.arcskip.replay.ReplayData
import app.arcskip.sim.Sim
import app.arcskip.testkit.Harness
import app.arcskip.tools.Autopilot
import app.arcskip.tools.BotRunner
import app.arcskip.wire.Json
import app.arcskip.wire.PgsScore
import app.arcskip.wire.RankedRun
import app.arcskip.wire.ReceiptTag
import app.arcskip.wire.RequestHash
import app.arcskip.wire.UploadReply
import app.arcskip.wire.UploadStatus

fun main(): Unit = kotlin.system.exitProcess(ValidatorTests.run())

object ValidatorTests {
    private val h = Harness("validator tests")
    private val secret = ByteArray(32) { (it * 5 + 1).toByte() }
    private val receiptSecret = ByteArray(32) { (it * 11 + 2).toByte() }
    private const val PKG = "app.arcskip"
    private const val T0 = 1_796_000_000L
    private const val GOOD = "MEETS_DEVICE_INTEGRITY"

    // ------------------------------------------------------------------------------------------------ fixtures

    class FakeDecoder : IntegrityDecoder {
        val table = HashMap<String, DecodeResult>()
        var calls = 0
        var unavailable = false
        private var n = 0
        override fun decode(token: String): DecodeResult {
            calls++
            if (unavailable) return DecodeResult.Unavailable("down")
            return table[token] ?: DecodeResult.Invalid("unknown token")
        }
        fun token(hash: String, pkg: String = PKG, device: Set<String> = setOf(GOOD), recog: String = "PLAY_RECOGNIZED", appPkg: String? = PKG, ageMs: Long = 0, nowMs: Long): String {
            val t = "tok" + (n++)
            table[t] = DecodeResult.Ok(IntegrityPayload(pkg, hash, nowMs - ageMs, recog, appPkg, listOf("CERT"), 7, device, "LICENSED"))
            return t
        }
    }

    class Fx(cfg: ServiceConfig? = null, maxAd: Int = 5) {
        var now = T0
        val seeds = HmacSeedResolver(secret, { now })
        val decoder = FakeDecoder()
        val runs = InMemoryRunStore()
        val shadow = InMemoryShadowStore()
        val attempts = InMemoryAttemptLedger(maxAd)
        val receipts = InMemoryReceiptBook()
        val sunk = ArrayList<RankedRun>()
        var sinkFail = false
        private var ridN = 0L
        val today: String get() = ServerSeeds.dailyId(ServerSeeds.todayUtc(now))
        val yesterday: String get() = ServerSeeds.dailyId(ServerSeeds.todayUtc(now).minusDays(1))
        val svc = ValidationService(
            cfg ?: ServiceConfig(TrustConfig(PKG)), { now }, seeds, decoder, runs, shadow, attempts, receipts, receiptSecret,
            { if (sinkFail) throw IllegalStateException("down"); sunk.add(it) },
            { ridN++; ByteArray(8) { k -> (ridN shr (8 * k)).toByte() } },
        )

        fun good(raw: String): String = decoder.token(RequestHash.of(raw), nowMs = now * 1000)

        fun send(player: String, runId: String, r: ReplayData, token: ((String) -> String?)? = null): UploadResponse {
            val raw = ReplayCodec.encode(r)
            return sendRaw(player, runId, raw, token)
        }

        fun sendRaw(player: String, runId: String, raw: String, token: ((String) -> String?)? = null): UploadResponse {
            val tok = if (token == null) good(raw) else token(raw)
            return svc.handleUpload(player, envelope(runId, raw, tok))
        }

        fun bot(seedId: String, bot: Autopilot = Autopilot(), reviveOnce: Boolean = false): ReplayData {
            val mode = if (seedId.startsWith("D")) Sim.MODE_DAILY else Sim.MODE_FREE
            return BotRunner.run(Sim(), bot, seedId, seeds.resolve(seedId)!!, mode, reviveOnce = reviveOnce).replay
        }
    }

    private fun envelope(runId: String, raw: String, token: String?, build: Int = 7, app: String = PKG): String {
        val integ = if (token != null) "{\"token\":" + Json.quote(token) + "}" else "{\"error\":\"none\"}"
        return "{\"client\":{\"abi\":\"arm64-v8a\",\"app\":" + Json.quote(app) + ",\"build\":" + build + ",\"form\":\"phone\"},\"integrity\":" + integ +
            ",\"replay\":" + raw + ",\"run_id\":" + Json.quote(runId) + "}"
    }

    private fun mod(
        r: ReplayData, taps: IntArray = r.taps, rev: IntArray = r.rev, mode: String = r.mode, seedId: String = r.seedId, endTick: Int = r.endTick,
        endWhy: String = r.endWhy, score: Int = r.endScore, streak: Int = r.endStreak, catches: Int = r.endCatches, hash: Int = r.endHash,
        sim: String = r.sim, hz: Int = r.hz, v: Int = r.v,
    ) = ReplayData(v, sim, mode, seedId, hz, taps, rev, endTick, endWhy, score, streak, catches, hash)

    private fun idle(seedId: String, seed: Long, mode: Int): ReplayData {
        val s = Sim()
        s.reset(seed, mode, 0, 0)
        while (s.state != Sim.DEAD && s.tick < 72_000) { s.step(false); s.clearEvents() }
        return ReplayData.fromSim(s, seedId)
    }

    private fun jittered(seedId: String, seed: Long, mode: Int, jitterMax: Int, rngSeed: Long): ReplayData {
        val sim = Sim()
        val bot = Autopilot()
        sim.reset(seed, mode, 0, 0)
        var rng = rngSeed or 1L
        fun next(): Int { rng = rng xor (rng shl 13); rng = rng xor (rng ushr 7); rng = rng xor (rng shl 17); return (rng ushr 33).toInt() }
        var latch = false
        var delay = -1
        while (sim.tick < 72_000 && sim.state != Sim.DEAD) {
            if (!latch) {
                if (delay < 0 && bot.decide(sim)) delay = next() % (jitterMax + 1)
                if (delay == 0) { latch = true; delay = -1 } else if (delay > 0) delay--
            }
            if (sim.step(latch)) latch = false
            sim.clearEvents()
        }
        return ReplayData.fromSim(sim, seedId)
    }

    private fun reply(x: UploadResponse): UploadReply = x.reply ?: error("no reply, http ${x.http} ${x.error}")

    private fun ridOf(tag: String): String = ValidationService.hex(ReceiptTag.parse(tag)!!.rid)

    // ------------------------------------------------------------------------------------------------ tests

    init {
        h.test("daily seeds: HMAC of the id, secret-dependent, unlike the development mapping; free ids keep their own bits") {
            val a = ServerSeeds.dailySeed(secret, "D20261201")
            h.eq(a, ServerSeeds.dailySeed(secret, "D20261201"), "deterministic")
            h.check(a != ServerSeeds.dailySeed(secret, "D20261202"), "differs per day")
            h.check(a != ServerSeeds.dailySeed(ByteArray(32) { 9 }, "D20261201"), "differs per secret")
            h.check(a != app.arcskip.replay.Seeds.dailyForDevelopment("D20261201"), "not the development mapping")
            val r = HmacSeedResolver(secret, { T0 })
            h.eq(r.resolve(ServerSeeds.dailyId(ServerSeeds.todayUtc(T0))), ServerSeeds.dailySeed(secret, ServerSeeds.dailyId(ServerSeeds.todayUtc(T0))), "resolves today")
            h.eq(r.resolve("FAAAAAAAAAAAA"), app.arcskip.replay.Seeds.free("FAAAAAAAAAAAA"), "free id")
            h.eq(r.check("FAAAAAAAAAAA1"), SeedCheck.MALFORMED, "free id with a bad character")
            h.eq(r.check("X12345678"), SeedCheck.MALFORMED, "unknown prefix")
            h.eq(r.check(""), SeedCheck.MALFORMED, "empty")
            var threw = false
            try { HmacSeedResolver(ByteArray(8), { T0 }) } catch (e: IllegalArgumentException) { threw = true }
            h.check(threw, "short secret refused")
        }

        h.test("daily window: real dates only; today and two days back resolve; tomorrow and older do not") {
            val r = HmacSeedResolver(secret, { T0 })
            val today = ServerSeeds.todayUtc(T0)
            h.eq(r.check(ServerSeeds.dailyId(today)), SeedCheck.OK, "today")
            h.eq(r.check(ServerSeeds.dailyId(today.minusDays(2))), SeedCheck.OK, "two days back")
            h.eq(r.check(ServerSeeds.dailyId(today.minusDays(3))), SeedCheck.EXPIRED, "three days back")
            h.eq(r.check(ServerSeeds.dailyId(today.plusDays(1))), SeedCheck.FUTURE, "tomorrow")
            h.eq(r.check("D20260230"), SeedCheck.MALFORMED, "30 February")
            h.eq(r.check("D20261301"), SeedCheck.MALFORMED, "month 13")
            h.eq(r.check("D2026120"), SeedCheck.MALFORMED, "short")
            h.eq(r.resolve(ServerSeeds.dailyId(today.plusDays(1))), null, "tomorrow's seed is never handed out")
            // the rollover is at 00:00 UTC
            val midnight = (T0 / 86_400 + 1) * 86_400
            val r2 = HmacSeedResolver(secret, { midnight - 1 })
            val r3 = HmacSeedResolver(secret, { midnight })
            val nextDay = ServerSeeds.dailyId(ServerSeeds.todayUtc(midnight))
            h.eq(r2.check(nextDay), SeedCheck.FUTURE, "one second before midnight")
            h.eq(r3.check(nextDay), SeedCheck.OK, "at midnight")
            h.eq(ServerSeeds.parseDailyDate("D20261201")?.toString(), "2026-12-01", "date parse")
        }

        h.test("integrity classifier: every weakness has its own reason, bindings are flagged apart from device quality") {
            val cfg = TrustConfig(PKG)
            fun p(pkg: String = PKG, hash: String = "H", ts: Long = 10_000_000_000L, recog: String = "PLAY_RECOGNIZED", app: String? = PKG, dev: Set<String> = setOf(GOOD), certs: List<String> = listOf("C")) =
                IntegrityPayload(pkg, hash, ts, recog, app, certs, 1, dev, null)
            val now = 10_000_000_000L
            fun judge(x: IntegrityPayload, c: TrustConfig = cfg) = IntegrityClassifier.judge(c, x, "H", now)
            h.check(judge(p()) === Trust.Strong, "all good")
            h.check(judge(p(dev = setOf("MEETS_STRONG_INTEGRITY"))) === Trust.Strong, "strong device label")
            val w1 = judge(p(dev = setOf("MEETS_BASIC_INTEGRITY"))) as Trust.Weak
            h.eq(w1.reasons, listOf("device_weak"), "basic only"); h.check(!w1.bindingBroken, "device quality is not a binding failure")
            h.eq((judge(p(dev = emptySet())) as Trust.Weak).reasons, listOf("device_weak"), "no labels")
            val w2 = judge(p(hash = "OTHER")) as Trust.Weak
            h.eq(w2.reasons, listOf("hash_mismatch"), "hash"); h.check(w2.bindingBroken, "hash is a binding failure")
            h.check("package_mismatch" in (judge(p(pkg = "evil.app")) as Trust.Weak).reasons, "request package")
            h.eq((judge(p(recog = "UNRECOGNIZED_VERSION")) as Trust.Weak).reasons, listOf("app_not_recognized"), "sideloaded build")
            h.eq((judge(p(app = "evil.app")) as Trust.Weak).reasons, listOf("app_package_mismatch"), "verdict package")
            h.eq((judge(p(), TrustConfig(PKG, allowedCertDigests = setOf("X"))) as Trust.Weak).reasons, listOf("cert_mismatch"), "certificate allow-list")
            h.check(judge(p(), TrustConfig(PKG, allowedCertDigests = setOf("C"))) === Trust.Strong, "certificate allowed")
            h.check("token_stale" in (judge(p(ts = now - 31 * 60_000)) as Trust.Weak).reasons, "31 minutes old")
            h.check(judge(p(ts = now - 29 * 60_000)) === Trust.Strong, "29 minutes old")
            h.check("token_stale" in (judge(p(ts = now + 6 * 60_000)) as Trust.Weak).reasons, "from the future")
            h.check(judge(p(dev = setOf("MEETS_BASIC_INTEGRITY")), TrustConfig(PKG, requireDevice = false)) === Trust.Strong, "device check can be switched off")
            val many = judge(p(hash = "X", dev = emptySet(), recog = "UNEVALUATED")) as Trust.Weak
            h.eq(many.reasons.size, 3, "reasons accumulate")
            val dec = FakeDecoder()
            h.eq((IntegrityClassifier.classify(cfg, dec, null, "none", "H", now) as Trust.Weak).reasons, listOf("no_token"), "no token")
            h.check(!(IntegrityClassifier.classify(cfg, dec, null, null, "H", now) as Trust.Weak).bindingBroken, "no token is not a binding failure")
            val inv = IntegrityClassifier.classify(cfg, dec, "unknown", null, "H", now) as Trust.Weak
            h.check(inv.reasons == listOf("token_invalid") && inv.bindingBroken, "unknown token is invalid")
            dec.unavailable = true
            h.check(IntegrityClassifier.classify(cfg, dec, "unknown", null, "H", now) is Trust.Retry, "decoder down means retry, not judge")
        }

        h.test("verdict json: the documented field names, string-typed numbers, a missing device array") {
            val body = """{"tokenPayloadExternal":{"requestDetails":{"requestPackageName":"app.arcskip","requestHash":"abc","timestampMillis":"1796000000000"},
                "appIntegrity":{"appRecognitionVerdict":"PLAY_RECOGNIZED","packageName":"app.arcskip","certificateSha256Digest":["C1"],"versionCode":"12"},
                "deviceIntegrity":{"deviceRecognitionVerdict":["MEETS_DEVICE_INTEGRITY","MEETS_BASIC_INTEGRITY"]},
                "accountDetails":{"appLicensingVerdict":"LICENSED"}}}"""
            val ok = IntegrityJson.parse(body) as DecodeResult.Ok
            h.eq(ok.payload.requestHash, "abc", "hash"); h.eq(ok.payload.timestampMs, 1_796_000_000_000L, "timestamp string"); h.eq(ok.payload.versionCode, 12L, "version")
            h.eq(ok.payload.deviceVerdicts, setOf("MEETS_DEVICE_INTEGRITY", "MEETS_BASIC_INTEGRITY"), "labels"); h.eq(ok.payload.licensing, "LICENSED", "licensing")
            val bare = IntegrityJson.parse("""{"tokenPayloadExternal":{"requestDetails":{"requestPackageName":"p","requestHash":"h","timestampMillis":"5"},"appIntegrity":{"appRecognitionVerdict":"UNEVALUATED"}}}""") as DecodeResult.Ok
            h.check(bare.payload.deviceVerdicts.isEmpty() && bare.payload.appPackage == null, "device array may be missing; unevaluated app has no package")
            h.check(IntegrityJson.parse("{}") is DecodeResult.Invalid, "no payload")
            h.check(IntegrityJson.parse("not json") is DecodeResult.Invalid, "not json")
            h.check(IntegrityJson.parse("""{"tokenPayloadExternal":{"requestDetails":{"requestPackageName":"p","requestHash":"h","timestampMillis":"x"}}}""") is DecodeResult.Invalid, "timestamp not a number")
        }

        h.test("google decoder: right URL and body, 200 parsed, 400 invalid, other codes and I/O errors are 'unavailable'") {
            val body = """{"tokenPayloadExternal":{"requestDetails":{"requestPackageName":"app.arcskip","requestHash":"h","timestampMillis":"5"}}}"""
            var seenUrl = ""; var seenBearer = ""; var seenBody = ""
            fun dec(code: Int, resp: String, bearer: String? = "BEARER", boom: Boolean = false) = GoogleIntegrityDecoder(PKG, { bearer }, { u, b, j ->
                seenUrl = u; seenBearer = b; seenBody = j
                if (boom) throw java.io.IOException("x")
                Pair(code, resp)
            }, "https://example.test")
            h.check(dec(200, body).decode("T") is DecodeResult.Ok, "200")
            h.eq(seenUrl, "https://example.test/v1/app.arcskip:decodeIntegrityToken", "url"); h.eq(seenBearer, "BEARER", "bearer"); h.eq(seenBody, "{\"integrity_token\":\"T\"}", "body")
            h.check(dec(400, "{}").decode("T") is DecodeResult.Invalid, "400")
            h.check(dec(403, "{}").decode("T") is DecodeResult.Unavailable, "403 is our credentials, not the player's fault")
            h.check(dec(429, "{}").decode("T") is DecodeResult.Unavailable, "429")
            h.check(dec(503, "{}").decode("T") is DecodeResult.Unavailable, "503")
            h.check(dec(200, body, boom = true).decode("T") is DecodeResult.Unavailable, "I/O error")
            h.check(dec(200, body, bearer = null).decode("T") is DecodeResult.Unavailable, "no access token")
            h.check(GoogleIntegrityDecoder(PKG, { throw IllegalStateException() }, { _, _, _ -> Pair(200, body) }).decode("T") is DecodeResult.Unavailable, "token provider throws")
        }

        h.test("behaviour: each heuristic fires on its own pattern, short runs stay silent, thresholds are strict inequalities") {
            val cfg = BehaviourConfig()
            fun ticks(gaps: IntArray): IntArray { val t = IntArray(gaps.size + 1); for (i in gaps.indices) t[i + 1] = t[i] + gaps[i]; return t }
            val c0 = BehaviourCollector()
            // a finger: varied gaps 20..200
            var x = 12345L
            val human = IntArray(60) { x = (x * 6364136223846793005L + 1442695040888963407L); 20 + ((x ushr 40) % 180).toInt() }
            h.eq(Behaviour.evaluate(cfg, ticks(human), c0).flags, emptyList<String>(), "human-like gaps")
            val metro = Behaviour.evaluate(cfg, ticks(IntArray(60) { 40 }), c0)
            h.check(Behaviour.GAP_REGULAR in metro.flags, "constant gap")
            val nearMetro = Behaviour.evaluate(cfg, ticks(IntArray(60) { 40 + (it % 2) }), c0)
            h.check(Behaviour.GAP_REGULAR in nearMetro.flags, "two alternating gaps: modal share and cv")
            val fast = Behaviour.evaluate(cfg, ticks(IntArray(60) { if (it % 3 == 0) 40 + it else 5 }), c0)
            h.check(Behaviour.TAP_RATE in fast.flags, "two thirds of the gaps at 5 ticks")
            h.eq(Behaviour.evaluate(cfg, ticks(IntArray(60) { if (it % 6 == 0) 5 else 40 + it * 3 }), c0).flags.contains(Behaviour.TAP_RATE), false, "a sixth fast is allowed")
            h.eq(Behaviour.evaluate(cfg, ticks(IntArray(28) { 40 }), c0).flags, emptyList<String>(), "29 taps are too few to judge")
            h.check(Behaviour.GAP_REGULAR in Behaviour.evaluate(cfg, ticks(IntArray(29) { 40 }), c0).flags, "30 taps are judged")
            h.eq(Behaviour.evaluate(cfg, IntArray(0), c0).flags, emptyList<String>(), "no taps")
            // repeated gap sequence inside otherwise varied play
            val pat = intArrayOf(31, 77, 52, 113, 64)
            val vary = IntArray(60) { human[it] }; for (i in 0 until 45) vary[i] = if (i % 15 < 5) pat[i % 5] else human[i]
            h.check(Behaviour.repeatsPattern(vary.copyOfRange(0, 45), 5, 3), "a 5-gap pattern three times")
            h.check(!Behaviour.repeatsPattern(human, 5, 3), "varied gaps never repeat a window")
            h.check(!Behaviour.repeatsPattern(IntArray(3) { 1 }, 5, 3), "fewer gaps than the window")
            h.check(Behaviour.PATTERN_REPEAT in Behaviour.evaluate(cfg, ticks(vary), c0).flags, "pattern flagged through evaluate")
            // sweet spot
            fun sweet(chances: Int, hits: Int): BehaviourCollector { val c = BehaviourCollector(); for (i in 0 until chances) c.release(true, i < hits); return c }
            h.check(Behaviour.SWEET_PERFECT in Behaviour.evaluate(cfg, ticks(human), sweet(40, 40)).flags, "40 of 40")
            h.check(Behaviour.SWEET_PERFECT !in Behaviour.evaluate(cfg, ticks(human), sweet(100, 97)).flags, "exactly the limit passes")
            h.check(Behaviour.SWEET_PERFECT in Behaviour.evaluate(cfg, ticks(human), sweet(100, 98)).flags, "just over the limit")
            h.check(Behaviour.SWEET_PERFECT !in Behaviour.evaluate(cfg, ticks(human), sweet(19, 19)).flags, "19 chances are too few")
            h.check(Behaviour.SWEET_PERFECT in Behaviour.evaluate(cfg, ticks(human), sweet(20, 20)).flags, "20 chances are enough")
            val noSweetPlanets = BehaviourCollector(); for (i in 0 until 50) noSweetPlanets.release(false, false)
            h.check(Behaviour.SWEET_PERFECT !in Behaviour.evaluate(cfg, ticks(human), noSweetPlanets).flags, "planets without an arc are not counted")
            h.eq(noSweetPlanets.releases, 50, "all releases are still counted")
        }

        h.test("stores: strikes add up, decay and can be pinned or cleared; the ledger counts one free run plus capped ad grants") {
            val s = InMemoryShadowStore(4, 100)
            s.strike("p", 2, "a", 0); h.check(!s.isShadowed("p", 1), "2 of 4")
            s.strike("p", 2, "b", 10); h.check(s.isShadowed("p", 11), "4 of 4")
            h.check(!s.isShadowed("p", 105), "the first strike aged out, 2 left")
            h.eq(s.points("p", 105), 2, "points")
            h.check(!s.isShadowed("q", 0), "other players untouched")
            s.pin("q"); h.check(s.isShadowed("q", 1_000_000), "pinned stays")
            s.clear("q"); h.check(!s.isShadowed("q", 1), "cleared")
            s.clear("p"); h.eq(s.points("p", 11), 0, "strikes cleared")

            val l = InMemoryAttemptLedger(2)
            h.check(l.available("p", "D1", "r1"), "first run is free")
            h.check(l.consume("p", "D1", "r1"), "consumed")
            h.check(l.consume("p", "D1", "r1"), "consuming again is idempotent")
            h.check(l.available("p", "D1", "r1"), "the run that holds the attempt stays available")
            h.check(!l.available("p", "D1", "r2"), "second run waits")
            h.check(!l.consume("p", "D1", "r2"), "second run cannot consume")
            h.eq(l.grantAdAttempt("p", "D1", "e1"), GrantResult.GRANTED, "grant")
            h.eq(l.grantAdAttempt("p", "D1", "e1"), GrantResult.DUPLICATE, "same event twice")
            h.check(l.consume("p", "D1", "r2"), "second run after the grant")
            h.eq(l.grantAdAttempt("p", "D1", "e2"), GrantResult.GRANTED, "second grant")
            h.eq(l.grantAdAttempt("p", "D1", "e3"), GrantResult.OVER_CAP, "cap of 2")
            h.check(l.available("q", "D1", "x"), "another player has their own free run")
        }

        h.test("limiter: a window of N, then the seconds until it reopens") {
            val l = FixedWindowLimiter(2, 60)
            h.eq(l.tryAcquire("a", 100), null, "1"); h.eq(l.tryAcquire("a", 110), null, "2")
            h.eq(l.tryAcquire("a", 130), 30, "3rd waits for the window to end")
            h.eq(l.tryAcquire("b", 130), null, "other key")
            h.eq(l.tryAcquire("a", 160), null, "window over")
        }

        h.test("happy path: a bot's daily run is ranked with the server's own score and a receipt bound to this player and score") {
            val fx = Fx()
            val r = fx.bot(fx.today)
            h.check(r.endScore > 15 && r.taps.size >= 20, "fixture run is a real run (score ${r.endScore}, taps ${r.taps.size})")
            val x = fx.send("p1", "run-0001", r)
            h.eq(x.http, 200, "http")
            val rep = reply(x)
            h.eq(rep.status, UploadStatus.RANKED, "status"); h.eq(rep.score, r.endScore, "score"); h.eq(rep.streak, r.endStreak, "streak")
            val tag = rep.receiptTag!!
            h.eq(tag.length, 41, "tag length"); h.check(ReceiptTag.isValidScoreTag(tag), "play games accepts the tag")
            val packed = PgsScore.pack(r.endScore, r.endStreak)
            h.check(ReceiptTag.verify(receiptSecret, tag, packed, "p1"), "receipt verifies for the player and score")
            h.check(!ReceiptTag.verify(receiptSecret, tag, packed, "p2"), "not for another player")
            h.check(!ReceiptTag.verify(receiptSecret, tag, packed + 1000, "p1"), "not for a higher score")
            h.eq(rep.receiptExpiresUtcSec, T0 + 72 * 3600, "expiry")
            h.eq(UploadReply.fromJson(x.body())?.receiptTag, tag, "body round-trips through the client parser")
            h.eq(fx.sunk.size, 1, "boards got the run")
            val run = fx.sunk[0]
            h.check(!run.shadow && run.playerId == "p1" && run.score == r.endScore && run.seedId == fx.today && run.mode == "DAILY", "sink record")
            val rr = fx.receipts.byRid(ridOf(tag))!!
            h.check(!rr.shadow && rr.runId == "run-0001" && rr.packedScore == packed, "receipt book entry")
            // upload again: same answer, nothing new
            val calls = fx.decoder.calls
            val again = reply(fx.send("p1", "run-0001", r))
            h.eq(again.receiptTag, tag, "same receipt on a repeated upload"); h.eq(fx.sunk.size, 1, "no second delivery"); h.eq(fx.decoder.calls, calls, "no second integrity call")
            h.eq(fx.svc.counter("accepted"), 1L, "accepted counter"); h.eq(fx.svc.counter("replayed_upload"), 1L, "replay counter")
            // a run id belongs to its player: someone else's run with the same id is judged on its own
            h.check(fx.runs.get("p2", "run-0001") == null, "no squatting of run ids across players")
        }

        h.test("revive and free mode: a run with a revive and a free-play run both verify end to end") {
            val fx = Fx()
            val free = fx.bot("F2345ABCDEFGH", Autopilot(preferSkip = true))
            h.eq(reply(fx.send("p1", "free-0001", free)).status, UploadStatus.RANKED, "free run")
            val rev = fx.bot(fx.today, Autopilot(), reviveOnce = true)
            h.check(rev.rev.size == 1, "fixture has a revive")
            h.eq(reply(fx.send("p1", "rev-00001", rev)).status, UploadStatus.RANKED, "run with revive")
            h.eq(fx.sunk.map { it.mode }, listOf("FREE", "DAILY"), "modes delivered")
        }

        h.test("tampering: every kind of edit to a valid replay is refused, strikes only for re-runs that do not reproduce") {
            val fx = Fx()
            val r = fx.bot(fx.today)
            val mid = r.taps.size / 2
            val cases = LinkedHashMap<String, ReplayData>()
            // s9: the tap window is wide enough that a one-tick shift can still reproduce, so the edit must be a real one
            cases["tap moved"] = mod(r, taps = r.taps.copyOf().also { it[mid] += 60 })
            cases["tap dropped"] = mod(r, taps = r.taps.filterIndexed { i, _ -> i != mid }.toIntArray())
            cases["tap added"] = mod(r, taps = (r.taps.toList() + ((r.taps[mid] + r.taps[mid + 1]) / 2)).sorted().toIntArray())
            cases["score +1"] = mod(r, score = r.endScore + 1)
            cases["score x10"] = mod(r, score = r.endScore * 10)
            cases["streak +1"] = mod(r, streak = r.endStreak + 1)
            cases["catches +1"] = mod(r, catches = r.endCatches + 1)
            cases["hash bit"] = mod(r, hash = r.endHash xor 1)
            cases["end tick +1"] = mod(r, endTick = r.endTick + 1)
            cases["end tick -1"] = mod(r, endTick = r.endTick - 1)
            cases["end reason"] = mod(r, endWhy = if (r.endWhy == "COLL") "AST" else "COLL")
            cases["other day's seed"] = mod(r, seedId = fx.yesterday)
            cases["revive injected"] = mod(r, rev = intArrayOf(r.endTick))
            var n = 0
            for ((name, bad) in cases) {
                val x = fx.send("cheat", "tamper-%03d".format(n++), bad)
                h.eq(x.http, 200, "$name: http"); h.eq(reply(x).status, UploadStatus.INVALID, "$name: invalid"); h.check(reply(x).receiptTag == null, "$name: no receipt")
            }
            h.eq(fx.sunk.size, 0, "nothing reached the boards")
            h.check(fx.shadow.isShadowed("cheat", T0), "a player whose replays do not reproduce is shadow-banned")
            h.check(fx.svc.counter("rejected_mismatch") >= 10, "mismatch counter ${fx.svc.counter("rejected_mismatch")}")
            // the genuine run is untouched by any of that
            val fx2 = Fx()
            h.eq(reply(fx2.send("honest", "ok-000001", r)).status, UploadStatus.RANKED, "unmodified replay is ranked")
        }

        h.test("tampering with the form: mode, format, hz, sim version, non-canonical text, oversize") {
            val fx = Fx()
            val r = fx.bot(fx.today)
            val shapeCases = LinkedHashMap<String, ReplayData>()
            shapeCases["mode swapped"] = mod(r, mode = "FREE")
            shapeCases["format version"] = mod(r, v = 2)
            shapeCases["hz"] = mod(r, hz = 60)
            shapeCases["sim version"] = mod(r, sim = "s1")
            shapeCases["end tick 0"] = mod(r, endTick = 0)
            shapeCases["unsorted taps"] = mod(r, taps = r.taps.reversed().toIntArray())
            shapeCases["too many revives"] = mod(r, rev = IntArray(app.arcskip.sim.Tuning.MAX_REVIVES + 1) { 5 + 4 * it })
            var n = 0
            for ((name, bad) in shapeCases) {
                val x = fx.send("p-shape", "shape-%03d".format(n++), bad)
                h.eq(reply(x).status, UploadStatus.INVALID, "$name: invalid")
            }
            h.check(!fx.shadow.isShadowed("p-shape", T0) && fx.shadow.points("p-shape", T0) == 0, "shape failures carry no strike")
            val raw = ReplayCodec.encode(r)
            val spaced = raw.replaceFirst("\"v\":1", "\"v\": 1")
            h.check(spaced != raw, "fixture changed the text")
            h.eq(reply(fx.sendRaw("p-shape", "canon-0001", spaced)).status, UploadStatus.INVALID, "whitespace is not canonical")
            val escaped = raw.replaceFirst("\"seed_id\"", "\"seed\\u005fid\"")
            h.check(escaped != raw, "fixture escaped a key")
            h.eq(reply(fx.sendRaw("p-shape", "canon-0002", escaped)).status, UploadStatus.INVALID, "an escaped key is not canonical")
            h.eq(fx.svc.counter("rejected_shape"), (shapeCases.size + 2).toLong(), "shape counter")
            val huge = "{\"end\":{},\"x\":\"" + "A".repeat(5000) + "\"}"
            h.eq(reply(fx.sendRaw("p-shape", "huge-00001", huge)).status, UploadStatus.INVALID, "oversize replay object")
            h.eq(fx.sunk.size, 0, "none ranked")
        }

        h.test("envelope: bad json, ids, app, build, size and rate limit are answered before any replay work") {
            val fx = Fx(ServiceConfig(TrustConfig(PKG), uploadsPerHour = 40))
            val r = fx.bot("F2345ABCDEFGH")
            val raw = ReplayCodec.encode(r)
            val good = envelope("env-00001", raw, fx.good(raw))
            fun code(body: String, p: String = "pe") = fx.svc.handleUpload(p, body).http
            h.eq(code("{"), 400, "not json"); h.eq(code("[]"), 400, "not an object"); h.eq(code("{\"run_id\":\"short\"}"), 400, "short run id")
            h.eq(code(good.replace("env-00001", "bad id/../x")), 400, "run id with a slash")
            h.eq(code(envelope("env-00002", raw, "t", app = "evil.app")), 400, "wrong app")
            h.eq(code(good.replace("\"client\":{", "\"clientx\":{")), 400, "no client")
            h.eq(code("{\"client\":{\"app\":\"$PKG\"},\"integrity\":{},\"replay\":$raw,\"run_id\":\"env-00003\"}"), 400, "no build")
            h.eq(code("{\"client\":{\"app\":\"$PKG\",\"build\":7},\"integrity\":{},\"run_id\":\"env-00004\"}"), 400, "no replay")
            h.eq(code("{\"a\":\"" + "x".repeat(17_000) + "\"}"), 413, "body over 16 KB")
            h.eq(code(envelope("env-00005", raw, "T".repeat(9000))), 413, "token over 8 KB")
            val old = fx.svc.handleUpload("pe", envelope("env-00006", raw, "t", build = 0))
            h.eq(old.http, 200, "old build is judged, not errored"); h.eq(reply(old).status, UploadStatus.INVALID, "old build invalid")
            h.eq(fx.runs.size(), 1, "only the build rejection was stored")
            // rate limit: the 40-per-hour window
            val fy = Fx(ServiceConfig(TrustConfig(PKG), uploadsPerHour = 3))
            repeat(3) { h.eq(fy.svc.handleUpload("pr", "{").http, 400, "within limit") }
            val limited = fy.svc.handleUpload("pr", "{")
            h.eq(limited.http, 429, "fourth call"); h.check((limited.retryAfterSec ?: 0) in 1..3600, "retry-after ${limited.retryAfterSec}")
            h.eq(fy.svc.handleUpload("other", "{").http, 400, "another player is not limited")
            fy.now += 3601
            h.eq(fy.svc.handleUpload("pr", "{").http, 400, "window reopened")
        }

        h.test("seed window: a day-old daily upload is fine, an expired or future one is final and free of strikes, mode must match the seed") {
            val fx = Fx()
            val y = fx.bot(fx.yesterday)
            h.eq(reply(fx.send("pw", "win-00001", y)).status, UploadStatus.RANKED, "yesterday is inside the grace window")
            fx.now += 3 * 86_400
            val late = reply(fx.send("pw", "win-00002", y))
            h.eq(late.status, UploadStatus.INVALID, "now five days old")
            fx.now = T0
            val tomorrow = ServerSeeds.dailyId(ServerSeeds.todayUtc(T0).plusDays(1))
            val bogus = mod(y, seedId = tomorrow)
            h.eq(reply(fx.send("pw", "win-00003", bogus)).status, UploadStatus.INVALID, "tomorrow's seed")
            h.eq(reply(fx.send("pw", "win-00004", mod(y, seedId = "D20261399"))).status, UploadStatus.INVALID, "impossible date")
            h.eq(reply(fx.send("pw", "win-00005", mod(y, seedId = "Zzzz"))).status, UploadStatus.INVALID, "unknown id form")
            h.eq(reply(fx.send("pw", "win-00006", mod(y, mode = "FREE", seedId = "F2345ABCDEFGH"))).status, UploadStatus.INVALID, "free id with a daily run does not reproduce")
            h.check(fx.shadow.points("pw", T0) >= 2 && fx.shadow.points("pw", T0) < 4, "only the one non-reproducing run was struck (${fx.shadow.points("pw", T0)})")
            // a rejected expired run is remembered: asking again changes nothing
            fx.now += 3 * 86_400
            h.eq(reply(fx.send("pw", "win-00002", y)).status, UploadStatus.INVALID, "repeat answer is stored")
        }

        h.test("integrity: missing or weak verdicts quarantine (the phone sees RANKED), bound-to-another-request verdicts also strike, Google being down defers") {
            val fx = Fx()
            // one replay per player: the same replay from two players would be flagged as a duplicate
            val mine = HashMap<String, ReplayData>()
            fun replayOf(p: String) = mine.getOrPut(p) { fx.bot(app.arcskip.replay.Seeds.freeId(0x7777_0000_0000L + p.hashCode().toLong() * 977)) }
            fun flagsOf(p: String, id: String, tok: (String) -> String?): Pair<RunRecord, UploadReply> {
                val rep = reply(fx.sendRaw(p, id, ReplayCodec.encode(replayOf(p)), tok)); return Pair(fx.runs.get(p, id)!!, rep)
            }
            val (a, ra) = flagsOf("n1", "int-00001") { null }
            h.eq(a.status, RunStatus.QUARANTINED, "no token"); h.eq(ra.status, UploadStatus.RANKED, "phone is told ranked"); h.check(ra.receiptTag != null, "and holds a receipt")
            h.eq(a.flags, listOf("i:no_token"), "reason"); h.eq(fx.shadow.points("n1", T0), 0, "no strike for a missing token")
            val (b, _) = flagsOf("n2", "int-00002") { fx.decoder.token(RequestHash.of(it), device = setOf("MEETS_BASIC_INTEGRITY"), nowMs = T0 * 1000) }
            h.eq(b.flags, listOf("i:device_weak"), "weak device"); h.eq(fx.shadow.points("n2", T0), 0, "device quality alone is no strike")
            val (c, _) = flagsOf("n3", "int-00003") { fx.decoder.token("someone-elses-hash", nowMs = T0 * 1000) }
            h.eq(c.flags, listOf("i:hash_mismatch"), "token minted for another payload"); h.eq(fx.shadow.points("n3", T0), 1, "binding failure is a strike")
            val (d, _) = flagsOf("n4", "int-00004") { "forged-token" }
            h.eq(d.flags, listOf("i:token_invalid"), "forged token"); h.eq(fx.shadow.points("n4", T0), 1, "strike")
            val (e, _) = flagsOf("n5", "int-00005") { fx.decoder.token(RequestHash.of(it), recog = "UNRECOGNIZED_VERSION", nowMs = T0 * 1000) }
            h.eq(e.flags, listOf("i:app_not_recognized"), "sideloaded")
            val (f, _) = flagsOf("n6", "int-00006") { fx.decoder.token(RequestHash.of(it), ageMs = 3_600_000, nowMs = T0 * 1000) }
            h.eq(f.flags, listOf("i:token_stale"), "an hour-old token")
            // every quarantined run is delivered to the boards as a shadow run and booked as a shadow receipt
            h.eq(fx.sunk.count { it.shadow }, 6, "six shadow deliveries"); h.eq(fx.sunk.count { !it.shadow }, 0, "none public")
            h.check(fx.receipts.byRid(ridOf(ra.receiptTag!!))!!.shadow, "receipt book marks it")
            h.check(ReceiptTag.verify(receiptSecret, ra.receiptTag!!, PgsScore.pack(replayOf("n1").endScore, replayOf("n1").endStreak), "n1"), "decoy receipt verifies like a real one")
            // Google unavailable: not judged, not stored, retried later with the same run id
            fx.decoder.unavailable = true
            val raw7 = ReplayCodec.encode(replayOf("n7"))
            val down = fx.svc.handleUpload("n7", envelope("int-00007", raw7, "whatever"))
            h.eq(down.http, 503, "503"); h.eq(down.retryAfterSec, 30, "retry-after"); h.check(fx.runs.get("n7", "int-00007") == null, "nothing stored")
            fx.decoder.unavailable = false
            h.eq(fx.runs.get("n7", "int-00007") == null, true, "still nothing")
            val back = reply(fx.sendRaw("n7", "int-00007", raw7))
            h.eq(back.status, UploadStatus.RANKED, "accepted once Google is back"); h.eq(fx.runs.get("n7", "int-00007")!!.status, RunStatus.ACCEPTED, "as a clean run")
        }

        h.test("daily attempts: one free run, ad grants add attempts up to the cap, a run that arrives before its grant waits") {
            val fx = Fx()
            val d = fx.today
            val a = fx.bot(d); val b = fx.bot(d, Autopilot(preferSkip = true))
            h.eq(reply(fx.send("pa", "att-00001", a)).status, UploadStatus.RANKED, "first run free")
            val calls = fx.decoder.calls
            val wait = fx.send("pa", "att-00002", b)
            h.eq(reply(wait).status, UploadStatus.LIMIT_PENDING, "second run waits"); h.eq(reply(wait).retryAfterSec, 300, "retry-after")
            h.eq(fx.decoder.calls, calls, "the integrity service is not asked for a run that cannot count")
            h.check(fx.runs.get("pa", "att-00002") == null, "a waiting run is not final")
            h.eq(fx.svc.grantAdAttempt("pa", d, "ev-1"), GrantResult.GRANTED, "ad confirmed")
            h.eq(fx.svc.grantAdAttempt("pa", d, "ev-1"), GrantResult.DUPLICATE, "callback retried by the ad network")
            h.eq(reply(fx.send("pa", "att-00002", b)).status, UploadStatus.RANKED, "same run now ranks")
            h.eq(reply(fx.send("pa", "att-00003", a)).status, UploadStatus.LIMIT_PENDING, "third run waits")
            for (k in 2..5) h.eq(fx.svc.grantAdAttempt("pa", d, "ev-$k"), GrantResult.GRANTED, "grant $k")
            h.eq(fx.svc.grantAdAttempt("pa", d, "ev-6"), GrantResult.OVER_CAP, "sixth ad is over the cap")
            for (k in 3..6) h.eq(reply(fx.send("pa", "att-%05d".format(k), a)).status, UploadStatus.RANKED, "run $k")
            h.eq(reply(fx.send("pa", "att-00007", a)).status, UploadStatus.LIMIT_PENDING, "seventh run: 1 free + 5 ads used")
            h.eq(reply(fx.send("pb", "att-10001", a)).status, UploadStatus.RANKED, "another player has their own free run")
            // per day: yesterday's board has its own attempts
            h.eq(reply(fx.send("pa", "att-20001", fx.bot(fx.yesterday))).status, UploadStatus.RANKED, "yesterday's seed, its own free run")
            // free play is not limited
            val f = fx.bot("F2345ABCDEFGH")
            for (k in 0 until 8) h.eq(reply(fx.send("pa", "frr-%05d".format(k), f)).status, UploadStatus.RANKED, "free run $k")
            // grants for ids that cannot be daily seeds, or are outside the window, are refused
            h.eq(fx.svc.grantAdAttempt("pa", "F2345ABCDEFGH", "evx"), GrantResult.REJECTED, "free id")
            h.eq(fx.svc.grantAdAttempt("pa", "D20200101", "evy"), GrantResult.REJECTED, "expired day")
            // a refused replay does not use the free attempt
            val fz = Fx()
            h.eq(reply(fz.send("pc", "att-30001", mod(a, score = a.endScore + 1))).status, UploadStatus.INVALID, "tampered first run")
            h.eq(reply(fz.send("pc", "att-30002", a)).status, UploadStatus.RANKED, "the free attempt was not spent")
        }

        h.test("shadow ban: after two non-reproducing replays the player's good runs are hidden but answered as ranked") {
            val fx = Fx()
            val r = fx.bot("F2345ABCDEFGH")
            fx.send("sb", "sb-000001", mod(r, score = r.endScore + 5))
            h.check(!fx.shadow.isShadowed("sb", T0), "one strike is not a ban")
            fx.send("sb", "sb-000002", mod(r, score = r.endScore + 6))
            h.check(fx.shadow.isShadowed("sb", T0), "two are")
            val x = reply(fx.send("sb", "sb-000003", r))
            h.eq(x.status, UploadStatus.RANKED, "the player is told nothing"); h.check(x.receiptTag != null, "and gets a receipt")
            val rec = fx.runs.get("sb", "sb-000003")!!
            h.eq(rec.status, RunStatus.QUARANTINED, "stored as quarantined"); h.check("shadowed" in rec.flags, "flag")
            h.check(fx.sunk.single().shadow, "delivered as a shadow run")
            fx.shadow.clear("sb")
            h.eq(reply(fx.send("sb", "sb-000004", r)).status, UploadStatus.RANKED, "after an operator clears the strikes")
            h.eq(fx.runs.get("sb", "sb-000004")!!.status, RunStatus.ACCEPTED, "runs count again")
            fx.now += 31 * 86_400
            h.check(!fx.shadow.isShadowed("sb", fx.now), "strikes also age out by themselves")
        }

        h.test("duplicate replays: the same run from two players quarantines the second; empty runs are exempt; the owner can resend") {
            val fx = Fx()
            val r = fx.bot("F2345ABCDEFGH")
            h.eq(fx.runs.get("a", "x"), null, "sanity")
            h.eq(reply(fx.send("owner", "dup-00001", r)).status, UploadStatus.RANKED, "first uploader")
            h.eq(fx.runs.get("owner", "dup-00001")!!.status, RunStatus.ACCEPTED, "clean")
            h.eq(reply(fx.send("owner", "dup-00002", r)).status, UploadStatus.RANKED, "owner sends it again under a new id")
            h.eq(fx.runs.get("owner", "dup-00002")!!.status, RunStatus.ACCEPTED, "still clean")
            h.eq(reply(fx.send("thief", "dup-00003", r)).status, UploadStatus.RANKED, "second player is not told")
            val t = fx.runs.get("thief", "dup-00003")!!
            h.eq(t.status, RunStatus.QUARANTINED, "quarantined"); h.eq(t.flags, listOf("dup_replay"), "reason"); h.eq(fx.shadow.points("thief", T0), 1, "strike")
            // trivial runs are identical for everyone and must not trip it
            val seed = fx.seeds.resolve("F2345ABCDEFGH")!!
            val z = idle("F2345ABCDEFGH", seed, Sim.MODE_FREE)
            h.eq(z.endScore, 0, "an idle run scores nothing")
            val zr = reply(fx.send("lazy1", "idle-0001", z))
            h.eq(zr.status, UploadStatus.SAVED, "valid but scoreless runs are saved, not ranked"); h.check(zr.receiptTag == null, "no receipt")
            h.eq(reply(fx.send("lazy2", "idle-0002", z)).status, UploadStatus.SAVED, "second player's identical empty run")
            h.check(fx.runs.get("lazy2", "idle-0002")!!.flags.isEmpty(), "not flagged")
            h.eq(fx.sunk.count { it.playerId.startsWith("lazy") }, 0, "nothing delivered for scoreless runs")
        }

        h.test("behaviour plumbing: a flagged run is quarantined with a strike; only the config decides what is flagged") {
            val strict = Fx(ServiceConfig(TrustConfig(PKG), behaviour = BehaviourConfig(minGapCv = 50.0)))
            val r = strict.bot(strict.today, Autopilot(), false)
            h.check(r.taps.size >= 30, "fixture has at least 30 taps (${r.taps.size})")
            h.eq(reply(strict.send("bb", "bh-000001", r)).status, UploadStatus.RANKED, "answered ranked")
            val rec = strict.runs.get("bb", "bh-000001")!!
            h.eq(rec.status, RunStatus.QUARANTINED, "quarantined"); h.check("b:gap_regular" in rec.flags, "flag ${rec.flags}"); h.eq(strict.shadow.points("bb", T0), 1, "one strike")
            val lax = Fx(ServiceConfig(TrustConfig(PKG), behaviour = BehaviourConfig(minGapCv = 0.0, maxModalGapShare = 1.0, maxFastGapShare = 1.0, maxSweetRate = 2.0, patternRepeats = 100000)))
            h.eq(lax.runs.size(), 0, "fresh")
            h.eq(reply(lax.send("bb", "bh-000002", lax.bot(lax.today))).status, UploadStatus.RANKED, "ranked")
            h.eq(lax.runs.get("bb", "bh-000002")!!.status, RunStatus.ACCEPTED, "accepted when nothing can trip")
        }

        h.test("refresh: a new receipt for a run already on file; quarantined runs get a decoy; rejected and unknown runs do not") {
            val fx = Fx()
            val r = fx.bot("F2345ABCDEFGH")
            val first = reply(fx.send("rf", "rf-000001", r))
            fx.now += 73 * 3600
            val fresh = reply(fx.svc.refreshReceipt("rf", "rf-000001"))
            h.eq(fresh.status, UploadStatus.RANKED, "ranked"); h.check(fresh.receiptTag != first.receiptTag, "new tag")
            h.eq(fresh.receiptExpiresUtcSec, fx.now + 72 * 3600, "new expiry")
            val packed = PgsScore.pack(r.endScore, r.endStreak)
            h.check(ReceiptTag.verify(receiptSecret, fresh.receiptTag!!, packed, "rf"), "verifies")
            h.eq(ridOf(fresh.receiptTag!!), ridOf(first.receiptTag!!), "same receipt id, so the book entry still applies")
            h.eq(fx.svc.refreshReceipt("rf", "nope-00001").http, 404, "unknown run")
            h.eq(fx.svc.refreshReceipt("rf", "bad id").http, 400, "bad id")
            h.eq(fx.svc.refreshReceipt("other", "rf-000001").http, 404, "another player's run id is unknown to them")
            fx.now += 10
            fx.send("rf", "rf-000002", mod(r, score = 1))
            h.eq(reply(fx.svc.refreshReceipt("rf", "rf-000002")).status, UploadStatus.INVALID, "rejected run")
            val q = reply(fx.sendRaw("qq", "rf-000003", ReplayCodec.encode(r)) { null })
            fx.now += 10
            val qf = reply(fx.svc.refreshReceipt("qq", "rf-000003"))
            h.eq(qf.status, UploadStatus.RANKED, "quarantined run still looks ranked"); h.check(qf.receiptTag != null && qf.receiptTag != q.receiptTag, "with a new tag")
        }

        h.test("boards hand-off: a failing sink does not fail the upload and the run is redelivered later") {
            val fx = Fx()
            val r = fx.bot("F2345ABCDEFGH")
            fx.sinkFail = true
            val x = reply(fx.send("sk", "sk-000001", r))
            h.eq(x.status, UploadStatus.RANKED, "player still ranked"); h.eq(fx.sunk.size, 0, "sink was down"); h.eq(fx.svc.counter("sink_failed"), 1L, "counted")
            h.eq(fx.svc.redeliver(), 1, "still failing")
            fx.sinkFail = false
            h.eq(fx.svc.redeliver(), 0, "delivered")
            h.eq(fx.sunk.size, 1, "boards have it"); h.eq(fx.svc.redeliver(), 0, "nothing left")
        }

        h.test("false positives: bots with finger-like timing jitter are not flagged by the default thresholds; deterministic bots are reported") {
            val cfg = BehaviourConfig()
            var judged = 0; var flaggedJitter = 0
            val seeds = HmacSeedResolver(secret, { T0 })
            val ids = (0 until 40).map { ServerSeeds.dailyId(ServerSeeds.todayUtc(T0)) to it } .map { (_, k) -> app.arcskip.replay.Seeds.freeId(0x1234_5678_9ABCL * (k + 1) + k) }
            val perFlag = HashMap<String, Int>()
            for ((k, id) in ids.withIndex()) {
                val seed = seeds.resolve(id)!!
                val rp = jittered(id, seed, Sim.MODE_FREE, 6, 0x9E3779B97F4A7C15uL.toLong() + k)
                val col = BehaviourCollector()
                val res = app.arcskip.replay.ReplayVerifier.verify(rp, seeds, null, Sim(), col::onStep)
                h.check(res.ok, "jittered replay re-runs ($id: ${res.reason})")
                if (rp.taps.size >= cfg.minTapsForGapChecks) {
                    judged++
                    val rep = Behaviour.evaluate(cfg, rp.taps, col)
                    if (rep.flags.isNotEmpty()) { flaggedJitter++; for (f in rep.flags) perFlag.merge(f, 1, Int::plus) }
                }
            }
            println("       jittered bots: $judged of 40 runs long enough to judge, $flaggedJitter flagged $perFlag")
            h.check(judged >= 10, "enough long runs to mean something ($judged)")
            h.eq(flaggedJitter, 0, "no jittered run flagged")
            var botFlagged = 0; var botJudged = 0
            val botFlags = HashMap<String, Int>()
            for ((k, id) in ids.withIndex()) {
                val seed = seeds.resolve(id)!!
                val col = BehaviourCollector()
                val rp = BotRunner.run(Sim(), Autopilot(waitForSweet = true), id, seed, Sim.MODE_FREE).replay
                app.arcskip.replay.ReplayVerifier.verify(rp, seeds, null, Sim(), col::onStep)
                if (rp.taps.size >= cfg.minTapsForGapChecks) { botJudged++; val rep = Behaviour.evaluate(cfg, rp.taps, col); if (rep.flags.isNotEmpty()) { botFlagged++; for (f in rep.flags) botFlags.merge(f, 1, Int::plus) } }
            }
            println("       sweet-waiting autopilot: $botFlagged of $botJudged judged runs flagged $botFlags (thresholds are provisional; see doc 11)")
        }

        h.test("cost: re-running and judging a replay takes milliseconds") {
            val fx = Fx(ServiceConfig(TrustConfig(PKG), uploadsPerHour = 1_000_000))
            val runs = (0 until 30).map { k -> fx.bot(app.arcskip.replay.Seeds.freeId(0x5151_5151_5151L * (k + 3) + k), if (k % 2 == 0) Autopilot() else Autopilot(preferSkip = true)) }
            val warm = runs.take(5)
            for ((i, r) in warm.withIndex()) fx.send("warm$i", "warm-%05d".format(i), r)
            val times = ArrayList<Double>(); var ticks = 0L
            for ((i, r) in runs.withIndex()) {
                val raw = ReplayCodec.encode(r); val body = envelope("cost-%05d".format(i), raw, fx.good(raw))
                val t0 = System.nanoTime()
                val x = fx.svc.handleUpload("cp$i", body)
                times.add((System.nanoTime() - t0) / 1e6)
                ticks += r.endTick
                h.eq(reply(x).status, UploadStatus.RANKED, "run $i")
            }
            times.sort()
            val mean = times.average()
            println("       validation: mean %.2f ms, median %.2f ms, p95 %.2f ms, max %.2f ms over %d replays (avg %d ticks)".format(mean, times[times.size / 2], times[(times.size * 95) / 100], times.last(), times.size, ticks / times.size))
            h.check(mean < 100.0, "mean under 100 ms (${"%.2f".format(mean)})")
        }

        h.test("seed publisher: signed manifest carries the seed the validator derives, is idempotent, and is never served early") {
            val kp = app.arcskip.wire.ManifestCodec.newKeyPair()
            val store = InMemoryManifestStore()
            val pub = SeedPublisher(secret, kp.private, store)
            val today = ServerSeeds.todayUtc(T0)
            val signed = pub.publishDue(T0)
            val m = app.arcskip.wire.ManifestCodec.verify(signed, kp.public)!!
            h.eq(m.seedId, ServerSeeds.dailyId(today), "seed id")
            h.eq(m.seed, HmacSeedResolver(secret, { T0 }).resolve(m.seedId), "same seed the validator will use")
            h.eq(m.validFromUtcSec, today.atStartOfDay(java.time.ZoneOffset.UTC).toEpochSecond(), "valid from midnight UTC")
            h.eq(m.sim, app.arcskip.sim.Tuning.SIM_VERSION, "sim version")
            h.eq(pub.publishDue(T0 + 5), signed, "a retry returns the stored manifest")
            h.eq(pub.publish(today), signed, "publishing the same day again changes nothing")
            h.check(app.arcskip.wire.ManifestCodec.verify(signed, app.arcskip.wire.ManifestCodec.newKeyPair().public) == null, "another key does not verify")
            h.check(app.arcskip.wire.ManifestCodec.verify(signed.replace("\"sim\\\":\\\"" + app.arcskip.sim.Tuning.SIM_VERSION, "\"sim\\\":\\\"s0"), kp.public) == null, "an edited body does not verify")
            h.eq(pub.fetch(m.seedId, T0), signed, "served today")
            val tomorrow = ServerSeeds.dailyId(today.plusDays(1))
            pub.publish(today.plusDays(1))
            h.eq(pub.fetch(tomorrow, T0), null, "tomorrow's manifest exists but is not served yet")
            h.check(pub.fetch(tomorrow, T0 + 86_400) != null, "served once the day begins")
            h.eq(pub.fetch("Dbogus", T0), null, "bad id"); h.eq(pub.fetch(ServerSeeds.dailyId(today.minusDays(9)), T0), null, "never published")
            h.check(m.seed != ServerSeeds.dailySeed(ByteArray(32) { 3 }, m.seedId), "another secret gives another seed")
        }
    }

    fun run() = h.run()
}
