package app.arcskip.policy

import app.arcskip.testkit.Harness

fun main(): Unit = kotlin.system.exitProcess(PolicyTests.run())

object PolicyTests {
    private val h = Harness("policy tests")
    private val cfg = PolicyConfig()
    private val noEnt = Entitlements()
    private val adsOff = Entitlements(removeAds = true)

    init {
        h.test("flight log: a Pro player's counters only grow, are clamped, and survive the text") {
            var f = FlightLog()
            h.eq(f.sweetPct, 0, "empty log, no division by zero")
            h.check(f.topCause() == null, "no cause yet")
            f = f.add(sector = 4, catches = 12, streak = 3, releases = 14, sweet = 7, cause = DeathCause.RING)
            f = f.add(sector = 12, catches = 30, streak = 8, releases = 33, sweet = 20, cause = DeathCause.BELT)
            f = f.add(sector = 9, catches = 5, streak = 1, releases = 6, sweet = 99, cause = DeathCause.BELT)
            h.eq(f.runs, 3, "three runs")
            h.eq(f.catches, 47L, "planets locked add up")
            h.eq(f.sweet, 7L + 20L + 6L, "sweet throws cannot exceed throws in one run")
            h.eq(f.sweetPct, (33 * 100 / 53), "share of sweet throws")
            h.eq(f.bestStreak, 8, "best combo")
            h.eq(f.bestSector, 12, "deepest sector")
            h.check(f.topCause() == DeathCause.BELT, "belts ended the most runs")
            val back = FlightLogCodec.decode(FlightLogCodec.encode(f))
            h.eq(FlightLogCodec.encode(back), FlightLogCodec.encode(f), "the text round-trips")
            h.eq(FlightLogCodec.decode("garbage").runs, 0, "garbage is an empty log")
            h.eq(FlightLogCodec.decode(null).runs, 0, "null is an empty log")
            h.eq(FlightLogCodec.decode("1;x;1;1;1;1;1;RING:1").runs, 0, "a damaged number is an empty log")
            h.eq(FlightLog().add(99, -5, -2, -9, -3, DeathCause.CAP).bestSector, 50, "sector is clamped")
        }

        h.test("config: sanitized can only make the game gentler, never more aggressive") {
            val hostile = PolicyConfig(
                reviveMinScore = -5, reviveNearBestPct = 90, interstitialMinRuns = 0, interstitialMinPlayMs = 1,
                maxAdAttemptsPerDay = 500, skinTrialRuns = 99, shardBoostFactor = 50,
            ).sanitized()
            h.eq(hostile.reviveMinScore, 15, "revive floor")
            h.eq(PolicyConfig(maxRevives = 99).sanitized().maxRevives, 3, "continue ceiling")
            h.eq(PolicyConfig(maxRevives = -2).sanitized().maxRevives, 1, "continue floor")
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

        h.test("revive: at most three per run, never a duel, never after the run cap") {
            h.check(ReviveOfferPolicy.decide(cfg, RunKind.FREE, RunEnd.AST, 99, 99, 2).offer, "a third continue is still offered")
            h.eq(ReviveOfferPolicy.decide(cfg, RunKind.FREE, RunEnd.AST, 99, 99, 3).reason, ReviveReason.ALREADY_REVIVED, "fourth revive")
            h.eq(ReviveOfferPolicy.decide(cfg, RunKind.DUEL, RunEnd.AST, 99, 99, 0).reason, ReviveReason.DUEL, "duel")
            h.eq(ReviveOfferPolicy.decide(cfg, RunKind.FREE, RunEnd.CAP, 999, 99, 0).reason, ReviveReason.RUN_CAP, "cap")
            h.eq(ReviveOfferPolicy.decide(cfg, RunKind.DAILY, RunEnd.DRIFT, 20, 0, 0).reason, ReviveReason.DAILY, "a Daily Seed run has no continue: it is the same run for everyone")
            val o0 = ReviveOfferPolicy.offer(cfg, RunKind.FREE, RunEnd.COLL, 99, 99, 0)
            h.check(o0.canContinue && o0.allowAd && o0.rubyCost == 5, "continue 1/3: video or Pro or 5 Rubies")
            val o1 = ReviveOfferPolicy.offer(cfg, RunKind.FREE, RunEnd.COLL, 99, 99, 1)
            h.check(o1.canContinue && !o1.allowAd && o1.rubyCost == 15, "continue 2/3: 15 Rubies only")
            val o2 = ReviveOfferPolicy.offer(cfg, RunKind.FREE, RunEnd.COLL, 99, 99, 2)
            h.check(o2.canContinue && !o2.allowAd && o2.rubyCost == 35, "continue 3/3: 35 Rubies only")
            h.check(!ReviveOfferPolicy.offer(cfg, RunKind.FREE, RunEnd.COLL, 99, 99, 3).canContinue, "no fourth continue")
            h.check(!ReviveOfferPolicy.offer(cfg, RunKind.DUEL, RunEnd.COLL, 99, 99, 0).canContinue && !ReviveOfferPolicy.offer(cfg, RunKind.DAILY, RunEnd.COLL, 99, 99, 0).canContinue, "duel and Daily: zero continues")
            h.eq(RUBY_TAP_GUARD_MS, 600L, "the Ruby continue button waits 0.6 s")
        }

        h.test("loadouts: six, each with an orb, a trail and a glow, mixable one by one") {
            h.eq(Catalog.loadoutIds.size, 6, "six loadouts")
            for (id in Catalog.loadoutIds) h.eq(Catalog.loadout(id).map { it.kind }.sorted(), listOf(CosmeticKind.ORB, CosmeticKind.TRAIL, CosmeticKind.GLOW).sorted(), "$id has orb, trail and glow")
            h.eq(Catalog.defaultOf(CosmeticKind.GLOW).id, "glow.default", "a free default glow")
            h.eq(Catalog.all.map { it.id }.toSet().size, Catalog.all.size, "ids are unique")
            h.eq(Catalog.get("glowing_firewall")!!.rubies, 25, "Glowing Firewall is 25 Rubies")
            h.eq(Catalog.get("quantum_prism")!!.rubies, 20, "Quantum Prism is 20 Rubies")
            // tiers
            val tier = Catalog.loadoutIds.associateWith { Catalog.loadout(it).first() }
            h.check(tier["neutron_star"]!!.pro && tier["valkyrie_ship"]!!.pro, "Neutron Star and Valkyrie are Pro")
            h.check(tier["sovereign_crown"]!!.founder && tier["solar_eclipse"]!!.founder, "Sovereign Crown and Solar Eclipse are Legacy")
            // entitlements
            h.check(!Economy.usable(Profile(), "neutron_star"), "Pro items are locked without Pro")
            h.check(Economy.usable(Economy.withPro(Profile(), true), "pulsar_beam"), "Pro unlocks them")
            h.check(!Economy.usable(Economy.withPro(Profile(), true), "sovereign_aura"), "Pro does not unlock Legacy items")
            h.check(Economy.usable(Economy.withFounders(Profile(), true), "sovereign_aura") && !Economy.usable(Economy.withFounders(Profile(), true), "magnetar_corona"), "Legacy unlocks only Legacy items")
            // Ruby items: buy once, atomic
            val poor = Profile(rubies = 24)
            h.check(!Economy.canBuyWithRubies(poor, "glowing_firewall"), "24 Rubies cannot buy a 25 Ruby item")
            h.eq(Economy.buyWithRubies(poor, "glowing_firewall").rubies, 24L, "and nothing is spent")
            val rich = Economy.buyWithRubies(Profile(rubies = 30), "glowing_firewall")
            h.check(rich.rubies == 5L && "glowing_firewall" in rich.owned, "bought: 25 spent, owned")
            h.eq(Economy.buyWithRubies(rich, "glowing_firewall").rubies, 5L, "never charged twice")
            // mix and match, and EQUIP FULL SET
            var p = Economy.withPro(Economy.withFounders(Profile(), true), true)
            p = Economy.equip(Economy.equip(Economy.equip(p, "neutron_star"), "gilded_flame"), "eclipse_corona")
            h.check(p.equipped[CosmeticKind.ORB] == "neutron_star" && p.equipped[CosmeticKind.TRAIL] == "gilded_flame" && p.equipped[CosmeticKind.GLOW] == "eclipse_corona", "three different loadouts, one per slot")
            val q = Economy.equipLoadout(p, "valkyrie_ship")
            h.check(q.equipped[CosmeticKind.ORB] == "valkyrie_ship" && q.equipped[CosmeticKind.TRAIL] == "twin_afterburner" && q.equipped[CosmeticKind.GLOW] == "vector_thruster_halo", "EQUIP FULL SET wears all three")
            // picking a loadout orb brings its trail and glow, and its sky; a palette the player chose wins over the orb's sky
            val auto = Economy.equipWithSet(Economy.withPro(Profile(), true), "valkyrie_ship")
            h.check(auto.equipped[CosmeticKind.TRAIL] == "twin_afterburner" && auto.equipped[CosmeticKind.GLOW] == "vector_thruster_halo", "an orb brings its own trail and glow")
            h.eq(Economy.skyTint(auto), Catalog.get("valkyrie_ship")!!.argb, "and its sky")
            h.eq(Economy.skyTint(Profile()), 0, "a plain orb keeps the normal sky")
            h.check(Economy.equipWithSet(Profile(), "valkyrie_ship").equipped.isEmpty(), "a locked orb equips nothing")
            h.eq(Economy.equipWithSet(Economy.withPro(Profile(), true), "pulsar_beam").equipped[CosmeticKind.ORB], null, "a trail alone does not bring an orb")
            // every older orb brings its kit too; what is not usable falls back to the default, tinted in the orb's colour
            val rich2 = Profile(shards = 1000, owned = setOf("orb.fireball", "trail.sun", "pal.gold", "orb.nova", "orb.ruby", "orb.diamond"))
            val fb = Economy.equipWithSet(rich2, "orb.fireball")
            h.check(fb.equipped[CosmeticKind.TRAIL] == "trail.sun" && fb.equipped[CosmeticKind.PALETTE] == "pal.gold", "Fireball brings Sunburst and Golden Hour")
            h.eq(Economy.skyTint(fb), Catalog.get("pal.gold")!!.argb, "Fireball's sky is the palette")
            val nv = Economy.equipWithSet(rich2, "orb.nova")
            h.check(nv.equipped[CosmeticKind.TRAIL] == "trail.default" && nv.equipped[CosmeticKind.PALETTE] == "pal.default", "unowned kit pieces fall back to the defaults")
            h.eq(Economy.trailTint(nv), Catalog.get("orb.nova")!!.argb, "the default trail takes the orb colour")
            h.eq(Economy.glowTint(nv), Catalog.get("orb.nova")!!.argb, "and so does the glow")
            h.eq(Economy.skyTint(nv), Catalog.get("orb.nova")!!.argb, "and the sky")
            val silver = Economy.equipWithSet(fb, "orb.default")
            h.check(silver.equipped[CosmeticKind.TRAIL] == "trail.default" && silver.equipped[CosmeticKind.PALETTE] == "pal.default", "going silver to Silver clears the old kit")
            h.eq(Economy.trailTint(silver), 0, "Silver keeps the normal look")
            h.eq(Economy.skyTint(silver), 0, "and the normal sky")
            val dia = Economy.equipWithSet(rich2, "orb.diamond")
            h.eq(Economy.trailTint(dia), Catalog.get("orb.diamond")!!.argb, "Diamond's trail is in its colour")
            val locked = Economy.equipLoadout(Profile(), "valkyrie_ship")
            h.check(locked.equipped.isEmpty(), "a locked loadout equips nothing")
            // persistence of the three slots and the Pro flag
            val back = ProfileCodec.decode(ProfileCodec.encode(q))
            h.check(back.equipped == q.equipped && back.pro, "orb, trail, glow and pro survive the codec")
            h.eq(Economy.active(back, CosmeticKind.GLOW).id, "vector_thruster_halo", "the glow is read back")
            // a save from an unknown future kind must not wipe the profile
            h.eq(ProfileCodec.decode("v=1\nshards=9\neq=NEWKIND:x,ORB:orb.default\n").shards, 9L, "unknown kinds are skipped")
            // Pro items cannot be bought with shards
            h.check(!Economy.canBuy(Profile(shards = 99999), "neutron_star"), "Pro items are not for sale in shards")
        }

        h.test("loadouts: a 3-run free trial counts down and expires per item") {
            var p = Economy.startTrial(Profile(), "glowing_firewall")
            h.check(Economy.usable(p, "glowing_firewall"), "trial grants use")
            p = Economy.equip(p, "glowing_firewall")
            h.eq(p.equipped[CosmeticKind.ORB], "glowing_firewall", "worn on trial")
            p = Economy.onRunCompleted(p, "2026-12-10", RunKind.FREE, 10, 1, "r1").profile
            p = Economy.onRunCompleted(p, "2026-12-10", RunKind.FREE, 10, 1, "r2").profile
            h.check(Economy.usable(p, "glowing_firewall"), "still usable after 2 runs")
            val last = Economy.onRunCompleted(p, "2026-12-10", RunKind.FREE, 10, 1, "r3")
            h.check(!Economy.usable(last.profile, "glowing_firewall") && "glowing_firewall" in last.expiredTrials, "expired after the third run")
            h.check(last.profile.equipped[CosmeticKind.ORB] == null, "and unequipped")
            h.eq(Economy.startTrial(Economy.buyWithRubies(Profile(rubies = 25), "glowing_firewall"), "glowing_firewall").trials.size, 0, "no trial for an owned item")
        }

        h.test("revive: exhaustive grid agrees with an independently written oracle") {
            var n = 0
            for (kind in RunKind.values()) for (end in RunEnd.values()) for (rev in 0..4) for (score in 0..60) for (pb in 0..80 step 3) {
                val expect = kind == RunKind.FREE && rev < 3 && end != RunEnd.CAP && (score >= 15 || (pb > 0 && score * 5 >= pb * 4))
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

        h.test("economy: missions are the same for everyone on a day and differ between days") {
            val a = Missions.forDay("20261203")
            h.eq(a.size, 3, "three missions")
            h.eq(a.map { it.kind }.toSet().size, 3, "three different kinds")
            h.eq(a.map { it.title }, Missions.forDay("20261203").map { it.title }, "pure function of the day")
            var differ = false
            for (d in 4..20) if (Missions.forDay("202612" + d.toString().padStart(2, '0')).map { it.title } != a.map { it.title }) differ = true
            h.check(differ, "other days give other missions")
            h.check(a.all { it.target > 0 && it.reward in 20..80 }, "targets and rewards in range")
        }

        h.test("economy: a run moves mission progress, pays run shards once, and a mission is claimed once") {
            val day = "20261203"
            val defs = Missions.forDay(day)
            var p = Profile()
            val o = Economy.onRunCompleted(p, day, RunKind.FREE, 25, 4, "r1")
            p = o.profile
            h.eq(o.shardsEarned, 2, "25 points is 2 shards")
            h.eq(p.shards, 2L, "balance")
            val again = Economy.onRunCompleted(p, day, RunKind.FREE, 25, 4, "r1")
            h.eq(again.profile.shards, 2L, "the same run id pays once")
            val d = defs.first { it.kind == MissionKind.SCORE_ONE_RUN || it.kind == MissionKind.STREAK }
            h.check(Economy.missionDone(p, day, d), "a 25 point, 4 streak run completes the first easy mission")
            val c1 = Economy.claim(p, day, d, boost = false)
            h.eq(c1.shards, p.shards + d.reward, "reward paid")
            h.eq(Economy.claim(c1, day, d, boost = true).shards, c1.shards, "no second claim, no late boost")
            val boosted = Economy.claim(p, day, d, boost = true)
            h.eq(boosted.shards, p.shards + d.reward * 2L, "a boosted claim pays double")
            h.check(!Economy.claimInfo(c1, day, d).let { ShardBoostPolicy.canOffer(cfg, it) }, "no boost offer once claimed")
            h.eq(Economy.onRunCompleted(p, day, RunKind.DUEL, 99, 9, "duel").profile.shards, p.shards, "duels earn nothing")
            val next = Economy.onRunCompleted(p, "20261204", RunKind.FREE, 0, 0, "r2").profile
            h.eq(next.missions!!.dayId, "20261204", "a new day starts fresh")
            h.eq(next.missions!!.claimed, listOf(false, false, false), "nothing claimed on the new day")
        }

        h.test("economy: buying, equipping, founders and trials") {
            var p = Profile(shards = 160)
            h.check(!Economy.canBuy(p, "orb.nova"), "200 shards needed")
            h.check(!Economy.canBuy(p, "orb.founder"), "a founder item is never bought with shards")
            h.check(Economy.canBuy(p, "orb.ember"), "150 shards is enough for Ember")
            p = Economy.buy(p, "orb.ember")
            h.eq(p.shards, 10L, "paid")
            h.check(Economy.buy(p, "orb.ember").shards == 10L, "cannot be bought twice")
            p = Economy.equip(p, "orb.ember")
            h.eq(Economy.active(p, CosmeticKind.ORB).id, "orb.ember", "equipped")
            h.eq(Economy.active(p, CosmeticKind.TRAIL).id, "trail.default", "defaults fill the other kinds")
            h.eq(Economy.equip(p, "orb.nova").equipped[CosmeticKind.ORB], "orb.ember", "cannot equip what you do not have")
            val f = Economy.equip(Economy.withFounders(p, true), "trail.founder")
            h.eq(Economy.active(f, CosmeticKind.TRAIL).id, "trail.founder", "founders items work once the pack is owned")
            val t = Economy.equip(Economy.startTrial(p, "pal.aurora"), "pal.aurora")
            h.eq(Economy.active(t, CosmeticKind.PALETTE).id, "pal.aurora", "a trial can be worn")
            var q = t
            repeat(3) { i -> q = Economy.onRunCompleted(q, "20261203", RunKind.FREE, 0, 0, "t$i").profile }
            h.eq(Economy.active(q, CosmeticKind.PALETTE).id, "pal.default", "the trial ran out and the palette went back")
            h.check(q.equipped[CosmeticKind.PALETTE] == null, "and was unequipped")
            h.check(Economy.startTrial(Economy.buy(Profile(shards = 500), "pal.aurora").let { Economy.buy(it, "pal.aurora") }, "pal.aurora").trials.isEmpty(), "an owned item is never trialled")
        }

        h.test("rubies: exchange, daily cap, premium items, ruby continue, free grants and the text round trip") {
            var p = Profile(shards = 450)
            h.check(Economy.canExchange(p, "20261206"), "450 shards can be exchanged")
            p = Economy.exchange(p, "20261206")
            h.eq(p.rubies, 1L, "100 shards make one ruby")
            h.eq(p.shards, 350L, "and cost 100 shards")
            p = Economy.exchange(p, "20261206")
            h.eq(p.rubies, 2L, "the second of the day")
            h.check(!Economy.canExchange(p, "20261206"), "two a day is the cap")
            h.eq(Economy.exchange(p, "20261206").rubies, 2L, "a third exchange does nothing")
            h.check(Economy.canExchange(p, "20261207"), "a new day lifts the cap")
            h.check(!Economy.canExchange(Profile(shards = 99), "20261206"), "99 shards are not enough")
            h.eq(Economy.exchangeLeft(p, "20261207"), 2, "two left on the next day")
            h.check(!Economy.canBuy(Profile(shards = 9999), "orb.ruby"), "a premium item is never bought with shards")
            h.check(!Economy.ownedOrFree(Profile(), Catalog.get("orb.ruby")!!), "a premium item is not free")
            h.check(Catalog.all.filter { it.kind == CosmeticKind.ORB && it.premium }.all { it.style in 1..13 }, "every premium orb has its own drawn design")
            for (k in CosmeticKind.values()) h.eq(Catalog.all.filter { it.kind == k && it.style != 0 }.map { it.style }.toSet().size, Catalog.all.count { it.kind == k && it.style != 0 }, "no two $k designs share a style")
            h.eq(Catalog.defaultOf(CosmeticKind.ORB).id, "orb.default", "defaults stay the free items")
            var r = Profile(rubies = 100)
            h.check(Economy.canBuyWithRubies(r, "orb.ruby"), "80 rubies buy Ruby Core")
            r = Economy.buyWithRubies(r, "orb.ruby")
            h.eq(r.rubies, 20L, "paid in rubies")
            h.check(!Economy.canBuyWithRubies(r, "orb.ruby"), "not twice")
            h.check(!Economy.canBuyWithRubies(Profile(rubies = 1000), "orb.ember"), "a shard item is not a ruby item")
            h.eq(Economy.equip(r, "orb.ruby").equipped[CosmeticKind.ORB], "orb.ruby", "an owned premium item can be worn")
            h.eq(Economy.payContinueRubies(Profile(rubies = 5), 0).rubies, 0L, "the first continue of a run costs 5 rubies")
            h.eq(Economy.payContinueRubies(Profile(rubies = 4), 0).rubies, 4L, "and cannot be paid with 4")
            h.eq((0..4).map { Economy.continueCost(it) }, listOf(5, 15, 35, 35, 35), "each continue in a run costs more: 5, 15, 35")
            h.eq(Economy.continueCost(-4), 5, "a negative count is the first continue")
            h.eq(Economy.continueCost(200), Economy.CONTINUE_RUBIES_CAP, "the cap holds at the revive limit")
            h.check((1..200).all { Economy.continueCost(it) >= Economy.continueCost(it - 1) }, "the price never falls inside a run")
            h.eq(Economy.payContinueRubies(Profile(rubies = 40), 2).rubies, 5L, "the third continue costs 35")
            h.check(!Economy.canPayContinueRubies(Profile(rubies = 34), 2), "34 rubies cannot buy the third continue")
            h.eq(Economy.continuesFor(50), 2, "50 rubies pay for 5+15 = 20, then 35 is out of reach: two continues")
            h.eq(Economy.continuesFor(55), 3, "55 pays for all three (5+15+35)")
            h.eq(Economy.continuesFor(10_000), 3, "never more than three")
            h.eq(Economy.continuesFor(4), 0, "4 rubies pay for none")
            h.eq(Economy.runShardsFor(100, false), 10, "a free run of 100 earns 10 shards")
            h.eq(Economy.runShardsFor(100, true), 13, "Pro earns a quarter more, rounded to the nearest")
            h.eq(Economy.runShardsFor(0, true), 0, "nothing for nothing")
            h.check((0..3000 step 7).all { Economy.runShardsFor(it, true) >= Economy.runShardsFor(it, false) }, "Pro never earns less")
            h.eq(Economy.onRunCompleted(Profile(), "20261207", RunKind.FREE, 100, 2, "a", pro = true).shardsEarned, 13, "the bonus is paid by the run")
            h.eq(Economy.onRunCompleted(Profile(), "20261207", RunKind.FREE, 100, 2, "b").shardsEarned, 10, "and not paid to a free player")
            val g = Economy.grantRubies(Profile(), "coach", Economy.RUBIES_TUTORIAL)
            h.eq(g.rubies, 5L, "the guided first run pays 5")
            h.eq(Economy.grantRubies(g, "coach", Economy.RUBIES_TUTORIAL).rubies, 5L, "once only")
            val back = ProfileCodec.decode(ProfileCodec.encode(Economy.exchange(g.copy(shards = 500), "20261206")))
            h.eq(back.rubies, 6L, "rubies survive the text")
            h.eq(back.exchangedToday, 1, "so does today's exchange count")
            h.eq(back.exchangeDay, "20261206", "and its day")
            h.eq(ProfileCodec.decode("v=1\nrubies=-4\nxday=x:99").rubies, 0L, "a negative balance falls back to zero")
            h.eq(ProfileCodec.decode("v=1\nxday=x:99").exchangedToday, 2, "a damaged exchange count is clamped to the cap")
        }

        h.test("economy: the profile text survives a round trip and a damaged text never crashes") {
            var p = Profile(shards = 77, owned = setOf("orb.ember"), equipped = mapOf(CosmeticKind.ORB to "orb.ember"), trials = listOf(SkinTrial("pal.aurora", 2)),
                daily = DailyState("D20261203", 2, true, 1), founders = true)
            p = Economy.onRunCompleted(p, "20261203", RunKind.FREE, 31, 3, "z").profile
            p = Economy.noteBestIdx(Economy.noteBestIdx(p, null, 9), "D20261203", 14)
            val back = ProfileCodec.decode(ProfileCodec.encode(p))
            h.eq(ProfileCodec.encode(back), ProfileCodec.encode(p), "identical after a round trip")
            h.eq(back.bestFreeIdx, 9, "free best index")
            h.eq(back.bestDailyIdx["D20261203"], 14, "daily best index")
            h.eq(Economy.noteBestIdx(back, null, 3).bestFreeIdx, 9, "a lower index never replaces the best")
            h.eq(ProfileCodec.decode("garbage").shards, 0L, "garbage is a fresh profile")
            h.eq(ProfileCodec.decode("v=1\nshards=abc\nm=x|1,2|1|2\ndaily=a:b").shards, 0L, "a damaged field falls back")
            h.eq(ProfileCodec.decode(null).owned.size, 0, "null is a fresh profile")
        }

        h.test("profile: one damaged field costs only that field, and a reward that pays once stays paid after hundreds of runs") {
            val good = Economy.grantRubies(Economy.grant(Profile(), "x", 5000), "y", 650)
            val bad = ProfileCodec.decode(ProfileCodec.encode(good.copy(trials = listOf(SkinTrial("orb.nova", 2)))).replace("orb.nova:2", "orb.nova:x").replace("daily=", "daily=D1:zz:1:0"))
            h.eq(bad.rubies, 650L, "the Rubies survive")
            h.eq(bad.shards, 5000L, "and the shards")
            h.check(bad.trials.isEmpty(), "only the damaged entry is gone")
            var p = Economy.grantRubies(Profile(), "coach", 5)
            for (i in 1..700) p = Economy.onRunCompleted(p, "20261223", RunKind.FREE, 20, 0, "F$i:100:1").profile
            p = ProfileCodec.decode(ProfileCodec.encode(p))
            h.eq(Economy.grantRubies(p, "coach", 5).rubies, p.rubies, "the tutorial does not pay twice")
            h.check("run:F700:100:1" in p.ledger && "run:F1:100:1" !in p.ledger, "the newest runs are kept, the oldest dropped")
            h.check(p.ledger.size <= 310, "the list stays small")
            h.check(!ProfileCodec.readable(null) && !ProfileCodec.readable("shards=1") && ProfileCodec.readable(ProfileCodec.encode(p)), "readable tells a saved profile from a broken one")
        }

        h.test("flight log: a cause from a newer version is skipped, the rest is kept") {
            val log = FlightLogCodec.encode(FlightLog().add(1, 5, 2, 6, 3, DeathCause.ROCK).add(1, 5, 2, 6, 3, DeathCause.MINE))
            h.eq(FlightLogCodec.decode(log).lostTo(DeathCause.MINE), 1, "the new causes are saved")
            val d = FlightLogCodec.decode(log.replace("MINE", "KRAKEN"))
            h.eq(d.runs, 2, "the runs survive")
            h.eq(d.lostTo(DeathCause.ROCK), 1, "and the known causes")
        }

        h.test("catalog: every item has its own name, and shards have goals beyond the first days") {
            h.eq(Catalog.all.map { it.kind to it.name }.toSet().size, Catalog.all.size, "no two items of a kind share a name")
            h.check(Catalog.all.count { it.price >= 300 } >= 7, "long shard goals")
        }

        h.test("rubies: free grants for medals, finished worlds and Daily streak weeks") {
            val b = SectorBook(IntArray(50) { 10 * it * it + 5 * it })
            val none = IntArray(50)
            val g = IntArray(50).also { it[0] = SectorBook.GOLD }
            h.eq(RubyRewards.forMedals(b, none, g), listOf("gold:w0" to 5L), "the first gold in a world pays 5")
            h.eq(RubyRewards.forMedals(b, g, g.also { it[1] = SectorBook.GOLD }), emptyList<Pair<String, Long>>(), "a second gold in the same world pays nothing")
            val w1 = IntArray(50).also { for (k in 10..19) it[k] = SectorBook.SILVER }
            h.eq(RubyRewards.forMedals(b, none, w1), listOf("world:w1" to 10L), "silver on every sector of a world pays 10")
            val w1g = IntArray(50).also { for (k in 10..19) it[k] = SectorBook.GOLD }
            h.eq(RubyRewards.forMedals(b, none, w1g).map { it.first }, listOf("gold:w1", "world:w1"), "a golden world pays both once")
            h.check(RubyRewards.forDailyStreak(6, 20_810) == null && RubyRewards.forDailyStreak(8, 20_810) == null, "only whole weeks pay")
            h.eq(RubyRewards.forDailyStreak(7, 20_810), "streak:d7:20810" to 3L, "7 days pay 3")
            h.eq(RubyRewards.forDailyStreak(14, 20_817)!!.first, "streak:d14:20817", "and every further week is its own event")
            h.check(RubyRewards.forDailyStreak(7, 20_900)!!.first != "streak:d7:20810", "a new streak after a lost one is paid again")
            var p = Profile()
            for ((id, n) in RubyRewards.forMedals(b, none, w1g)) p = Economy.grantRubies(p, id, n)
            for ((id, n) in RubyRewards.forMedals(b, none, w1g)) p = Economy.grantRubies(p, id, n)
            h.eq(p.rubies, 15L, "the ledger makes a repeat pay nothing")
        }

        h.test("sector book: medals per run, gates for credit, world order, encoding") {
            // a stand-in for the sim's table: sector k starts at 10 * k * k + 5 * k (sector 1 at 0)
            val from = IntArray(50) { 10 * it * it + 5 * it }
            val b = SectorBook(from)
            h.eq(b.worlds, 5, "five worlds")
            h.eq(b.sectorOf(0), 0, "zero is sector 1")
            h.eq(b.sectorOf(from[12]), 12, "a start score is in its sector")
            h.eq(b.sectorOf(from[12] - 1), 11, "one below is the sector before")
            val clean = b.medalsFor(from[3] + 1, true)
            h.eq(clean[0], SectorBook.GOLD, "a cleared sector is gold")
            h.eq(clean[2], SectorBook.GOLD, "so is the one before the deepest")
            h.eq(clean[3], SectorBook.SILVER, "the deepest, not cleared, is silver")
            h.eq(clean[4], SectorBook.NONE, "deeper ones are empty")
            val assisted = b.medalsFor(from[3] + 1, false)
            h.check((0..3).all { assisted[it] == SectorBook.BRONZE }, "a run with a continue earns bronze only")
            h.eq(b.medalsFor(0, true).sum(), 0, "an empty run earns nothing")
            // world 2 stays closed until silver on sector 10
            var m = IntArray(50)
            m = b.apply(m, from[11], true, 0)
            h.eq(m[9], SectorBook.GOLD, "sector 10 cleared gold")
            h.check(b.isOpen(1, m, 0), "world 2 opens with silver on sector 10")
            h.eq(m[10], SectorBook.GOLD, "sector 11 cleared once it is open")
            // an assisted deep run does not open a world
            var n = b.apply(IntArray(50), from[14], false, 0)
            h.eq(n[9], SectorBook.BRONZE, "assisted: bronze on 10")
            h.check(!b.isOpen(1, n, 0), "bronze does not open world 2")
            h.eq(n[10], SectorBook.NONE, "and nothing is credited past a closed gate")
            // world 3 needs the Daily streak even with world 2 played clean
            val deep = b.apply(IntArray(50), from[22], true, 0)
            h.check(b.isOpen(1, deep, 0), "world 2 open")
            h.check(!b.isOpen(2, deep, 0), "world 3 closed without a streak")
            h.eq(deep[20], SectorBook.NONE, "no credit in world 3 yet")
            val withStreak = b.apply(IntArray(50), from[22], true, 3)
            h.check(withStreak[20] == SectorBook.GOLD && withStreak[22] == SectorBook.SILVER, "with a 3 day streak world 3 is credited")
            h.eq(b.gate(2, deep, 2).first, 2, "streak progress")
            h.eq(b.decode(b.encode(withStreak)).toList(), withStreak.toList(), "encoding round trips")
            h.eq(b.decode("garbage-9").size, 50, "damaged text still gives a full table")
            h.eq(b.best(withStreak), 23, "deepest medal sector, 1 based")
        }
    }

    private fun MissionClaim.copy0(done: Boolean = this.done, claimed: Boolean = this.claimed, boosted: Boolean = this.boosted) =
        MissionClaim(missionId, rewardShards, done, claimed, boosted)

    fun run(): Int = h.run()
}
