package app.arcskip.wire

import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/*
 * Wire formats shared by the phone and the server, with no dependency on the sim: the Play Integrity request hash,
 * the Play Games score packing, the receipt tag that rides in a Play Games score tag, and the upload reply.
 */

object RequestHash {
    /** base64url(SHA-256(canonical JSON)) without padding. Must equal ReplayCodec.integrityRequestHash (cross-checked in the validator tests). */
    fun of(canonicalJson: String): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(canonicalJson.toByteArray(Charsets.UTF_8)))
}

/** The Play Games MVP board value: score x 1000 + skip streak, so the streak breaks ties (design doc 7.1). */
object PgsScore {
    const val STREAK_MOD = 1000L
    const val MAX_STREAK = 999

    fun pack(score: Int, streak: Int): Long = score.coerceAtLeast(0).toLong() * STREAK_MOD + streak.coerceIn(0, MAX_STREAK)
    fun score(packed: Long): Int = (packed / STREAK_MOD).toInt()
    fun streak(packed: Long): Int = (packed % STREAK_MOD).toInt()
}

/**
 * Receipt tag carried as the Play Games score tag. A score tag is at most 64 URI-safe characters (RFC 3986 section
 * 2.3), so the tag is "r1" + base64url(receipt id, 8 bytes) + base64url(expiry seconds, 4 bytes) + base64url(first 16
 * bytes of HMAC-SHA256) = 41 characters. The HMAC binds the receipt id, the player and the packed score, so a tag
 * cannot be moved to another player or reused for a higher score.
 */
object ReceiptTag {
    const val PREFIX = "r1"
    const val LENGTH = 41
    const val MAX_SCORE_TAG = 64

    class Parts(val rid: ByteArray, val expirySec: Long, val mac: ByteArray) {
        val ridText: String get() = Base64.getUrlEncoder().withoutPadding().encodeToString(rid)
    }

    private val enc = Base64.getUrlEncoder().withoutPadding()
    private val dec = Base64.getUrlDecoder()

    fun format(rid: ByteArray, expirySec: Long, mac: ByteArray): String {
        require(rid.size == 8 && mac.size == 16 && expirySec in 0..0xFFFF_FFFFL)
        val e = byteArrayOf((expirySec ushr 24).toByte(), (expirySec ushr 16).toByte(), (expirySec ushr 8).toByte(), expirySec.toByte())
        return PREFIX + enc.encodeToString(rid) + enc.encodeToString(e) + enc.encodeToString(mac)
    }

    fun parse(tag: String): Parts? {
        if (tag.length != LENGTH || !tag.startsWith(PREFIX)) return null
        return try {
            val rid = dec.decode(tag.substring(2, 13))
            val e = dec.decode(tag.substring(13, 19))
            val mac = dec.decode(tag.substring(19, 41))
            if (rid.size != 8 || e.size != 4 || mac.size != 16) return null
            val exp = ((e[0].toLong() and 0xFF) shl 24) or ((e[1].toLong() and 0xFF) shl 16) or ((e[2].toLong() and 0xFF) shl 8) or (e[3].toLong() and 0xFF)
            Parts(rid, exp, mac)
        } catch (x: IllegalArgumentException) {
            null
        }
    }

    /** What Play Games will accept: at most 64 characters, all RFC 3986 unreserved. */
    fun isValidScoreTag(t: String): Boolean =
        t.isNotEmpty() && t.length <= MAX_SCORE_TAG && t.all { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == '-' || it == '.' || it == '_' || it == '~' }

    fun mac(secret: ByteArray, rid: ByteArray, expirySec: Long, packedScore: Long, playerId: String): ByteArray {
        val m = Mac.getInstance("HmacSHA256")
        m.init(SecretKeySpec(secret, "HmacSHA256"))
        val text = "arcskip-receipt-v1|" + enc.encodeToString(rid) + "|" + expirySec + "|" + packedScore + "|" + playerId
        return m.doFinal(text.toByteArray(Charsets.UTF_8)).copyOf(16)
    }

    fun issue(secret: ByteArray, rid: ByteArray, expirySec: Long, packedScore: Long, playerId: String): String =
        format(rid, expirySec, mac(secret, rid, expirySec, packedScore, playerId))

    /** Constant-time check that [tag] is a receipt this server issued for exactly this player and packed score. */
    fun verify(secret: ByteArray, tag: String, packedScore: Long, playerId: String): Boolean {
        val p = parse(tag) ?: return false
        return MessageDigest.isEqual(p.mac, mac(secret, p.rid, p.expirySec, packedScore, playerId))
    }
}

/** What the player's phone is told about an upload. Quarantined runs look like ranked ones on the wire (see section 11). */
enum class UploadStatus { RANKED, UNVERIFIED, INVALID, SAVED, LIMIT_PENDING }

class UploadReply(
    val runId: String,
    val status: UploadStatus,
    val score: Int,
    val streak: Int,
    val receiptTag: String? = null,
    val receiptExpiresUtcSec: Long? = null,
    val retryAfterSec: Int? = null,
) {
    fun toJson(): String {
        val sb = StringBuilder("{")
        if (receiptTag != null) sb.append("\"receipt\":").append(Json.quote(receiptTag)).append(",\"receipt_exp\":").append(receiptExpiresUtcSec ?: 0).append(',')
        if (retryAfterSec != null) sb.append("\"retry_after\":").append(retryAfterSec).append(',')
        sb.append("\"run_id\":").append(Json.quote(runId)).append(",\"score\":").append(score).append(",\"status\":").append(Json.quote(status.name))
            .append(",\"streak\":").append(streak).append('}')
        return sb.toString()
    }

    companion object {
        fun fromJson(text: String): UploadReply? {
            return try {
            val m = Json.parseObject(text).root
            val st = UploadStatus.values().firstOrNull { it.name == m["status"] } ?: return null
            val tag = m["receipt"] as? String
            if (tag != null && !ReceiptTag.isValidScoreTag(tag)) return null
            UploadReply(
                runId = m["run_id"] as? String ?: return null,
                status = st,
                score = (m["score"] as? Long)?.toInt() ?: return null,
                streak = (m["streak"] as? Long)?.toInt() ?: return null,
                receiptTag = tag,
                receiptExpiresUtcSec = m["receipt_exp"] as? Long,
                retryAfterSec = (m["retry_after"] as? Long)?.toInt(),
            )
        } catch (e: JsonException) {
            null
        }
        }
    }
}

/** Run ids become file names and database keys, so they are constrained at both ends. */
object RunIds {
    fun isValid(id: String): Boolean = id.length in 8..40 && id.all { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == '-' || it == '_' }
}

/**
 * A validated run on its way to the boards. [shadow] runs were quarantined: the owner still sees them, nobody else does.
 * Defined here so the validator and the boards backend share it without depending on each other.
 */
class RankedRun(
    val playerId: String,
    val runId: String,
    val mode: String,
    val seedId: String,
    val score: Int,
    val streak: Int,
    val finishedUtcSec: Long,
    /** This run is quarantined: its owner sees it, nobody else does. */
    val shadow: Boolean,
    /** The player is shadow-banned right now: every board hides them, whatever this run's own verdict. */
    val playerShadowed: Boolean = false,
    /** Planet index where the run ended, for the rival ghosts. */
    val endPlanet: Int = 0,
)

fun interface RunSink {
    fun onRun(run: RankedRun)
}
