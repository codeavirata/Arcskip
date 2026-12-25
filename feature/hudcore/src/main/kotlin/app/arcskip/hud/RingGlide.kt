package app.arcskip.hud

import app.arcskip.sim.Sim
import app.arcskip.sim.SimSnapshot
import app.arcskip.sim.Tuning

/**
 * The host ring as it is shown. The sim shrinks a ring only while the orb is on it, because a planet you have left can never catch you
 * again, so its radius stops at the release. On screen that looked like the planet had frozen. This carries the ring on at the pace it
 * had, down to the core, for as long as the orb is away.
 *
 * Display only: it reads the snapshot and nothing reads it back, so runs and replays are the same with or without it. The pace is
 * measured from the orbit because the snapshot does not carry it. It follows the world clock, so slow motion and pauses hold it too.
 * One per corridor; call [update] once per frame. Allocation-free.
 */
class RingGlide {
    /** The radius to draw, Q16 sim units. */
    var ring = 0f
        private set
    /** How much the ring loses per world tick, Q16 sim units. */
    var perTick = 0f
        private set

    private var host = -1
    private var tick = 0
    private var clock = 0
    private var fromRing = 0
    private var fromClock = 0

    fun update(s: SimSnapshot): Float {
        val orbiting = s.state == Sim.ORBITING
        // a new host, a new run, or a continue (which hands back a full ring)
        if (s.hostIdx != host || s.tick < tick || (orbiting && s.ringR > ring)) {
            host = s.hostIdx
            fromRing = s.ringR
            fromClock = s.worldTicks
            clock = s.worldTicks
            ring = s.ringR.toFloat()
            perTick = Tuning.kappaTick(s.tier).toFloat() // until it has been measured
        }
        if (orbiting) {
            ring = s.ringR.toFloat()
            val n = s.worldTicks - fromClock
            if (n > 0) perTick = (fromRing - s.ringR).toFloat() / n
        } else {
            ring = maxOf(ring - perTick * (s.worldTicks - clock), minOf(ring, s.ringCore.toFloat()))
        }
        tick = s.tick
        clock = s.worldTicks
        return ring
    }
}
