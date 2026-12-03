package app.arcskip.wire

import app.arcskip.testkit.Harness

fun main(): Unit = kotlin.system.exitProcess(WireTests.run())

object WireTests {
    private val h = Harness("wire tests")
    private val secret = ByteArray(32) { (it * 7 + 3).toByte() }

    private fun failsToParse(t: String): Boolean = try { Json.parseObject(t); false } catch (e: JsonException) { true }

    init {
        h.test("request hash: SHA-256 of the canonical text, base64url, unpadded (known vector)") {
            h.eq(RequestHash.of(""), "47DEQpj8HBSa-_TImW-5JCeuQeRkm5NMpJWZG3hSuFU", "empty string")
            h.eq(RequestHash.of("abc"), "ungWv48Bz-pBQUDeXa4iI7ADYaOWF3qctBD_YfIAFa0", "abc")
            h.check('=' !in RequestHash.of("x") && RequestHash.of("x").length == 43, "unpadded, 43 chars")
        }

        h.test("pgs score: score x 1000 + streak, streak breaks ties, clamps instead of overflowing into the score") {
            h.eq(PgsScore.pack(123, 9), 123_009L, "pack")
            h.eq(PgsScore.score(123_009), 123, "score back")
            h.eq(PgsScore.streak(123_009), 9, "streak back")
            h.check(PgsScore.pack(50, 12) > PgsScore.pack(50, 11), "same score: longer streak ranks higher")
            h.check(PgsScore.pack(51, 0) > PgsScore.pack(50, 999), "a higher score always wins")
            h.eq(PgsScore.pack(7, 5000), 7_999L, "streak clamped to 999")
            h.eq(PgsScore.pack(-3, -1), 0L, "negatives clamp")
            h.eq(PgsScore.pack(Int.MAX_VALUE, 999), 2_147_483_647_999L, "max score fits a Long")
            for (s in intArrayOf(0, 1, 15, 999, 100_000)) for (k in intArrayOf(0, 1, 500, 999)) {
                val p = PgsScore.pack(s, k)
                if (PgsScore.score(p) != s || PgsScore.streak(p) != k) h.check(false, "roundtrip $s $k")
            }
        }

        h.test("receipt tag: 41 URI-safe characters (under the 64-character Play Games limit), parses back, bound to player and score") {
            val rid = ByteArray(8) { (it + 1).toByte() }
            val packed = PgsScore.pack(321, 14)
            val tag = ReceiptTag.issue(secret, rid, 1_800_000_000L, packed, "player-1")
            h.eq(tag.length, ReceiptTag.LENGTH, "length")
            h.check(ReceiptTag.isValidScoreTag(tag), "valid as a Play Games score tag")
            val p = ReceiptTag.parse(tag)!!
            h.eq(p.expirySec, 1_800_000_000L, "expiry")
            h.check(p.rid.contentEquals(rid), "receipt id")
            h.check(ReceiptTag.verify(secret, tag, packed, "player-1"), "verifies for the right player and score")
            h.check(!ReceiptTag.verify(secret, tag, packed + 1, "player-1"), "a different score fails")
            h.check(!ReceiptTag.verify(secret, tag, packed, "player-2"), "another player cannot use it")
            h.check(!ReceiptTag.verify(ByteArray(32), tag, packed, "player-1"), "another server key fails")
            val flipped = tag.substring(0, 20) + (if (tag[20] == 'A') 'B' else 'A') + tag.substring(21)
            h.check(!ReceiptTag.verify(secret, flipped, packed, "player-1"), "tampered mac fails")
            h.eq(ReceiptTag.parse(tag.dropLast(1)), null, "short tag")
            h.eq(ReceiptTag.parse("x1" + tag.substring(2)), null, "wrong prefix")
            h.eq(ReceiptTag.parse("r1" + "!".repeat(39)), null, "garbage")
            h.check(!ReceiptTag.isValidScoreTag("a".repeat(65)), "65 characters is too long")
            h.check(!ReceiptTag.isValidScoreTag("has space") && !ReceiptTag.isValidScoreTag("a/b") && !ReceiptTag.isValidScoreTag(""), "unsafe characters")
            h.check(ReceiptTag.isValidScoreTag("a-b_c.d~e"), "all four unreserved punctuation marks")
            val far = ReceiptTag.issue(secret, rid, 0xFFFF_FFFFL, 0, "p")
            h.eq(ReceiptTag.parse(far)!!.expirySec, 0xFFFF_FFFFL, "max expiry survives")
        }

        h.test("upload reply: round trip, optional parts, and refusal of malformed input") {
            val tag = ReceiptTag.issue(secret, ByteArray(8), 1000, 5, "p")
            val r = UploadReply("run-12345678", UploadStatus.RANKED, 321, 14, tag, 1_800_000_000L)
            val back = UploadReply.fromJson(r.toJson())!!
            h.check(back.runId == "run-12345678" && back.status == UploadStatus.RANKED && back.score == 321 && back.streak == 14, "fields")
            h.eq(back.receiptTag, tag, "tag")
            h.eq(back.receiptExpiresUtcSec, 1_800_000_000L, "expiry")
            val lim = UploadReply.fromJson(UploadReply("run-12345678", UploadStatus.LIMIT_PENDING, 10, 1, retryAfterSec = 300).toJson())!!
            h.check(lim.receiptTag == null && lim.retryAfterSec == 300, "limit reply")
            h.eq(UploadReply.fromJson("{}"), null, "empty")
            h.eq(UploadReply.fromJson("not json"), null, "garbage")
            h.eq(UploadReply.fromJson("{\"run_id\":\"a\",\"score\":1,\"status\":\"NOPE\",\"streak\":0}"), null, "unknown status")
            h.eq(UploadReply.fromJson("{\"receipt\":\"has space\",\"run_id\":\"abcdefgh\",\"score\":1,\"status\":\"RANKED\",\"streak\":0}"), null, "tag that Play Games would refuse")
        }

        h.test("json: objects, nesting, escapes and the exact source span of a top-level value") {
            val t = "{\"b\": {\"x\":[1,2,{\"y\":\"q\\\"z\"}]}, \"a\":\"h\\u0041\\n\", \"n\":-12, \"t\":true, \"z\":null}"
            val p = Json.parseObject(t)
            h.eq(p.root["a"], "hA\n", "escapes")
            h.eq(p.root["n"], -12L, "negative integer")
            h.eq(p.root["t"], true, "bool")
            h.check(p.root.containsKey("z") && p.root["z"] == null, "null")
            h.eq(p.raw(t, "b"), "{\"x\":[1,2,{\"y\":\"q\\\"z\"}]}", "raw span keeps the exact bytes, nested quotes included")
            h.eq(p.raw(t, "n"), "-12", "raw number")
            h.eq(p.raw(t, "missing"), null, "no span for a missing key")
            h.eq(Json.parseObject("{\"k\":\"" + "é€😀" + "\"}").root["k"], "é€😀", "unicode passes through")
            h.eq(Json.quote("a\"b\\c\n\u0001"), "\"a\\\"b\\\\c\\n\\u0001\"", "quote")
        }

        h.test("json: strict about everything a hostile client could try") {
            val bad = listOf(
                "", "[]", "{", "{\"a\":1,}", "{\"a\":1}x", "{\"a\":1.5}", "{\"a\":1e3}", "{\"a\":01}", "{\"a\":+1}", "{\"a\" 1}", "{a:1}",
                "{\"a\":\"\u0001\"}", "{\"a\":\"\\x\"}", "{\"a\":1,\"a\":2}", "{\"a\":123456789012345678901}", "{\"a\":tru}", "{\"a\":\"unterminated}",
            )
            for (b in bad) if (!failsToParse(b)) h.check(false, "accepted: $b")
            h.check(failsToParse("{\"a\":" + "[".repeat(20) + "]".repeat(20) + "}"), "depth limit")
            h.check(!failsToParse("{\"a\":[[[[1]]]]}"), "reasonable depth is fine")
        }

        h.test("seed manifest: Ed25519 signature verifies, any change to body or signature does not, raw key round trip") {
            val kp = ManifestCodec.newKeyPair()
            val m = SeedManifest("D20261203", 1_764_720_000L, "s1", -0x123456789abcdefL)
            val signed = ManifestCodec.sign(m, kp.private)
            val ok = ManifestCodec.verify(signed, kp.public)!!
            h.check(ok.seedId == "D20261203" && ok.validFromUtcSec == 1_764_720_000L && ok.sim == "s1" && ok.seed == m.seed, "fields survive, including a negative seed")
            h.eq(m.body(), "{\"seed\":\"" + java.lang.Long.toHexString(m.seed) + "\",\"seed_id\":\"D20261203\",\"sim\":\"s1\",\"valid_from\":1764720000}", "canonical body")
            val raw = ManifestCodec.rawPublic(kp.public)
            h.eq(raw.size, 32, "raw key is 32 bytes")
            h.check(ManifestCodec.verify(signed, ManifestCodec.publicFromRaw(raw)) != null, "verifies with the embedded raw key")
            h.eq(ManifestCodec.verify(signed.replace("D20261203", "D20261204"), kp.public), null, "tampered body")
            val sigAt = signed.indexOf("\"sig\":\"") + 7
            val flipped = signed.substring(0, sigAt) + (if (signed[sigAt] == 'A') 'B' else 'A') + signed.substring(sigAt + 1)
            h.eq(ManifestCodec.verify(flipped, kp.public), null, "tampered signature")
            h.eq(ManifestCodec.verify(signed, ManifestCodec.newKeyPair().public), null, "someone else's key")
            h.eq(ManifestCodec.verify("garbage", kp.public), null, "garbage")
        }

        h.test("run ids: safe for file names and keys") {
            h.check(RunIds.isValid("run-12345678") && RunIds.isValid("A_b-9zZ0aaaaaaaaaaaaaa"), "good ids")
            for (b in listOf("", "short", "../etc/passwd1", "a b c d e f g h", "x".repeat(41), "name.with.dot1", "tab\tchars12")) h.check(!RunIds.isValid(b), "bad id: $b")
        }
    }

    fun run(): Int = h.run()
}
