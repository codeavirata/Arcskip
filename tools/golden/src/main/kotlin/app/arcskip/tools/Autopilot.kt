package app.arcskip.tools

import app.arcskip.sim.Sim
import app.arcskip.sim.Tuning
import app.arcskip.sim.fx.*

/**
 * A test bot that plays the sim through its public state. It is used for coverage runs and golden vectors,
 * never in the shipped game. Integer arithmetic only, so a bot run is itself reproducible.
 *
 * It looks one tick ahead, aims the tangent at a target planet, checks the straight line against the current
 * hazard poses and releases when both are fine.
 */
class Autopilot(
    private val preferSkip: Boolean = false,
    private val waitForSweet: Boolean = false,
    /** Tolerance as a percentage of the target's ring radius (lower = more precise, more waiting). */
    private val tolerancePct: Int = 60,
    /** Candidate offsets tried in order, as planet indices ahead of the host. */
    private val offsets: IntArray = if (preferSkip) intArrayOf(3, 2, 1) else intArrayOf(1),
) {
    fun decide(s: Sim): Boolean {
        return when (s.state) {
            Sim.ORBITING -> orbiting(s)
            Sim.RIDING -> riding(s)
            else -> false
        }
    }

    private fun riding(s: Sim): Boolean {
        if (s.rideTicks >= Tuning.RIDE_MAX_TICKS - 2) return true
        for (k in 1..4) {
            val slot = (s.hostIdx + k) and (Sim.PCAP - 1)
            if (s.pIdx[slot] == s.hostIdx + k && iabs(s.pX[slot] - s.orbX) < fx(24)) return true
        }
        return false
    }

    private fun orbiting(s: Sim): Boolean {
        // predicted pose at the tick the tap would be consumed
        val kap = if (s.fever) s.hostKappa * Tuning.FEVER_NUM / Tuning.FEVER_DEN else s.hostKappa
        val r1 = s.ringR - fxMul(kap, s.timeScale)
        val d = fxMul((s.hostVt.toLong() * INV_TWO_PI_Q32 / r1).toInt(), s.timeScale)
        val th = s.theta + s.hostSigma * d
        val px = s.hostX + mulQ30(r1, Trig.cosQ30(th))
        val py = mulQ30(r1, Trig.sinQ30(th))
        val inArc = s.hostSweetOn && angleDiffAbs(th, s.hostSweetCentre) <= Tuning.SWEET_HALF

        if (waitForSweet && s.hostSweetOn && !inArc) {
            val life = s.ringR - s.hostRcore - fx(Tuning.DELTA_U)
            // keep waiting for the arc only while a throw from here would work in principle; otherwise fall through
            if (life > fx(30) && lands(s, px, py, th, false, 100)) return false
        }
        return lands(s, px, py, th, inArc, tolerancePct)
    }

    /**
     * Throws the orb in imagination from (px, py) with the release angle [th] and flies it with the same pull the sim applies (the planet it
     * left and the next four planets), step by step. True when the first planet ring it enters is one of the wanted [offsets], close enough
     * to that planet's centre, and the path stays clear of the asteroids where they are now.
     */
    private fun lands(s: Sim, px: Int, py: Int, th: Int, sweet: Boolean, tolPct: Int): Boolean {
        val spd = if (sweet) Tuning.SWEET_LAUNCH_TICK else Tuning.LAUNCH_TICK
        var vx = -s.hostSigma * mulQ30(spd, Trig.sinQ30(th))
        var vy = s.hostSigma * mulQ30(spd, Trig.cosQ30(th))
        var x = px
        var y = py
        // s5: the orbit's rotation becomes spin at release, exactly as in Sim.release (the ring radius here is the one at the throw)
        val kap = if (s.fever) s.hostKappa * Tuning.FEVER_NUM / Tuning.FEVER_DEN else s.hostKappa
        val r1 = s.ringR - fxMul(kap, s.timeScale)
        val rate = fxMul((s.hostVt.toLong() * INV_TWO_PI_Q32 / r1).toInt(), s.timeScale)
        var spin = s.hostSigma * ((rate.toLong() * Tuning.SPIN_NUM / Tuning.SPIN_DEN * TWO_PI_Q16) shr 32).toInt()
        val margin = fx(26)
        for (step in 0 until Tuning.FLIGHT_MAX_TICKS) {
            // the pull, as in Sim.flightTick (s11: wells and black holes first, hidden planets do not pull)
            for (i in 0 until Sim.HCAP) {
                val kind = s.hKind[i]
                if (kind != Sim.H_WELL && kind != Sim.H_HOLE) continue
                val dx = s.hX[i] - x
                val dy = s.hY[i] - y
                val d2 = lenSq(dx, dy)
                val rw = s.hR[i]
                if (d2 >= rw.toLong() * rw || d2 == 0L) continue
                val d = distFromSq(d2)
                if (d == 0) continue
                val u = fxDiv(rw - d, rw)
                val a = fxMul(fxMul(u, u), s.hSpeed[i])
                vx += (a.toLong() * dx / d).toInt()
                vy += (a.toLong() * dy / d).toInt()
            }
            vx += pullX(s, x, y, s.hostX, 0, true)
            vy += pullX(s, x, y, s.hostX, 0, false)
            for (k in 1..4) {
                val slot = (s.hostIdx + k) and (Sim.PCAP - 1)
                if (s.pIdx[slot] != s.hostIdx + k || s.hideState(slot) == 2) continue
                vx += pullX(s, x, y, s.pX[slot], s.pY[slot], true)
                vy += pullX(s, x, y, s.pX[slot], s.pY[slot], false)
            }
            if (spin != 0) {
                val ax = -fxMul(spin, vy)
                val ay = fxMul(spin, vx)
                vx += ax; vy += ay
                spin -= spin shr Tuning.SPIN_DECAY_SHIFT
            }
            x += vx
            y += vy
            for (i in 0 until Sim.HCAP) {
                val kind = s.hKind[i]
                if (kind == Sim.H_HOLE) {
                    val rc = Tuning.ORB_R + s.hAmp[i] + margin
                    if (lenSq(s.hX[i] - x, s.hY[i] - y) <= rc.toLong() * rc) return false
                    continue
                }
                if (kind != Sim.H_SINGLE && kind != Sim.H_PAIR && kind != Sim.H_BELT && kind != Sim.H_PIRATE && !(kind == Sim.H_SHOT && s.hState[i] == 1)) continue
                val rr = Tuning.ORB_R + s.hR[i] + margin
                if (lenSq(s.hX[i] - x, s.hY[i] - y) <= rr.toLong() * rr && s.shield == 0) return false
            }
            for (k in 1..4) {
                val slot = (s.hostIdx + k) and (Sim.PCAP - 1)
                if (s.pIdx[slot] != s.hostIdx + k || s.hideState(slot) == 2) continue
                val rg = s.pRg[slot]
                val d2 = lenSq(x - s.pX[slot], y - s.pY[slot])
                if (d2 <= rg.toLong() * rg) {
                    if (!offsets.contains(k)) return false
                    // how far from the planet's centre the orb is heading, sideways, as it enters the ring (as for a straight throw)
                    val v2 = lenSq(vx, vy)
                    if (v2 == 0L) return false
                    val sp = distFromSq(v2)
                    val cross = Math.abs((s.pX[slot] - x).toLong() * vy - (s.pY[slot] - y).toLong() * vx) / sp
                    return cross <= rg.toLong() * tolPct / 100
                }
            }
            if (y < Tuning.DRIFT_Y_MIN || y > Tuning.DRIFT_Y_MAX || x < Tuning.DRIFT_X_MIN || x > Tuning.DRIFT_X_MAX) return false
        }
        return false
    }

    private fun pullX(s: Sim, x: Int, y: Int, cx: Int, cy: Int, horizontal: Boolean): Int {
        val dx = cx - x
        val dy = cy - y
        val d2 = lenSq(dx, dy)
        if (d2 == 0L) return 0
        val dd = distFromSq(d2)
        if (dd == 0) return 0
        val a = Tuning.gravMag(d2)
        return (a.toLong() * (if (horizontal) dx else dy) / dd).toInt()
    }
}
