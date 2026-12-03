package app.arcskip.wire

import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.PublicKey
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/**
 * The daily seed manifest (design doc 7.2): seed id, valid_from, sim version and the seed itself, signed with Ed25519.
 * The phone caches the last manifest for unranked practice offline. The validator ignores any seed a client sends and
 * resolves the seed itself, so a forged manifest gains nothing; the signature only protects the player from a
 * tampered practice seed.
 */
class SeedManifest(val seedId: String, val validFromUtcSec: Long, val sim: String, val seed: Long) {
    /** Canonical body: keys sorted, no whitespace. */
    fun body(): String =
        "{\"seed\":\"" + hex16(seed) + "\",\"seed_id\":" + Json.quote(seedId) + ",\"sim\":" + Json.quote(sim) + ",\"valid_from\":" + validFromUtcSec + "}"

    companion object {
        fun parseBody(body: String): SeedManifest? {
            return try {
            val m = Json.parseObject(body).root
            val seedHex = m["seed"] as? String ?: return null
            if (seedHex.length != 16) return null
            SeedManifest(
                seedId = m["seed_id"] as? String ?: return null,
                validFromUtcSec = m["valid_from"] as? Long ?: return null,
                sim = m["sim"] as? String ?: return null,
                seed = java.lang.Long.parseUnsignedLong(seedHex, 16),
            )
        } catch (e: JsonException) {
            null
        } catch (e: NumberFormatException) {
            null
        }
        }

        private fun hex16(v: Long): String {
            val sb = StringBuilder(16)
            for (k in 15 downTo 0) sb.append("0123456789abcdef"[((v ushr (4 * k)) and 0xF).toInt()])
            return sb.toString()
        }
    }
}

object ManifestCodec {
    private val b64 = Base64.getUrlEncoder().withoutPadding()
    private val unb64 = Base64.getUrlDecoder()
    private val SPKI_PREFIX = byteArrayOf(0x30, 0x2a, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x70, 0x03, 0x21, 0x00)

    fun newKeyPair(): KeyPair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()

    /** The raw 32-byte public key, the form that is embedded in the app. */
    fun rawPublic(pub: PublicKey): ByteArray = pub.encoded.copyOfRange(pub.encoded.size - 32, pub.encoded.size)

    fun publicFromRaw(raw: ByteArray): PublicKey {
        require(raw.size == 32)
        return KeyFactory.getInstance("Ed25519").generatePublic(X509EncodedKeySpec(SPKI_PREFIX + raw))
    }

    fun privateFromPkcs8(bytes: ByteArray): PrivateKey = KeyFactory.getInstance("Ed25519").generatePrivate(PKCS8EncodedKeySpec(bytes))

    /** {"body":"<canonical body as a string>","sig":"<base64url signature of the body bytes>"} */
    fun sign(m: SeedManifest, key: PrivateKey): String {
        val body = m.body()
        val s = Signature.getInstance("Ed25519")
        s.initSign(key)
        s.update(body.toByteArray(Charsets.UTF_8))
        return "{\"body\":" + Json.quote(body) + ",\"sig\":\"" + b64.encodeToString(s.sign()) + "\"}"
    }

    /** Null when the signature or the body is not valid. */
    fun verify(signedJson: String, key: PublicKey): SeedManifest? {
        return try {
        val m = Json.parseObject(signedJson).root
        val body = m["body"] as? String ?: return null
        val sig = unb64.decode(m["sig"] as? String ?: return null)
        val v = Signature.getInstance("Ed25519")
        v.initVerify(key)
        v.update(body.toByteArray(Charsets.UTF_8))
        if (v.verify(sig)) SeedManifest.parseBody(body) else null
    } catch (e: Exception) {
        null
    }
    }
}
