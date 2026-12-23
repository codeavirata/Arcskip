package app.arcskip.policy

/*
 * The player's side of the game that is not physics: Star Shards, the three daily missions, owned and equipped cosmetics, skin trials and the
 * Daily attempt counter, as one immutable [Profile] with a plain-text codec. Pure Kotlin: the app stores the text, tests exercise every rule.
 * Cosmetics are colours only and never reach the sim or the replay (zero pay-to-win by construction).
 */

/** [GLOW] is the soft halo drawn around the orb (renderer only). It comes last so older saved profiles keep their ORB/TRAIL/PALETTE order. */
enum class CosmeticKind { ORB, TRAIL, PALETTE, GLOW }

/**
 * [argb] is the tint the renderer uses: the orb body, the trail glow, or the background nebula. [founder] items come only with the Founder's Pack.
 * [rubies] > 0 marks a premium item bought with Rubies only (its [price] in Star Shards is then 0 and unused).
 */
class Cosmetic(
    val id: String, val kind: CosmeticKind, val name: String, val price: Int, val argb: Int, val founder: Boolean = false, val rubies: Int = 0, val style: Int = 0,
    /** Unlocked by ArcSkip Pro (`remove_forced_ads`), never sold for Rubies or shards. */
    val pro: Boolean = false,
    /** The matching orb, trail and glow of one loadout share this id (empty for older single items), so EQUIP FULL SET can wear all three. */
    val loadout: String = "",
) {
    val premium: Boolean get() = rubies > 0
}

/** Fixed Ruby prices of the two Ruby loadouts (each of its three pieces costs this much, so the full set is three times). No loot boxes. */
const val LOADOUT_FIREWALL_RUBIES = 25
const val LOADOUT_PRISM_RUBIES = 20

object Catalog {
    val all: List<Cosmetic> = listOf(
        Cosmetic("orb.default", CosmeticKind.ORB, "Silver", 0, 0xFFDDE6FF.toInt()),
        Cosmetic("orb.ember", CosmeticKind.ORB, "Ember", 150, 0xFFFF9A5A.toInt()),
        Cosmetic("orb.nova", CosmeticKind.ORB, "Nova", 200, 0xFFFF6ED2.toInt()),
        Cosmetic("orb.founder", CosmeticKind.ORB, "Founder Crown", 0, 0xFFFFD23C.toInt(), founder = true, style = 7),
        Cosmetic("trail.default", CosmeticKind.TRAIL, "Ice", 0, 0xFF6FE7FF.toInt()),
        Cosmetic("trail.comet", CosmeticKind.TRAIL, "Comet", 120, 0xFFFFE9A8.toInt()),
        Cosmetic("trail.violet", CosmeticKind.TRAIL, "Violet", 160, 0xFF9B7BFF.toInt()),
        Cosmetic("trail.founder", CosmeticKind.TRAIL, "Founder Flame", 0, 0xFFFF7A3C.toInt(), founder = true),
        Cosmetic("pal.default", CosmeticKind.PALETTE, "Deep Space", 0, 0xFF3A4BFF.toInt()),
        Cosmetic("pal.aurora", CosmeticKind.PALETTE, "Aurora", 250, 0xFF28E0A0.toInt()),
        Cosmetic("pal.nebula", CosmeticKind.PALETTE, "Rose Nebula", 250, 0xFFFF5FA8.toInt()),
        Cosmetic("pal.founder", CosmeticKind.PALETTE, "Founder Dusk", 0, 0xFFFFB347.toInt(), founder = true),
        // longer goals for Star Shards: a player who finishes every mission earns about 110 a day
        Cosmetic("orb.mint", CosmeticKind.ORB, "Mint", 350, 0xFF6BF2C4.toInt()),
        Cosmetic("orb.sunset", CosmeticKind.ORB, "Sunset", 600, 0xFFFF7D6B.toInt()),
        Cosmetic("trail.lime", CosmeticKind.TRAIL, "Lime Wake", 400, 0xFFB6F25A.toInt()),
        Cosmetic("trail.rose", CosmeticKind.TRAIL, "Rose Wake", 650, 0xFFFF8FC0.toInt()),
        Cosmetic("pal.lagoon", CosmeticKind.PALETTE, "Lagoon", 750, 0xFF1FB6C9.toInt()),
        // premium orbs: [style] is the design the renderer draws (1 fire, 2 diamond, 3 neutron star, 4 starship, 5 ruby, 6 prism)
        Cosmetic("orb.ruby", CosmeticKind.ORB, "Ruby Core", 0, 0xFFFF3B5C.toInt(), rubies = 80, style = 5),
        Cosmetic("orb.fireball", CosmeticKind.ORB, "Fireball", 0, 0xFFFF8A1E.toInt(), rubies = 110, style = 1),
        Cosmetic("orb.diamond", CosmeticKind.ORB, "Diamond", 0, 0xFFBFEFFF.toInt(), rubies = 140, style = 2),
        Cosmetic("orb.prism", CosmeticKind.ORB, "Prism", 0, 0xFFA8F0FF.toInt(), rubies = 160, style = 6),
        Cosmetic("orb.neutron", CosmeticKind.ORB, "Blue Neutron", 0, 0xFF9CCBFF.toInt(), rubies = 190, style = 3),
        Cosmetic("orb.starship", CosmeticKind.ORB, "Starship", 0, 0xFF7CC8FF.toInt(), rubies = 240, style = 4),
        Cosmetic("trail.sun", CosmeticKind.TRAIL, "Sunburst", 0, 0xFFFFC23C.toInt(), rubies = 120),
        Cosmetic("trail.void", CosmeticKind.TRAIL, "Void", 0, 0xFFB46BFF.toInt(), rubies = 160),
        Cosmetic("pal.crimson", CosmeticKind.PALETTE, "Crimson Sky", 0, 0xFFE0284A.toInt(), rubies = 200),
        Cosmetic("pal.gold", CosmeticKind.PALETTE, "Golden Hour", 0, 0xFFFFB400.toInt(), rubies = 250),
        // the free glow, then the six loadouts (orb, trail, glow each). [style] picks the renderer design: orbs 8..13, trails and glows 1..6 in loadout order.
        Cosmetic("glow.default", CosmeticKind.GLOW, "Soft Halo", 0, 0xFF6FE7FF.toInt()),
        Cosmetic("glow.mint", CosmeticKind.GLOW, "Mint Halo", 300, 0xFF6BF2C4.toInt()),
        Cosmetic("glow.violet", CosmeticKind.GLOW, "Violet Halo", 500, 0xFF9B7BFF.toInt()),
        Cosmetic("neutron_star", CosmeticKind.ORB, "Neutron Star", 0, 0xFF38BDF8.toInt(), pro = true, style = 8, loadout = "neutron_star"),
        Cosmetic("pulsar_beam", CosmeticKind.TRAIL, "Pulsar Beam", 0, 0xFF38BDF8.toInt(), pro = true, style = 1, loadout = "neutron_star"),
        Cosmetic("magnetar_corona", CosmeticKind.GLOW, "Magnetar Corona", 0, 0xFF38BDF8.toInt(), pro = true, style = 1, loadout = "neutron_star"),
        Cosmetic("glowing_firewall", CosmeticKind.ORB, "Glowing Firewall", 0, 0xFFF97316.toInt(), rubies = LOADOUT_FIREWALL_RUBIES, style = 9, loadout = "glowing_firewall"),
        Cosmetic("solar_firewall", CosmeticKind.TRAIL, "Solar Firewall", 0, 0xFFEF4444.toInt(), rubies = LOADOUT_FIREWALL_RUBIES, style = 2, loadout = "glowing_firewall"),
        Cosmetic("thermal_bloom", CosmeticKind.GLOW, "Thermal Bloom", 0, 0xFFF97316.toInt(), rubies = LOADOUT_FIREWALL_RUBIES, style = 2, loadout = "glowing_firewall"),
        Cosmetic("valkyrie_ship", CosmeticKind.ORB, "Valkyrie Interceptor", 0, 0xFF38BDF8.toInt(), pro = true, style = 10, loadout = "valkyrie_ship"),
        Cosmetic("twin_afterburner", CosmeticKind.TRAIL, "Twin Afterburner", 0, 0xFF38BDF8.toInt(), pro = true, style = 3, loadout = "valkyrie_ship"),
        Cosmetic("vector_thruster_halo", CosmeticKind.GLOW, "Vector Thruster Halo", 0, 0xFF38BDF8.toInt(), pro = true, style = 3, loadout = "valkyrie_ship"),
        Cosmetic("sovereign_crown", CosmeticKind.ORB, "Sovereign Crown", 0, 0xFFE5C17B.toInt(), founder = true, style = 11, loadout = "sovereign_crown"),
        Cosmetic("gilded_flame", CosmeticKind.TRAIL, "Gilded Flame", 0, 0xFFE5C17B.toInt(), founder = true, style = 4, loadout = "sovereign_crown"),
        Cosmetic("sovereign_aura", CosmeticKind.GLOW, "Sovereign Aura", 0, 0xFFE5C17B.toInt(), founder = true, style = 4, loadout = "sovereign_crown"),
        Cosmetic("solar_eclipse", CosmeticKind.ORB, "Solar Eclipse", 0, 0xFFE5C17B.toInt(), founder = true, style = 12, loadout = "solar_eclipse"),
        Cosmetic("accretion_warp", CosmeticKind.TRAIL, "Accretion Warp", 0, 0xFFE5C17B.toInt(), founder = true, style = 5, loadout = "solar_eclipse"),
        Cosmetic("eclipse_corona", CosmeticKind.GLOW, "Eclipse Corona", 0, 0xFFE5C17B.toInt(), founder = true, style = 5, loadout = "solar_eclipse"),
        Cosmetic("quantum_prism", CosmeticKind.ORB, "Quantum Prism", 0, 0xFF818CF8.toInt(), rubies = LOADOUT_PRISM_RUBIES, style = 13, loadout = "quantum_prism"),
        Cosmetic("double_helix", CosmeticKind.TRAIL, "Double Helix", 0, 0xFF818CF8.toInt(), rubies = LOADOUT_PRISM_RUBIES, style = 6, loadout = "quantum_prism"),
        Cosmetic("prism_refraction", CosmeticKind.GLOW, "Prism Refraction", 0, 0xFF818CF8.toInt(), rubies = LOADOUT_PRISM_RUBIES, style = 6, loadout = "quantum_prism"),
    )
    private val byId = all.associateBy { it.id }
    fun get(id: String): Cosmetic? = byId[id]
    fun defaultOf(kind: CosmeticKind): Cosmetic = all.first { it.kind == kind && it.price == 0 && !it.founder && !it.premium && !it.pro }
    /** The pieces of one loadout (orb, trail, glow), empty for an unknown id. */
    fun loadout(id: String): List<Cosmetic> = all.filter { it.loadout == id }
    val loadoutIds: List<String> = all.map { it.loadout }.filter { it.isNotEmpty() }.distinct()
    fun of(kind: CosmeticKind): List<Cosmetic> = all.filter { it.kind == kind }
}

enum class MissionKind(val wire: String) { SCORE_ONE_RUN("score"), STREAK("streak"), RUNS("runs"), TOTAL_SCORE("total") }

class MissionDef(val index: Int, val kind: MissionKind, val target: Int, val reward: Int, val title: String)

object Missions {
    /** Today's three missions, a pure function of the UTC day id ("yyyymmdd"), so every device shows the same ones. */
    fun forDay(dayId: String): List<MissionDef> {
        var h = -0x340d631b7bdddcdbL
        for (c in dayId) h = (h xor c.code.toLong()) * 0x100000001b3L
        val r = (h ushr 20).toInt() and 0x7fffffff
        val skip = r % 4
        val kinds = MissionKind.values().filter { it.ordinal != skip }
        return kinds.mapIndexed { i, k ->
            val pick = (r / (7 + i * 5)) % 3
            when (k) {
                MissionKind.SCORE_ONE_RUN -> intArrayOf(10, 15, 25)[pick].let { MissionDef(i, k, it, 30 + pick * 10, "Score $it in one run") }
                MissionKind.STREAK -> intArrayOf(2, 3, 4)[pick].let { MissionDef(i, k, it, 30 + pick * 10, "Skip $it planets in a row") }
                MissionKind.RUNS -> intArrayOf(3, 5, 8)[pick].let { MissionDef(i, k, it, 20 + pick * 5, "Play $it runs") }
                MissionKind.TOTAL_SCORE -> intArrayOf(40, 70, 120)[pick].let { MissionDef(i, k, it, 35 + pick * 10, "Score $it points in total") }
            }
        }
    }
}

/** One day's mission progress. [progress], [claimed] and [boosted] have one slot per mission. */
class MissionState(val dayId: String, val progress: List<Int>, val claimed: List<Boolean>, val boosted: List<Boolean>) {
    companion object {
        fun fresh(dayId: String) = MissionState(dayId, listOf(0, 0, 0), listOf(false, false, false), listOf(false, false, false))
    }
}

class Profile(
    val shards: Long = 0,
    val owned: Set<String> = emptySet(),
    val equipped: Map<CosmeticKind, String> = emptyMap(),
    val trials: List<SkinTrial> = emptyList(),
    val daily: DailyState? = null,
    val missions: MissionState? = null,
    /** Economy events already applied (idempotency keys). */
    val ledger: Set<String> = emptySet(),
    /** Best planet index reached in a free run, and in each Daily seed (the ghost marker). */
    val bestFreeIdx: Int = 0,
    val bestDailyIdx: Map<String, Int> = emptyMap(),
    val founders: Boolean = false,
    /** ArcSkip Pro (`remove_forced_ads`) is owned: unlocks the Pro cosmetics. Refreshed from the verified entitlement, never trusted from the save alone. */
    val pro: Boolean = false,
    /** The premium currency. Only ever grows by a grant, an exchange or a purchase, and only ever shrinks by spending (never converts back to shards). */
    val rubies: Long = 0,
    /** The UTC day id of the last Shards-to-Rubies exchange and how many Rubies that day already took ([Economy.EXCHANGE_DAILY_CAP]). */
    val exchangeDay: String = "",
    val exchangedToday: Int = 0,
) {
    fun copy(
        shards: Long = this.shards, owned: Set<String> = this.owned, equipped: Map<CosmeticKind, String> = this.equipped,
        trials: List<SkinTrial> = this.trials, daily: DailyState? = this.daily, missions: MissionState? = this.missions,
        ledger: Set<String> = this.ledger, bestFreeIdx: Int = this.bestFreeIdx, bestDailyIdx: Map<String, Int> = this.bestDailyIdx,
        founders: Boolean = this.founders, pro: Boolean = this.pro, rubies: Long = this.rubies, exchangeDay: String = this.exchangeDay, exchangedToday: Int = this.exchangedToday,
    ) = Profile(shards, owned, equipped, trials, daily, missions, ledger, bestFreeIdx, bestDailyIdx, founders, pro, rubies, exchangeDay, exchangedToday)
}

class RunOutcome(val profile: Profile, val shardsEarned: Int, val expiredTrials: List<String>, val newlyDone: List<Int>)

object Economy {
    /** Star Shards that pay for the LAST continue of a run instead of a video (the first ones are video only, so shards stay a reward and not a wall). */
    const val CONTINUE_SHARDS = 60

    fun canPayContinue(p: Profile): Boolean = p.shards >= CONTINUE_SHARDS

    fun payContinue(p: Profile): Profile = if (!canPayContinue(p)) p else p.copy(shards = p.shards - CONTINUE_SHARDS)

    /** Shards a finished run is worth by itself: one per 10 points. */
    fun runShards(score: Int): Int = if (score <= 0) 0 else score / 10

    /** Pro: this many percent more Star Shards from every finished run. Shards only buy cosmetics and cannot touch the physics, and missions and purchases are not boosted. */
    const val PRO_SHARD_BONUS_PCT = 25

    /** [runShards] with the Pro bonus, rounded to the nearest shard (so a Pro never earns less than a free player). */
    fun runShardsFor(score: Int, pro: Boolean): Int {
        val base = runShards(score)
        return if (pro) (base * (100 + PRO_SHARD_BONUS_PCT) + 50) / 100 else base
    }

    fun ownedOrFree(p: Profile, c: Cosmetic): Boolean = c.id in p.owned || (c.price == 0 && !c.founder && !c.premium && !c.pro) || (c.founder && p.founders) || (c.pro && p.pro)

    // ---- Rubies ----------------------------------------------------------------------------------------------------------------------

    /** Star Shards that make one Ruby. One way only: Rubies never turn back into shards. */
    const val SHARDS_PER_RUBY = 100
    /** Rubies one player can make from shards per UTC day, so the free route stays a trickle next to the paid packs. */
    const val EXCHANGE_DAILY_CAP = 2
    /** Rubies the first continue of a run costs when it is paid in Rubies instead of a video. */
    const val CONTINUE_RUBIES = 5
    /** No continue ever costs more than this (the third and last one), so the price stays inside what a wallet spend may carry. */
    const val CONTINUE_RUBIES_CAP = 35

    /**
     * Rubies the next continue costs when [revivesTaken] continues were already used in this run (video, Pro and Rubies all count):
     * 5, then 15, then 35. A free run has at most three continues, so 35 is also the ceiling for any count above that.
     */
    fun continueCost(revivesTaken: Int): Int = when (revivesTaken.coerceIn(0, 1000)) {
        0 -> CONTINUE_RUBIES
        1 -> 15
        else -> CONTINUE_RUBIES_CAP
    }

    /** How many continues [rubies] pay for in one fresh run (at most three), each one at its rising price. */
    fun continuesFor(rubies: Long): Int {
        var left = rubies
        var n = 0
        while (n < 3) {
            val c = continueCost(n)
            if (left < c) break
            left -= c
            n++
        }
        return n
    }

    /** Free Rubies: the guided first run, a first gold medal in a world, a finished world, a 7-day Daily streak. */
    const val RUBIES_TUTORIAL = 5L
    const val RUBIES_GOLD_IN_WORLD = 5L
    const val RUBIES_WORLD_DONE = 10L
    const val RUBIES_DAILY_STREAK = 3L

    /** Idempotent by [eventId] like [grant]. */
    fun grantRubies(p: Profile, eventId: String, rubies: Long): Profile =
        if (rubies <= 0 || eventId in p.ledger) p else p.copy(rubies = p.rubies + rubies, ledger = p.ledger + eventId)

    /** Rubies the exchange can still make today. */
    fun exchangeLeft(p: Profile, dayId: String): Int = EXCHANGE_DAILY_CAP - (if (p.exchangeDay == dayId) p.exchangedToday else 0)

    fun canExchange(p: Profile, dayId: String): Boolean = exchangeLeft(p, dayId) > 0 && p.shards >= SHARDS_PER_RUBY

    /** 100 Star Shards for 1 Ruby, at most [EXCHANGE_DAILY_CAP] a day. */
    fun exchange(p: Profile, dayId: String): Profile {
        if (!canExchange(p, dayId)) return p
        val used = if (p.exchangeDay == dayId) p.exchangedToday else 0
        return p.copy(shards = p.shards - SHARDS_PER_RUBY, rubies = p.rubies + 1, exchangeDay = dayId, exchangedToday = used + 1)
    }

    fun canBuyWithRubies(p: Profile, id: String): Boolean {
        val c = Catalog.get(id) ?: return false
        return c.premium && id !in p.owned && p.rubies >= c.rubies
    }

    fun buyWithRubies(p: Profile, id: String): Profile =
        if (!canBuyWithRubies(p, id)) p else p.copy(rubies = p.rubies - Catalog.get(id)!!.rubies, owned = p.owned + id)

    /** [revivesTaken] is the number of continues the run has already used. */
    fun canPayContinueRubies(p: Profile, revivesTaken: Int): Boolean = p.rubies >= continueCost(revivesTaken)

    fun payContinueRubies(p: Profile, revivesTaken: Int): Profile =
        if (!canPayContinueRubies(p, revivesTaken)) p else p.copy(rubies = p.rubies - continueCost(revivesTaken))

    /** Idempotent by [eventId]: the same grant applied twice adds nothing. */
    fun grant(p: Profile, eventId: String, shards: Long): Profile =
        if (shards <= 0 || eventId in p.ledger) p else p.copy(shards = p.shards + shards, ledger = p.ledger + eventId)

    /** Makes the Founder's Pack cosmetics usable and equippable once the purchase is known. */
    fun withFounders(p: Profile, on: Boolean): Profile = if (p.founders == on) p else p.copy(founders = on)

    /** Makes the Pro cosmetics usable once the Pro purchase is known (and takes them back if it is not). */
    fun withPro(p: Profile, on: Boolean): Profile = if (p.pro == on) p else p.copy(pro = on)

    fun canBuy(p: Profile, id: String): Boolean {
        val c = Catalog.get(id) ?: return false
        return !c.founder && !c.premium && !c.pro && !ownedOrFree(p, c) && p.shards >= c.price
    }

    fun buy(p: Profile, id: String): Profile = if (!canBuy(p, id)) p else p.copy(shards = p.shards - Catalog.get(id)!!.price, owned = p.owned + id)

    /** A cosmetic can be shown if it is owned, free, a Founder's item with the pack, or on an active trial. */
    fun usable(p: Profile, id: String): Boolean {
        val c = Catalog.get(id) ?: return false
        return ownedOrFree(p, c) || SkinTrialPolicy.usable(emptySet(), p.trials, id)
    }

    fun equip(p: Profile, id: String): Profile {
        val c = Catalog.get(id) ?: return p
        if (!usable(p, id)) return p
        return p.copy(equipped = p.equipped + (c.kind to id))
    }

    /** EQUIP FULL SET: wears every piece of [loadoutId] that is usable now (owned, entitled or on trial); the rest stay as they were. */
    fun equipLoadout(p: Profile, loadoutId: String): Profile {
        var q = p
        for (c in Catalog.loadout(loadoutId)) q = equip(q, c.id)
        return q
    }

    /** The trail, glow and sky each older orb is shown with; a piece the player cannot use yet falls back to the default, tinted in the orb's own colour. */
    private val ORB_KIT: Map<String, Triple<String, String, String>> = mapOf(
        "orb.default" to Triple("trail.default", "glow.default", "pal.default"),
        "orb.ember" to Triple("trail.comet", "glow.default", "pal.default"),
        "orb.nova" to Triple("trail.violet", "glow.default", "pal.nebula"),
        "orb.founder" to Triple("trail.founder", "glow.default", "pal.founder"),
        "orb.ruby" to Triple("trail.default", "glow.default", "pal.crimson"),
        "orb.fireball" to Triple("trail.sun", "glow.default", "pal.gold"),
        "orb.prism" to Triple("trail.void", "glow.default", "pal.default"),
    )

    private fun wear(p: Profile, id: String, kind: CosmeticKind): Profile {
        val use = if (usable(p, id)) id else Catalog.defaultOf(kind).id
        return equip(p, use)
    }

    /**
     * Picking ANY orb wears everything that goes with it: a loadout orb brings its trail and glow, an older orb its matching trail and sky (each only if usable now,
     * otherwise the default one, which then takes the orb's colour in [trailTint], [glowTint] and [skyTint]). A locked orb changes nothing. The player can still change
     * the trail, glow or palette afterwards.
     */
    fun equipWithSet(p: Profile, id: String): Profile {
        val c = Catalog.get(id) ?: return p
        var q = equip(p, id)
        if (q === p || c.kind != CosmeticKind.ORB) return q
        if (c.loadout.isNotEmpty()) {
            q = wear(q, Catalog.defaultOf(CosmeticKind.TRAIL).id, CosmeticKind.TRAIL)
            q = wear(q, Catalog.defaultOf(CosmeticKind.GLOW).id, CosmeticKind.GLOW)
            q = wear(q, Catalog.defaultOf(CosmeticKind.PALETTE).id, CosmeticKind.PALETTE)
            return equipLoadout(q, c.loadout)
        }
        val kit = ORB_KIT[id] ?: Triple("trail.default", "glow.default", "pal.default")
        q = wear(q, kit.first, CosmeticKind.TRAIL)
        q = wear(q, kit.second, CosmeticKind.GLOW)
        return wear(q, kit.third, CosmeticKind.PALETTE)
    }

    private fun isPlain(c: Cosmetic) = c.price == 0 && !c.founder && !c.premium && !c.pro && c.rubies == 0

    private fun orbColour(p: Profile): Int = active(p, CosmeticKind.ORB).let { if (isPlain(it)) 0 else it.argb }

    /** The sky tint for the renderer (0 = the normal look): the equipped palette if it is not the default, else the colour of the equipped orb. */
    fun skyTint(p: Profile): Int {
        val pal = active(p, CosmeticKind.PALETTE)
        return if (!isPlain(pal)) pal.argb else orbColour(p)
    }

    /** The ribbon tint: the equipped trail if it is not the default, else the colour of the equipped orb. */
    fun trailTint(p: Profile): Int = active(p, CosmeticKind.TRAIL).let { if (!isPlain(it)) it.argb else orbColour(p) }

    /** The halo tint: the equipped glow if it is not the default, else the colour of the equipped orb. */
    fun glowTint(p: Profile): Int = active(p, CosmeticKind.GLOW).let { if (!isPlain(it)) it.argb else orbColour(p) }

    /** What the renderer should use now for [kind]: the equipped item if it is still usable, else the default. */
    fun active(p: Profile, kind: CosmeticKind): Cosmetic {
        val id = p.equipped[kind]
        val c = if (id != null && usable(p, id)) Catalog.get(id) else null
        return c ?: Catalog.defaultOf(kind)
    }

    fun missionsFor(p: Profile, dayId: String): MissionState = p.missions?.takeIf { it.dayId == dayId } ?: MissionState.fresh(dayId)

    /** Apply a finished solo or Daily run: mission progress, the run's own shards and one skin-trial run. [kind] DUEL changes nothing. */
    fun onRunCompleted(p: Profile, dayId: String, kind: RunKind, score: Int, streak: Int, runId: String, pro: Boolean = false): RunOutcome {
        if (kind == RunKind.DUEL) return RunOutcome(p, 0, emptyList(), emptyList())
        val defs = Missions.forDay(dayId)
        val before = missionsFor(p, dayId)
        val prog = before.progress.toMutableList()
        val done = ArrayList<Int>()
        for (d in defs) {
            val old = prog[d.index]
            val now = when (d.kind) {
                MissionKind.SCORE_ONE_RUN -> maxOf(old, score)
                MissionKind.STREAK -> maxOf(old, streak)
                MissionKind.RUNS -> old + 1
                MissionKind.TOTAL_SCORE -> old + maxOf(score, 0)
            }
            prog[d.index] = minOf(now, d.target)
            if (old < d.target && prog[d.index] >= d.target) done.add(d.index)
        }
        val earned = runShardsFor(score, pro)
        val trial = SkinTrialPolicy.onRunCompleted(p.trials, kind)
        var q = p.copy(missions = MissionState(dayId, prog, before.claimed, before.boosted), trials = trial.trials)
        q = grant(q, "run:$runId", earned.toLong())
        for (id in trial.expired) {
            val c = Catalog.get(id) ?: continue
            if (q.equipped[c.kind] == id) q = q.copy(equipped = q.equipped - c.kind)
        }
        return RunOutcome(q, earned, trial.expired, done)
    }

    fun missionDone(p: Profile, dayId: String, d: MissionDef): Boolean = missionsFor(p, dayId).progress[d.index] >= d.target

    /** Pay a finished mission once. [boost] adds the rewarded-video bonus on top (the ad itself is the caller's business). */
    fun claim(p: Profile, dayId: String, d: MissionDef, boost: Boolean, cfg: PolicyConfig = PolicyConfig()): Profile {
        val m = missionsFor(p, dayId)
        if (!missionDone(p, dayId, d) || m.claimed[d.index]) return p
        val claimed = m.claimed.toMutableList().also { it[d.index] = true }
        val boosted = m.boosted.toMutableList().also { if (boost) it[d.index] = true }
        var q = p.copy(missions = MissionState(dayId, m.progress, claimed, boosted))
        q = grant(q, "mission:$dayId:${d.index}", d.reward.toLong())
        if (boost) q = grant(q, ShardBoostPolicy.eventId("$dayId:${d.index}"), ShardBoostPolicy.bonus(cfg.sanitized(), d.reward))
        return q
    }

    /** A rewarded view after the claim is not possible: the boost has to be taken with the claim, so the UI offers it before. */
    fun claimInfo(p: Profile, dayId: String, d: MissionDef): MissionClaim {
        val m = missionsFor(p, dayId)
        return MissionClaim("$dayId:${d.index}", d.reward, missionDone(p, dayId, d), m.claimed[d.index], m.boosted[d.index])
    }

    fun startTrial(p: Profile, id: String, cfg: PolicyConfig = PolicyConfig()): Profile {
        if (!SkinTrialPolicy.canOffer(p.owned, p.trials, id)) return p
        val c = Catalog.get(id) ?: return p
        if (ownedOrFree(p, c)) return p
        return p.copy(trials = SkinTrialPolicy.grant(cfg.sanitized(), p.trials, id))
    }

    fun noteBestIdx(p: Profile, dailySeedId: String?, idx: Int): Profile {
        if (dailySeedId == null) return if (idx > p.bestFreeIdx) p.copy(bestFreeIdx = idx) else p
        val old = p.bestDailyIdx[dailySeedId] ?: 0
        if (idx <= old) return p
        // keep only the last few days
        val m = (p.bestDailyIdx + (dailySeedId to idx)).entries.sortedBy { it.key }.takeLast(7).associate { it.key to it.value }
        return p.copy(bestDailyIdx = m)
    }
}

object ProfileCodec {
    /** Keys of events that cannot come back after a while (a run, a day's mission, a day's share): only the newest [KEEP_RECENT] are kept. */
    private val PASSING = listOf("run:", "mission:", "share:", "test:")
    private const val KEEP_RECENT = 300

    /**
     * What is saved of the ledger. Rewards that pay once for ever (the tutorial, medals, streak weeks, purchases) are all kept: dropping one would
     * pay it again. The passing ones are kept in the order they happened, newest last.
     */
    fun savedLedger(ledger: Set<String>): List<String> {
        val (passing, lasting) = ledger.partition { k -> PASSING.any { k.startsWith(it) } }
        return lasting + passing.takeLast(KEEP_RECENT)
    }

    /** False for a text [decode] could only answer with an empty profile (missing, cut off at the start, or from an unknown version). */
    fun readable(text: String?): Boolean = text != null && text.startsWith("v=1\n")

    fun encode(p: Profile): String {
        val sb = StringBuilder("v=1\n")
        sb.append("shards=").append(p.shards).append('\n')
        sb.append("owned=").append(p.owned.sorted().joinToString(",")).append('\n')
        sb.append("eq=").append(p.equipped.entries.sortedBy { it.key.ordinal }.joinToString(",") { it.key.name + ":" + it.value }).append('\n')
        sb.append("trials=").append(p.trials.joinToString(",") { it.cosmeticId + ":" + it.runsLeft }).append('\n')
        p.daily?.let { sb.append("daily=").append(it.seedId).append(':').append(it.attemptsUsed).append(':').append(if (it.freeUsed) 1 else 0).append(':').append(it.adAttemptsGranted).append('\n') }
        p.missions?.let {
            sb.append("m=").append(it.dayId).append('|').append(it.progress.joinToString(",")).append('|')
                .append(it.claimed.joinToString(",") { b -> if (b) "1" else "0" }).append('|').append(it.boosted.joinToString(",") { b -> if (b) "1" else "0" }).append('\n')
        }
        sb.append("ledger=").append(savedLedger(p.ledger).joinToString(",")).append('\n')
        sb.append("bestfree=").append(p.bestFreeIdx).append('\n')
        sb.append("bestdaily=").append(p.bestDailyIdx.entries.sortedBy { it.key }.joinToString(",") { it.key + ":" + it.value }).append('\n')
        sb.append("founders=").append(if (p.founders) 1 else 0).append('\n')
        sb.append("pro=").append(if (p.pro) 1 else 0).append('\n')
        sb.append("rubies=").append(p.rubies).append('\n')
        sb.append("xday=").append(p.exchangeDay).append(':').append(p.exchangedToday).append('\n')
        return sb.toString()
    }

    /** Each field is read on its own: a damaged one falls back to its default and never costs the player the others. */
    fun decode(text: String?): Profile {
        if (text.isNullOrEmpty()) return Profile()
        val kv = HashMap<String, String>()
        for (line in text.split('\n')) {
            val i = line.indexOf('=')
            if (i > 0) kv[line.substring(0, i)] = line.substring(i + 1)
        }
        if (kv["v"] != "1") return Profile()
        fun list(k: String): List<String> = kv[k]?.split(',')?.filter { it.isNotEmpty() } ?: emptyList()
        fun entries(k: String): List<Pair<String, Int>> = list(k).mapNotNull {
            val j = it.lastIndexOf(':')
            val n = if (j > 0) it.substring(j + 1).toIntOrNull() else null
            if (n == null) null else it.substring(0, j) to n
        }
        val eq = HashMap<CosmeticKind, String>()
        for (e in list("eq")) { val j = e.indexOf(':'); if (j > 0) CosmeticKind.values().firstOrNull { it.name == e.substring(0, j) }?.let { k -> eq[k] = e.substring(j + 1) } }
        val trials = entries("trials").map { SkinTrial(it.first, it.second) }
        val daily = kv["daily"]?.split(':')?.takeIf { it.size == 4 }?.let { d ->
            val used = d[1].toIntOrNull()
            val extra = d[3].toIntOrNull()
            if (used == null || extra == null) null else DailyState(d[0], used, d[2] == "1", extra)
        }
        val missions = kv["m"]?.split('|')?.takeIf { it.size == 4 }?.let { s ->
            val pr = s[1].split(',').mapNotNull { it.toIntOrNull() }
            if (pr.size != 3) null else MissionState(s[0], pr, s[2].split(',').map { it == "1" }, s[3].split(',').map { it == "1" })
        }
        val bd = entries("bestdaily").toMap()
        return Profile(
            shards = kv["shards"]?.toLongOrNull()?.coerceAtLeast(0) ?: 0, owned = list("owned").toSet(), equipped = eq, trials = trials,
            daily = daily, missions = missions?.takeIf { it.claimed.size == 3 && it.boosted.size == 3 }, ledger = list("ledger").toSet(),
            bestFreeIdx = kv["bestfree"]?.toIntOrNull()?.coerceAtLeast(0) ?: 0, bestDailyIdx = bd, founders = kv["founders"] == "1", pro = kv["pro"] == "1",
            rubies = kv["rubies"]?.toLongOrNull()?.coerceAtLeast(0) ?: 0,
            exchangeDay = kv["xday"]?.substringBefore(':') ?: "", exchangedToday = kv["xday"]?.substringAfter(':', "")?.toIntOrNull()?.coerceIn(0, Economy.EXCHANGE_DAILY_CAP) ?: 0,
        )
    }
}
