package app.arcskip.policy

/*
 * Rewarded-video rules: extra Daily attempts, 2x Star Shards on mission completion and the 3-run skin trial.
 * The Second Chance Revive rule lives in Policy.kt. None of these touch the sim: cosmetics are not in the replay.
 */

// ---- Extra Daily Seed attempts ------------------------------------------------------------------------------

/** Mirrors DailyState in the profile (design doc 6.1). */
data class DailyState(
    val seedId: String,
    val attemptsUsed: Int = 0,
    val freeUsed: Boolean = false,
    val adAttemptsGranted: Int = 0,
)

enum class AttemptAccess { FREE, GRANTED, NEEDS_AD, EXHAUSTED }

/**
 * The first Daily run of the day is free; each further attempt needs one rewarded view. The device copy is a cache:
 * the server counts attempts itself (design doc 7.3), so editing this state cannot buy extra ranked runs.
 */
object DailyAttemptPolicy {
    /** A new UTC day (a new seed id) starts from zero. */
    fun rollover(state: DailyState?, todaySeedId: String): DailyState =
        if (state != null && state.seedId == todaySeedId) state else DailyState(todaySeedId)

    fun allowed(state: DailyState): Int = 1 + state.adAttemptsGranted

    fun access(cfg: PolicyConfig, state: DailyState): AttemptAccess = when {
        state.attemptsUsed < 1 -> AttemptAccess.FREE
        state.attemptsUsed < allowed(state) -> AttemptAccess.GRANTED
        state.adAttemptsGranted < cfg.maxAdAttemptsPerDay -> AttemptAccess.NEEDS_AD
        else -> AttemptAccess.EXHAUSTED
    }

    /** Counted when the attempt starts, so quitting a run halfway does not hand the attempt back. */
    fun onAttemptStarted(state: DailyState) = state.copy(attemptsUsed = state.attemptsUsed + 1, freeUsed = true)

    /** Called only after a rewarded view completed. Returns the state unchanged at the daily cap. */
    fun onAdAttemptGranted(cfg: PolicyConfig, state: DailyState): DailyState =
        if (state.adAttemptsGranted >= cfg.maxAdAttemptsPerDay) state else state.copy(adAttemptsGranted = state.adAttemptsGranted + 1)
}

// ---- 2x Star Shards on mission completion --------------------------------------------------------------------

class MissionClaim(val missionId: String, val rewardShards: Int, val done: Boolean, val claimed: Boolean, val boosted: Boolean)

object ShardBoostPolicy {
    /** Offered for a finished, unclaimed, not yet boosted mission with a positive reward. */
    fun canOffer(cfg: PolicyConfig, m: MissionClaim): Boolean =
        cfg.shardBoostFactor > 1 && m.done && !m.claimed && !m.boosted && m.rewardShards > 0

    /** The extra shards on top of the normal reward, never negative and clamped against overflow. */
    fun bonus(cfg: PolicyConfig, rewardShards: Int): Long {
        if (rewardShards <= 0 || cfg.shardBoostFactor <= 1) return 0L
        return rewardShards.toLong() * (cfg.shardBoostFactor - 1)
    }

    /** Idempotency key for the economy ledger: replaying the same grant adds nothing. */
    fun eventId(missionId: String) = "mission:$missionId:boost"
}

// ---- 3-run locked skin trial -----------------------------------------------------------------------------------

data class SkinTrial(val cosmeticId: String, val runsLeft: Int)

class TrialUpdate(val trials: List<SkinTrial>, val expired: List<String>)

object SkinTrialPolicy {
    /** Only a locked cosmetic that is not already on trial. */
    fun canOffer(owned: Set<String>, trials: List<SkinTrial>, cosmeticId: String): Boolean =
        cosmeticId.isNotEmpty() && cosmeticId !in owned && trials.none { it.cosmeticId == cosmeticId && it.runsLeft > 0 }

    fun grant(cfg: PolicyConfig, trials: List<SkinTrial>, cosmeticId: String): List<SkinTrial> =
        trials.filter { it.cosmeticId != cosmeticId } + SkinTrial(cosmeticId, cfg.skinTrialRuns)

    /** Each completed solo run uses one trial run; duels do not. Expired ids are returned so the app can unequip them. */
    fun onRunCompleted(trials: List<SkinTrial>, kind: RunKind): TrialUpdate {
        if (kind == RunKind.DUEL) return TrialUpdate(trials, emptyList())
        val kept = ArrayList<SkinTrial>()
        val expired = ArrayList<String>()
        for (t in trials) {
            val left = t.runsLeft - 1
            if (left > 0) kept.add(SkinTrial(t.cosmeticId, left)) else expired.add(t.cosmeticId)
        }
        return TrialUpdate(kept, expired)
    }

    /** Whether a cosmetic can be shown right now: owned, or on an active trial. */
    fun usable(owned: Set<String>, trials: List<SkinTrial>, cosmeticId: String): Boolean =
        cosmeticId in owned || trials.any { it.cosmeticId == cosmeticId && it.runsLeft > 0 }
}
