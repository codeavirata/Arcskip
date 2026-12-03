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
        val heading = th + s.hostSigma * BRAD_QUARTER

        if (waitForSweet && s.hostSweetOn) {
            val inArc = angleDiffAbs(th, s.hostSweetCentre) <= Tuning.SWEET_HALF
            val life = s.ringR - s.hostRcore - fx(Tuning.DELTA_U)
            if (!inArc && life > fx(30)) {
                // keep waiting for the arc only while a target is aligned in principle; otherwise fall through
                if (alignedTarget(s, px, py, heading, 100) >= 0) return false
            }
        }
        return alignedTarget(s, px, py, heading, tolerancePct) >= 0
    }

    private fun alignedTarget(s: Sim, px: Int, py: Int, heading: Int, tolPct: Int): Int {
        for (o in offsets) {
            val n = s.hostIdx + o
            val slot = n and (Sim.PCAP - 1)
            if (s.pIdx[slot] != n) continue
            val dx = s.pX[slot] - px
            val dy = s.pY[slot] - py
            val dist = distFromSq(lenSq(dx, dy))
            if (dist <= 0) continue
            val phi = Trig.atan2Brad(dy, dx)
            val err = angleDiffAbs(heading, phi)
            val tol = s.pRg[slot].toLong() * tolPct / 100 * INV_TWO_PI_Q32 / dist
            if (err <= tol && pathClear(s, px, py, heading, dist)) return n
        }
        return -1
    }

    private fun pathClear(s: Sim, px: Int, py: Int, heading: Int, dist: Int): Boolean {
        val cs = Trig.cosQ30(heading)
        val sn = Trig.sinQ30(heading)
        var t = fx(20)
        val margin = fx(26)
        while (t < dist) {
            val qx = px + mulQ30(t, cs)
            val qy = py + mulQ30(t, sn)
            for (i in 0 until Sim.HCAP) {
                val k = s.hKind[i]
                if (k != Sim.H_SINGLE && k != Sim.H_PAIR) continue
                val rr = Tuning.ORB_R + s.hR[i] + margin
                if (lenSq(s.hX[i] - qx, s.hY[i] - qy) <= rr.toLong() * rr) {
                    if (s.shield == 0) return false
                }
            }
            t += fx(16)
        }
        return true
    }
}
