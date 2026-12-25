package app.arcskip.hud

import app.arcskip.sim.Sim
import app.arcskip.sim.SimSnapshot
import app.arcskip.sim.Tuning
import app.arcskip.sim.fx.angleDiffAbs

/**
 * Numbers the HUD and the telemetry deck show, derived from a [SimSnapshot] and nothing else. Pure and
 * allocation-free, so it is tested on a JVM and cannot touch the sim. Floats are fine here: this is display
 * code, never physics.
 */
object HudMath {
    /** Life left in the host's ring: 1.0 when the orbit starts, 0.0 at collapse. */
    fun ringLeft(s: SimSnapshot): Float = ringLeft(s, s.ringR.toFloat())

    /** The same for a ring of radius [ring] (Q16), such as the one [RingGlide] shows. */
    fun ringLeft(s: SimSnapshot, ring: Float): Float {
        val span = (s.ringR0 - s.ringCore).toLong()
        if (span <= 0L) return 0f
        val f = (ring - s.ringCore) / span.toFloat()
        return if (f < 0f) 0f else if (f > 1f) 1f else f
    }

    /**
     * Where the orb is relative to the Sweet Spot arc, in units of the arc's half width: 0 at its centre,
     * -1 and +1 at its edges. Wraps around the circle, because angles are 32-bit binary angles.
     */
    fun sweetOffset(s: SimSnapshot): Float {
        val d = s.theta - s.sweetCentre // wrapping subtraction is the signed angular difference
        return d.toFloat() / Tuning.SWEET_HALF.toFloat()
    }

    /** True while a tap right now would be a Sweet Spot release. */
    fun inSweet(s: SimSnapshot): Boolean =
        s.sweetOn && s.state == Sim.ORBITING && angleDiffAbs(s.theta, s.sweetCentre) <= Tuning.SWEET_HALF

    fun scoreMultiplier(s: SimSnapshot): Int = if (s.fever) 2 else 1

    /** 0 orbit, 1 flight, 2 ride, 3 dead; hit-stop and slow-mo show as 4 and 5 so the deck can flash them. */
    fun phase(s: SimSnapshot): Int = when {
        s.state == Sim.DEAD -> 3
        s.hitStop > 0 -> 4
        s.slowmo > 0 -> 5
        s.state == Sim.FLYING -> 1
        s.state == Sim.RIDING -> 2
        else -> 0
    }
}

/**
 * The multiplier graph: a ring of the player's streak (and whether Fever was on) sampled a few times a second.
 * Index 0 is the oldest sample. A new run (the tick going backwards) clears it. No allocation after construction.
 */
class MultiplierHistory(val capacity: Int = 96, private val everyTicks: Int = 15) {
    private val streak = IntArray(capacity)
    private val fever = BooleanArray(capacity)
    private var head = 0
    private var lastTick = NONE

    var count = 0
        private set

    fun reset() {
        head = 0
        count = 0
        lastTick = NONE
    }

    /** Call once per rendered frame. Samples at most once per [everyTicks] ticks. */
    fun update(tick: Int, streakNow: Int, feverNow: Boolean) {
        if (lastTick != NONE && tick < lastTick) reset()
        if (lastTick != NONE && tick - lastTick < everyTicks) return
        lastTick = tick
        streak[head] = streakNow
        fever[head] = feverNow
        head = (head + 1) % capacity
        if (count < capacity) count++
    }

    private fun idx(i: Int): Int = (head - count + i + capacity * 2) % capacity

    fun streakAt(i: Int): Int = streak[idx(i)]

    fun feverAt(i: Int): Boolean = fever[idx(i)]

    /** Vertical scale for the graph: the biggest streak in view, never less than [floor]. */
    fun peak(floor: Int = 5): Int {
        var m = floor
        for (i in 0 until count) {
            val v = streak[idx(i)]
            if (v > m) m = v
        }
        return m
    }

    private companion object {
        const val NONE = Int.MIN_VALUE
    }
}

/** What the docked panels show besides live sim numbers. Phase 3 ships placeholders; Room and Play Games fill it in later. */
interface HudDataSource {
    val missionCount: Int
    fun missionTitle(i: Int): String
    fun missionProgress(i: Int): Int
    fun missionTarget(i: Int): Int
    val rankLine: String
}

/** Offline stand-in so the panels have a shape on a real device. Not real data. */
object PlaceholderHudData : HudDataSource {
    override val missionCount = 3
    private val titles = arrayOf("Mission 1", "Mission 2", "Mission 3") // built once: the HUD reads these every frame
    override fun missionTitle(i: Int): String = titles[i]
    override fun missionProgress(i: Int): Int = 0
    override fun missionTarget(i: Int): Int = 1
    override val rankLine: String = "Rank: offline"
}
