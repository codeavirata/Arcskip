package app.arcskip.backend

import app.arcskip.wire.Json
import app.arcskip.wire.JsonException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/*
 * Play Integrity on the server (design doc 6.2 step 2). The phone attaches a standard-request token whose requestHash is
 * the SHA-256 of the canonical replay JSON. The server decodes it with Google, then checks that the verdict is about
 * this package, this payload and this moment. A weak or missing verdict never rejects a run: it quarantines it.
 */

/** The parts of the decoded verdict the validator looks at. Field names follow the Play Integrity verdict page. */
class IntegrityPayload(
    val requestPackage: String,
    val requestHash: String,
    val timestampMs: Long,
    val appRecognition: String,
    val appPackage: String?,
    val certDigests: List<String>,
    val versionCode: Long?,
    val deviceVerdicts: Set<String>,
    val licensing: String?,
)

sealed class DecodeResult {
    class Ok(val payload: IntegrityPayload) : DecodeResult()

    /** Google refused or could not parse the token: forged, truncated, or from another app. */
    class Invalid(val why: String) : DecodeResult()

    /** Google could not be asked (network, quota, auth). The upload is answered 503 and retried, never judged. */
    class Unavailable(val why: String) : DecodeResult()
}

fun interface IntegrityDecoder {
    fun decode(token: String): DecodeResult
}

class TrustConfig(
    val expectedPackage: String,
    /** MEETS_DEVICE_INTEGRITY (or STRONG) required for a ranked run. */
    val requireDevice: Boolean = true,
    val requireRecognizedApp: Boolean = true,
    val maxTokenAgeMs: Long = 30 * 60_000L,
    /** Signing certificate digests (base64url SHA-256). Empty = not checked (development). */
    val allowedCertDigests: Set<String> = emptySet(),
)

sealed class Trust {
    object Strong : Trust()

    /** [reasons] are stable machine names; [bindingBroken] means the verdict is about some other request. */
    class Weak(val reasons: List<String>, val bindingBroken: Boolean = false) : Trust()

    class Retry(val why: String) : Trust()
}

object IntegrityClassifier {
    fun classify(cfg: TrustConfig, decoder: IntegrityDecoder, token: String?, error: String?, expectedHash: String, nowMs: Long): Trust {
        if (token == null) return Trust.Weak(listOf("no_token"))
        return when (val d = decoder.decode(token)) {
            is DecodeResult.Unavailable -> Trust.Retry(d.why)
            is DecodeResult.Invalid -> Trust.Weak(listOf("token_invalid"), bindingBroken = true)
            is DecodeResult.Ok -> judge(cfg, d.payload, expectedHash, nowMs)
        }
    }

    fun judge(cfg: TrustConfig, p: IntegrityPayload, expectedHash: String, nowMs: Long): Trust {
        val why = ArrayList<String>(2)
        var binding = false
        // requestDetails first: a verdict about a different request says nothing about this one.
        if (p.requestPackage != cfg.expectedPackage) { why += "package_mismatch"; binding = true }
        if (p.requestHash != expectedHash) { why += "hash_mismatch"; binding = true }
        if (p.timestampMs <= 0 || nowMs - p.timestampMs > cfg.maxTokenAgeMs || p.timestampMs - nowMs > 5 * 60_000L) { why += "token_stale"; binding = true }
        if (cfg.requireRecognizedApp) {
            if (p.appRecognition != "PLAY_RECOGNIZED") why += "app_not_recognized"
            else if (p.appPackage != cfg.expectedPackage) why += "app_package_mismatch"
            else if (cfg.allowedCertDigests.isNotEmpty() && p.certDigests.none { it in cfg.allowedCertDigests }) why += "cert_mismatch"
        }
        if (cfg.requireDevice && "MEETS_DEVICE_INTEGRITY" !in p.deviceVerdicts && "MEETS_STRONG_INTEGRITY" !in p.deviceVerdicts) why += "device_weak"
        return if (why.isEmpty()) Trust.Strong else Trust.Weak(why, binding)
    }
}

/** Turns the body of Google's decodeIntegrityToken answer into an [IntegrityPayload]. Kept apart so it is testable offline. */
object IntegrityJson {
    fun parse(body: String): DecodeResult {
        return try {
            val root = Json.parseObject(body, 8).root
            @Suppress("UNCHECKED_CAST")
            val p = root["tokenPayloadExternal"] as? Map<String, Any?> ?: return DecodeResult.Invalid("no payload")

            @Suppress("UNCHECKED_CAST")
            val rd = p["requestDetails"] as? Map<String, Any?> ?: return DecodeResult.Invalid("no requestDetails")

            @Suppress("UNCHECKED_CAST")
            val ai = p["appIntegrity"] as? Map<String, Any?> ?: emptyMap()

            @Suppress("UNCHECKED_CAST")
            val di = p["deviceIntegrity"] as? Map<String, Any?> ?: emptyMap()

            @Suppress("UNCHECKED_CAST")
            val ad = p["accountDetails"] as? Map<String, Any?> ?: emptyMap()
            val certs = (ai["certificateSha256Digest"] as? List<*>)?.filterIsInstance<String>() ?: emptyList()
            val devices = (di["deviceRecognitionVerdict"] as? List<*>)?.filterIsInstance<String>()?.toSet() ?: emptySet()
            DecodeResult.Ok(
                IntegrityPayload(
                    requestPackage = rd["requestPackageName"] as? String ?: return DecodeResult.Invalid("no package"),
                    requestHash = rd["requestHash"] as? String ?: return DecodeResult.Invalid("no requestHash"),
                    timestampMs = (rd["timestampMillis"] as? String)?.toLongOrNull() ?: return DecodeResult.Invalid("no timestamp"),
                    appRecognition = ai["appRecognitionVerdict"] as? String ?: "UNEVALUATED",
                    appPackage = ai["packageName"] as? String,
                    certDigests = certs,
                    versionCode = (ai["versionCode"] as? String)?.toLongOrNull(),
                    deviceVerdicts = devices,
                    licensing = ad["appLicensingVerdict"] as? String,
                ),
            )
        } catch (e: JsonException) {
            DecodeResult.Invalid("unreadable verdict")
        }
    }
}

/** An OAuth2 access token with the playintegrity scope for the server's service account. Supplied by deployment. */
fun interface AccessTokens {
    fun bearer(): String?
}

fun interface HttpPost {
    /** Returns (status code, body); throws on I/O failure. */
    fun post(url: String, bearer: String, jsonBody: String): Pair<Int, String>
}

/** java.net.http transport. Not exercised in the sandbox (no network); the parser above is. */
class JdkHttpPost(private val timeout: Duration = Duration.ofSeconds(5)) : HttpPost {
    private val client = HttpClient.newBuilder().connectTimeout(timeout).build()
    override fun post(url: String, bearer: String, jsonBody: String): Pair<Int, String> {
        val rq = HttpRequest.newBuilder(URI.create(url)).timeout(timeout)
            .header("Authorization", "Bearer $bearer").header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(jsonBody)).build()
        val rs = client.send(rq, HttpResponse.BodyHandlers.ofString())
        return Pair(rs.statusCode(), rs.body())
    }
}

/**
 * Decodes with Google: POST https://playintegrity.googleapis.com/v1/{package}:decodeIntegrityToken. NOT run against the
 * real service here; the endpoint and the verdict field names come from the Play Integrity documentation.
 */
class GoogleIntegrityDecoder(
    private val packageName: String,
    private val tokens: AccessTokens,
    private val http: HttpPost = JdkHttpPost(),
    private val baseUrl: String = "https://playintegrity.googleapis.com",
) : IntegrityDecoder {
    override fun decode(token: String): DecodeResult {
        val bearer = try { tokens.bearer() } catch (e: Exception) { null } ?: return DecodeResult.Unavailable("no access token")
        val (code, body) = try {
            http.post("$baseUrl/v1/$packageName:decodeIntegrityToken", bearer, "{\"integrity_token\":" + Json.quote(token) + "}")
        } catch (e: Exception) {
            return DecodeResult.Unavailable("io")
        }
        return when {
            code == 200 -> IntegrityJson.parse(body)
            code == 400 -> DecodeResult.Invalid("rejected by google")
            else -> DecodeResult.Unavailable("http $code")
        }
    }
}
