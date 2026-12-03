package app.arcskip.backend.server

import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

fun interface Authenticator {
    /** The player id behind an Authorization header value ("Bearer ..."), or null. */
    fun playerOf(authorization: String?): String?
}

/**
 * Turns the one-time server auth code a phone got from Play Games into a player id. The production implementation (Google's
 * OAuth token endpoint, then the Play Games API's players/me) needs Google credentials and is NOT in this repository.
 */
fun interface AuthCodeExchanger {
    /** The player id, or null if the code is not valid. */
    fun playerIdFor(authCode: String): String?
}

/** Development only: the code "dev:<id>" signs in as <id>. */
object DevAuthExchanger : AuthCodeExchanger {
    private val ok = Regex("[A-Za-z0-9_-]{1,64}")
    override fun playerIdFor(authCode: String): String? =
        if (authCode.startsWith("dev:") && ok.matches(authCode.substring(4))) authCode.substring(4) else null
}

/**
 * Session tokens: base64url(player id) "." expiry "." base64url(HMAC-SHA256). Enough to run and test the service.
 * Production sign-in (exchanging a Play Games server auth code for the player id with Google) is NOT implemented here:
 * it needs Google credentials, so it is an [Authenticator] to be supplied.
 */
class SessionTokens(private val secret: ByteArray, private val nowUtcSec: () -> Long) : Authenticator {
    init { require(secret.size >= 16) { "session secret too short" } }
    private val enc = Base64.getUrlEncoder().withoutPadding()
    private val dec = Base64.getUrlDecoder()

    private fun mac(playerB64: String, exp: Long): ByteArray {
        val m = Mac.getInstance("HmacSHA256")
        m.init(SecretKeySpec(secret, "HmacSHA256"))
        return m.doFinal(("arcskip-session-v1|$playerB64|$exp").toByteArray(Charsets.UTF_8))
    }

    fun issue(playerId: String, ttlSec: Long = 30L * 86_400): String {
        require(playerId.isNotEmpty() && playerId.length <= 64) { "bad player id" }
        val p = enc.encodeToString(playerId.toByteArray(Charsets.UTF_8))
        val exp = nowUtcSec() + ttlSec
        return p + "." + exp + "." + enc.encodeToString(mac(p, exp))
    }

    override fun playerOf(authorization: String?): String? {
        val h = authorization ?: return null
        if (!h.startsWith("Bearer ")) return null
        val parts = h.substring(7).split('.')
        if (parts.size != 3) return null
        val exp = parts[1].toLongOrNull() ?: return null
        if (exp <= nowUtcSec()) return null
        return try {
            val given = dec.decode(parts[2])
            if (!MessageDigest.isEqual(given, mac(parts[0], exp))) return null
            val id = String(dec.decode(parts[0]), Charsets.UTF_8)
            if (id.isEmpty() || id.length > 64) null else id
        } catch (e: IllegalArgumentException) {
            null
        }
    }
}
