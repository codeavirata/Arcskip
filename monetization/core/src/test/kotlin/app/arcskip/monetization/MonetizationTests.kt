package app.arcskip.monetization

import app.arcskip.policy.AdGateState
import app.arcskip.policy.DailyState
import app.arcskip.policy.Entitlements
import app.arcskip.policy.GameOverExit
import app.arcskip.policy.MissionClaim
import app.arcskip.policy.PolicyConfig
import app.arcskip.policy.RunEnd
import app.arcskip.policy.RunKind
import app.arcskip.policy.SkinTrial
import app.arcskip.testkit.Harness

fun main(): Unit = kotlin.system.exitProcess(MonetizationTests.run())

object MonetizationTests {
    private val h = Harness("monetization tests")

    private class FakeClock(var t: Long = 1_000_000L) : Clock { override fun nowMs() = t }

    private class MemStore(var s: AdGateState = AdGateState()) : AdGateStore {
        var saves = 0
        override fun load() = s
        override fun save(s: AdGateState) { this.s = s; saves++ }
    }

    /** Scripted provider. Each rewarded show plays the next script: letters E earn, C close, F fail. */
    private class FakeProvider : AdProvider {
        var rewardedReady = true
        var interstitialReady = true
        var scripts = ArrayDeque<String>()
        var rewardedShows = 0
        var interstitialShows = 0
        var interstitialScript = "DC" // D displayed, C closed, F fail
        var refuse = false
        var lastCustom = ""
        var lastPlacement: RewardedPlacement? = null
        var held: RewardedEvents? = null
        var banner = false
        override fun isRewardedReady(p: RewardedPlacement) = rewardedReady
        override fun showRewarded(p: RewardedPlacement, customData: String, events: RewardedEvents): Boolean {
            if (refuse) return false
            rewardedShows++
            lastCustom = customData
            lastPlacement = p
            val sc = scripts.removeFirstOrNull() ?: "EC"
            if (sc == "HOLD") { held = events; return true }
            for (c in sc) when (c) { 'E' -> events.onEarned(); 'C' -> events.onClosed(); 'F' -> events.onFailed("boom") }
            return true
        }
        override fun isInterstitialReady() = interstitialReady
        override fun showInterstitial(events: InterstitialEvents): Boolean {
            interstitialShows++
            for (c in interstitialScript) when (c) { 'D' -> events.onDisplayed(); 'C' -> events.onClosed(); 'F' -> events.onFailed("boom") }
            return true
        }
        override fun setBannerVisible(visible: Boolean) { banner = visible }
    }

    private class Rig(ent: Entitlements = Entitlements(), start: AdGateState = AdGateState()) {
        val clock = FakeClock()
        val provider = FakeProvider()
        val store = MemStore(start)
        var entitlements = ent
        val coord = AdCoordinator(PolicyConfig(), provider, store, { entitlements }, clock)
    }

    private fun result(block: ((RewardResult) -> Unit) -> Unit): RewardResult? {
        var out: RewardResult? = null
        var calls = 0
        block { out = it; calls++ }
        return if (calls == 1) out else null
    }

    init {
        h.test("reward session: earned then closed grants once, in either order") {
            val c = FakeClock()
            val got = ArrayList<RewardResult>()
            val a = RewardSession(c) { got.add(it) }
            a.onEarned(); a.onClosed(); a.onEarned(); a.onClosed()
            h.eq(got.size, 1, "delivered once")
            h.check(got[0] is RewardResult.Granted, "granted")
            val b = RewardSession(c) { got.add(it) }
            b.onClosed(); h.eq(got.size, 1, "close alone waits for a late earn")
            b.onEarned()
            h.eq(got.size, 2, "a late earn inside the grace window still counts")
            h.check(got[1] is RewardResult.Granted, "granted late")
        }

        h.test("reward session: closing without an earn declines after the grace window; failures and abandon") {
            val c = FakeClock()
            val got = ArrayList<RewardResult>()
            val s = RewardSession(c, 1500) { got.add(it) }
            s.onClosed(); c.t += 1499; s.tick()
            h.eq(got.size, 0, "still inside the grace window")
            c.t += 1; s.tick()
            h.check(got.size == 1 && got[0] is RewardResult.Declined, "declined at the window end")
            s.onEarned(); s.tick()
            h.eq(got.size, 1, "an earn after resolution is ignored")
            val f = RewardSession(c) { got.add(it) }
            f.onFailed("no fill")
            h.check(got.last() is RewardResult.Failed, "failed before an earn")
            val g = RewardSession(c) { got.add(it) }
            g.onEarned(); g.onFailed("late error")
            h.check(got.last() is RewardResult.Granted, "an earned reward survives a later error")
            val a = RewardSession(c) { got.add(it) }
            val n = got.size
            a.abandon()
            h.check(got.size == n + 1 && got.last() is RewardResult.Declined, "abandoned means declined")
            a.abandon(); h.eq(got.size, n + 1, "abandon is idempotent")
        }

        h.test("revive: offered only with a ready ad and a policy yes; granted view counts once; second offer refused") {
            val r = Rig()
            r.coord.onRunStarted()
            r.provider.rewardedReady = false
            h.check(!r.coord.onRunDied(RunKind.FREE, RunEnd.COLL, 40, 0).show, "no ad ready, no offer")
            r.provider.rewardedReady = true
            h.check(!r.coord.onRunDied(RunKind.FREE, RunEnd.COLL, 5, 0).show, "score too low")
            val offer = r.coord.onRunDied(RunKind.FREE, RunEnd.COLL, 40, 0)
            h.check(offer.show && r.coord.reviveFlowOpen, "offer shown, flow open")
            val res = result { cb -> r.coord.requestRevive(cb) }
            h.check(res is RewardResult.Granted, "granted")
            h.eq(r.coord.gate.revivesThisRun, 1, "revive counted")
            h.check(!r.coord.reviveFlowOpen, "flow closed")
            h.eq(r.coord.revivesLeft, 2, "two continues left after one")
            for (n in 2..3) {
                h.check(r.coord.onRunDied(RunKind.FREE, RunEnd.COLL, 90, 0).show, "continue $n is offered")
                h.check(result { cb -> r.coord.requestRevive(cb) } is RewardResult.Granted, "continue $n granted")
            }
            h.eq(r.coord.gate.revivesThisRun, 3, "three continues counted")
            h.eq(r.coord.revivesLeft, 0, "none left")
            h.check(!r.coord.onRunDied(RunKind.FREE, RunEnd.COLL, 90, 0).show, "never a fourth continue in one run")
            r.coord.onRunStarted()
            h.eq(r.coord.gate.revivesThisRun, 0, "next run starts clean")
            h.check(result { cb -> r.coord.requestRevive(cb) } is RewardResult.Unavailable, "no offer outstanding, no ad request")
            h.eq(r.provider.rewardedShows, 3, "three shows in total")
        }

        h.test("revive: a Ruby continue needs no ad and no score, three a run at most, and never in a Daily Seed, a duel or after the cap") {
            val r = Rig()
            r.coord.onRunStarted()
            r.provider.rewardedReady = false
            h.check(!r.coord.onRunDied(RunKind.FREE, RunEnd.COLL, 90, 0).show, "no ad, no Rubies: no offer")
            val o = r.coord.onRunDied(RunKind.FREE, RunEnd.COLL, 1, 0, rubyContinue = true)
            h.check(o.show && !o.video, "a Ruby offer shows without an ad or a score")
            for (n in 1..3) {
                h.check(r.coord.onRunDied(RunKind.FREE, RunEnd.COLL, 1, 0, rubyContinue = true).show, "Ruby continue $n is offered")
                h.check(r.coord.rubyContinueOpen && r.coord.takeRevive(), "Ruby continue $n taken")
                h.check(!r.coord.rubyContinueOpen, "and the offer is closed")
            }
            h.eq(r.coord.gate.revivesThisRun, 3, "all counted, so the run stays assisted")
            h.check(!r.coord.onRunDied(RunKind.FREE, RunEnd.COLL, 90, 0, rubyContinue = true).show, "a fourth is not for sale: the Shop promises three a run")
            h.check(!r.coord.takeRevive(), "and cannot be taken")
            r.coord.onRunStarted()
            h.check(!r.coord.onRunDied(RunKind.DAILY, RunEnd.COLL, 90, 0, rubyContinue = true).show, "never in the Daily Seed")
            h.check(!r.coord.onRunDied(RunKind.DUEL, RunEnd.COLL, 90, 0, rubyContinue = true).show, "never in a duel")
            h.check(!r.coord.onRunDied(RunKind.FREE, RunEnd.CAP, 90, 0, rubyContinue = true).show, "never after the run cap")
        }

        h.test("revive: a video that was not finished leaves the Ruby continue open, and only that") {
            val r = Rig()
            r.provider.rewardedReady = true
            r.coord.onRunStarted()
            h.check(r.coord.onRunDied(RunKind.FREE, RunEnd.COLL, 90, 0, rubyContinue = true).video, "both are offered")
            var res: RewardResult? = null
            r.provider.scripts.add("C")
            r.coord.requestRevive { res = it }
            r.clock.t += 2_000
            r.coord.tick()
            h.check(res is RewardResult.Declined, "the video was not finished")
            h.check(r.coord.reviveFlowOpen && r.coord.rubyContinueOpen, "Rubies can still be used")
            h.check(r.coord.takeRevive(), "and are")
            r.coord.onRunDied(RunKind.FREE, RunEnd.COLL, 90, 0)
            r.provider.scripts.add("C")
            r.coord.requestRevive { res = it }
            r.clock.t += 2_000
            r.coord.tick()
            h.check(!r.coord.reviveFlowOpen && !r.coord.takeRevive(), "without Rubies on offer it closes")
        }

        h.test("revive: a continue paid with Star Shards counts like a video one and needs an open offer") {
            val r = Rig()
            r.coord.onRunStarted()
            h.check(!r.coord.takeReviveWithShards(), "no offer open, nothing to pay for")
            r.provider.rewardedReady = true
            r.coord.onRunDied(RunKind.FREE, RunEnd.COLL, 40, 0)
            h.check(r.coord.takeReviveWithShards(), "paid")
            h.eq(r.coord.gate.revivesThisRun, 1, "counted")
            h.check(!r.coord.reviveFlowOpen, "flow closed")
            h.check(!r.coord.takeReviveWithShards(), "a second payment for the same offer is refused")
        }

        h.test("revive: a closed-without-reward ad does not revive; declining closes the flow; a CAP end is never offered") {
            val r = Rig()
            r.coord.onRunStarted()
            r.coord.onRunDied(RunKind.FREE, RunEnd.AST, 30, 0)
            r.provider.scripts.add("C")
            h.check(result { cb -> r.coord.requestRevive(cb) } == null, "decline arrives after the grace window")
            r.clock.t += 2000; r.coord.tick()
            h.eq(r.coord.gate.revivesThisRun, 0, "no revive was granted")
            r.coord.onRunStarted()
            r.coord.onRunDied(RunKind.FREE, RunEnd.COLL, 30, 0)
            r.coord.declineRevive()
            h.check(!r.coord.reviveFlowOpen, "declined")
            h.check(!r.coord.onRunDied(RunKind.DAILY, RunEnd.CAP, 500, 0).show, "cap")
            h.check(!r.coord.onRunDied(RunKind.DUEL, RunEnd.COLL, 500, 0).show, "duel")
        }

        h.test("interstitial: shown on the third menu exit, counters reset only after it was displayed") {
            val r = Rig()
            repeat(2) { r.coord.onRunStarted(); r.coord.onRunFinalized(RunKind.FREE, 4800) } // 40 s each
            h.eq(r.coord.onGameOverExit(RunKind.FREE, GameOverExit.MENU), InterstitialOutcome.NOT_DUE, "after run 2")
            r.coord.onRunStarted(); r.coord.onRunFinalized(RunKind.FREE, 4800)
            h.eq(r.coord.gate.playMsSinceInterstitial, 120_000L, "120 s of play")
            r.provider.interstitialReady = false
            h.eq(r.coord.onGameOverExit(RunKind.FREE, GameOverExit.MENU), InterstitialOutcome.NOT_READY, "no ad loaded")
            h.eq(r.provider.interstitialShows, 0, "nothing shown")
            r.provider.interstitialReady = true
            h.eq(r.coord.onGameOverExit(RunKind.FREE, GameOverExit.RETRY), InterstitialOutcome.DEFERRED, "quick retry defers")
            r.provider.interstitialScript = "F"
            h.eq(r.coord.onGameOverExit(RunKind.FREE, GameOverExit.MENU), InterstitialOutcome.FAILED, "a failed show")
            h.eq(r.coord.gate.playMsSinceInterstitial, 120_000L, "a failed show leaves the gate due")
            r.provider.interstitialScript = "DC"
            h.eq(r.coord.onGameOverExit(RunKind.FREE, GameOverExit.MENU), InterstitialOutcome.SHOWN, "shown")
            h.eq(r.coord.gate.playMsSinceInterstitial, 0L, "reset after display")
            h.eq(r.coord.gate.lastInterstitialUtc, r.clock.t, "time stamped")
            h.eq(r.coord.onGameOverExit(RunKind.FREE, GameOverExit.MENU), InterstitialOutcome.NOT_DUE, "not due again")
        }

        h.test("interstitial: never while a revive flow is open or right after one; Remove Forced Ads silences it entirely") {
            val r = Rig(start = AdGateState(runsCompleted = 9, playMsSinceInterstitial = 500_000))
            r.coord.onRunStarted()
            r.coord.onRunDied(RunKind.FREE, RunEnd.COLL, 50, 0)
            h.eq(r.coord.onGameOverExit(RunKind.FREE, GameOverExit.MENU), InterstitialOutcome.DEFERRED, "revive offer on screen")
            r.provider.scripts.add("EC")
            result { cb -> r.coord.requestRevive(cb) }
            h.eq(r.coord.onGameOverExit(RunKind.FREE, GameOverExit.MENU), InterstitialOutcome.DEFERRED, "the run that used a revive")
            h.eq(r.provider.interstitialShows, 0, "no interstitial shown around a revive")
            r.coord.onRunStarted()
            r.entitlements = Entitlements(removeAds = true)
            h.eq(r.coord.onGameOverExit(RunKind.FREE, GameOverExit.MENU), InterstitialOutcome.NOT_DUE, "entitlement")
            h.eq(r.provider.interstitialShows, 0, "still nothing shown")
            // rewarded video is opt-in and stays available for someone who removed forced ads
            h.check(r.coord.onRunDied(RunKind.FREE, RunEnd.COLL, 50, 0).show, "revive still offered with the entitlement")
        }

        h.test("state is persisted on every transition and survives a restart") {
            val r = Rig()
            r.coord.onRunStarted(); r.coord.onRunFinalized(RunKind.DAILY, 1200)
            val saved = r.store.s
            h.eq(saved.runsCompleted, 1, "saved run")
            h.eq(saved.playMsSinceInterstitial, 10_000L, "saved play time")
            val again = AdCoordinator(PolicyConfig(), r.provider, r.store, { Entitlements() }, r.clock)
            h.eq(again.gate, saved, "reloaded")
            val before = r.store.saves
            r.coord.onRunFinalized(RunKind.DUEL, 9999)
            h.check(r.store.saves > before && r.store.s.runsCompleted == 1, "duel saved but not counted")
        }

        h.test("extra daily attempt: only when one is needed, grant returned to the app, server-visible custom data") {
            val r = Rig()
            val free = DailyState("D20261202")
            var g: Grant? = null
            var res: RewardResult? = null
            r.coord.requestExtraDailyAttempt(free, "p1") { a, b -> res = a; g = b }
            h.check(res is RewardResult.Unavailable && g == null, "first attempt is free: nothing to buy")
            h.eq(r.provider.rewardedShows, 0, "no ad requested")
            val used = free.copy(attemptsUsed = 1, freeUsed = true)
            r.coord.requestExtraDailyAttempt(used, "p1") { a, b -> res = a; g = b }
            h.check(res is RewardResult.Granted, "granted")
            val ex = g as Grant.ExtraDailyAttempt
            h.eq(ex.state.adAttemptsGranted, 1, "one extra attempt")
            h.eq(r.provider.lastCustom, "daily|D20261202|p1", "custom data")
            h.eq(r.provider.lastPlacement, RewardedPlacement.DAILY_ATTEMPT, "placement")
            h.eq(RewardCustomData.parseDailyAttempt("daily|D20261202|p1"), "D20261202" to "p1", "server can parse it")
            h.eq(RewardCustomData.parseDailyAttempt("daily||p1"), null, "empty seed rejected")
            h.check('&' !in RewardCustomData.dailyAttempt("a&b|c", "D20261202"), "no ampersand in custom data")
            r.provider.scripts.add("F")
            r.coord.requestExtraDailyAttempt(used, "p1") { a, b -> res = a; g = b }
            h.check(res is RewardResult.Failed && g == null, "a failed ad grants nothing")
        }

        h.test("mission 2x and skin trial grants carry ledger keys and the new trial list") {
            val r = Rig()
            var g: Grant? = null
            val m = MissionClaim("m7", 40, done = true, claimed = false, boosted = false)
            r.coord.requestMissionBoost(m) { _, b -> g = b }
            val mb = g as Grant.MissionBonus
            h.check(mb.bonusShards == 40L && mb.eventId == "mission:m7:boost", "bonus ${mb.bonusShards} ${mb.eventId}")
            g = null
            r.coord.requestMissionBoost(m.let { MissionClaim("m8", 40, true, true, false) }) { _, b -> g = b }
            h.check(g == null, "claimed mission not boosted")
            r.coord.requestSkinTrial(setOf("orb.ember"), emptyList(), "orb.ember") { _, b -> g = b }
            h.check(g == null, "owned skin not offered")
            r.coord.requestSkinTrial(emptySet(), emptyList(), "trail.ion") { _, b -> g = b }
            val st = g as Grant.SkinTrialStarted
            h.eq(st.trials, listOf(SkinTrial("trail.ion", 3)), "three runs")
        }

        h.test("one rewarded ad at a time; a refused show and a late event cannot deliver twice") {
            val r = Rig()
            r.coord.onRunStarted()
            r.coord.onRunDied(RunKind.FREE, RunEnd.COLL, 50, 0)
            r.provider.scripts.add("HOLD")
            var first = 0
            r.coord.requestRevive { first++ }
            h.check(!r.coord.isRewardedReady(RewardedPlacement.SKIN_TRIAL), "busy while an ad is up")
            var second: RewardResult? = null
            r.coord.requestSkinTrial(emptySet(), emptyList(), "trail.ion") { a, _ -> second = a }
            h.check(second is RewardResult.Unavailable, "second request refused")
            r.provider.held!!.onEarned(); r.provider.held!!.onClosed()
            h.eq(first, 1, "first delivered once")
            h.check(r.coord.isRewardedReady(RewardedPlacement.SKIN_TRIAL), "free again")
            // a show that refuses to start
            r.provider.refuse = true
            var third: RewardResult? = null
            r.coord.requestSkinTrial(emptySet(), emptyList(), "trail.ion") { a, _ -> third = a }
            h.check(third is RewardResult.Unavailable, "refused show reports unavailable")
            h.check(r.coord.isRewardedReady(RewardedPlacement.SKIN_TRIAL), "and does not leave the coordinator busy")
            // the Activity vanishes while an ad is up: declined, once
            r.provider.refuse = false
            r.provider.scripts.add("HOLD")
            var fourth: RewardResult? = null
            var calls = 0
            r.coord.requestSkinTrial(emptySet(), emptyList(), "trail.ion") { a, _ -> fourth = a; calls++ }
            r.coord.onActivityGone()
            r.provider.held!!.onClosed(); r.provider.held!!.onEarned()
            h.check(fourth is RewardResult.Declined && calls == 1, "abandoned: declined once ($fourth, $calls)")
        }

        h.test("billing: purchased products grant entitlements, cosmetics and an acknowledgement; pending ones grant nothing") {
            val none = Entitlements()
            val q = PlayQuery(true, listOf(
                PlayPurchase(Products.REMOVE_ADS, "tok1", "GPA.1", PurchaseState.PURCHASED, false),
                PlayPurchase(Products.FOUNDERS_PACK, "tok2", "GPA.2", PurchaseState.PENDING, false),
                PlayPurchase("something_else", "tok3", "GPA.3", PurchaseState.PURCHASED, false),
            ))
            val r = EntitlementLedger.reconcile(none, null, q, 5000)
            h.check(r.entitlements.removeAds && !r.entitlements.foundersPack, "only the paid product")
            h.eq(r.acknowledge, listOf("tok1"), "acknowledge the purchased one only, not pending or unknown")
            h.eq(r.pendingProducts, listOf(Products.FOUNDERS_PACK), "pending reported")
            h.check(r.grants.isEmpty(), "no cosmetics while the pack is pending")
            h.eq(r.entitlements.verifiedAtUtc, 5000L, "verified now")
            val paid = PlayQuery(true, listOf(PlayPurchase(Products.FOUNDERS_PACK, "tok2", "GPA.2", PurchaseState.PURCHASED, true)))
            val r2 = EntitlementLedger.reconcile(none, null, paid, 6000)
            h.check(r2.entitlements.foundersPack && r2.acknowledge.isEmpty(), "already acknowledged: nothing to do")
            h.eq(r2.grants.single().eventId, "iap:founders:GPA.2", "stable event id")
            h.eq(r2.grants.single().cosmeticIds, Products.FOUNDERS_COSMETICS, "cosmetics only")
            val again = EntitlementLedger.reconcile(r2.entitlements, null, paid, 7000)
            h.eq(again.grants.single().eventId, r2.grants.single().eventId, "restores grant under the same key")
            h.check(Products.FOUNDERS_COSMETICS.all { '.' in it && !it.startsWith("shards") }, "no currency in the pack")
        }

        h.test("billing: missing information never revokes; the server and Play combine; a refund revokes") {
            val owned = Entitlements(removeAds = true, foundersPack = true, verifiedAtUtc = 10)
            val failed = PlayQuery(false, emptyList())
            val a = EntitlementLedger.reconcile(owned, null, failed, 99)
            h.check(a.entitlements.removeAds && a.entitlements.foundersPack, "offline keeps local")
            h.eq(a.entitlements.verifiedAtUtc, 10L, "not marked verified")
            val b = EntitlementLedger.reconcile(Entitlements(), owned, failed, 99)
            h.check(b.entitlements.removeAds && b.entitlements.foundersPack, "server record used when Play is down")
            val c = EntitlementLedger.reconcile(owned, Entitlements(), PlayQuery(true, emptyList()), 99)
            h.check(!c.entitlements.removeAds && !c.entitlements.foundersPack, "server says no and Play shows nothing: revoked (refund)")
            h.eq(c.entitlements.verifiedAtUtc, 99L, "verified")
            val fresh = PlayQuery(true, listOf(PlayPurchase(Products.REMOVE_ADS, "t", "o", PurchaseState.PURCHASED, true)))
            val d = EntitlementLedger.reconcile(Entitlements(), Entitlements(), fresh, 99)
            h.check(d.entitlements.removeAds, "a purchase the server has not seen yet is honoured")
            val e = EntitlementLedger.reconcile(owned, Entitlements(removeAds = false, foundersPack = true), PlayQuery(true, emptyList()), 99)
            h.check(!e.entitlements.removeAds && e.entitlements.foundersPack, "per-product")
            h.check(e.grants.isNotEmpty(), "pack cosmetics follow the entitlement even if only the server knows it")
        }

        h.test("billing codes: response codes map to outcomes, states to purchase states, foreign products are dropped") {
            h.eq(BillingCodes.outcome(0), BillingOutcome.OK, "ok"); h.eq(BillingCodes.outcome(1), BillingOutcome.CANCELLED, "cancelled")
            h.eq(BillingCodes.outcome(7), BillingOutcome.ALREADY_OWNED, "already owned")
            for (c in listOf(2, 3, -1, 12, -2)) h.eq(BillingCodes.outcome(c), BillingOutcome.UNAVAILABLE, "unavailable $c")
            for (c in listOf(4, 5, 6, 8, 99, -77)) h.eq(BillingCodes.outcome(c), BillingOutcome.ERROR, "error $c")
            h.eq(BillingCodes.state(1), PurchaseState.PURCHASED, "purchased"); h.eq(BillingCodes.state(2), PurchaseState.PENDING, "pending")
            h.eq(BillingCodes.state(0), PurchaseState.UNSPECIFIED, "unspecified"); h.eq(BillingCodes.state(9), PurchaseState.UNSPECIFIED, "unknown state is not a purchase")
            val ps = BillingCodes.purchases(listOf(Products.REMOVE_ADS, "coins_999", Products.FOUNDERS_PACK), "tok", "GPA.1", 1, false)
            h.eq(ps.map { it.productId }, listOf(Products.REMOVE_ADS, Products.FOUNDERS_PACK), "only our products")
            h.check(ps.all { it.state == PurchaseState.PURCHASED && it.purchaseToken == "tok" && !it.acknowledged && it.orderId == "GPA.1" }, "fields carried over")
            h.eq(BillingCodes.purchases(listOf("x"), "t", null, 1, true).size, 0, "none of ours")
            // a pending purchase never grants and is never acknowledged
            val r = EntitlementLedger.reconcile(app.arcskip.policy.Entitlements(), null, PlayQuery(true, BillingCodes.purchases(listOf(Products.REMOVE_ADS), "t", null, 2, false)), 5)
            h.check(!r.entitlements.removeAds && r.acknowledge.isEmpty() && r.pendingProducts == listOf(Products.REMOVE_ADS), "pending: nothing granted, nothing acknowledged")
        }

        h.test("purchase coordinator: grant, then save, then acknowledge; pending is never granted or acknowledged; failures change nothing") {
            val log = ArrayList<String>()
            class Port(var q: PlayQuery) : BillingPort {
                var acked = ArrayList<String>()
                override fun queryOwned(onResult: (PlayQuery) -> Unit) { log.add("query"); onResult(q) }
                override fun acknowledge(tokens: List<String>, onDone: () -> Unit) { log.add("ack"); acked.addAll(tokens); onDone() }
            }
            class Store(var e: app.arcskip.policy.Entitlements = app.arcskip.policy.Entitlements()) : EntitlementStore {
                override fun load() = e
                override fun save(e: app.arcskip.policy.Entitlements) { log.add("save"); this.e = e }
            }
            val granted = LinkedHashMap<String, CosmeticGrant>()
            val sink = CosmeticSink { g -> log.add("grant"); granted[g.eventId] = g }
            fun buy(id: String, state: Int = 1, acked: Boolean = false) = PlayPurchase(id, "tok-$id", "GPA.$id", BillingCodes.state(state), acked)

            val port = Port(PlayQuery(true, listOf(buy(Products.FOUNDERS_PACK))))
            val store = Store()
            val c = PurchaseCoordinator(port, store, sink, { 777L })
            var changed = 0; c.onChanged = { changed++ }
            c.refresh()
            h.eq(log, listOf("query", "grant", "save", "ack"), "grant, save, then acknowledge")
            h.check(c.current.foundersPack && !c.current.removeAds && store.e.foundersPack && changed == 1, "entitlement kept and saved")
            h.eq(granted.keys.toList(), listOf("iap:founders:GPA.founders_pack"), "one cosmetic event"); h.eq(port.acked, listOf("tok-founders_pack"), "acknowledged")
            // already acknowledged on the next launch: grants again (idempotent by event id), no second ack, no change event
            log.clear(); port.q = PlayQuery(true, listOf(buy(Products.FOUNDERS_PACK, acked = true))); port.acked.clear()
            c.refresh()
            h.eq(log, listOf("query", "grant", "save"), "nothing to acknowledge"); h.eq(granted.size, 1, "same event id, still one grant"); h.eq(changed, 1, "no change event")
            // pending purchase: no entitlement, no grant, no acknowledge
            val c2 = PurchaseCoordinator(Port(PlayQuery(true, listOf(buy(Products.REMOVE_ADS, state = 2)))), Store(), sink, { 5L })
            log.clear(); c2.refresh()
            h.check(!c2.current.removeAds && c2.pendingProducts == listOf(Products.REMOVE_ADS) && "ack" !in log, "pending waits")
            // Play unreachable: what the device had is kept
            val c3 = PurchaseCoordinator(Port(PlayQuery(false, emptyList())), Store(app.arcskip.policy.Entitlements(removeAds = true, verifiedAtUtc = 3)), sink, { 9L })
            c3.refresh(); h.check(c3.current.removeAds && c3.current.verifiedAtUtc == 3L, "offline keeps the purchase")
            // refund: Play answers and no longer lists it
            val c4 = PurchaseCoordinator(Port(PlayQuery(true, emptyList())), Store(app.arcskip.policy.Entitlements(removeAds = true, verifiedAtUtc = 3)), sink, { 9L })
            var seen: app.arcskip.policy.Entitlements? = null; c4.onChanged = { seen = it }
            c4.refresh(); h.check(!c4.current.removeAds && seen != null && !seen!!.removeAds, "a refund revokes remove-ads")
            // a server that says the player owns it keeps it even when Play shows nothing yet (restore on a new device before Play syncs)
            val c5 = PurchaseCoordinator(Port(PlayQuery(true, emptyList())), Store(), sink, { 11L }); c5.serverView = app.arcskip.policy.Entitlements(foundersPack = true, verifiedAtUtc = 10)
            c5.refresh(); h.check(c5.current.foundersPack, "server record honoured")
        }

        h.test("null ad provider never offers or shows anything") {
            h.check(!NullAdProvider.isInterstitialReady() && RewardedPlacement.values().none { NullAdProvider.isRewardedReady(it) }, "nothing ready")
            h.check(!NullAdProvider.showInterstitial(object : InterstitialEvents { override fun onDisplayed() {}; override fun onClosed() {}; override fun onFailed(reason: String) {} }), "interstitial refused")
            h.check(!NullAdProvider.showRewarded(RewardedPlacement.REVIVE, "x", object : RewardedEvents { override fun onEarned() {}; override fun onClosed() {}; override fun onFailed(reason: String) {} }), "rewarded refused")
            // the coordinator copes: no revive offer without a ready ad
            val clock = Clock { 0L }
            val gate = object : AdGateStore { var s = app.arcskip.policy.AdGateState(); override fun load() = s; override fun save(s: app.arcskip.policy.AdGateState) { this.s = s } }
            val coord = AdCoordinator(app.arcskip.policy.PolicyConfig(), NullAdProvider, gate, { app.arcskip.policy.Entitlements() }, clock)
            coord.onRunStarted()
            h.check(!coord.onRunDied(app.arcskip.policy.RunKind.FREE, app.arcskip.policy.RunEnd.COLL, 50, 60).show, "no ad, no offer")
        }

        h.test("analytics run only where consent is not needed or was given") {
            h.check(AnalyticsConsent.allowed(notRequired = true, obtained = false, purposeConsents = null), "no consent needed here")
            h.check(AnalyticsConsent.allowed(false, true, "11111111111"), "consented to everything")
            h.check(AnalyticsConsent.allowed(false, true, "1000000101"), "the three purposes are enough")
            for (s in listOf(null, "", "1", "00000000000", "0111111111", "1111111011", "1111111110")) h.check(!AnalyticsConsent.allowed(false, true, s), "refused or incomplete: $s")
            h.check(!AnalyticsConsent.allowed(false, false, "11111111111"), "a new answer is due")
        }

        h.test("persistence codecs round-trip and fall back to safe defaults on garbage") {
            val g = app.arcskip.policy.AdGateState(7, 2, 123_456L, 1_800_000_000L, 1)
            h.eq(AdGateCodec.decode(AdGateCodec.encode(g)), g, "gate with an interstitial time")
            val g2 = app.arcskip.policy.AdGateState(0, 0, 0L, null, 0)
            h.eq(AdGateCodec.decode(AdGateCodec.encode(g2)), g2, "fresh gate")
            for (bad in listOf(null, "", "x", "2;1;1;1;;0", "1;1;1;1;;5", "1;-1;0;0;;0", "1;a;0;0;;0", "1;1;1;1")) h.eq(AdGateCodec.decode(bad), app.arcskip.policy.AdGateState(), "gate from ${bad ?: "null"}")
            val e = app.arcskip.policy.Entitlements(true, false, 99)
            h.eq(EntitlementCodec.decode(EntitlementCodec.encode(e)), e, "entitlements")
            for (bad in listOf(null, "", "1;1;1", "9;1;1;1", "1;1;1;zz")) h.eq(EntitlementCodec.decode(bad), app.arcskip.policy.Entitlements(), "entitlements from ${bad ?: "null"}")
        }
    }

    fun run(): Int = h.run()
}
