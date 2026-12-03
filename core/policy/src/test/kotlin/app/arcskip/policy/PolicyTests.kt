package app.arcskip.policy

import app.arcskip.testkit.Harness

fun main(): Unit = kotlin.system.exitProcess(PolicyTests.run())

object PolicyTests {
    private val h = Harness("policy tests")
    private val cfg = PolicyConfig()
    private val noEnt = Entitlements()
    private val adsOff = Entitlements(removeAds = true)

    init {
        h.test("config: sanitized can only make the game gentler, never more aggressive") {
            val hostile = PolicyConfig(
                reviveMinScore = -5, reviveNearBestPct = 90, interstitialMinRuns = 0, interstitialMinPlayMs = 1,
                maxAdAttemptsPerDay = 500, skinTrialRuns = 99, shardBoostFactor = 50,
            ).sanitized()
            h.eq(hostile.reviveMinScore, 15, "revive floor")
            h.eq(hostile.reviveNearBestPct, 20, "near-best ceiling")
            h.eq(hostile.interstitialMinRuns, 3, "min runs floor")
            h.eq(hostile.interstitialMinPlayMs, 90_000L, "play floor")
            h.eq(hostile.maxAdAttemptsPerDay, 10, "attempt ceiling")
            h.eq(hostile.skinTrialRuns, 3, "trial ceiling")
            h.eq(hostile.shardBoostFactor, 2, "boost ceiling")
            h.eq(PolicyConfig(interstitialMinPlayMs = 10_000_000).sanitized().interstitialMinPlayMs, 120_000L, "play ceiling")
            h.eq(PolicyConfig(interstitialMinPlayMs = 100_000).sanitized().interstitialMinPlayMs, 100_000L, "in-range value kept")
            h.eq(PolicyConfig().sanitized(), PolicyConfig(), "defaults are already inside the limits")
            // a stricter remote config is honoured
            val strict = PolicyConfig(reviveMinScore = 30, interstitialMinRuns = 5, reviveNearBestPct = 10).sanitized()
            h.check(strict.reviveMinScore == 30 && strict.interstitialMinRuns == 5 && strict.reviveNearBestPct == 10, "stricter values pass through")
        }

        h.test("revive: score boundary 14 / 15 and the 20 percent band around the personal best") {
            fun offer(score: Int, pb: Int) = ReviveOfferPolicy.decide(cfg, RunKind.FREE, RunEnd.COLL, score, pb, 0)
            h.check(!offer(14, 0).offer, "14 with no best is not enough")
            h.eq(offer(15, 0).reason, ReviveReason.OFFER_SCORE, "15 is enough")
            h.eq(offer(12, 15).reason, ReviveReason.OFFER_NEAR_BEST, "12 of 15 is exactly 80% and counts")
            h.eq(offer(11, 15).reason, ReviveReason.SCORE_TOO_LOW, "11 of 15 does not")
            h.check(offer(10, 12).offer, "10 of 12 is inside the band")
            h.check(!offer(9, 12).offer, "9 of 12 is just outside (75%)")
            h.eq(offer(8, 10).reason, ReviveReason.OFFER_NEAR_BEST, "8 of 10 is exactly 80% and counts")
            h.eq(offer(7, 10).reason, ReviveReason.SCORE_TOO_LOW, "7 of 10 does not")
            h.check(offer(Int.MAX_VALUE, Int.MAX_VALUE).offer, "no overflow at the extremes")
            h.check(!offer(0, 0).offer, "zero score, zero best")
        }

        h.test("revive: at most one per run, never a duel, never after the run cap") {
            h.eq(ReviveOfferPolicy.decide(cfg, RunKind.FREE, RunEnd.AST, 99, 99, 1).reason, ReviveReason.ALREADY_REVIVED, "second revive")
            h.eq(ReviveOfferPolicy.decide(cfg, RunKind.DUEL, RunEnd.AST, 99, 99, 0).reason, ReviveReason.DUEL, "duel")
            h.eq(ReviveOfferPolicy.decide(cfg, RunKind.DAILY, RunEnd.CAP, 999, 99, 0).reason, ReviveReason.RUN_CAP, "cap")
            h.check(ReviveOfferPolicy.decide(cfg, RunKind.DAILY, RunEnd.DRIFT, 20, 0, 0).offer, "a daily run can be revived")
        }

        h.test("revive: exhaustive grid agrees with an independently written oracle") {
            var n = 0
            for (kind in RunKind.values()) for (end in RunEnd.values()) for (rev in 0..2) for (score in 0..60) for (pb in 0..80 step 3) {
                val expect = kind != RunKind.DUEL && rev == 0 && end != RunEnd.CAP && (score >= 15 || (pb > 0 && score * 5 >= pb * 4))
                val got = ReviveOfferPolicy.decide(cfg, kind, end, score, pb, rev).offer
                if (got != expect) h.check(false, "grid mismatch kind=$kind end=$end rev=$rev score=$score pb=$pb")
                n++
            }
            h.check(n > 10_000, "grid size $n")
        }

        h.test("interstitial: never on run 1 or 2, needs 3 runs AND 90 s") {
            var s = AdGateState()
            // run 1: long (200 s), still not allowed
            s = AdGate.onRunCompleted(AdGate.onRunStarted(s), RunKind.FREE, 200_000)
            h.eq(InterstitialPolicy.decide(cfg, s, noEnt, RunKind.FREE, GameOverExit.MENU, false).reason, InterstitialReason.NOT_DUE, "after run 1")
            s = AdGate.onRunCompleted(AdGate.onRunStarted(s), RunKind.FREE, 200_000)
            h.eq(InterstitialPolicy.decide(cfg, s, noEnt, RunKind.FREE, GameOverExit.MENU, false).action, InterstitialAction.NONE, "after run 2")
            s = AdGate.onRunCompleted(AdGate.onRunStarted(s), RunKind.FREE, 1_000)
            h.eq(InterstitialPolicy.decide(cfg, s, noEnt, RunKind.FREE, GameOverExit.MENU, false).action, InterstitialAction.SHOW, "run 3, plenty of play time")
            // 3 short runs: runs ok, time not
            var t = AdGateState()
            repeat(3) { t = AdGate.onRunCompleted(t, RunKind.FREE, 20_000) }
            h.eq(InterstitialPolicy.decide(cfg, t, noEnt, RunKind.FREE, GameOverExit.MENU, false).reason, InterstitialReason.NOT_DUE, "3 runs but 60 s")
            t = AdGate.onRunCompleted(t, RunKind.FREE, 30_000)
            h.eq(InterstitialPolicy.decide(cfg, t, noEnt, RunKind.FREE, GameOverExit.MENU, false).action, InterstitialAction.SHOW, "90 s reached exactly")
            val edge = AdGateState(runsCompleted = 3, playMsSinceInterstitial = 89_999)
            h.eq(InterstitialPolicy.decide(cfg, edge, noEnt, RunKind.FREE, GameOverExit.MENU, false).action, InterstitialAction.NONE, "89.999 s")
        }

        h.test("interstitial: deferred on a quick retry, blocked around a revive, absent with Remove Forced Ads or in a duel") {
            val due = AdGateState(runsCompleted = 5, playMsSinceInterstitial = 130_000)
            fun d(s: AdGateState = due, ent: Entitlements = noEnt, k: RunKind = RunKind.FREE, e: GameOverExit = GameOverExit.MENU, r: Boolean = false) =
                InterstitialPolicy.decide(cfg, s, ent, k, e, r)
            h.eq(d(e = GameOverExit.RETRY).reason, InterstitialReason.QUICK_RETRY, "retry defers")
            h.eq(d(e = GameOverExit.RETRY).action, InterstitialAction.DEFER, "defer action")
            h.eq(d(r = true).reason, InterstitialReason.REVIVE_FLOW, "revive flow open")
            h.eq(d(s = due.copy(revivesThisRun = 1)).reason, InterstitialReason.REVIVED_RUN, "run that used a revive")
            h.eq(d(ent = adsOff).action, InterstitialAction.NONE, "entitlement")
            h.eq(d(k = RunKind.DUEL).reason, InterstitialReason.DUEL, "duel")
            h.eq(d().action, InterstitialAction.SHOW, "the plain case shows")
            // a deferral does not consume the slot: a later menu exit shows it
            h.eq(d(e = GameOverExit.MENU).action, InterstitialAction.SHOW, "still due after a deferral")
        }

        h.test("interstitial: shown resets counters; a failed show leaves the gate due; duels and pauses do not count") {
            var s = AdGateState(runsCompleted = 7, runsSinceInterstitial = 4, playMsSinceInterstitial = 200_000)
            val after = AdGate.onInterstitialShown(s, 1_700_000_000_000L)
            h.eq(after.runsSinceInterstitial, 0, "run counter reset")
            h.eq(after.playMsSinceInterstitial, 0L, "play counter reset")
            h.eq(after.lastInterstitialUtc, 1_700_000_000_000L, "time recorded")
            h.eq(after.runsCompleted, 7, "lifetime runs kept")
            h.eq(InterstitialPolicy.decide(cfg, after, noEnt, RunKind.FREE, GameOverExit.MENU, false).action, InterstitialAction.NONE, "needs another 90 s")
            s = AdGate.onRunCompleted(s, RunKind.DUEL, 500_000)
            h.eq(s.runsCompleted, 7, "duel not counted")
            s = AdGate.onRunCompleted(s, RunKind.DAILY, -5)
            h.eq(s.playMsSinceInterstitial, 200_000L, "negative play time ignored")
            h.eq(AdGate.playMsFromTicks(10_800), 90_000L, "10,800 ticks at 120 Hz is 90 s")
            h.eq(AdGate.playMsFromTicks(-1), 0L, "negative ticks")
            h.eq(AdGate.onReviveTaken(AdGateState()).revivesThisRun, 1, "revive counted")
            h.eq(AdGate.onRunStarted(AdGateState(revivesThisRun = 1)).revivesThisRun, 0, "new run clears it")
        }

        h.test("interstitial: invariants over a sweep of states") {
            var shown = 0
            for (runs in 0..6) for (ms in longArrayOf(0, 30_000, 89_999, 90_000, 119_999, 120_000, 500_000)) for (rev in 0..1)
                for (exit in GameOverExit.values()) for (ent in listOf(noEnt, adsOff)) for (flow in listOf(false, true)) for (kind in RunKind.values()) {
                    val s = AdGateState(runsCompleted = runs, playMsSinceInterstitial = ms, revivesThisRun = rev)
                    val d = InterstitialPolicy.decide(cfg, s, ent, kind, exit, flow)
                    if (d.action == InterstitialAction.SHOW) {
                        shown++
                        if (runs < 3) h.check(false, "shown on run <3: $s")
                        if (ms < 90_000) h.check(false, "shown with <90 s: $s")
                        if (ent.removeAds) h.check(false, "shown despite entitlement")
                        if (rev > 0 || flow) h.check(false, "shown around a revive: $s")
                        if (exit != GameOverExit.MENU) h.check(false, "shown on retry")
                        if (kind == RunKind.DUEL) h.check(false, "shown after a duel")
                    }
                }
            h.check(shown > 0, "some states do show ($shown)")
        }

        h.test("banner: only Menu, Shop and Missions; never during gameplay; never with Remove Forced Ads") {
            val allowed = setOf(Screen.MENU, Screen.SHOP, Screen.MISSIONS)
            for (sc in Screen.values()) {
                h.eq(BannerPolicy.decide(noEnt, sc).show, sc in allowed, "banner on $sc")
                h.check(!BannerPolicy.decide(adsOff, sc).show, "no banner on $sc with the entitlement")
            }
            for (sc in listOf(Screen.GAME, Screen.COUNTDOWN, Screen.PAUSE, Screen.REVIVE_OFFER, Screen.GAME_OVER, Screen.DUEL)) {
                h.eq(BannerPolicy.decide(noEnt, sc).reason, BannerReason.GAMEPLAY, "gameplay reason on $sc")
            }
            h.eq(BannerPolicy.decide(noEnt, Screen.SETTINGS).reason, BannerReason.SCREEN_NOT_ALLOWED, "settings")
        }

        h.test("daily attempts: the first run is free, each further one needs a rewarded view, capped per day") {
            var d = DailyAttemptPolicy.rollover(null, "D20261202")
            h.eq(DailyAttemptPolicy.access(cfg, d), AttemptAccess.FREE, "first")
            d = DailyAttemptPolicy.onAttemptStarted(d)
            h.check(d.freeUsed && d.attemptsUsed == 1, "free used")
            h.eq(DailyAttemptPolicy.access(cfg, d), AttemptAccess.NEEDS_AD, "second needs an ad")
            d = DailyAttemptPolicy.onAdAttemptGranted(cfg, d)
            h.eq(DailyAttemptPolicy.access(cfg, d), AttemptAccess.GRANTED, "granted attempt available")
            d = DailyAttemptPolicy.onAttemptStarted(d)
            h.eq(DailyAttemptPolicy.access(cfg, d), AttemptAccess.NEEDS_AD, "back to needing an ad")
            repeat(20) { d = DailyAttemptPolicy.onAdAttemptGranted(cfg, d) }
            h.eq(d.adAttemptsGranted, cfg.maxAdAttemptsPerDay, "grants stop at the cap")
            while (DailyAttemptPolicy.access(cfg, d) == AttemptAccess.GRANTED) d = DailyAttemptPolicy.onAttemptStarted(d)
            h.eq(DailyAttemptPolicy.access(cfg, d), AttemptAccess.EXHAUSTED, "no more today")
            h.eq(d.attemptsUsed, 1 + cfg.maxAdAttemptsPerDay, "free + capped extras")
        }

        h.test("daily attempts: a new seed id (new UTC day) starts from zero, the same one is kept") {
            val used = DailyState("D20261202", attemptsUsed = 3, freeUsed = true, adAttemptsGranted = 2)
            h.eq(DailyAttemptPolicy.rollover(used, "D20261202"), used, "same day kept")
            h.eq(DailyAttemptPolicy.rollover(used, "D20261203"), DailyState("D20261203"), "new day reset")
            h.eq(DailyAttemptPolicy.access(cfg, DailyAttemptPolicy.rollover(used, "D20261203")), AttemptAccess.FREE, "free again")
        }

        h.test("shard boost: 2x on a finished, unclaimed, unboosted mission only; remote config cannot exceed 2x") {
            val m = MissionClaim("m1", 30, done = true, claimed = false, boosted = false)
            h.check(ShardBoostPolicy.canOffer(cfg, m), "offered")
            h.eq(ShardBoostPolicy.bonus(cfg, 30), 30L, "bonus doubles the reward")
            h.check(!ShardBoostPolicy.canOffer(cfg, m.copy0(done = false)), "not done")
            h.check(!ShardBoostPolicy.canOffer(cfg, m.copy0(claimed = true)), "already claimed")
            h.check(!ShardBoostPolicy.canOffer(cfg, m.copy0(boosted = true)), "already boosted")
            h.check(!ShardBoostPolicy.canOffer(cfg, MissionClaim("m2", 0, true, false, false)), "no reward to double")
            h.eq(ShardBoostPolicy.bonus(cfg, -4), 0L, "negative reward")
            h.eq(ShardBoostPolicy.bonus(cfg, Int.MAX_VALUE), Int.MAX_VALUE.toLong(), "no overflow")
            h.eq(ShardBoostPolicy.bonus(PolicyConfig(shardBoostFactor = 9).sanitized(), 10), 10L, "factor clamped to 2")
            h.eq(ShardBoostPolicy.eventId("m1"), "mission:m1:boost", "ledger key")
        }

        h.test("skin trial: 3 solo runs, then gone; owned or already-trialled skins are not offered; duels do not count") {
            val owned = setOf("orb.ember")
            h.check(!SkinTrialPolicy.canOffer(owned, emptyList(), "orb.ember"), "owned")
            h.check(!SkinTrialPolicy.canOffer(owned, emptyList(), ""), "empty id")
            h.check(SkinTrialPolicy.canOffer(owned, emptyList(), "trail.ion"), "locked skin")
            var t = SkinTrialPolicy.grant(cfg, emptyList(), "trail.ion")
            h.eq(t, listOf(SkinTrial("trail.ion", 3)), "granted for 3 runs")
            h.check(!SkinTrialPolicy.canOffer(owned, t, "trail.ion"), "already on trial")
            h.check(SkinTrialPolicy.usable(owned, t, "trail.ion"), "usable while on trial")
            var u = SkinTrialPolicy.onRunCompleted(t, RunKind.DUEL)
            h.eq(u.trials, t, "duel does not use a run")
            u = SkinTrialPolicy.onRunCompleted(t, RunKind.FREE); t = u.trials
            u = SkinTrialPolicy.onRunCompleted(t, RunKind.DAILY); t = u.trials
            h.eq(t, listOf(SkinTrial("trail.ion", 1)), "one run left")
            h.check(u.expired.isEmpty(), "not expired yet")
            u = SkinTrialPolicy.onRunCompleted(t, RunKind.FREE)
            h.eq(u.trials.size, 0, "gone after the third run")
            h.eq(u.expired, listOf("trail.ion"), "reported as expired so it can be unequipped")
            h.check(!SkinTrialPolicy.usable(owned, u.trials, "trail.ion"), "no longer usable")
            val two = SkinTrialPolicy.grant(cfg, SkinTrialPolicy.grant(cfg, emptyList(), "a.1"), "b.2")
            h.eq(two.size, 2, "two trials can run side by side")
            h.eq(SkinTrialPolicy.grant(PolicyConfig(skinTrialRuns = 8).sanitized(), emptyList(), "x").first().runsLeft, 3, "config cannot lengthen it")
        }

        h.test("session story: 40 s runs, interstitial at the third menu exit, then the counters start over") {
            var s = AdGateState()
            val log = ArrayList<String>()
            repeat(8) { i ->
                s = AdGate.onRunCompleted(AdGate.onRunStarted(s), RunKind.FREE, 40_000)
                val d = InterstitialPolicy.decide(cfg, s, noEnt, RunKind.FREE, GameOverExit.MENU, false)
                log.add("run ${i + 1}: ${d.action}")
                if (d.action == InterstitialAction.SHOW) s = AdGate.onInterstitialShown(s, 1000L + i)
            }
            h.eq(log, listOf("run 1: NONE", "run 2: NONE", "run 3: SHOW", "run 4: NONE", "run 5: NONE", "run 6: SHOW", "run 7: NONE", "run 8: NONE"), "pattern")
        }
    }

    private fun MissionClaim.copy0(done: Boolean = this.done, claimed: Boolean = this.claimed, boosted: Boolean = this.boosted) =
        MissionClaim(missionId, rewardShards, done, claimed, boosted)

    fun run(): Int = h.run()
}
