package app.arcskip.backend.server

import app.arcskip.backend.GrantResult
import app.arcskip.backend.ValidationService
import java.security.MessageDigest

/**
 * The ad network's server-to-server confirmation of a watched rewarded ad (extra Daily attempt). AppLovin MAX sends a GET
 * with the macros configured in the ad unit's callback URL; {EVENT_TOKEN} is sha1(EVENT_ID + the account's event key), and
 * {EVENT_ID} is 40 hex characters, unique per ad (the network retries timed-out callbacks, so the id makes a grant idempotent).
 *
 * Expected callback URL: https://HOST/v1/ads/reward?user_id={USER_ID}&event={EVENT_ID}&token={EVENT_TOKEN}
 *   &placement={PLACEMENT}&custom_data={CUSTOM_DATA}
 * The custom data, when present, is "daily|SEEDID|PLAYERID" (no ampersand, as the network requires) and must name the same player
 * as user_id. The AppLovin Android documentation shows the user id and the placement for rewarded ads but no way to attach custom
 * data, so the phone does not send any: a callback with empty custom data is credited to [defaultSeedId], today's Daily seed.
 * (The one edge: an ad finished within seconds of 00:00 UTC is credited to the new day's seed.)
 * Not exercised against the real network here; the token rule and macro names come from the AppLovin documentation.
 */
class RewardCallbacks(
    private val eventKey: String,
    private val service: ValidationService,
    private val placement: String = "daily_attempt",
    /** The Daily seed a callback without custom data is credited to: today's (UTC). Null refuses such callbacks. */
    private val defaultSeedId: () -> String? = { null },
) {
    class Answer(val http: Int, val body: String)

    fun handle(q: Map<String, String>): Answer {
        val event = q["event"] ?: return Answer(400, "missing event")
        val token = q["token"] ?: return Answer(400, "missing token")
        if (event.length != 40 || !event.all { it in '0'..'9' || it in 'a'..'f' }) return Answer(400, "bad event")
        if (!MessageDigest.isEqual(token.lowercase().toByteArray(), sha1Hex(event + eventKey).toByteArray())) return Answer(403, "bad token")
        // From here the request is genuine; anything wrong with its content is acknowledged so the network stops retrying.
        val user = q["user_id"] ?: return Answer(200, "ignored: no user")
        if (q["placement"] != null && q["placement"] != placement) return Answer(200, "ignored: other placement")
        val custom = q["custom_data"]?.trim().orEmpty()
        val seedId: String
        if (custom.isEmpty()) {
            seedId = defaultSeedId() ?: return Answer(200, "ignored: no custom data")
        } else {
            val parsed = parseDailyAttempt(custom) ?: return Answer(200, "ignored: custom data")
            if (parsed.second != user) return Answer(200, "ignored: player mismatch")
            seedId = parsed.first
        }
        return when (service.grantAdAttempt(user, seedId, event)) {
            GrantResult.GRANTED -> Answer(200, "granted")
            GrantResult.DUPLICATE -> Answer(200, "duplicate")
            GrantResult.OVER_CAP -> Answer(200, "ignored: daily cap")
            GrantResult.REJECTED -> Answer(200, "ignored: seed")
        }
    }

    companion object {
        /** Same text format the phone builds in monetization (RewardCustomData); a contract test keeps the two in step. */
        fun parseDailyAttempt(s: String): Pair<String, String>? {
            val p = s.split('|')
            if (p.size != 3 || p[0] != "daily" || p[1].isEmpty() || p[2].isEmpty()) return null
            return p[1] to p[2]
        }

        fun sha1Hex(s: String): String {
            val d = MessageDigest.getInstance("SHA-1").digest(s.toByteArray(Charsets.UTF_8))
            val sb = StringBuilder(40)
            for (b in d) { sb.append("0123456789abcdef"[(b.toInt() shr 4) and 15]); sb.append("0123456789abcdef"[b.toInt() and 15]) }
            return sb.toString()
        }
    }
}
