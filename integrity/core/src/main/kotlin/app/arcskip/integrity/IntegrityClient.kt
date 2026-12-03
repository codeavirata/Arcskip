package app.arcskip.integrity

/*
 * Client side of Play Integrity (standard API). The Android adapter implements [IntegrityPort] over
 * StandardIntegrityManager; the lifecycle decisions live here so they can be tested on a JVM:
 *   - the token provider is prepared once and kept (re-prepared when Play invalidates it),
 *   - every token is bound to the request hash of the exact payload being uploaded,
 *   - failure never blocks an upload: the run goes up without a token and the server quarantines it.
 */

enum class IntegrityError { NETWORK, PLAY_SERVICES_UNAVAILABLE, PROVIDER_INVALID, TOO_MANY_REQUESTS, API_NOT_AVAILABLE, OTHER }

sealed class PortResult<out T> {
    class Ok<T>(val value: T) : PortResult<T>()
    class Err(val error: IntegrityError, val detail: String = "") : PortResult<Nothing>()
}

/** Blocking port; call from a worker thread. The adapter turns Play's Task<> into a blocking call. */
interface IntegrityPort {
    fun prepare(): PortResult<Unit>
    fun request(requestHash: String): PortResult<String>
}

sealed class TokenResult {
    class Token(val value: String) : TokenResult()
    /** [retryable] true means a later attempt may work (network, rate limit); false means this device will not get one. */
    class Unavailable(val reason: String, val retryable: Boolean) : TokenResult()
}

fun interface IntegrityTokens {
    fun token(requestHash: String): TokenResult
}

class IntegrityClient(
    private val port: IntegrityPort,
    private val nowMs: () -> Long = System::currentTimeMillis,
    /** How long after a failed prepare before the next prepare is tried. */
    private val prepareBackoffMs: LongArray = longArrayOf(30_000, 120_000, 600_000, 1_800_000),
) : IntegrityTokens {
    private var prepared = false
    private var failures = 0
    private var notBefore = 0L
    private var permanentlyOff = false

    val isPrepared: Boolean get() = prepared
    val isPermanentlyUnavailable: Boolean get() = permanentlyOff

    /** Call at app start and whenever the app returns to the foreground; cheap when already prepared or backing off. */
    fun warmUp(): Boolean {
        if (permanentlyOff) return false
        if (prepared || nowMs() < notBefore) return prepared
        return doPrepare()
    }

    private fun doPrepare(): Boolean {
        when (val r = port.prepare()) {
            is PortResult.Ok -> {
                prepared = true
                failures = 0
                notBefore = 0
            }
            is PortResult.Err -> {
                prepared = false
                if (r.error == IntegrityError.API_NOT_AVAILABLE) permanentlyOff = true
                else notBefore = nowMs() + prepareBackoffMs[minOf(failures, prepareBackoffMs.size - 1)]
                failures++
            }
        }
        return prepared
    }

    override fun token(requestHash: String): TokenResult {
        if (requestHash.isEmpty()) return TokenResult.Unavailable("empty request hash", false)
        if (permanentlyOff) return TokenResult.Unavailable("Play Integrity is not available on this device", false)
        if (!prepared && !doPrepare()) {
            return if (permanentlyOff) TokenResult.Unavailable("Play Integrity is not available on this device", false)
            else TokenResult.Unavailable("token provider not ready", true)
        }
        var again = true
        while (true) {
            when (val r = port.request(requestHash)) {
                is PortResult.Ok -> return TokenResult.Token(r.value)
                is PortResult.Err -> when (r.error) {
                    IntegrityError.PROVIDER_INVALID -> {
                        // Play dropped the provider: prepare again and retry exactly once.
                        prepared = false
                        if (!again || !doPrepare()) return TokenResult.Unavailable("provider invalid", true)
                        again = false
                    }
                    IntegrityError.API_NOT_AVAILABLE -> {
                        permanentlyOff = true
                        prepared = false
                        return TokenResult.Unavailable("Play Integrity is not available on this device", false)
                    }
                    IntegrityError.NETWORK, IntegrityError.TOO_MANY_REQUESTS, IntegrityError.PLAY_SERVICES_UNAVAILABLE ->
                        return TokenResult.Unavailable(r.error.name, true)
                    IntegrityError.OTHER -> return TokenResult.Unavailable("error ${r.detail}", true)
                }
            }
        }
    }
}
