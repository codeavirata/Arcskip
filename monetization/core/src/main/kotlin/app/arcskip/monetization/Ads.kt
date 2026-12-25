package app.arcskip.monetization

import app.arcskip.policy.AdGate
import app.arcskip.policy.AdGateState
import app.arcskip.policy.AttemptAccess
import app.arcskip.policy.DailyAttemptPolicy
import app.arcskip.policy.DailyState
import app.arcskip.policy.Entitlements
import app.arcskip.policy.GameOverExit
import app.arcskip.policy.InterstitialAction
import app.arcskip.policy.InterstitialPolicy
import app.arcskip.policy.MissionClaim
import app.arcskip.policy.PolicyConfig
import app.arcskip.policy.ReviveDecision
import app.arcskip.policy.ReviveOfferPolicy
import app.arcskip.policy.RunEnd
import app.arcskip.policy.RunKind
import app.arcskip.policy.ShardBoostPolicy
import app.arcskip.policy.SkinTrial
import app.arcskip.policy.SkinTrialPolicy

/*
 * Ads behind one interface. The shipped adapter (monetization/android) talks to Google AdMob; another network would be
 * a second implementation of AdProvider and nothing above changes.
 * This module cannot see the sim: it receives plain scores, end codes and tick counts from the app.
 */

fun interface Clock { fun nowMs(): Long }

enum class RewardedPlacement(val wire: String) {
    REVIVE("revive"), MISSION_SHARDS("mission_2x"), DAILY_ATTEMPT("daily_attempt"), SKIN_TRIAL("skin_trial")
}

/** Events a rewarded ad reports. Mediated networks disagree about the order of earned vs closed, so both orders work. */
interface RewardedEvents {
    fun onEarned()
    fun onClosed()
    fun onFailed(reason: String)
}

interface InterstitialEvents {
    fun onDisplayed()
    fun onClosed()
    fun onFailed(reason: String)
}

/**
 * The banner's fixed place at the bottom of the menu screens, in dp: a standard 320 x 50 banner, a gap that no touch lands in between it and the
 * buttons above (AdMob asks for one, against accidental clicks), and a little room under it so rounded screen corners cut nothing off.
 */
object BannerSlot {
    const val WIDTH_DP = 320
    const val HEIGHT_DP = 50
    const val GAP_DP = 14
    const val EDGE_DP = 8
    /** What a menu screen leaves free. It is kept from the start, so an ad that arrives late moves nothing. */
    const val SPACE_DP = GAP_DP + HEIGHT_DP + EDGE_DP
}

interface AdProvider {
    fun isRewardedReady(p: RewardedPlacement): Boolean
    /** [customData] is echoed in the network's server-to-server callback (no '&' allowed). False if the show could not start. */
    fun showRewarded(p: RewardedPlacement, customData: String, events: RewardedEvents): Boolean
    fun isInterstitialReady(): Boolean
    fun showInterstitial(events: InterstitialEvents): Boolean
    /** The host asks for a banner only where BannerPolicy allows it. */
    fun setBannerVisible(visible: Boolean)
}

interface AdGateStore {
    fun load(): AdGateState
    fun save(s: AdGateState)
}

sealed class RewardResult {
    object Granted : RewardResult()
    object Declined : RewardResult()
    class Unavailable(val reason: String) : RewardResult()
    class Failed(val reason: String) : RewardResult()
    override fun toString(): String = this::class.simpleName ?: "RewardResult"
}

/**
 * One rewarded show, resolved exactly once. The reward counts only if the network said the user earned it; closing
 * the ad without that is a decline. A network may report "earned" after "closed", so after a close the session
 * waits [graceMs] for a late earn (driven by [tick]) before resolving as declined.
 */
class RewardSession(
    private val clock: Clock,
    private val graceMs: Long = 1_500,
    private val deliver: (RewardResult) -> Unit,
) : RewardedEvents {
    private var earned = false
    private var closedAt = -1L
    var resolved = false
        private set

    override fun onEarned() {
        if (resolved) return
        earned = true
        if (closedAt >= 0) finish(RewardResult.Granted)
    }

    override fun onClosed() {
        if (resolved || closedAt >= 0) return
        closedAt = clock.nowMs()
        if (earned) finish(RewardResult.Granted)
    }

    override fun onFailed(reason: String) {
        if (resolved) return
        finish(if (earned) RewardResult.Granted else RewardResult.Failed(reason))
    }

    /** Call a few times a second while a session is active. */
    fun tick() {
        if (!resolved && closedAt >= 0 && clock.nowMs() - closedAt >= graceMs) finish(if (earned) RewardResult.Granted else RewardResult.Declined)
    }

    /** The Activity went away mid-ad. */
    fun abandon() {
        if (!resolved) finish(if (earned) RewardResult.Granted else RewardResult.Declined)
    }

    private fun finish(r: RewardResult) {
        resolved = true
        deliver(r)
    }
}

/** [show]: any continue is on offer; [video]: the rewarded-video continue (and the shard one) is among them. */
class ReviveOffer(val show: Boolean, val policy: ReviveDecision, val video: Boolean = show)

enum class InterstitialOutcome { SHOWN, NOT_READY, DEFERRED, NOT_DUE, FAILED }

/** What the app must apply to the profile after a rewarded view. The coordinator does not own the profile. */
sealed class Grant {
    class ExtraDailyAttempt(val state: DailyState) : Grant()
    class MissionBonus(val missionId: String, val bonusShards: Long, val eventId: String) : Grant()
    class SkinTrialStarted(val cosmeticId: String, val trials: List<SkinTrial>) : Grant()
}

/** Wires the policy engines to an [AdProvider]. Single-threaded: call it from the UI thread. */
class AdCoordinator(
    config: PolicyConfig,
    private val provider: AdProvider,
    private val store: AdGateStore,
    private val entitlements: () -> Entitlements,
    private val clock: Clock,
) {
    private val cfg = config.sanitized()
    private var state: AdGateState = store.load()
    private var reviveOffered = false
    private var rubyOffered = false
    private var reviveFlowActive = false
    private var active: RewardSession? = null

    val gate: AdGateState get() = state
    val reviveFlowOpen: Boolean get() = reviveFlowActive

    private fun persist() = store.save(state)

    // ---- run lifecycle -----------------------------------------------------------------------------------

    fun onRunStarted() {
        state = AdGate.onRunStarted(state)
        reviveOffered = false
        reviveFlowActive = false
        persist()
    }

    /** The orb died. The offer is shown only if the policy allows it AND a rewarded ad is ready. */
    fun onRunDied(kind: RunKind, end: RunEnd, score: Int, personalBest: Int, rubyContinue: Boolean = false): ReviveOffer {
        val d = ReviveOfferPolicy.decide(cfg, kind, end, score, personalBest, state.revivesThisRun)
        val video = d.offer && provider.isRewardedReady(RewardedPlacement.REVIVE)
        // A Ruby continue needs no video and no score threshold; every other rule (three a run, never in a Daily or a duel, never after the cap) holds.
        val ruby = rubyContinue && ReviveOfferPolicy.allowed(cfg, kind, end, state.revivesThisRun)
        val show = video || ruby
        reviveOffered = show
        rubyOffered = ruby
        reviveFlowActive = show
        return ReviveOffer(show, d, video)
    }

    fun declineRevive() {
        reviveOffered = false
        reviveFlowActive = false
    }

    /** True while the open offer can be paid in Rubies. */
    val rubyContinueOpen: Boolean get() = reviveOffered && rubyOffered

    /** Shows the video. When it is not finished and the offer can also be paid in Rubies, the offer stays open for that; otherwise it closes. */
    fun requestRevive(onResult: (RewardResult) -> Unit) {
        if (!reviveOffered) return onResult(RewardResult.Unavailable("no revive on offer"))
        begin(RewardedPlacement.REVIVE, "revive") { r ->
            if (r is RewardResult.Granted) {
                state = AdGate.onReviveTaken(state)
                persist()
            }
            // the player may have left the card while the ad was closing: an offer that is gone stays gone
            val keep = r !is RewardResult.Granted && rubyContinueOpen
            reviveOffered = keep
            reviveFlowActive = keep
            onResult(r)
        }
    }

    /** The offered continue was paid for with Star Shards instead of a video: counted like any other revive. False when no offer is open. */
    fun takeReviveWithShards(): Boolean = takeRevive()

    /** An offered continue was paid for with something other than a video (shards, Rubies). False when no offer is open. */
    fun takeRevive(): Boolean {
        if (!reviveOffered) return false
        state = AdGate.onReviveTaken(state)
        persist()
        reviveOffered = false
        reviveFlowActive = false
        return true
    }

    /** Continues this run may still use, by the policy (0 when none). */
    val revivesLeft: Int get() = (cfg.maxRevives - state.revivesThisRun).coerceAtLeast(0)

    /** The run is really over (revive declined, or the revived run ended). [ticks] is the whole run, revive included. */
    fun onRunFinalized(kind: RunKind, ticks: Int) {
        state = AdGate.onRunCompleted(state, kind, AdGate.playMsFromTicks(ticks))
        reviveOffered = false
        reviveFlowActive = false
        persist()
    }

    /** Game Over -> Menu shows a due interstitial; a quick retry only defers it. Never while a revive flow is open. */
    fun onGameOverExit(kind: RunKind, exit: GameOverExit): InterstitialOutcome {
        val d = InterstitialPolicy.decide(cfg, state, entitlements(), kind, exit, reviveFlowActive)
        return when (d.action) {
            InterstitialAction.NONE -> InterstitialOutcome.NOT_DUE
            InterstitialAction.DEFER -> InterstitialOutcome.DEFERRED
            InterstitialAction.SHOW -> {
                if (!provider.isInterstitialReady()) return InterstitialOutcome.NOT_READY
                var failed = false
                val started = provider.showInterstitial(object : InterstitialEvents {
                    override fun onDisplayed() {
                        state = AdGate.onInterstitialShown(state, clock.nowMs())
                        persist()
                    }
                    override fun onClosed() {}
                    override fun onFailed(reason: String) { failed = true }
                })
                if (!started || failed) InterstitialOutcome.FAILED else InterstitialOutcome.SHOWN
            }
        }
    }

    // ---- other rewarded placements ---------------------------------------------------------------------------

    fun requestExtraDailyAttempt(daily: DailyState, playerId: String, onResult: (RewardResult, Grant?) -> Unit) {
        if (DailyAttemptPolicy.access(cfg, daily) != AttemptAccess.NEEDS_AD) return onResult(RewardResult.Unavailable("no extra attempt to buy"), null)
        begin(RewardedPlacement.DAILY_ATTEMPT, RewardCustomData.dailyAttempt(playerId, daily.seedId)) { r ->
            onResult(r, if (r is RewardResult.Granted) Grant.ExtraDailyAttempt(DailyAttemptPolicy.onAdAttemptGranted(cfg, daily)) else null)
        }
    }

    fun requestMissionBoost(m: MissionClaim, onResult: (RewardResult, Grant?) -> Unit) {
        if (!ShardBoostPolicy.canOffer(cfg, m)) return onResult(RewardResult.Unavailable("mission not eligible"), null)
        begin(RewardedPlacement.MISSION_SHARDS, "mission|${m.missionId}") { r ->
            val g = if (r is RewardResult.Granted) Grant.MissionBonus(m.missionId, ShardBoostPolicy.bonus(cfg, m.rewardShards), ShardBoostPolicy.eventId(m.missionId)) else null
            onResult(r, g)
        }
    }

    fun requestSkinTrial(owned: Set<String>, trials: List<SkinTrial>, cosmeticId: String, onResult: (RewardResult, Grant?) -> Unit) {
        if (!SkinTrialPolicy.canOffer(owned, trials, cosmeticId)) return onResult(RewardResult.Unavailable("skin not eligible"), null)
        begin(RewardedPlacement.SKIN_TRIAL, "skin|$cosmeticId") { r ->
            onResult(r, if (r is RewardResult.Granted) Grant.SkinTrialStarted(cosmeticId, SkinTrialPolicy.grant(cfg, trials, cosmeticId)) else null)
        }
    }

    fun isRewardedReady(p: RewardedPlacement) = active == null && provider.isRewardedReady(p)

    /** Drive from a handler a few times a second while an ad is showing. */
    fun tick() { active?.tick() }

    fun onActivityGone() { active?.abandon() }

    private fun begin(p: RewardedPlacement, customData: String, deliver: (RewardResult) -> Unit) {
        if (active != null) return deliver(RewardResult.Unavailable("another ad is showing"))
        if (!provider.isRewardedReady(p)) return deliver(RewardResult.Unavailable("no ad ready"))
        var delivered = false
        lateinit var session: RewardSession
        fun out(r: RewardResult) {
            if (delivered) return // a late event from a show that never started must not deliver twice
            delivered = true
            if (active === session) active = null
            deliver(r)
        }
        session = RewardSession(clock) { r -> out(r) }
        active = session
        val started = try {
            provider.showRewarded(p, customData, session)
        } catch (t: Throwable) {
            false
        }
        if (!started) out(RewardResult.Unavailable("the ad could not start"))
    }
}

/** Custom data echoed in the ad network's server callback; it must not contain '&'. */
object RewardCustomData {
    fun dailyAttempt(playerId: String, seedId: String): String = "daily|$seedId|${playerId.replace('&', '_').replace('|', '_')}"

    /** Parsed on the server: returns (seedId, playerId) or null. */
    fun parseDailyAttempt(s: String): Pair<String, String>? {
        val p = s.split('|')
        if (p.size != 3 || p[0] != "daily" || p[1].isEmpty() || p[2].isEmpty()) return null
        return p[1] to p[2]
    }
}
