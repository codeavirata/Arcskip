package app.arcskip.replay

import app.arcskip.sim.rng.splitmix64

/** Maps a seed id to the 64-bit sim seed. The server owns the real Daily mapping (HMAC with a secret). */
fun interface SeedResolver {
    fun resolve(seedId: String): Long?
}

object Seeds {
    private const val B32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

    /** Free play: "F" + 12 base32 characters = 60 bits of seed material. Returns null for a malformed id. */
    fun free(seedId: String): Long? {
        if (seedId.length != 13 || seedId[0] != 'F') return null
        var v = 0L
        for (k in 1..12) {
            val d = B32.indexOf(seedId[k])
            if (d < 0) return null
            v = (v shl 5) or d.toLong()
        }
        return splitmix64(v)
    }

    fun freeId(material: Long): String {
        val sb = StringBuilder(13).append('F')
        for (k in 11 downTo 0) sb.append(B32[((material ushr (5 * k)) and 31L).toInt()])
        return sb.toString()
    }

    /**
     * Development and test mapping for "D" + yyyymmdd ids. NOT the production mapping: the server derives
     * Daily seeds from HMAC(server_secret, seed_id) so that tomorrow's layout cannot be precomputed.
     */
    fun dailyForDevelopment(seedId: String): Long? {
        if (seedId.length != 9 || seedId[0] != 'D') return null
        for (k in 1..8) if (seedId[k] !in '0'..'9') return null
        var h = -0x340d631b7bdddcdbL // FNV-1a 64 offset basis
        for (c in seedId) h = (h xor c.code.toLong()) * 0x100000001b3L
        return splitmix64(h)
    }

    /** Resolver used by tests and the dev server: free ids by their own bits, daily ids by the dev mapping. */
    val development = SeedResolver { id -> if (id.startsWith("F")) free(id) else dailyForDevelopment(id) }
}
