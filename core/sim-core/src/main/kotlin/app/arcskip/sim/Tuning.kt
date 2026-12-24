package app.arcskip.sim

import app.arcskip.sim.fx.fx
import app.arcskip.sim.fx.perTickFx

/**
 * Every gameplay constant of the simulation. Authored in units and units/second as integers and converted
 * once, at class load, with truncating integer division, so all devices derive identical values.
 * Changing anything here (or any table or sim source) requires a new SIM_VERSION.
 */
object Tuning {
    const val SIM_VERSION = "s13"
    const val HZ = 120
    const val TICK_NS = 8_333_333L
    /** s8: 45 minutes, so the deep sectors (score in the thousands) are reachable by a perfect run. */
    const val RUN_CAP_TICKS = 324_000

    // ---- tiers (section 4.9) -------------------------------------------------------------------------
    // s8: fifty sectors in five worlds of ten. Sectors 1 to 10 keep the s7 tables; sectors 11 to 50 ease toward a limit
    // (integer maths only: base + (limit - base) * s / (s + 16), s = sectors past the tenth), so the game keeps getting harder
    // with ever smaller steps and never becomes a wall.
    const val SECTORS = 50
    const val TIERS = SECTORS
    const val WORLDS = 5
    const val PER_WORLD = 10
    /** s10: hard ceiling on continues per run (a rewarded video allows 3, Rubies allow as many as the player pays for); the replay logs every one. */
    const val MAX_REVIVES = 200

    private fun ext(base: IntArray, limit: Int, t: Int): Int =
        if (t < 10) base[t] else base[9] + (limit - base[9]) * (t - 9) / (t - 9 + 16)

    private fun table(base: IntArray, limit: Int): IntArray {
        val a = IntArray(TIERS)
        for (i in 0 until TIERS) a[i] = ext(base, limit, i)
        return a
    }

    private fun starts(): IntArray {
        val a = IntArray(TIERS)
        for (i in 0 until TIERS) a[i] = startOf(i)
        return a
    }

    private fun startOf(t: Int): Int = if (t < 10) B_FROM[t] else 200 + 30 * (t - 9) + 7 * (t - 9) * (t - 9) / 10

    // s9: planets sit closer together from sector 3 on. The tap window (the stretch of an orbit in which a release still captures the
    // next planet) is set by the gap between planets, and with the wide s8 gaps it fell from 340 ms in sector 1 to 50 ms by sector 11,
    // which no player can hit run after run. Now it falls from about 350 ms to about 130 ms in sector 30 and stays above 100 ms; the
    // sectors still get harder through smaller rings, faster orbits, shorter-lived rings and more hazards.
    // s13: an easier, smoother climb. Rings are bigger and shrink later, orbits are slower and hazards rarer through world 1, and the sectors
    // start sooner, so a good run can reach world 2 (sector 11 now starts at 230 points, it was 430). Later sectors still ease toward a limit.
    private val B_SPACING_MIN = intArrayOf(380, 360, 320, 300, 290, 290, 290, 290, 290, 290)
    private val B_SPACING_MAX = intArrayOf(460, 460, 440, 420, 410, 410, 410, 410, 410, 410)
    private val B_DX_CAP = intArrayOf(260, 285, 250, 255, 262, 263, 270, 281, 288, 294)
    private val B_R0 = intArrayOf(160, 154, 148, 142, 137, 132, 128, 124, 121, 118)
    private val B_RCORE = intArrayOf(56, 53, 50, 47, 44, 42, 40, 38, 36, 34)
    private val B_VT = intArrayOf(400, 415, 430, 445, 460, 480, 500, 520, 540, 560)
    private val B_TC = intArrayOf(60, 56, 52, 48, 45, 43, 41, 39, 37, 35)
    private val B_HAZARD = intArrayOf(0, 20, 25, 30, 35, 40, 45, 48, 52, 55)
    private val B_REVERSE = intArrayOf(0, 30, 30, 35, 40, 45, 45, 50, 50, 50)
    private val B_DRIFT = intArrayOf(0, 0, 25, 20, 25, 25, 30, 30, 30, 30)
    private val B_PULSE = intArrayOf(0, 0, 0, 20, 25, 30, 30, 35, 35, 40)
    private val B_DOUBLE = intArrayOf(0, 0, 0, 0, 0, 10, 15, 20, 25, 30)
    private val B_FROM = intArrayOf(0, 10, 25, 40, 60, 80, 105, 135, 165, 200)

    /** Score at which each sector starts. Sector 50 starts at 2,520 points; a run is capped at 45 minutes. */
    @JvmField val TIER_FROM = starts()
    @JvmField val SPACING_MIN = table(B_SPACING_MIN, 310)
    @JvmField val SPACING_MAX = table(B_SPACING_MAX, 430)
    /** s10: how far past the largest vertical spacing the centre-to-centre distance of two neighbours may go. */
    const val DIST_SLACK = 30
    @JvmField val DX_CAP = table(B_DX_CAP, 305)
    @JvmField val R0_U = table(B_R0, 88)
    @JvmField val RCORE_U = table(B_RCORE, 26)
    @JvmField val VT_U = table(B_VT, 790)
    /** Collapse time in tenths of a second. */
    @JvmField val TC_DECI = table(B_TC, 20)
    /** Percent chance of a hazard in the gap in front of a planet, per tier. */
    @JvmField val HAZARD_PCT = table(B_HAZARD, 90)
    @JvmField val REVERSE_PCT = table(B_REVERSE, 50)
    @JvmField val DRIFT_PCT = table(B_DRIFT, 40)
    @JvmField val PULSE_PCT = table(B_PULSE, 50)
    /** s6: percent chance of a second hazard in the same gap (levels 6 to 10). */
    @JvmField val DOUBLE_PCT = table(B_DOUBLE, 65)
    /** s6: hazards and wells get faster and stronger beyond level 5, by this many percent per level. */
    const val HAZARD_RAMP_PCT = 8

    /** s8 world features: world 3 turns rotating pairs into three-armed rotors (s12: from its first sector), world 4 sends comets in twin streams, world 5 adds a third hazard to a gap. */
    fun triadPct(t: Int): Int = if (t < 20) 0 else minOf(70, 40 + 2 * (t - 20))
    fun cometTwinPct(t: Int): Int = if (t < 30) 0 else minOf(60, 25 + 2 * (t - 30))
    fun triplePct(t: Int): Int = if (t < 40) 0 else minOf(60, 20 + 3 * (t - 40))

    // ---- s12: the eighteen hazards, by world -------------------------------------------------------------------------------------
    // Every hazard appears for the first time in its own world and stays in the pool afterwards. [POOL_FROM] is the first tier (sector - 1)
    // of each kind in the ordinary pool; the belt (asteroid field), pirate, black hole and cascade are special hazards (see [specialPct]).
    // World 1: asteroid field, debris ring, solar flare pulse, drift mine. World 2: orbital tether, gravity well, sweeping beacon, split gate.
    // World 3: three-armed rotor, space pirates, EMP disruptor, ricochet shield. World 4: twin comets, ion storm corridor, phase barrier,
    // magnetic repulsor. World 5: black hole, singularity cascade.
    @JvmField val POOL_KIND = intArrayOf(
        Sim.H_SINGLE, Sim.H_RING, Sim.H_FLARE, Sim.H_MINE,
        Sim.H_TETHER, Sim.H_WELL, Sim.H_BEACON, Sim.H_GATE,
        Sim.H_PAIR, Sim.H_EMP, Sim.H_RICO,
        Sim.H_COMET, Sim.H_ION, Sim.H_PHASE, Sim.H_REPEL,
    )
    @JvmField val POOL_FROM = intArrayOf(1, 3, 5, 7, 10, 12, 14, 16, 20, 24, 26, 30, 32, 34, 36)
    @JvmField val POOL_WEIGHT = intArrayOf(14, 8, 8, 10, 10, 10, 10, 10, 14, 8, 8, 10, 8, 10, 8)
    /** 1 for a hazard small enough to share a gap with another (a second or third hazard on the other side of the corridor). */
    @JvmField val POOL_SMALL = intArrayOf(1, 0, 0, 1, 0, 1, 0, 0, 1, 0, 0, 1, 0, 0, 1)
    /** A hazard in its first three sectors is drawn twice as often, so a new world introduces its own hazards at once. */
    const val POOL_NEW_TIERS = 2

    /** Debris ring: 60 degrees either side of the gap centre (a 120 degree gap; s13, it was 70), half-thickness of the band, and how far outside the planet's ring it sits. */
    const val RING_GAP_HALF: Long = 715_827_900L
    const val RING_BAND_U = 7
    const val RING_OUT_U = 50
    /** Solar flare: a cycle is 4096 steps; the telegraph (a ring closing on the planet) and the burst (a lethal ring spreading out) are parts of it. */
    const val FLARE_TEL = 878
    const val FLARE_BURST = 439
    const val FLARE_REACH_U = 110
    const val FLARE_BAND_U = 10
    const val MINE_R_U = 22
    const val TETHER_NODE_U = 14
    const val TETHER_W_U = 5
    const val BEACON_NODE_U = 16
    /** tan of half of the 18 degree cone, in Q16, and the half-width of its sweep (55 degrees), in Brad. */
    const val BEACON_TAN_Q16 = 10_380
    const val BEACON_SWEEP = 656_175_558
    const val GATE_R_U = 26
    /** EMP: share (of 4096) of the cycle in which the field is up. */
    const val EMP_ACTIVE = 2457
    const val RICO_T_U = 5
    const val ION_ACCEL_U = 1600
    /** Phase barrier: share (of 4096) of the cycle in which it is solid, and its half-width. */
    const val PHASE_SOLID = 2253
    const val PHASE_W_U = 6
    const val CASC_CORE_U = 22
    const val ONE_DEGREE_BRAD = 11_930_465

    // ---- s11: late-game hazards (sectors 11 and up; sectors 1 to 10 are unchanged) ------------------------------------------------
    // Belts of rocks from sector 11, hide-and-seek planets from sector 21 (s12: pirates from sector 23, black holes from 41, cascades from 44). A gap holds either one of these special hazards or the ordinary hazards of s10, never both.
    /** Percent chance that the gap in front of a planet holds a special hazard instead of an ordinary one. */
    fun specialPct(t: Int): Int = if (t < 10) 0 else minOf(44, 10 + 2 * (t - 10))
    /** Percent chance that an eligible planet (every other one, from sector 21) hides and shows in a cycle. */
    fun hidePct(t: Int): Int = if (t < 20) 0 else minOf(40, 12 + 2 * (t - 20))
    const val HIDE_WARN = 2700
    const val HIDE_FROM = 3000
    /** A pirate's cannonball: speed, life in ticks, radius. */
    @JvmField val SHOT_TICK = perTickFx(520, HZ)
    const val SHOT_LIFE_TICKS = 170
    const val SHOT_R_U = 10
    const val PIRATE_R_U = 30
    const val HOLE_RADIUS_U = 250
    const val HOLE_CORE_U = 30
    const val BELT_R_MIN = 13
    const val BELT_R_MAX = 19

    /** Distance between the orbit ring and the planet core at which the ring is considered collapsed. */
    const val DELTA_U = 4
    const val CORRIDOR_W_U = 1080

    // ---- orb and flight ---------------------------------------------------------------------------------
    const val ORB_R_U = 14
    @JvmField val ORB_R = fx(ORB_R_U)
    @JvmField val LAUNCH_TICK = perTickFx(760, HZ)
    @JvmField val SWEET_LAUNCH_TICK = LAUNCH_TICK / 4 * 5
    @JvmField val SPEED_CLAMP_TICK = perTickFx(1200, HZ)
    const val FEVER_NUM = 13
    const val FEVER_DEN = 10
    const val FLIGHT_MAX_TICKS = 480

    // ---- gravity in flight (s4) -----------------------------------------------------------------------------
    // The planet the orb left and the next four planets pull on it, so a thrown orb curves instead of flying straight: it bends back
    // round the planet it left (the angular momentum of the orbit shows) and bends toward the planets ahead. The pull is softened
    // (never infinite): a = G / (1 + (d / D0)^2), in units/s^2.
    /** s5: share of the orbit's angular rate that becomes the orb's heading turn rate in flight, and how fast it bleeds off (1/2^shift per tick). */
    const val SPIN_NUM = 51
    const val SPIN_DEN = 200
    const val SPIN_DECAY_SHIFT = 7

    const val GRAV_U = 800
    const val GRAV_D0_U = 200
    @JvmField val GRAV_TICK2 = fx(GRAV_U) / (HZ * HZ)
    @JvmField val GRAV_D0SQ: Long = fx(GRAV_D0_U).toLong() * fx(GRAV_D0_U)

    /** Pull strength (fixed point per tick squared) at a squared distance [d2] (fixed point squared). */
    fun gravMag(d2: Long): Int = (GRAV_TICK2.toLong() * GRAV_D0SQ / (GRAV_D0SQ + d2)).toInt()

    // ---- sweet spot -------------------------------------------------------------------------------------
    /** Half of the 20 degree arc, in Brad. */
    const val SWEET_HALF: Long = 119_304_647L
    /** s10: 4 degrees of seeded jitter on the arc centre, in Brad (the true aim always stays inside the 10 degree half-width). */
    const val SWEET_JITTER: Int = 47_721_859
    /** s10: 12 degrees added to the geometric tangent: the pull of the planet the orb leaves and the orbit spin bend a throw back, and the sim was measured to land best here. */
    const val SWEET_BIAS: Int = 143_165_576
    const val SWEET_MIN_TIER = 2

    // ---- drift limits (corridor x is absolute, y is relative to the host) -------------------------------------
    @JvmField val DRIFT_X_MIN = fx(-160)
    @JvmField val DRIFT_X_MAX = fx(1240)
    @JvmField val DRIFT_Y_MIN = fx(-700)
    @JvmField val DRIFT_Y_MAX = fx(1500)

    // ---- hazards ------------------------------------------------------------------------------------------
    const val AST_R_MIN = 18
    const val AST_R_MAX = 32
    const val PAIR_R_MAX = 32
    const val PAIR_ARM_U = 90
    const val NEAR_BAND_AST = 18
    const val NEAR_BAND_RING = 24
    const val WELL_RADIUS_U = 220
    @JvmField val WELL_G_TICK2 = fx(1400) / (HZ * HZ)
    const val COMET_R_U = 26
    const val COMET_SPAN_U = 1400
    const val RIDE_MAX_TICKS = 60
    const val DRIFT_AMP_U = 120
    const val PULSE_DEPTH_U = 30

    // ---- time scale -----------------------------------------------------------------------------------------
    const val HIT_STOP_TICKS = 5
    const val SLOWMO_EASE = 6
    const val SLOWMO_HOLD = 36
    const val SLOWMO_TOTAL = SLOWMO_EASE + SLOWMO_HOLD + SLOWMO_EASE

    // ---- scoring (s2: points are earned only by locking into a planet; the skill moves below still fire effects) ----
    const val PTS_STANDARD = 1
    const val PTS_SKIP = 3
    const val PTS_SWEET = 0
    const val PTS_NEAR = 0
    const val PTS_COMET = 0
    const val FEVER_STREAK = 5

    // ---- salts for counter-based generation -----------------------------------------------------------------
    const val SALT_PLANET = 1
    const val SALT_HAZARD = 2
    const val SALT_START = 3
    const val SALT_HAZARD2 = 4
    const val SALT_HAZARD3 = 5
    const val SALT_HAZARD4 = 6
    const val SALT_HAZARD5 = 7
    const val SALT_SPECIAL = 8
    const val SALT_HIDE = 9

    /** Tier for a planet index (Daily/league) or a running score (free play). */
    fun tierOf(v: Int): Int {
        var t = 0
        while (t + 1 < TIERS && v >= TIER_FROM[t + 1]) t++
        return t
    }

    /** s6: percent scale for hazard speed and well strength at tier [t]; 100 up to level 5; s8: grows more slowly after level 10 and stops at 220. */
    fun ramp(t: Int): Int = if (t < 10) 100 + HAZARD_RAMP_PCT * maxOf(0, t - 4) else 140 + 4 * minOf(t - 9, 20)

    fun r0(t: Int): Int = fx(R0_U[t])
    fun rcore(t: Int): Int = fx(RCORE_U[t])
    fun vtTick(t: Int): Int = perTickFx(VT_U[t], HZ)

    /** Ring shrink per tick: reaches RCORE + DELTA exactly at the tier's collapse time. */
    fun kappaTick(t: Int): Int = fx(R0_U[t] - RCORE_U[t] - DELTA_U) / (HZ * TC_DECI[t] / 10)
}
