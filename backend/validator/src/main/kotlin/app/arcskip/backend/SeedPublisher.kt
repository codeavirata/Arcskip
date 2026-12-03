package app.arcskip.backend

import app.arcskip.sim.Tuning
import app.arcskip.wire.ManifestCodec
import app.arcskip.wire.SeedManifest
import java.security.PrivateKey
import java.time.LocalDate
import java.time.ZoneOffset

interface ManifestStore {
    fun get(seedId: String): String?

    /** Stores [signed] unless the seed id already has a manifest; returns the stored one. */
    fun putIfAbsent(seedId: String, signed: String): String
}

class InMemoryManifestStore : ManifestStore {
    private val map = HashMap<String, String>()
    @Synchronized override fun get(seedId: String): String? = map[seedId]
    @Synchronized override fun putIfAbsent(seedId: String, signed: String): String = map.getOrPut(seedId) { signed }
}

/**
 * The 00:00 UTC seed publisher (design doc 7.2). The day's seed is HMAC(secret, "D" + yyyymmdd), the same value the
 * validator derives on its own; the signed manifest is for the phone's offline practice and never extends the validator's
 * trust. Idempotent by seed id: a retry returns the stored manifest and signs nothing new.
 */
class SeedPublisher(
    private val secret: ByteArray,
    private val signingKey: PrivateKey,
    private val store: ManifestStore,
    private val sim: String = Tuning.SIM_VERSION,
) {
    fun publish(date: LocalDate): String {
        val id = ServerSeeds.dailyId(date)
        store.get(id)?.let { return it }
        val m = SeedManifest(id, date.atStartOfDay(ZoneOffset.UTC).toEpochSecond(), sim, ServerSeeds.dailySeed(secret, id))
        return store.putIfAbsent(id, ManifestCodec.sign(m, signingKey))
    }

    /** What the 00:00 job calls: today's manifest. */
    fun publishDue(nowUtcSec: Long): String = publish(ServerSeeds.todayUtc(nowUtcSec))

    /** The signed manifest for [seedId], or null when unknown or not yet valid: tomorrow's seed is never handed out early. */
    fun fetch(seedId: String, nowUtcSec: Long): String? {
        val date = ServerSeeds.parseDailyDate(seedId) ?: return null
        if (date.atStartOfDay(ZoneOffset.UTC).toEpochSecond() > nowUtcSec) return null
        return store.get(seedId)
    }
}
