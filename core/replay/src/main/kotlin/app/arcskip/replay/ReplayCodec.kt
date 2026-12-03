package app.arcskip.replay

import java.security.MessageDigest

/**
 * Canonical JSON for replays: keys sorted, no whitespace, taps and revives delta-encoded.
 * The Play Integrity request hash is base64url(SHA-256(canonical JSON)), so the device verdict is bound to
 * exactly this payload.
 */
object ReplayCodec {
    const val VB64_THRESHOLD = 200
    const val MAX_JSON_BYTES = 4096

    fun encode(r: ReplayData): String {
        val vb = r.taps.size > VB64_THRESHOLD
        val sb = StringBuilder(256 + r.taps.size * 4)
        sb.append('{')
        if (vb) sb.append("\"enc\":\"vb64\",")
        sb.append("\"end\":{\"catches\":").append(r.endCatches)
        sb.append(",\"hash\":\"").append(r.hashHex()).append('"')
        sb.append(",\"score\":").append(r.endScore)
        sb.append(",\"streak\":").append(r.endStreak)
        sb.append(",\"tick\":").append(r.endTick)
        sb.append(",\"why\":\"").append(r.endWhy).append("\"}")
        sb.append(",\"hz\":").append(r.hz)
        sb.append(",\"mode\":\"").append(r.mode).append('"')
        sb.append(",\"rev\":")
        appendDeltaArray(sb, r.rev)
        sb.append(",\"seed_id\":\"").append(r.seedId).append('"')
        sb.append(",\"sim\":\"").append(r.sim).append('"')
        sb.append(",\"taps\":")
        if (vb) sb.append('"').append(Vb64.encode(deltas(r.taps))).append('"') else appendDeltaArray(sb, r.taps)
        sb.append(",\"v\":").append(r.v)
        sb.append('}')
        return sb.toString()
    }

    private fun deltas(a: IntArray): IntArray {
        val d = IntArray(a.size)
        for (i in a.indices) d[i] = if (i == 0) a[0] else a[i] - a[i - 1]
        return d
    }

    private fun appendDeltaArray(sb: StringBuilder, a: IntArray) {
        sb.append('[')
        for (i in a.indices) {
            if (i > 0) sb.append(',')
            sb.append(if (i == 0) a[0] else a[i] - a[i - 1])
        }
        sb.append(']')
    }

    /** Returns null when the payload is malformed in any way. */
    fun decode(json: String): ReplayData? {
        if (json.length > MAX_JSON_BYTES) return null
        return try {
            decodeOrThrow(json)
        } catch (e: ParseException) {
            null
        } catch (e: ClassCastException) {
            null
        } catch (e: NumberFormatException) {
            null
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun decodeOrThrow(json: String): ReplayData? {
        val root = MiniJson(json).parse() as? Map<String, Any> ?: return null
        val end = root["end"] as? Map<String, Any> ?: return null
        val enc = root["enc"] as? String
        if (enc != null && enc != "vb64") return null
        val taps = when (val t = root["taps"]) {
            is String -> if (enc == "vb64") Vb64.decode(t) ?: return null else return null
            is List<*> -> if (enc == null) listToInts(t as List<Any>) ?: return null else return null
            else -> return null
        }
        val rev = listToInts((root["rev"] as? List<Any>) ?: return null) ?: return null
        return ReplayData(
            v = int(root["v"]),
            sim = root["sim"] as? String ?: return null,
            mode = root["mode"] as? String ?: return null,
            seedId = root["seed_id"] as? String ?: return null,
            hz = int(root["hz"]),
            taps = undelta(taps),
            rev = undelta(rev),
            endTick = int(end["tick"]),
            endWhy = end["why"] as? String ?: return null,
            endScore = int(end["score"]),
            endStreak = int(end["streak"]),
            endCatches = int(end["catches"]),
            endHash = (end["hash"] as? String)?.let { parseHex8(it) } ?: return null,
        )
    }

    private fun int(v: Any?): Int {
        val l = v as? Long ?: throw ParseException("expected integer")
        if (l < Int.MIN_VALUE || l > Int.MAX_VALUE) throw ParseException("integer out of range")
        return l.toInt()
    }

    private fun listToInts(l: List<Any>): IntArray? {
        val a = IntArray(l.size)
        for (i in l.indices) a[i] = int(l[i])
        return a
    }

    /** Gaps back to absolute ticks. Negative or zero gaps survive and are caught by the verifier's shape check. */
    private fun undelta(d: IntArray): IntArray {
        val a = IntArray(d.size)
        var acc = 0L
        for (i in d.indices) {
            acc += d[i]
            if (acc > Int.MAX_VALUE) acc = Int.MAX_VALUE.toLong()
            a[i] = acc.toInt()
        }
        return a
    }

    private fun parseHex8(s: String): Int? {
        if (s.length != 8) return null
        var v = 0L
        for (c in s) {
            val d = when (c) {
                in '0'..'9' -> c - '0'
                in 'a'..'f' -> c - 'a' + 10
                else -> return null
            }
            v = (v shl 4) or d.toLong()
        }
        return v.toInt()
    }

    /** base64url(SHA-256(canonical JSON)), no padding. */
    fun integrityRequestHash(canonicalJson: String): String {
        val dg = MessageDigest.getInstance("SHA-256").digest(canonicalJson.toByteArray(Charsets.UTF_8))
        return Vb64.base64url(dg)
    }
}

/** Unsigned LEB128 varints in unpadded base64url. */
object Vb64 {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

    fun encode(values: IntArray): String {
        val bytes = java.io.ByteArrayOutputStream(values.size * 2)
        for (v in values) {
            var x = v.toLong() and 0xFFFFFFFFL
            while (x >= 0x80) {
                bytes.write(((x and 0x7F) or 0x80).toInt())
                x = x shr 7
            }
            bytes.write(x.toInt())
        }
        return base64url(bytes.toByteArray())
    }

    /** Null when the text is not valid base64url or a varint is truncated or too long. */
    fun decode(s: String): IntArray? {
        val raw = unbase64url(s) ?: return null
        val out = ArrayList<Int>()
        var i = 0
        while (i < raw.size) {
            var x = 0L
            var shift = 0
            while (true) {
                if (i >= raw.size || shift > 28) return null
                val b = raw[i++].toInt() and 0xFF
                x = x or ((b and 0x7F).toLong() shl shift)
                if (b < 0x80) break
                shift += 7
            }
            out.add(x.toInt())
        }
        return out.toIntArray()
    }

    fun base64url(b: ByteArray): String {
        val sb = StringBuilder((b.size * 4 + 2) / 3)
        var i = 0
        while (i < b.size) {
            val b0 = b[i].toInt() and 0xFF
            val b1 = if (i + 1 < b.size) b[i + 1].toInt() and 0xFF else 0
            val b2 = if (i + 2 < b.size) b[i + 2].toInt() and 0xFF else 0
            sb.append(ALPHABET[b0 shr 2])
            sb.append(ALPHABET[((b0 and 3) shl 4) or (b1 shr 4)])
            if (i + 1 < b.size) sb.append(ALPHABET[((b1 and 15) shl 2) or (b2 shr 6)])
            if (i + 2 < b.size) sb.append(ALPHABET[b2 and 63])
            i += 3
        }
        return sb.toString()
    }

    private fun unbase64url(s: String): ByteArray? {
        if (s.length % 4 == 1) return null
        val out = java.io.ByteArrayOutputStream(s.length * 3 / 4)
        var acc = 0
        var bits = 0
        for (c in s) {
            val d = ALPHABET.indexOf(c)
            if (d < 0) return null
            acc = (acc shl 6) or d
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out.write((acc shr bits) and 0xFF)
                acc = acc and ((1 shl bits) - 1)
            }
        }
        return out.toByteArray()
    }
}
