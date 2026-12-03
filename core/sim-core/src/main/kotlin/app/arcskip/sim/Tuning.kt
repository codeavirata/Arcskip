package app.arcskip.sim

import app.arcskip.sim.fx.fx
import app.arcskip.sim.fx.perTickFx

/**
 * Every gameplay constant of the simulation. Authored in units and units/second as integers and converted
 * once, at class load, with truncating integer division, so all devices derive identical values.
 * Changing anything here (or any table or sim source) requires a new SIM_VERSION.
 */
object Tuning {
    const val SIM_VERSION = "s7"
    const val HZ = 120
    const val TICK_NS = 8_333_333L
    const val RUN_CAP_TICKS = 72_000

    // ---- tiers (section 4.9) -------------------------------------------------------------------------
    const val TIERS = 10
    @JvmField val TIER_FROM = intArrayOf(0, 10, 25, 50, 80, 120, 170, 230, 300, 400)
    @JvmField val SPACING_MIN = intArrayOf(380, 400, 420, 440, 460, 470, 480, 490, 500, 510)
    @JvmField val SPACING_MAX = intArrayOf(460, 500, 540, 560, 580, 590, 600, 610, 620, 630)
    @JvmField val DX_CAP = intArrayOf(260, 300, 340, 380, 420, 440, 460, 480, 500, 520)
    @JvmField val R0_U = intArrayOf(150, 140, 130, 120, 110, 104, 98, 92, 86, 80)
    @JvmField val RCORE_U = intArrayOf(56, 52, 48, 44, 40, 38, 36, 34, 32, 30)
    @JvmField val VT_U = intArrayOf(440, 470, 500, 540, 580, 610, 640, 665, 690, 710)
    /** Collapse time in tenths of a second. */
    @JvmField val TC_DECI = intArrayOf(60, 52, 45, 39, 34, 31, 28, 26, 24, 22)
    /** Percent chance of a hazard in the gap in front of a planet, per tier. */
    @JvmField val HAZARD_PCT = intArrayOf(0, 40, 50, 50, 60, 65, 70, 75, 80, 85)
    @JvmField val REVERSE_PCT = intArrayOf(0, 30, 30, 35, 40, 45, 45, 50, 50, 50)
    @JvmField val DRIFT_PCT = intArrayOf(0, 0, 25, 20, 25, 25, 30, 30, 30, 30)
    @JvmField val PULSE_PCT = intArrayOf(0, 0, 0, 20, 25, 30, 30, 35, 35, 40)
    /** s6: percent chance of a second hazard in the same gap (levels 6 to 10). */
    @JvmField val DOUBLE_PCT = intArrayOf(0, 0, 0, 0, 0, 15, 25, 35, 45, 55)
    /** s6: hazards and wells get faster and stronger beyond level 5, by this many percent per level. */
    const val HAZARD_RAMP_PCT = 8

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
    /** 35 degrees of seeded jitter on the arc centre, in Brad. */
    const val SWEET_JITTER: Int = 417_566_265
    const val SWEET_MIN_TIER = 2

    // ---- drift limits (corridor x is absolute, y is relative to the host) -------------------------------------
    @JvmField val DRIFT_X_MIN = fx(-160)
    @JvmField val DRIFT_X_MAX = fx(1240)
    @JvmField val DRIFT_Y_MIN = fx(-700)
    @JvmField val DRIFT_Y_MAX = fx(1500)

    // ---- hazards ------------------------------------------------------------------------------------------
    const val AST_R_MIN = 22
    const val AST_R_MAX = 40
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

    /** Tier for a planet index (Daily/league) or a running score (free play). */
    fun tierOf(v: Int): Int {
        var t = 0
        while (t + 1 < TIERS && v >= TIER_FROM[t + 1]) t++
        return t
    }

    /** s6: percent scale for hazard speed and well strength at tier [t]; 100 up to level 5. */
    fun ramp(t: Int): Int = 100 + HAZARD_RAMP_PCT * maxOf(0, t - 4)

    fun r0(t: Int): Int = fx(R0_U[t])
    fun rcore(t: Int): Int = fx(RCORE_U[t])
    fun vtTick(t: Int): Int = perTickFx(VT_U[t], HZ)

    /** Ring shrink per tick: reaches RCORE + DELTA exactly at the tier's collapse time. */
    fun kappaTick(t: Int): Int = fx(R0_U[t] - RCORE_U[t] - DELTA_U) / (HZ * TC_DECI[t] / 10)
}
