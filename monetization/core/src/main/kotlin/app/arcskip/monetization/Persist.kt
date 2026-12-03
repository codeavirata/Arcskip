package app.arcskip.monetization

import app.arcskip.policy.AdGateState
import app.arcskip.policy.Entitlements

/**
 * Plain-text forms of the small pieces of device state, so the Android code only has to store a string. Decoding never throws:
 * anything unreadable gives the safe default (a fresh ad gate, no purchase), and the entitlements are then rebuilt from Play.
 */
object AdGateCodec {
    fun encode(s: AdGateState): String =
        "1;${s.runsCompleted};${s.runsSinceInterstitial};${s.playMsSinceInterstitial};${s.lastInterstitialUtc ?: ""};${s.revivesThisRun}"

    fun decode(text: String?): AdGateState {
        if (text == null) return AdGateState()
        return try {
            val p = text.split(';')
            if (p.size != 6 || p[0] != "1") return AdGateState()
            val runs = p[1].toInt(); val since = p[2].toInt(); val ms = p[3].toLong(); val last = if (p[4].isEmpty()) null else p[4].toLong(); val rev = p[5].toInt()
            if (runs < 0 || since < 0 || ms < 0 || rev !in 0..1) return AdGateState()
            AdGateState(runs, since, ms, last, rev)
        } catch (e: NumberFormatException) {
            AdGateState()
        }
    }
}

object EntitlementCodec {
    fun encode(e: Entitlements): String = "1;${if (e.removeAds) 1 else 0};${if (e.foundersPack) 1 else 0};${e.verifiedAtUtc}"

    fun decode(text: String?): Entitlements {
        if (text == null) return Entitlements()
        return try {
            val p = text.split(';')
            if (p.size != 4 || p[0] != "1") return Entitlements()
            Entitlements(p[1] == "1", p[2] == "1", p[3].toLong())
        } catch (e: NumberFormatException) {
            Entitlements()
        }
    }
}
