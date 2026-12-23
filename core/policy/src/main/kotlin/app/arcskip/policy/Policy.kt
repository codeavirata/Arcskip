package app.arcskip.policy

/*
 * Policy engines (design doc 2.4). Pure Kotlin, compiled with an EMPTY classpath on purpose: nothing in here can
 * see the sim, the replay, Android or an ad SDK. The inputs are plain values (AdGateState, scores, end codes) that
 * the app maps from SimSnapshot / SimEvent, so ads, purchases and cosmetics cannot reach the physics.
 */

/** Why a run ended; the same codes the replay carries (AST, DRIFT, COLL, CAP). */
enum class RunEnd {
    AST, DRIFT, COLL, CAP;

    companion object {
        fun parse(code: String): RunEnd? = when (code) {
            "AST" -> AST
            "DRIFT" -> DRIFT
            "COLL" -> COLL
            "CAP" -> CAP
            else -> null
        }
    }
}

enum class RunKind { FREE, DAILY, DUEL }

/** Screens the policies care about. Everything that is not MENU, SHOP or MISSIONS is "no banner". */
enum class Screen { LOADING, MENU, SHOP, MISSIONS, SETTINGS, COUNTDOWN, GAME, PAUSE, REVIVE_OFFER, GAME_OVER, DUEL }

/** Device-only ad pacing state (design doc 6.1). Never synced. */
data class AdGateState(
    val runsCompleted: Int = 0,
    val runsSinceInterstitial: Int = 0,
    /** Cumulative gameplay time, not session time. */
    val playMsSinceInterstitial: Long = 0,
    val lastInterstitialUtc: Long? = null,
    /** 0 up to [PolicyConfig.maxRevives]. */
    val revivesThisRun: Int = 0,
)

/** Server wins; re-verified against Play Billing at launch (see monetization/core). */
data class Entitlements(val removeAds: Boolean = false, val foundersPack: Boolean = false, val verifiedAtUtc: Long = 0)

/**
 * Remote-config values. [sanitized] clamps every value so that a bad or hostile config can only make the game
 * gentler, never more aggressive than the brief allows.
 */
data class PolicyConfig(
    val reviveMinScore: Int = 15,
    val reviveNearBestPct: Int = 20,
    val interstitialMinRuns: Int = 3,
    val interstitialMinPlayMs: Long = 90_000,
    val maxAdAttemptsPerDay: Int = 5,
    val skinTrialRuns: Int = 3,
    val shardBoostFactor: Int = 2,
    /** Continues a single run may use (video or, for the last one, Star Shards). Tunable; never above 3. */
    val maxRevives: Int = 3,
) {
    fun sanitized(): PolicyConfig = PolicyConfig(
        reviveMinScore = maxOf(15, reviveMinScore),
        reviveNearBestPct = reviveNearBestPct.coerceIn(0, 20),
        interstitialMinRuns = maxOf(3, interstitialMinRuns),
        interstitialMinPlayMs = interstitialMinPlayMs.coerceIn(90_000L, 120_000L),
        maxAdAttemptsPerDay = maxAdAttemptsPerDay.coerceIn(0, 10),
        skinTrialRuns = skinTrialRuns.coerceIn(1, 3),
        shardBoostFactor = shardBoostFactor.coerceIn(1, 2),
        maxRevives = maxRevives.coerceIn(1, 3),
    )
}

// ---- Revive offer -------------------------------------------------------------------------------------------

enum class ReviveReason { OFFER_SCORE, OFFER_NEAR_BEST, DUEL, DAILY, ALREADY_REVIVED, RUN_CAP, SCORE_TOO_LOW }

class ReviveDecision(val offer: Boolean, val reason: ReviveReason) {
    override fun toString() = "ReviveDecision($offer, $reason)"
}

/**
 * What the Game Over screen shows for the next continue: whether there is one, whether a rewarded video (or Pro, instantly) may pay for it, and its Ruby price.
 * Continue 1/3 is a video, a Pro instant claim or 5 Rubies; continues 2/3 and 3/3 are Rubies only (15, then 35). [rubyCost] is 0 when there is no offer.
 */
class ReviveOffer(val canContinue: Boolean, val allowAd: Boolean, val rubyCost: Int, val reason: ReviveReason) {
    override fun toString() = "ReviveOffer($canContinue, ad=$allowAd, rubies=$rubyCost, $reason)"
}

/** Seconds the Ruby Continue button stays inactive after Game Over mounts, so a late gameplay tap can never spend Rubies. */
const val RUBY_TAP_GUARD_MS = 600L

/** At most [PolicyConfig.maxRevives] per run; offered if score >= 15 or within 20% of the personal best; never after the run cap. */
object ReviveOfferPolicy {
    /** The rules that hold however a continue is paid (video, shards or Rubies): never in a duel or a Daily Seed, at most three a run, never after the run cap. */
    fun allowed(cfg: PolicyConfig, kind: RunKind, end: RunEnd, revivesThisRun: Int): Boolean =
        kind == RunKind.FREE && end != RunEnd.CAP && revivesThisRun < cfg.maxRevives

    fun decide(cfg: PolicyConfig, kind: RunKind, end: RunEnd, score: Int, personalBest: Int, revivesThisRun: Int): ReviveDecision {
        if (kind == RunKind.DUEL) return ReviveDecision(false, ReviveReason.DUEL)
        // the Daily Seed is the same run for everyone, so nobody gets a continue in it: a ranked score is one unassisted attempt
        if (kind == RunKind.DAILY) return ReviveDecision(false, ReviveReason.DAILY)
        if (revivesThisRun >= cfg.maxRevives) return ReviveDecision(false, ReviveReason.ALREADY_REVIVED)
        if (end == RunEnd.CAP) return ReviveDecision(false, ReviveReason.RUN_CAP)
        if (score >= cfg.reviveMinScore) return ReviveDecision(true, ReviveReason.OFFER_SCORE)
        // within N% of the personal best: score >= best * (100 - N) / 100, in integers
        if (personalBest > 0 && score.toLong() * 100 >= personalBest.toLong() * (100 - cfg.reviveNearBestPct)) {
            return ReviveDecision(true, ReviveReason.OFFER_NEAR_BEST)
        }
        return ReviveDecision(false, ReviveReason.SCORE_TOO_LOW)
    }

    /** [decide] plus the price: the one call the Game Over screen needs. A video is only an option for the first continue of a run. */
    fun offer(cfg: PolicyConfig, kind: RunKind, end: RunEnd, score: Int, personalBest: Int, revivesThisRun: Int): ReviveOffer {
        val d = decide(cfg, kind, end, score, personalBest, revivesThisRun)
        if (!d.offer) return ReviveOffer(false, false, 0, d.reason)
        return ReviveOffer(true, revivesThisRun == 0, Economy.continueCost(revivesThisRun), d.reason)
    }
}

// ---- Interstitial -------------------------------------------------------------------------------------------

enum class GameOverExit { MENU, RETRY }
enum class InterstitialAction { SHOW, DEFER, NONE }
enum class InterstitialReason { SHOW_NOW, NO_ADS_ENTITLEMENT, DUEL, NOT_DUE, REVIVE_FLOW, REVIVED_RUN, QUICK_RETRY }

class InterstitialDecision(val action: InterstitialAction, val reason: InterstitialReason) {
    override fun toString() = "InterstitialDecision($action, $reason)"
}

/**
 * Never on run 1 or 2; needs at least 3 completed runs AND 90 to 120 s of cumulative gameplay; never during or right
 * after a revive; shown on the Game Over -> Menu transition and deferred (still due) on a quick retry.
 */
object InterstitialPolicy {
    fun due(cfg: PolicyConfig, s: AdGateState): Boolean =
        s.runsCompleted >= cfg.interstitialMinRuns && s.playMsSinceInterstitial >= cfg.interstitialMinPlayMs

    fun decide(
        cfg: PolicyConfig,
        s: AdGateState,
        ent: Entitlements,
        kind: RunKind,
        exit: GameOverExit,
        reviveFlowActive: Boolean,
    ): InterstitialDecision {
        if (ent.removeAds) return InterstitialDecision(InterstitialAction.NONE, InterstitialReason.NO_ADS_ENTITLEMENT)
        if (kind == RunKind.DUEL) return InterstitialDecision(InterstitialAction.NONE, InterstitialReason.DUEL)
        if (!due(cfg, s)) return InterstitialDecision(InterstitialAction.NONE, InterstitialReason.NOT_DUE)
        if (reviveFlowActive) return InterstitialDecision(InterstitialAction.DEFER, InterstitialReason.REVIVE_FLOW)
        if (s.revivesThisRun > 0) return InterstitialDecision(InterstitialAction.DEFER, InterstitialReason.REVIVED_RUN)
        if (exit == GameOverExit.RETRY) return InterstitialDecision(InterstitialAction.DEFER, InterstitialReason.QUICK_RETRY)
        return InterstitialDecision(InterstitialAction.SHOW, InterstitialReason.SHOW_NOW)
    }
}

/** State transitions for [AdGateState]. All functions return a new state. */
object AdGate {
    const val SIM_HZ = 120

    /** Gameplay milliseconds for a number of sim ticks (the sim runs at 120 Hz, so pause time never counts). */
    fun playMsFromTicks(ticks: Int, hz: Int = SIM_HZ): Long = if (ticks <= 0 || hz <= 0) 0L else ticks.toLong() * 1000L / hz

    fun onRunStarted(s: AdGateState) = s.copy(revivesThisRun = 0)

    fun onReviveTaken(s: AdGateState) = s.copy(revivesThisRun = s.revivesThisRun + 1)

    /** Duels are local, ad-free and not counted. */
    fun onRunCompleted(s: AdGateState, kind: RunKind, playMs: Long): AdGateState {
        if (kind == RunKind.DUEL) return s
        return s.copy(
            runsCompleted = if (s.runsCompleted == Int.MAX_VALUE) Int.MAX_VALUE else s.runsCompleted + 1,
            runsSinceInterstitial = if (s.runsSinceInterstitial == Int.MAX_VALUE) Int.MAX_VALUE else s.runsSinceInterstitial + 1,
            playMsSinceInterstitial = (s.playMsSinceInterstitial + maxOf(0L, playMs)).coerceAtMost(Long.MAX_VALUE / 2),
        )
    }

    /** Only called after the SDK reports the ad was actually displayed; a failed load or show leaves the gate due. */
    fun onInterstitialShown(s: AdGateState, nowUtc: Long) =
        s.copy(runsSinceInterstitial = 0, playMsSinceInterstitial = 0, lastInterstitialUtc = nowUtc)
}

// ---- Banner -------------------------------------------------------------------------------------------------

enum class BannerReason { SHOW, NO_ADS_ENTITLEMENT, GAMEPLAY, SCREEN_NOT_ALLOWED }

class BannerDecision(val show: Boolean, val reason: BannerReason)

/** Menu, Shop and Missions only; never during gameplay. */
object BannerPolicy {
    fun decide(ent: Entitlements, screen: Screen): BannerDecision {
        val gameplay = when (screen) {
            Screen.COUNTDOWN, Screen.GAME, Screen.PAUSE, Screen.REVIVE_OFFER, Screen.GAME_OVER, Screen.DUEL -> true
            else -> false
        }
        if (gameplay) return BannerDecision(false, BannerReason.GAMEPLAY)
        if (ent.removeAds) return BannerDecision(false, BannerReason.NO_ADS_ENTITLEMENT)
        return when (screen) {
            Screen.MENU, Screen.SHOP, Screen.MISSIONS -> BannerDecision(true, BannerReason.SHOW)
            else -> BannerDecision(false, BannerReason.SCREEN_NOT_ALLOWED)
        }
    }
}
