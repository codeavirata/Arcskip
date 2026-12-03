package app.arcskip.integrity

import app.arcskip.testkit.Harness

fun main(): Unit = kotlin.system.exitProcess(IntegrityTests.run())

object IntegrityTests {
    private val h = Harness("integrity client tests")

    private class FakePort : IntegrityPort {
        var prepares = 0
        var requests = 0
        val prepareScript = ArrayDeque<PortResult<Unit>>()
        val requestScript = ArrayDeque<PortResult<String>>()
        var lastHash = ""
        override fun prepare(): PortResult<Unit> { prepares++; return prepareScript.removeFirstOrNull() ?: PortResult.Ok(Unit) }
        override fun request(requestHash: String): PortResult<String> { requests++; lastHash = requestHash; return requestScript.removeFirstOrNull() ?: PortResult.Ok("tok-$requests") }
    }

    private fun err(e: IntegrityError) = PortResult.Err(e)

    init {
        h.test("warm-up prepares once and then costs nothing") {
            val p = FakePort(); var t = 0L
            val c = IntegrityClient(p, { t })
            h.check(c.warmUp() && c.isPrepared, "prepared")
            c.warmUp(); c.warmUp()
            h.eq(p.prepares, 1, "one prepare call")
        }

        h.test("a token is bound to the exact request hash it was asked for") {
            val p = FakePort()
            val c = IntegrityClient(p, { 0 })
            val r = c.token("HASH-123")
            h.check(r is TokenResult.Token && r.value == "tok-1", "token returned")
            h.eq(p.lastHash, "HASH-123", "the hash is passed through untouched")
            h.eq(p.prepares, 1, "token() prepares on demand")
            h.check(c.token("") is TokenResult.Unavailable, "an empty hash is refused")
        }

        h.test("failed prepare backs off, then recovers; the schedule grows and is capped") {
            val p = FakePort(); var t = 1_000L
            p.prepareScript.addAll(listOf(err(IntegrityError.NETWORK), err(IntegrityError.NETWORK), err(IntegrityError.NETWORK), err(IntegrityError.NETWORK), err(IntegrityError.NETWORK)))
            val c = IntegrityClient(p, { t }, longArrayOf(100, 200, 400))
            h.check(!c.warmUp(), "first prepare fails")
            h.eq(p.prepares, 1, "one call")
            t += 99; c.warmUp(); h.eq(p.prepares, 1, "still inside the 100 ms back-off")
            t += 1; c.warmUp(); h.eq(p.prepares, 2, "retried after 100 ms")
            t += 199; c.warmUp(); h.eq(p.prepares, 2, "back-off doubled to 200 ms")
            t += 1; c.warmUp(); h.eq(p.prepares, 3, "retried after 200 ms")
            t += 400; c.warmUp(); h.eq(p.prepares, 4, "400 ms")
            t += 399; c.warmUp(); h.eq(p.prepares, 4, "capped at the last step, not growing further")
            t += 1; c.warmUp(); h.eq(p.prepares, 5, "retried at the cap")
            val tok = c.token("H")
            h.check(tok is TokenResult.Token, "a later success works")
            h.check(c.isPrepared, "prepared")
        }

        h.test("an invalidated provider is re-prepared once and the request retried; twice in a row gives up") {
            val p = FakePort()
            val c = IntegrityClient(p, { 0 })
            c.warmUp()
            p.requestScript.add(err(IntegrityError.PROVIDER_INVALID))
            val ok = c.token("H")
            h.check(ok is TokenResult.Token, "recovered")
            h.eq(p.prepares, 2, "prepared again")
            h.eq(p.requests, 2, "requested twice")
            p.requestScript.addAll(listOf(err(IntegrityError.PROVIDER_INVALID), err(IntegrityError.PROVIDER_INVALID)))
            val bad = c.token("H")
            h.check(bad is TokenResult.Unavailable && bad.retryable, "gives up after one re-prepare")
            h.eq(p.requests, 4, "no endless loop")
        }

        h.test("transient failures are retryable, a missing API is permanent and stops all further calls") {
            val p = FakePort()
            val c = IntegrityClient(p, { 0 })
            c.warmUp()
            for (e in listOf(IntegrityError.NETWORK, IntegrityError.TOO_MANY_REQUESTS, IntegrityError.PLAY_SERVICES_UNAVAILABLE, IntegrityError.OTHER)) {
                p.requestScript.add(err(e))
                val r = c.token("H")
                h.check(r is TokenResult.Unavailable && r.retryable, "retryable: $e")
            }
            p.requestScript.add(err(IntegrityError.API_NOT_AVAILABLE))
            val r = c.token("H")
            h.check(r is TokenResult.Unavailable && !r.retryable, "permanent")
            val calls = p.requests + p.prepares
            h.check(c.isPermanentlyUnavailable && !c.warmUp(), "stays off")
            c.token("H"); c.token("H")
            h.eq(p.requests + p.prepares, calls, "no more calls to Play")
            val q = FakePort(); q.prepareScript.add(err(IntegrityError.API_NOT_AVAILABLE))
            val d = IntegrityClient(q, { 0 })
            val t = d.token("H")
            h.check(t is TokenResult.Unavailable && !t.retryable && d.isPermanentlyUnavailable, "permanent from prepare too")
        }
    }

    fun run(): Int = h.run()
}
