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
            // the pull, as in Sim.flightTick (s11: wells and black holes first, hidden planets do not pull; s12: repulsors, cascades, ion gusts, EMP fields)
            var jam = false
            for (i in 0 until Sim.HCAP) {
                val kind = s.hKind[i]
                if (kind == Sim.H_ION) {
                    if (iabs(x - s.hX[i]) <= s.hAmp[i] && iabs(y - s.hY[i]) <= s.hR[i])
                        vx += mulQ30(s.hSpeed[i], Trig.sinQ30(s.hPh0[i] + ((s.hOmega[i].toLong() * s.worldClock) shr 16).toInt()))
                    continue
                }
                if (kind == Sim.H_EMP) {
                    val r = s.hR[i]
                    if (s.cycleOf(i) < Tuning.EMP_ACTIVE && lenSq(s.hX[i] - x, s.hY[i] - y) <= r.toLong() * r) jam = true
                    continue
                }
                if (kind != Sim.H_WELL && kind != Sim.H_HOLE && kind != Sim.H_REPEL && kind != Sim.H_CASC) continue
                val dx = s.hX[i] - x
                val dy = s.hY[i] - y
                val d2 = lenSq(dx, dy)
                val rw = s.hR[i]
                if (d2 >= rw.toLong() * rw || d2 == 0L) continue
                val d = distFromSq(d2)
                if (d == 0) continue
                val u = fxDiv(rw - d, rw)
                var a = fxMul(fxMul(u, u), s.hSpeed[i])
                if (kind == Sim.H_CASC) a = fxMul(a, s.cascGain(i))
                vx += (a.toLong() * dx / d).toInt()
                vy += (a.toLong() * dy / d).toInt()
            }
            if (!jam) {
                vx += pullX(s, x, y, s.hostX, 0, true)
                vy += pullX(s, x, y, s.hostX, 0, false)
                for (k in 1..4) {
                    val slot = (s.hostIdx + k) and (Sim.PCAP - 1)
                    if (s.pIdx[slot] != s.hostIdx + k || s.hideState(slot) == 2) continue
                    vx += pullX(s, x, y, s.pX[slot], s.pY[slot], true)
                    vy += pullX(s, x, y, s.pX[slot], s.pY[slot], false)
                }
            }
            if (spin != 0 && !jam) {
                val ax = -fxMul(spin, vy)
                val ay = fxMul(spin, vx)
                vx += ax; vy += ay
                spin -= spin shr Tuning.SPIN_DECAY_SHIFT
            }
            x += vx
            y += vy
            for (i in 0 until Sim.HCAP) {
                val kind = s.hKind[i]
                if (kind == Sim.H_HOLE || kind == Sim.H_CASC) {
                    val rc = Tuning.ORB_R + s.hAmp[i] + margin
                    if (lenSq(s.hX[i] - x, s.hY[i] - y) <= rc.toLong() * rc) return false
                    continue
                }
                if (kind == Sim.H_NONE || kind == Sim.H_WELL || kind == Sim.H_COMET || kind == Sim.H_ION || kind == Sim.H_EMP || kind == Sim.H_REPEL) continue
                if (s.shield == 0 && shapeHit(s, i, x, y, margin, step)) return false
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

    // predicted pose of the hazard being tested, at [n] ticks from now (full speed): where it is, which way it points, where it is in its cycle
    private var qx = 0
    private var qy = 0
    private var qa = 0
    private var qc = 0

    private fun predict(s: Sim, i: Int, n: Int) {
        val ph = s.hPh0[i] + (((s.hOmega[i].toLong() * (s.worldClock + n.toLong() * ONE)) shr 16)).toInt()
        qx = s.hX[i]; qy = s.hY[i]; qa = s.hAng[i]; qc = ph ushr 20
        when (s.hKind[i]) {
            Sim.H_SINGLE, Sim.H_PIRATE -> qx = s.hX0[i] + mulQ30(s.hAmp[i], Trig.sinQ30(ph))
            Sim.H_PAIR -> { qx = s.hX0[i] + mulQ30(s.hAmp[i], Trig.cosQ30(ph)); qy = s.hY0[i] + mulQ30(s.hAmp[i], Trig.sinQ30(ph)) }
            Sim.H_MINE -> { qx = s.hX0[i] + mulQ30(s.hAmp[i], Trig.cosQ30(ph)); qy = s.hY0[i] + mulQ30(s.hSpeed[i], Trig.sinQ30(ph)) }
            Sim.H_GATE -> qx = s.hX0[i] + s.hDir[i] * (s.hSpeed[i] + (s.hAmp[i] + mulQ30(s.hAmp[i], Trig.sinQ30(ph))) / 2)
            Sim.H_RICO -> qx = s.hX0[i] + mulQ30(s.hAmp[i], Trig.sinQ30(ph))
            Sim.H_RING, Sim.H_TETHER -> qa = ph
            Sim.H_BEACON -> qa = s.hDir[i] + mulQ30(s.hAmp[i], Trig.sinQ30(ph))
            Sim.H_BELT, Sim.H_COMET -> { /* sliding: the bot keeps these static, as before */ }
        }
    }

    /** True when the orb at (x, y), [n] ticks into the throw, would touch hazard [i] (a round hazard, a ring, a beam, a cone, a bar). Plates are treated as solid. */
    private fun shapeHit(s: Sim, i: Int, x: Int, y: Int, margin: Int, n: Int): Boolean {
        val kind = s.hKind[i]
        val ob = Tuning.ORB_R + margin
        predict(s, i, n)
        when (kind) {
            Sim.H_SINGLE, Sim.H_PAIR, Sim.H_BELT, Sim.H_PIRATE, Sim.H_MINE, Sim.H_GATE -> {
                val rr = ob + s.hR[i]
                return lenSq(qx - x, qy - y) <= rr.toLong() * rr
            }
            Sim.H_SHOT -> {
                if (s.hState[i] != 1) return false
                val rr = ob + s.hR[i]
                return lenSq(qx - x, qy - y) <= rr.toLong() * rr
            }
            Sim.H_RING -> {
                val dx = x - qx
                val dy = y - qy
                val d = distFromSq(lenSq(dx, dy))
                if (iabs(d - s.hAmp[i]) > s.hR[i] + ob) return false
                return angleDiffAbs(Trig.atan2Brad(dy, dx), qa) > Tuning.RING_GAP_HALF - Tuning.ONE_DEGREE_BRAD * 6L
            }
            Sim.H_FLARE -> {
                if (qc < Tuning.FLARE_TEL || qc >= Tuning.FLARE_TEL + Tuning.FLARE_BURST) return false
                val u = ((qc - Tuning.FLARE_TEL) shl 16) / Tuning.FLARE_BURST
                val rb = s.hR[i] + fxMul(s.hAmp[i], u)
                val d = distFromSq(lenSq(x - qx, y - qy))
                return iabs(d - rb) <= fx(Tuning.FLARE_BAND_U) + ob
            }
            Sim.H_TETHER -> {
                frame(qx, qy, qa, x, y)
                val along = fAlong
                val perp = fPerp
                val half = s.hAmp[i]
                val rb = ob + fx(Tuning.TETHER_W_U)
                val ac = if (along < -half) -half else if (along > half) half else along
                if (lenSq(along - ac, perp) <= rb.toLong() * rb) return true
                val rn = ob + s.hR[i]
                return lenSq(along - half, perp) <= rn.toLong() * rn || lenSq(along + half, perp) <= rn.toLong() * rn
            }
            Sim.H_BEACON -> {
                val rn = ob + s.hR[i]
                if (lenSq(x - qx, y - qy) <= rn.toLong() * rn) return true
                frame(qx, qy, qa, x, y)
                val along = fAlong
                val perp = fPerp
                if (along < 0 || along > s.hSpeed[i]) return false
                return iabs(perp) <= fxMul(along, Tuning.BEACON_TAN_Q16) + ob
            }
            Sim.H_PHASE, Sim.H_RICO -> {
                if (kind == Sim.H_PHASE && qc >= Tuning.PHASE_SOLID) return false
                frame(qx, qy, s.hAng[i], x, y)
                val along = fAlong
                val perp = fPerp
                val half = s.hR[i]
                val ac = if (along < -half) -half else if (along > half) half else along
                val rb = ob + fx(if (kind == Sim.H_PHASE) Tuning.PHASE_W_U else Tuning.RICO_T_U + 6)
                return lenSq(along - ac, perp) <= rb.toLong() * rb
            }
        }
        return false
    }

    // result of [frame]; fields rather than a Pair, so the bot allocates nothing
    private var fAlong = 0
    private var fPerp = 0

    /** Puts the point (x, y) in the frame of a hazard at (cx, cy) heading [ang]: [fAlong] its heading and [fPerp] across it. */
    private fun frame(cx: Int, cy: Int, ang: Int, x: Int, y: Int) {
        val c = Trig.cosQ30(ang)
        val sn = Trig.sinQ30(ang)
        val rx = x - cx
        val ry = y - cy
        fAlong = mulQ30(rx, c) + mulQ30(ry, sn)
        fPerp = mulQ30(ry, c) - mulQ30(rx, sn)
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
