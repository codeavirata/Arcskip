package app.arcskip.backend.server

import app.arcskip.backend.DecodeResult
import app.arcskip.backend.GoogleIntegrityDecoder
import app.arcskip.backend.IntegrityDecoder
import app.arcskip.backend.IntegrityJson
import app.arcskip.wire.ManifestCodec

/**
 * Development entry point: in-memory storage, one process. Production needs the Postgres and Redis adapters behind the
 * existing ports, a Play Games sign-in [Authenticator], and Google credentials for the Play Integrity decode; none of those
 * exist in this repository. Environment: ARCSKIP_PORT, ARCSKIP_PACKAGE, ARCSKIP_DAILY_SECRET, ARCSKIP_RECEIPT_SECRET,
 * ARCSKIP_SESSION_SECRET, ARCSKIP_EVENT_KEY (all secrets are hex or text, at least 16 bytes).
 * Flags: --dev-trust accepts "dev:<requestHash>" integrity tokens as strong and "dev:<id>" login codes as that player (never in production).
 */
fun main(args: Array<String>) {
    val devTrust = "--dev-trust" in args
    fun env(k: String, d: String? = null): String = System.getenv(k) ?: d ?: error("set $k")
    fun secret(k: String): ByteArray = env(k, if (devTrust) "dev-secret-$k-0123456789" else null).toByteArray(Charsets.UTF_8)
    val pkg = env("ARCSKIP_PACKAGE", "app.arcskip")
    val clock = { System.currentTimeMillis() / 1000 }
    val keys = ManifestCodec.newKeyPair()
    val cfg = BackendConfig(pkg, secret("ARCSKIP_DAILY_SECRET"), secret("ARCSKIP_RECEIPT_SECRET"), secret("ARCSKIP_SESSION_SECRET"), env("ARCSKIP_EVENT_KEY", if (devTrust) "dev-event-key" else null), keys.private)
    val decoder: IntegrityDecoder = if (devTrust) DevTrustDecoder(pkg, clock) else GoogleIntegrityDecoder(pkg, { System.getenv("ARCSKIP_GOOGLE_ACCESS_TOKEN") })
    val be = Backend(cfg, clock, decoder, exchanger = if (devTrust) DevAuthExchanger else null)
    val http = ArcSkipHttp(be, port = env("ARCSKIP_PORT", "8080").toInt(), host = if (devTrust) "127.0.0.1" else "0.0.0.0")
    http.start()
    println("arcskip backend on :${http.port} (in-memory, ${if (devTrust) "DEV TRUST" else "google integrity"})")
    if (devTrust) println("manifest public key (raw, base64url): " + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(ManifestCodec.rawPublic(keys.public)))
    Thread.currentThread().join()
}

/** Development only: any token "dev:<requestHash>" is a perfect verdict for that hash. */
class DevTrustDecoder(private val pkg: String, private val nowSec: () -> Long) : IntegrityDecoder {
    override fun decode(token: String): DecodeResult {
        if (!token.startsWith("dev:")) return DecodeResult.Invalid("not a dev token")
        return DecodeResult.Ok(
            app.arcskip.backend.IntegrityPayload(pkg, token.removePrefix("dev:"), nowSec() * 1000, "PLAY_RECOGNIZED", pkg, emptyList(), 1, setOf("MEETS_DEVICE_INTEGRITY"), "LICENSED"),
        )
    }
}
