package app.arcskip.hud

import app.arcskip.sim.Sim
import app.arcskip.sim.SimSnapshot
import app.arcskip.sim.Tuning
import app.arcskip.sim.fx.INV_TWO_PI_Q32
import app.arcskip.sim.fx.ONE
import app.arcskip.sim.fx.TWO_PI_Q16
import app.arcskip.sim.fx.Trig
import app.arcskip.sim.fx.angleDiffAbs
import app.arcskip.sim.fx.distFromSq
import app.arcskip.sim.fx.fx as fxOf
import app.arcskip.sim.fx.fxMul
import app.arcskip.sim.fx.lenSq
import app.arcskip.sim.fx.mulQ30

/**
 * A read-only look ahead for the tutorial: "if you let go now, where does the orb go". It re-runs the sim's own flight rules (the
 * pull of the host and the next four planets, the Magnus turn from the orbit's spin, the speed clamp, the 480-tick drift limit)
 * in the sim's own Q16.16 integer arithmetic, starting from a [SimSnapshot]. It never touches a [Sim]: the snapshot is all it sees,
 * so it cannot change a run, and nothing here is part of the replay.
 *
 * What it cannot see is deliberately left out, and the hint says so by not claiming more: moving hazards, wells and pirates are
 * ignored, planets are held where the snapshot has them (a drifting planet moves a little during the flight), and the orbit's
 * speed and shrink rate are measured from the last frames because the snapshot does not carry them.
 *
 * Allocation-free after construction. Points are in sim space as floats in logical units, x to the right and y UP from the
 * host's height; the renderer flips y with the layout's HOST_Y.
 */
class FlightPreview {
    // ---- the measured orbit (hostVt, shrink per tick, direction) ---------------------------------------------------------
    private var haveOrbit = false
    private var vt = 0L
    private var kap = 0
    private var sigma = 1
    private var prevTick = -1
    private var prevRing = 0
    private var prevTheta = 0
    private var prevHost = -1
    private var prevCalm = false

    /** True once two clean frames of the same orbit have been seen. Until then nothing can be predicted. */
    val ready: Boolean get() = haveOrbit

    /** Call every frame with the newest snapshot, before [trace] or [startSearch]. */
    fun observe(s: SimSnapshot) {
        val calm = s.state == Sim.ORBITING && s.timeScale == ONE && s.slowmo == 0 && s.hitStop == 0
        if (s.hostIdx != prevHost || s.tick < prevTick) { // a new host has its own speed and shrink; a smaller tick means a new run
            haveOrbit = false
            prevCalm = false
        }
        val dt = s.tick - prevTick
        if (calm && prevCalm && dt in 1..6 && s.ringR < prevRing) {
            val dTheta = (s.theta - prevTheta).toLong() // Int subtraction wraps exactly like the sim's angle
            if (dTheta != 0L) {
                sigma = if (dTheta > 0) 1 else -1
                val rate = Math.abs(dTheta) / dt // Q32 turns per tick, averaged over the gap
                val ringMid = ((s.ringR.toLong() + prevRing) / 2).coerceAtLeast(1)
                vt = rate * ringMid / INV_TWO_PI_Q32
                kap = (prevRing - s.ringR) / dt
                haveOrbit = vt > 0 && kap > 0
            }
        }
        prevTick = s.tick
        prevRing = s.ringR
        prevTheta = s.theta
        prevHost = s.hostIdx
        prevCalm = calm
    }

    // ---- results of the last trace ---------------------------------------------------------------------------------------

    /** Sampled path of the last [trace], every [STRIDE] ticks, in logical units (y up from the host height). */
    val px = FloatArray(MAX_PTS)
    val py = FloatArray(MAX_PTS)
    var count = 0
        private set

    /** Planet number the last trace was caught by (hostIdx + 1 ..), or -1 when it drifted, left the field or hit nothing. */
    var catchIdx = -1
        private set

    /** Ticks until that catch. */
    var catchTicks = 0
        private set

    /** True when the last trace was thrown from inside the sweet arc (the faster launch). */
    var sweetThrow = false
        private set

    // working state of a flight
    private var ox = 0; private var oy = 0
    private var vx = 0; private var vy = 0
    private var spin = 0

    /**
     * Traces the flight if the orb is released [afterTicks] orbit ticks from the snapshot (0 = this very tick). Fills [px]/[py] and
     * returns the planet number caught (also in [catchIdx]), or -1. Returns -1 and leaves [count] 0 when the orbit is unknown or
     * the ring would already have collapsed.
     */
    fun trace(s: SimSnapshot, afterTicks: Int): Int {
        count = 0
        catchIdx = -1
        catchTicks = 0
        if (!haveOrbit || s.state != Sim.ORBITING) return -1
        var ring = s.ringR
        var th = s.theta
        val collapse = s.ringCore + fxOf(Tuning.DELTA_U)
        for (k in 0 until afterTicks) {
            ring -= kap
            if (ring <= collapse) return -1
            th += sigma * (vt * INV_TWO_PI_Q32 / ring).toInt()
        }
        if (ring <= collapse) return -1

        // release (Sim.release): launch along the tangent, faster from inside the sweet arc, spin from the orbit's rate
        val sweet = s.sweetOn && angleDiffAbs(th, s.sweetCentre) <= Tuning.SWEET_HALF
        sweetThrow = sweet
        val spd = if (sweet) Tuning.SWEET_LAUNCH_TICK else Tuning.LAUNCH_TICK
        vx = -sigma * mulQ30(spd, Trig.sinQ30(th))
        vy = sigma * mulQ30(spd, Trig.cosQ30(th))
        val rate = (vt * INV_TWO_PI_Q32 / ring).toInt()
        spin = sigma * ((rate.toLong() * Tuning.SPIN_NUM / Tuning.SPIN_DEN * TWO_PI_Q16) shr 32).toInt()
        ox = s.hostX + mulQ30(ring, Trig.cosQ30(th))
        oy = mulQ30(ring, Trig.sinQ30(th))

        var t = 0
        put()
        while (t < Tuning.FLIGHT_MAX_TICKS) {
            flightTick(s)
            t++
            if (t % STRIDE == 0 && count < MAX_PTS) put()
            val n = captureAt(s)
            if (n >= 0) {
                catchIdx = n
                catchTicks = t
                if (count < MAX_PTS) put()
                return n
            }
            if (ox < Tuning.DRIFT_X_MIN || ox > Tuning.DRIFT_X_MAX || oy < Tuning.DRIFT_Y_MIN || oy > Tuning.DRIFT_Y_MAX) break
        }
        if (count < MAX_PTS) put()
        return -1
    }

    private fun put() {
        px[count] = ox * INV
        py[count] = oy * INV
        count++
    }

    // ---- the sim's flight rules, on the snapshot's planets ---------------------------------------------------------------

    private fun flightTick(s: SimSnapshot) {
        pull(s.hostX, 0)
        for (i in 0 until s.planetCount) {
            val n = s.pIdx[i]
            if (n < s.hostIdx + 1 || n > s.hostIdx + 4 || s.pHide[i] == 2) continue
            pull(s.pX[i], s.pY[i])
        }
        if (spin != 0) {
            val ax = -fxMul(spin, vy)
            val ay = fxMul(spin, vx)
            vx += ax
            vy += ay
            spin -= spin shr Tuning.SPIN_DECAY_SHIFT
        }
        ox += vx
        oy += vy
        val cap = Tuning.SPEED_CLAMP_TICK
        val v2 = lenSq(vx, vy)
        if (v2 > cap.toLong() * cap) {
            val sp = distFromSq(v2)
            vx = (vx.toLong() * cap / sp).toInt()
            vy = (vy.toLong() * cap / sp).toInt()
        }
    }

    private fun pull(cx: Int, cy: Int) {
        val dx = cx - ox
        val dy = cy - oy
        val d2 = lenSq(dx, dy)
        if (d2 == 0L) return
        val d = distFromSq(d2)
        if (d == 0) return
        val a = Tuning.gravMag(d2)
        vx += (a.toLong() * dx / d).toInt()
        vy += (a.toLong() * dy / d).toInt()
    }

    private fun captureAt(s: SimSnapshot): Int {
        for (i in 0 until s.planetCount) {
            val n = s.pIdx[i]
            if (n < s.hostIdx + 1 || n > s.hostIdx + 4 || s.pHide[i] == 2) continue
            val rg = s.pRg[i]
            if (lenSq(ox - s.pX[i], oy - s.pY[i]) <= rg.toLong() * rg) return n
        }
        return -1
    }

    // ---- the release window: an incremental search, a few traces per frame ---------------------------------------------

    /** Absolute sim ticks: releasing at any tick in [winFromTick]..[winToTick] is caught by planet [winTarget]. All -1 until found. */
    var winFromTick = -1
        private set
    var winToTick = -1
        private set
    var winTarget = -1
        private set

    private var searching = false
    private var searchTick = 0
    private var searchEnd = 0
    private var searchMin = 1
    private var searchMax = 99
    private var searchWide = 0

    // the window being walked, and the widest one seen so far
    private var curFrom = -1
    private var curTo = -1
    private var curTarget = -1
    private var bestFrom = -1
    private var bestTo = -1
    private var bestTarget = -1
    private var bestWidth = 0

    /**
     * Begin looking for the next release window caught by a planet [minIdxAhead]..[maxIdxAhead] ahead of the host (1..1 = the next planet,
     * 2.. = a skip). A window narrower than [wideTicks] ticks is remembered but the search goes on looking for a better one, because a
     * window a person cannot hit (some skips are open for only a few ticks) is no use to a lesson; if none is wide enough the widest wins.
     * Windows opening within [leadTicks] of now are not considered.
     */
    fun startSearch(s: SimSnapshot, minIdxAhead: Int, horizonTicks: Int, maxIdxAhead: Int = 99, wideTicks: Int = 0, leadTicks: Int = 0) {
        winFromTick = -1
        winToTick = -1
        winTarget = -1
        curFrom = -1; curTo = -1; curTarget = -1
        bestFrom = -1; bestTo = -1; bestTarget = -1; bestWidth = 0
        searching = haveOrbit && s.state == Sim.ORBITING
        searchTick = s.tick + leadTicks // the search takes a few frames: a window that starts sooner could be over before it is announced
        searchEnd = s.tick + horizonTicks
        searchMin = minIdxAhead
        searchMax = maxIdxAhead
        searchWide = wideTicks
    }

    /** Runs at most [maxTraces] candidate releases. Returns true when the search is over (see [winFromTick]; -1 means nothing found). */
    fun continueSearch(s: SimSnapshot, maxTraces: Int): Boolean {
        if (!searching) return true
        if (s.state != Sim.ORBITING) return finish()
        if (searchTick < s.tick) searchTick = s.tick // time moved on while we were searching
        var left = maxTraces
        while (left > 0) {
            if (searchTick > searchEnd) return finish()
            val n = trace(s, searchTick - s.tick)
            val hit = n >= s.hostIdx + searchMin && n <= s.hostIdx + searchMax
            if (hit) {
                if (curFrom >= 0 && n == curTarget) {
                    curTo = searchTick
                } else {
                    if (closeWindow()) return finish()
                    curFrom = searchTick; curTo = searchTick; curTarget = n
                }
            } else {
                if (curFrom >= 0 && closeWindow()) return finish()
                if (n < 0 && !ringAlive(s, searchTick - s.tick)) return finish()
            }
            searchTick += STEP
            left--
        }
        return false
    }

    /** Files the window just walked; true when it is wide enough to stop looking. */
    private fun closeWindow(): Boolean {
        if (curFrom < 0) return false
        val width = curTo - curFrom + STEP
        if (width > bestWidth) { bestWidth = width; bestFrom = curFrom; bestTo = curTo; bestTarget = curTarget }
        curFrom = -1
        return bestWidth >= searchWide
    }

    private fun finish(): Boolean {
        closeWindow()
        searching = false
        winFromTick = bestFrom
        winToTick = bestTo
        winTarget = bestTarget
        return true
    }

    private fun ringAlive(s: SimSnapshot, afterTicks: Int): Boolean {
        val ring = s.ringR - kap.toLong() * afterTicks
        return ring > s.ringCore + fxOf(Tuning.DELTA_U)
    }

    /** Milliseconds per sim tick. */
    val tickMs: Float get() = 1000f / Tuning.HZ

    companion object {
        const val MAX_PTS = 110
        const val STRIDE = 5
        private const val INV = 1f / 65536f
        const val STEP = 3
    }
}
