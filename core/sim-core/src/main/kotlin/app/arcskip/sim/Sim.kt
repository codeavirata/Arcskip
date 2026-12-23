package app.arcskip.sim

import app.arcskip.sim.Tuning.CORRIDOR_W_U
import app.arcskip.sim.fx.*
import app.arcskip.sim.rng.Rng
import app.arcskip.sim.rng.hashN

/**
 * The deterministic Arcskip simulation. Integer arithmetic only; all state is preallocated, so [step]
 * allocates nothing. A run is a pure function of (seed, mode, accepted tap ticks, revive ticks).
 *
 * Canonical tick order (section 4.10 of the design doc) is implemented in [step].
 */
class Sim {
    companion object {
        const val ORBITING = 0
        const val FLYING = 1
        const val RIDING = 2
        const val DEAD = 3

        const val WHY_NONE = 0
        const val WHY_AST = 1
        const val WHY_DRIFT = 2
        const val WHY_COLL = 3
        const val WHY_CAP = 4

        const val MODE_FREE = 0
        const val MODE_DAILY = 1

        const val PCAP = 8
        const val HCAP = 24
        const val MAX_TAPS = 4096
        const val EV_CAP = 128

        const val H_NONE = 0
        const val H_SINGLE = 1
        const val H_PAIR = 2
        const val H_WELL = 3
        const val H_COMET = 4
        /** s11, sectors 11+: a belt of rocks sliding across the flight line in one or two rows (each rock is a solid hazard). */
        const val H_BELT = 5
        /** s11, sectors 21+: a black hole. Pulls hard inside its radius; the core kills, shield or not. */
        const val H_HOLE = 6
        /** s11, sectors 31+: a pirate ship that patrols a gap, charges and fires a cannonball at the orb while it is in that gap. Solid. */
        const val H_PIRATE = 7
        /** s11: the cannonball of a pirate (its slot is reserved with the ship). Idle (hState 0) until fired; solid while in flight (hState 1). */
        const val H_SHOT = 8
        /** s12, world 1: a debris ring around the planet ahead, with a 120 degree gap that turns. Lethal everywhere on the band except the gap. */
        const val H_RING = 9
        /** s12, world 1: a solar flare. A ring closes on the planet ahead (telegraph), then a lethal ring bursts outward from it. */
        const val H_FLARE = 10
        /** s12, world 1: a drift mine, a solid ball on a slow ellipse. */
        const val H_MINE = 11
        /** s12, world 2: two nodes joined by a laser beam, turning about their middle. Beam and nodes are solid. */
        const val H_TETHER = 12
        /** s12, world 2: a lighthouse whose 18 degree cone sweeps across the flight line. The cone is solid. */
        const val H_BEACON = 13
        /** s12, world 2: two pylons that slide apart and together (one slot each, hDir = -1 or 1). Solid. */
        const val H_GATE = 14
        /** s12, world 3: an EMP field that comes and goes. Inside it the planets stop pulling, the spin stops bending the throw and a shield is stripped. Not lethal. */
        const val H_EMP = 15
        /** s12, world 3: a tilted plate that slides side to side and bounces the orb off. Not lethal. */
        const val H_RICO = 16
        /** s12, world 4: an ion storm: a wide, short band in which a gust pushes the orb sideways, left then right. Not lethal. */
        const val H_ION = 17
        /** s12, world 4: a bar that is solid for just over half of its cycle and a ghost for the rest. */
        const val H_PHASE = 18
        /** s12, world 4: a magnet that pushes the orb away (a well with the opposite sign). */
        const val H_REPEL = 19
        /** s12, world 5: one of three small black holes, each pulling in a wave and each with a lethal core. */
        const val H_CASC = 20

        const val M_NONE = 0
        const val M_DRIFT = 1
        const val M_PULSE = 2
        /** s11, sectors 21+: a hide-and-seek planet. It fades out for a third of its cycle and cannot be captured (or pull) while hidden. */
        const val M_HIDE = 3

        const val EV_LOCK = 1 // a = planet index, b = 1 if skip
        const val EV_RELEASE = 2 // a = 1 if sweet spot
        const val EV_NEAR_MISS = 3
        const val EV_SHIELD_BREAK = 4
        const val EV_DEATH = 5 // a = why
        const val EV_FEVER_ON = 6
        const val EV_FEVER_OFF = 7
        const val EV_TIER = 8 // a = new tier
        const val EV_COMET_RIDE = 9
        const val EV_REVIVE = 10
        const val EV_SCORE = 11 // a = points, b = total
        const val EV_PIRATE_FIRE = 12 // a = hazard slot of the ship
        const val EV_HOLE_DEATH = 13 // the orb fell into a black hole
        const val EV_RICOCHET = 14 // a = hazard slot of the plate

        fun whyName(w: Int): String = when (w) {
            WHY_AST -> "AST"
            WHY_DRIFT -> "DRIFT"
            WHY_COLL -> "COLL"
            WHY_CAP -> "CAP"
            else -> "NONE"
        }
    }

    // ---- run state ---------------------------------------------------------------------------------------
    @JvmField var seed = 0L
    @JvmField var mode = MODE_FREE
    @JvmField var tick = 0
    /** Q16.16 ticks of world time; advances by the time scale each tick. */
    @JvmField var worldClock = 0L
    @JvmField var state = ORBITING
    @JvmField var endWhy = WHY_NONE
    @JvmField var score = 0
    @JvmField var streak = 0
    @JvmField var maxStreak = 0
    @JvmField var catches = 0
    @JvmField var fever = false
    @JvmField var shield = 0
    @JvmField var reviveCount = 0
    @JvmField var tier = 0
    @JvmField var yOrigin = 0L
    /** Run statistics for the report screen. Not part of the state hash: they never feed back into the run. */
    @JvmField var releases = 0
    @JvmField var sweetReleases = 0
    /** The kind of hazard that ended the run (H_SINGLE ... H_SHOT), or 0 for a drift, a collapsed ring or the run cap. */
    @JvmField var killKind = 0

    // ---- time scale -----------------------------------------------------------------------------------------
    @JvmField var timeScale = ONE
    @JvmField var hitStop = 0
    @JvmField var slowmo = 0

    // ---- orb --------------------------------------------------------------------------------------------------
    @JvmField var orbX = 0
    @JvmField var orbY = 0
    @JvmField var prevOrbX = 0
    @JvmField var prevOrbY = 0
    @JvmField var velX = 0
    /** s5: turn rate of the flying orb's heading in Q16 radians per tick (positive = clockwise on screen). Set at release from the orbit, decays in flight. */
    @JvmField var spin = 0
    @JvmField var velY = 0
    @JvmField var flightTicks = 0
    @JvmField var rideTicks = 0
    @JvmField var rideSlot = -1

    // ---- host / orbit -----------------------------------------------------------------------------------------
    @JvmField var hostIdx = 0
    @JvmField var hostSlot = 0
    @JvmField var hostX = 0
    @JvmField var hostSigma = -1
    @JvmField var hostVt = 0
    @JvmField var hostKappa = 0
    @JvmField var hostRcore = 0
    @JvmField var hostR0 = 0
    @JvmField var hostTheta0 = 0
    @JvmField var hostSweetOn = false
    @JvmField var hostSweetCentre = 0
    @JvmField var ringR = 0
    @JvmField var theta = 0

    // ---- planets (slot = index and 7) -------------------------------------------------------------------------------
    @JvmField val pIdx = IntArray(PCAP)
    @JvmField val pX0 = IntArray(PCAP)
    @JvmField val pY0 = IntArray(PCAP)
    @JvmField val pKind = IntArray(PCAP)
    @JvmField val pRev = IntArray(PCAP)
    @JvmField val pR0 = IntArray(PCAP)
    @JvmField val pRcore = IntArray(PCAP)
    @JvmField val pVt = IntArray(PCAP)
    @JvmField val pKappa = IntArray(PCAP)
    @JvmField val pAmp = IntArray(PCAP)
    @JvmField val pOmega = IntArray(PCAP)
    @JvmField val pPh0 = IntArray(PCAP)
    @JvmField val pSweet = IntArray(PCAP)
    @JvmField val pJit = IntArray(PCAP)
    @JvmField val pNear = IntArray(PCAP)
    @JvmField val pX = IntArray(PCAP)
    @JvmField val pY = IntArray(PCAP)
    @JvmField val pRg = IntArray(PCAP)
    @JvmField val pPrevX = IntArray(PCAP)
    @JvmField val pPrevY = IntArray(PCAP)

    // ---- hazards -------------------------------------------------------------------------------------------------------
    @JvmField val hKind = IntArray(HCAP)
    @JvmField val hGap = IntArray(HCAP)
    @JvmField val hX0 = IntArray(HCAP)
    @JvmField val hY0 = IntArray(HCAP)
    @JvmField val hR = IntArray(HCAP)
    @JvmField val hAmp = IntArray(HCAP)
    @JvmField val hOmega = IntArray(HCAP)
    @JvmField val hPh0 = IntArray(HCAP)
    @JvmField val hDir = IntArray(HCAP)
    @JvmField val hSpeed = IntArray(HCAP)
    @JvmField val hState = IntArray(HCAP)
    @JvmField val hX = IntArray(HCAP)
    @JvmField val hY = IntArray(HCAP)
    @JvmField val hPrevX = IntArray(HCAP)
    @JvmField val hPrevY = IntArray(HCAP)
    /** s12: derived each tick from the world clock (not hashed): the heading of a turning hazard in Brad, and its hub (the centre it turns about). */
    @JvmField val hAng = IntArray(HCAP)
    @JvmField val hCx = IntArray(HCAP)
    @JvmField val hCy = IntArray(HCAP)

    // ---- generation cursor ------------------------------------------------------------------------------------------------
    @JvmField var spawned = -1
    @JvmField var lastX = 0
    @JvmField var lastY = 0
    @JvmField val rng = Rng()

    // ---- replay recorder ------------------------------------------------------------------------------------------------------
    @JvmField val tapTicks = IntArray(MAX_TAPS)
    @JvmField var tapCount = 0
    @JvmField val reviveTicks = IntArray(Tuning.MAX_REVIVES)
    @JvmField var reviveLogged = 0

    // ---- events -----------------------------------------------------------------------------------------------------------------
    @JvmField val evType = IntArray(EV_CAP)
    @JvmField val evA = IntArray(EV_CAP)
    @JvmField val evB = IntArray(EV_CAP)
    @JvmField val evTick = IntArray(EV_CAP)
    @JvmField var evCount = 0
    @JvmField var evDropped = 0

    private var hacc = 0

    // =========================================================================================================
    // lifecycle
    // =========================================================================================================

    /**
     * Start a run. [startIndex] and [startScore] exist for tests and golden vectors only: they fast-forward
     * the host to a later planet so that higher tiers can be exercised without playing there. Production
     * runs always use the defaults.
     */
    @JvmOverloads
    fun reset(seed: Long, mode: Int, startIndex: Int = 0, startScore: Int = 0) {
        this.seed = seed
        this.mode = mode
        tick = 0
        worldClock = 0L
        state = ORBITING
        endWhy = WHY_NONE
        score = startScore
        streak = 0
        maxStreak = 0
        catches = 0
        fever = false
        shield = 0
        reviveCount = 0
        releases = 0
        sweetReleases = 0
        killKind = 0
        yOrigin = 0L
        timeScale = ONE
        hitStop = 0
        slowmo = 0
        velX = 0
        velY = 0
        spin = 0
        flightTicks = 0
        rideTicks = 0
        rideSlot = -1
        spawned = -1
        lastX = 0
        lastY = 0
        tapCount = 0
        reviveLogged = 0
        evCount = 0
        evDropped = 0
        for (i in 0 until PCAP) {
            pIdx[i] = -1
            pKind[i] = M_NONE
            pNear[i] = 0
        }
        for (i in 0 until HCAP) {
            hKind[i] = H_NONE
            hState[i] = 0
        }
        tier = Tuning.tierOf(if (mode == MODE_DAILY) 0 else score)

        spawnPlanet(0)
        while (spawned < 4) spawnPlanet(spawned + 1)
        updatePoses()
        enterHost(0, 0, pRg[0], startTheta(0), false)
        var i = 1
        while (i <= startIndex) {
            while (spawned < i + 4) spawnPlanet(spawned + 1)
            updatePoses()
            val slot = i and (PCAP - 1)
            enterHost(i, slot, pRg[slot], startTheta(i), false)
            i++
        }
        tier = Tuning.tierOf(if (mode == MODE_DAILY) startIndex else score)
        savePrev()
    }

    private fun startTheta(n: Int): Int = hashN(seed, n, Tuning.SALT_START).toInt()

    // =========================================================================================================
    // the tick
    // =========================================================================================================

    /**
     * Advance one fixed tick. [tapPending] is the TapLatch contents. Returns true when the tap was consumed
     * (accepted, or ignored because the orb was in a state where taps do nothing); false when it must stay
     * latched (hit-stop) or when there was no tap. Accepted taps are recorded in [tapTicks].
     */
    fun step(tapPending: Boolean): Boolean {
        if (state == DEAD) return false
        val tapNow = tapPending && hitStop == 0
        updateTimeScale()
        worldClock += timeScale
        savePrev()
        stepPirates()
        updatePoses()

        when (state) {
            ORBITING -> orbitTick(tapNow)
            FLYING -> flightTick()
            RIDING -> rideTick(tapNow)
        }
        if (state == FLYING || state == RIDING) {
            testAsteroids()
            if (state != DEAD && state == FLYING) testComets()
            if (state != DEAD) testCapture()
            if (state == FLYING || state == RIDING) {
                testDrift()
                if (state != DEAD) updateNearMiss()
            }
        }
        if (state == ORBITING && ringR <= hostRcore + fx(Tuning.DELTA_U)) die(WHY_COLL)

        tick++
        if (state != DEAD && tick >= Tuning.RUN_CAP_TICKS) die(WHY_CAP)
        return tapNow
    }

    private fun updateTimeScale() {
        if (hitStop > 0) {
            timeScale = 0
            hitStop--
        } else if (slowmo > 0) {
            timeScale = slowmoScale(slowmo - 1)
            slowmo++
            if (slowmo > Tuning.SLOWMO_TOTAL) slowmo = 0
        } else {
            timeScale = ONE
        }
    }

    private fun slowmoScale(k: Int): Int {
        val half = ONE / 2
        return if (k < Tuning.SLOWMO_EASE) {
            ONE - ((k + 1) * half) / Tuning.SLOWMO_EASE
        } else if (k < Tuning.SLOWMO_EASE + Tuning.SLOWMO_HOLD) {
            half
        } else {
            half + ((k - Tuning.SLOWMO_EASE - Tuning.SLOWMO_HOLD + 1) * half) / Tuning.SLOWMO_EASE
        }
    }

    private fun savePrev() {
        prevOrbX = orbX
        prevOrbY = orbY
        for (i in 0 until PCAP) {
            pPrevX[i] = pX[i]
            pPrevY[i] = pY[i]
        }
        for (i in 0 until HCAP) {
            hPrevX[i] = hX[i]
            hPrevY[i] = hY[i]
        }
    }

    private fun phase(ph0: Int, omega: Int): Int = ph0 + ((omega.toLong() * worldClock) shr 16).toInt()

    private fun updatePoses() {
        for (i in 0 until PCAP) {
            if (pIdx[i] < 0) continue
            var x = pX0[i]
            var rg = pR0[i]
            when (pKind[i]) {
                M_DRIFT -> x += mulQ30(pAmp[i], Trig.sinQ30(phase(pPh0[i], pOmega[i])))
                M_PULSE -> rg += mulQ30(pAmp[i], Trig.sinQ30(phase(pPh0[i], pOmega[i])))
            }
            pX[i] = x
            pY[i] = pY0[i]
            pRg[i] = rg
        }
        val span = fx(Tuning.COMET_SPAN_U).toLong()
        for (i in 0 until HCAP) {
            hAng[i] = 0
            when (hKind[i]) {
                H_SINGLE -> {
                    hX[i] = hX0[i] + mulQ30(hAmp[i], Trig.sinQ30(phase(hPh0[i], hOmega[i])))
                    hY[i] = hY0[i]
                }
                H_PAIR -> {
                    val ph = phase(hPh0[i], hOmega[i])
                    hX[i] = hX0[i] + mulQ30(hAmp[i], Trig.cosQ30(ph))
                    hY[i] = hY0[i] + mulQ30(hAmp[i], Trig.sinQ30(ph))
                    hAng[i] = ph
                    hCx[i] = hX0[i]
                    hCy[i] = hY0[i]
                }
                H_WELL, H_EMP, H_ION, H_REPEL, H_CASC -> {
                    hX[i] = hX0[i]
                    hY[i] = hY0[i]
                }
                H_RING, H_FLARE -> {
                    // planet-centred: follows the planet the hazard guards, which may drift
                    val g = hGap[i] + 1
                    val s = g and (PCAP - 1)
                    if (pIdx[s] == g) {
                        hX[i] = pX[s]
                        hY[i] = pY[s]
                    } else {
                        hX[i] = hX0[i]
                        hY[i] = hY0[i]
                    }
                    hAng[i] = phase(hPh0[i], hOmega[i])
                }
                H_MINE -> {
                    val ph = phase(hPh0[i], hOmega[i])
                    hX[i] = hX0[i] + mulQ30(hAmp[i], Trig.cosQ30(ph))
                    hY[i] = hY0[i] + mulQ30(hSpeed[i], Trig.sinQ30(ph))
                }
                H_TETHER -> {
                    hX[i] = hX0[i]
                    hY[i] = hY0[i]
                    hAng[i] = phase(hPh0[i], hOmega[i])
                }
                H_BEACON -> {
                    hX[i] = hX0[i]
                    hY[i] = hY0[i]
                    hAng[i] = hDir[i] + mulQ30(hAmp[i], Trig.sinQ30(phase(hPh0[i], hOmega[i])))
                }
                H_GATE -> {
                    val ph = phase(hPh0[i], hOmega[i])
                    val off = hSpeed[i] + (hAmp[i] + mulQ30(hAmp[i], Trig.sinQ30(ph))) / 2
                    hX[i] = hX0[i] + hDir[i] * off
                    hY[i] = hY0[i]
                    hCx[i] = hX0[i]
                    hCy[i] = hY0[i]
                }
                H_RICO -> {
                    hX[i] = hX0[i] + mulQ30(hAmp[i], Trig.sinQ30(phase(hPh0[i], hOmega[i])))
                    hY[i] = hY0[i]
                    hAng[i] = hSpeed[i]
                }
                H_PHASE -> {
                    hX[i] = hX0[i]
                    hY[i] = hY0[i]
                    hAng[i] = hSpeed[i]
                }
                H_COMET, H_BELT -> {
                    val off = ((((hSpeed[i].toLong() * worldClock) shr 16) + hPh0[i]) % span).toInt()
                    hX[i] = if (hDir[i] > 0) Tuning.DRIFT_X_MIN + off else Tuning.DRIFT_X_MAX - off
                    hY[i] = hY0[i]
                }
                H_HOLE, H_SHOT -> {
                    hX[i] = hX0[i]
                    hY[i] = hY0[i]
                }
                H_PIRATE -> {
                    hX[i] = hX0[i] + mulQ30(hAmp[i], Trig.sinQ30(phase(hPh0[i], hOmega[i])))
                    hY[i] = hY0[i]
                }
            }
            if (hKind[i] != H_PAIR && hKind[i] != H_GATE) {
                hCx[i] = hX[i]
                hCy[i] = hY[i]
            }
        }
    }

    /** s12: where hazard [i] is in its cycle, 0 to 4095 (the top 12 bits of its phase). Used by flares, EMP fields, ion storms, phase barriers and cascades. */
    fun cycleOf(i: Int): Int = phase(hPh0[i], hOmega[i]) ushr 20
    /** s11: 0 = the planet in [slot] is solid, 1 = it is about to vanish (flickers), 2 = it is hidden (cannot be captured and has no pull). */
    fun hideState(slot: Int): Int {
        if (pKind[slot] != M_HIDE) return 0
        val q = phase(pPh0[slot], pOmega[slot]) ushr 20
        return if (q >= Tuning.HIDE_FROM) 2 else if (q >= Tuning.HIDE_WARN) 1 else 0
    }

    /**
     * s11: pirates. A ship counts up while the orb sits on, or flies from, the planet just before its gap; when the count reaches its
     * period it fires one cannonball at where the orb will be. Cannonballs fly straight, in sim time, and die at the edge of the field
     * or after a fixed life. Runs before [updatePoses], so the new pose of everything follows from this tick's state.
     */
    private fun stepPirates() {
        for (i in 0 until HCAP) {
            val k = hKind[i]
            if (k == H_SHOT && hState[i] == 1) {
                hX0[i] += fxMul(hAmp[i], timeScale)
                hY0[i] += fxMul(hOmega[i], timeScale)
                if (timeScale > 0 && --hSpeed[i] <= 0) hState[i] = 0
                else if (hX0[i] < Tuning.DRIFT_X_MIN || hX0[i] > Tuning.DRIFT_X_MAX || hY0[i] < Tuning.DRIFT_Y_MIN || hY0[i] > Tuning.DRIFT_Y_MAX) hState[i] = 0
            } else if (k == H_PIRATE) {
                val j = hDir[i]
                if (j < 0 || hKind[j] != H_SHOT || hGap[j] != hGap[i] || hState[j] != 0) continue
                if (hostIdx != hGap[i] || (state != ORBITING && state != FLYING)) continue
                if (timeScale > 0) hState[i]++
                if (hState[i] < hSpeed[i]) continue
                hState[i] = 0
                // aim a little ahead of a flying orb, straight at a waiting one
                val v = Tuning.SHOT_TICK
                val dx0 = orbX - hX[i]
                val dy0 = orbY - hY[i]
                val d0 = distFromSq(lenSq(dx0, dy0))
                if (d0 <= 0) continue
                val lead = (d0.toLong() / v).toInt().coerceIn(0, 80)
                val tx = orbX + (if (state == FLYING) velX * lead else 0)
                val ty = orbY + (if (state == FLYING) velY * lead else 0)
                val dx = tx - hX[i]
                val dy = ty - hY[i]
                val d = distFromSq(lenSq(dx, dy))
                if (d <= 0) continue
                hState[j] = 1
                hX0[j] = hX[i]
                hY0[j] = hY[i]
                hAmp[j] = (v.toLong() * dx / d).toInt()
                hOmega[j] = (v.toLong() * dy / d).toInt()
                hSpeed[j] = Tuning.SHOT_LIFE_TICKS
                emit(EV_PIRATE_FIRE, i, 0)
            }
        }
    }

    // ---- orbiting -------------------------------------------------------------------------------------------------

    /**
     * s10: the best-throw arc points at where the next planet will be when the orb gets there. The release angle that sends a tangent
     * throw through a point at distance D from the host, from a ring of radius R, is  theta = phi - sigma * acos(R / D)  (phi is the
     * bearing of that point). The point is the next planet's pose a flight-time ahead, so a drifting planet is led, not chased.
     */
    private fun refreshSweet() {
        if (!hostSweetOn) { hostSweetCentre = 0; return }
        val ns = (hostIdx + 1) and (PCAP - 1)
        var tx = pX[ns]
        val ty = pY[ns]
        val dx0 = tx - hostX
        val d0 = distFromSq(lenSq(dx0, ty))
        val flight = (d0.toLong() / Tuning.SWEET_LAUNCH_TICK.coerceAtLeast(1)).toInt()
        if (pKind[ns] == M_DRIFT) {
            val wc = worldClock + flight.toLong() * ONE
            tx = pX0[ns] + mulQ30(pAmp[ns], Trig.sinQ30(pPh0[ns] + ((pOmega[ns].toLong() * wc) shr 16).toInt()))
        }
        val dx = tx - hostX
        val d2 = lenSq(dx, ty)
        val r = ringR.toLong()
        val tangent = if (d2 > r * r) isqrt(d2 - r * r).toInt() else 0
        val phi = Trig.atan2Brad(ty, dx)
        hostSweetCentre = phi - hostSigma * (Trig.atan2Brad(tangent, ringR) + Tuning.SWEET_BIAS) + pJit[hostSlot]
    }

    private fun orbitTick(tapNow: Boolean) {
        val kap = if (fever) hostKappa * Tuning.FEVER_NUM / Tuning.FEVER_DEN else hostKappa
        ringR -= fxMul(kap, timeScale)
        refreshSweet()
        val d = fxMul((hostVt.toLong() * INV_TWO_PI_Q32 / ringR).toInt(), timeScale)
        spin = 0
        theta += hostSigma * d
        placeOnRing()
        if (tapNow) release()
    }

    private fun placeOnRing() {
        orbX = hostX + mulQ30(ringR, Trig.cosQ30(theta))
        orbY = mulQ30(ringR, Trig.sinQ30(theta))
    }

    private fun release() {
        val sweet = hostSweetOn && angleDiffAbs(theta, hostSweetCentre) <= Tuning.SWEET_HALF
        val spd = if (sweet) Tuning.SWEET_LAUNCH_TICK else Tuning.LAUNCH_TICK
        velX = -hostSigma * mulQ30(spd, Trig.sinQ30(theta))
        velY = hostSigma * mulQ30(spd, Trig.cosQ30(theta))
        // s5: the orbit's rotation is carried into the throw as spin. d(turns Q32) -> radians Q16 is * 2*pi*65536 / 2^32.
        val rate = fxMul((hostVt.toLong() * INV_TWO_PI_Q32 / ringR).toInt(), timeScale) // orbit advance per tick, Q32 turns
        spin = hostSigma * ((rate.toLong() * Tuning.SPIN_NUM / Tuning.SPIN_DEN * TWO_PI_Q16) shr 32).toInt()
        state = FLYING
        flightTicks = 0
        recordTap()
        clearArmed()
        releases++
        if (sweet) sweetReleases++
        if (sweet) {
            shield = 1
            award(Tuning.PTS_SWEET)
        }
        emit(EV_RELEASE, if (sweet) 1 else 0, 0)
    }

    private fun recordTap() {
        if (tapCount < MAX_TAPS) tapTicks[tapCount] = tick
        tapCount++
    }

    // ---- flying -----------------------------------------------------------------------------------------------------

    /** Test hook only: unit tests that measure one force in isolation switch planetary pull off. Always true in play. */
    @JvmField var planetGravity = true

    /** Test hook only: unit tests that measure gravity alone switch the spin force off. Always true in play. */
    @JvmField var magnus = true

    private fun flightTick() {
        var jam = false
        for (i in 0 until HCAP) {
            when (hKind[i]) {
                H_WELL, H_HOLE, H_REPEL, H_CASC -> applyWell(i)
                H_ION -> applyIon(i)
                H_EMP -> if (empJams(i)) jam = true
            }
        }
        // s12: inside an EMP field the planets stop pulling and the spin stops bending the throw
        if (planetGravity && !jam) pull(hostX, 0)
        var g = hostIdx + 1
        while (planetGravity && !jam && g <= hostIdx + 4) {
            val slot = g and (PCAP - 1)
            if (pIdx[slot] == g && hideState(slot) != 2) pull(pX[slot], pY[slot])
            g++
        }
        if (spin != 0 && magnus && !jam) {
            // s5: spin turns the heading (a Magnus-style force perpendicular to the velocity), then bleeds off
            val ax = -fxMul(spin, velY)
            val ay = fxMul(spin, velX)
            velX += fxMul(ax, timeScale)
            velY += fxMul(ay, timeScale)
            spin -= spin shr Tuning.SPIN_DECAY_SHIFT
        }
        orbX += fxMul(velX, timeScale)
        orbY += fxMul(velY, timeScale)
        clampSpeed()
        flightTicks++
    }

    /** s4: one planet's pull on the flying orb, towards (cx, cy). */
    private fun pull(cx: Int, cy: Int) {
        val dx = cx - orbX
        val dy = cy - orbY
        val d2 = lenSq(dx, dy)
        if (d2 == 0L) return
        val d = distFromSq(d2)
        if (d == 0) return
        val a = Tuning.gravMag(d2)
        velX += fxMul((a.toLong() * dx / d).toInt(), timeScale)
        velY += fxMul((a.toLong() * dy / d).toInt(), timeScale)
    }

    /**
     * A well, a black hole, a repulsor (negative strength) or one of a cascade's three holes (strength pulses between nothing and full, each hole a third of a
     * turn behind the last, so the pull runs along them like a wave).
     */
    private fun applyWell(i: Int) {
        val dx = hX[i] - orbX
        val dy = hY[i] - orbY
        val d2 = lenSq(dx, dy)
        val rw = hR[i]
        val rw2 = rw.toLong() * rw
        if (d2 >= rw2 || d2 == 0L) return
        val d = distFromSq(d2)
        if (d == 0) return
        val u = fxDiv(rw - d, rw)
        var a = fxMul(fxMul(u, u), hSpeed[i])
        if (hKind[i] == H_CASC) a = fxMul(a, cascGain(i))
        velX += fxMul((a.toLong() * dx / d).toInt(), timeScale)
        velY += fxMul((a.toLong() * dy / d).toInt(), timeScale)
    }

    /** s12: a cascade hole's pull as a share of full strength, Q16: half plus half a sine, so it swells and fades. */
    fun cascGain(i: Int): Int = ONE / 2 + mulQ30(ONE / 2, Trig.sinQ30(phase(hPh0[i], hOmega[i])))

    /** s12: the gust of an ion storm: sideways acceleration while the orb is inside the band, changing direction as the gust phase turns. */
    private fun applyIon(i: Int) {
        if (iabs(orbX - hX[i]) > hAmp[i] || iabs(orbY - hY[i]) > hR[i]) return
        val g = mulQ30(hSpeed[i], Trig.sinQ30(phase(hPh0[i], hOmega[i])))
        velX += fxMul(g, timeScale)
    }

    /** s12: true while the orb is inside an EMP field that is up; the first time it also strips a shield. */
    private fun empJams(i: Int): Boolean {
        if (cycleOf(i) >= Tuning.EMP_ACTIVE) return false
        val r = hR[i]
        if (lenSq(hX[i] - orbX, hY[i] - orbY) > r.toLong() * r) return false
        if (shield > 0) {
            shield = 0
            emit(EV_SHIELD_BREAK, i, 1)
        }
        return true
    }

    private fun clampSpeed() {
        val cap = Tuning.SPEED_CLAMP_TICK
        val v2 = lenSq(velX, velY)
        if (v2 > cap.toLong() * cap) {
            val sp = distFromSq(v2)
            velX = (velX.toLong() * cap / sp).toInt()
            velY = (velY.toLong() * cap / sp).toInt()
        }
    }

    // ---- riding a comet ------------------------------------------------------------------------------------------------

    private fun rideTick(tapNow: Boolean) {
        val c = rideSlot
        orbX = hX[c]
        orbY = hY[c]
        rideTicks++
        if (tapNow) {
            velX = 0
            velY = Tuning.LAUNCH_TICK
            spin = 0
            state = FLYING
            flightTicks = 0
            recordTap()
            clearArmed()
            emit(EV_RELEASE, 0, 1)
        } else if (rideTicks >= Tuning.RIDE_MAX_TICKS) {
            velX = hDir[c] * hSpeed[c]
            velY = 0
            spin = 0
            state = FLYING
            flightTicks = 0
            clearArmed()
        }
    }

    // ---- tests: asteroids, comets, capture, drift ------------------------------------------------------------------------

    private fun testAsteroids() {
        for (i in 0 until HCAP) {
            val k = hKind[i]
            if (k == H_NONE) continue
            if (k == H_HOLE || k == H_CASC) {
                // s11: nothing leaves a black hole, shield or not (s12: nor one of a cascade's three)
                val rc = ORB_R_FX + hAmp[i]
                if (lenSq(hX[i] - orbX, hY[i] - orbY) <= rc.toLong() * rc) {
                    killKind = k
                    emit(EV_HOLE_DEATH, i, 0)
                    die(WHY_AST)
                    return
                }
                continue
            }
            val hit = when (k) {
                H_SINGLE, H_PAIR, H_BELT, H_PIRATE, H_MINE, H_GATE -> circleHit(i)
                H_SHOT -> hState[i] == 1 && circleHit(i)
                H_RING -> ringHit(i)
                H_FLARE -> flareHit(i)
                H_TETHER -> tetherHit(i)
                H_BEACON -> beaconHit(i)
                H_PHASE -> phaseHit(i)
                H_RICO -> {
                    if (state == FLYING) ricochet(i)
                    false
                }
                else -> false
            }
            if (hit) {
                if (shield > 0) {
                    shield = 0
                    if (k == H_SHOT) hState[i] = 0 else hKind[i] = H_NONE
                    emit(EV_SHIELD_BREAK, i, 0)
                } else {
                    killKind = k
                    die(WHY_AST)
                    return
                }
            }
        }
    }

    private fun circleHit(i: Int): Boolean {
        val rr = ORB_R_FX + hR[i]
        return lenSq(hX[i] - orbX, hY[i] - orbY) <= rr.toLong() * rr
    }

    // s12: oriented-segment geometry. The segment runs through (cx, cy) at heading [ang], from -half to +half. After a call the orb's position in that frame is in
    // segAlong (the overshoot past the nearer end, 0 along the segment) and segRaw (the position along the axis), segPerp, and the frame's axes in segC and segS (Q30).
    private var segAlong = 0
    private var segRaw = 0
    private var segPerp = 0
    private var segC = 0
    private var segS = 0

    /** Squared distance from the orb to the segment. */
    private fun segDistSq(cx: Int, cy: Int, ang: Int, half: Int): Long {
        val c = Trig.cosQ30(ang)
        val s = Trig.sinQ30(ang)
        val rx = orbX - cx
        val ry = orbY - cy
        val along = mulQ30(rx, c) + mulQ30(ry, s)
        val perp = mulQ30(ry, c) - mulQ30(rx, s)
        segAlong = along - iclamp(along, -half, half)
        segRaw = along
        segPerp = perp
        segC = c
        segS = s
        return lenSq(segAlong, segPerp)
    }

    /** s12: the debris ring is lethal on its band except inside the gap. */
    private fun ringHit(i: Int): Boolean {
        val dx = orbX - hX[i]
        val dy = orbY - hY[i]
        val d = distFromSq(lenSq(dx, dy))
        if (iabs(d - hAmp[i]) > hR[i] + ORB_R_FX) return false
        return angleDiffAbs(Trig.atan2Brad(dy, dx), hAng[i]) > Tuning.RING_GAP_HALF
    }

    /** s12: the solar flare is lethal only while its burst ring passes over the orb. */
    private fun flareHit(i: Int): Boolean {
        val c = cycleOf(i)
        if (c < Tuning.FLARE_TEL || c >= Tuning.FLARE_TEL + Tuning.FLARE_BURST) return false
        val u = ((c - Tuning.FLARE_TEL) shl 16) / Tuning.FLARE_BURST
        val rb = hR[i] + fxMul(hAmp[i], u)
        val d = distFromSq(lenSq(orbX - hX[i], orbY - hY[i]))
        return iabs(d - rb) <= fx(Tuning.FLARE_BAND_U) + ORB_R_FX
    }

    private fun tetherHit(i: Int): Boolean {
        val half = hAmp[i]
        val rb = ORB_R_FX + fx(Tuning.TETHER_W_U)
        if (segDistSq(hX[i], hY[i], hAng[i], half) <= rb.toLong() * rb) return true
        // the two nodes are wider than the beam
        val rn = ORB_R_FX + hR[i]
        val rn2 = rn.toLong() * rn
        return lenSq(segRaw - half, segPerp) <= rn2 || lenSq(segRaw + half, segPerp) <= rn2
    }

    private fun beaconHit(i: Int): Boolean {
        val rn = ORB_R_FX + hR[i]
        val rx = orbX - hX[i]
        val ry = orbY - hY[i]
        if (lenSq(rx, ry) <= rn.toLong() * rn) return true
        val ang = hAng[i]
        val c = Trig.cosQ30(ang)
        val s = Trig.sinQ30(ang)
        val along = mulQ30(rx, c) + mulQ30(ry, s)
        if (along < 0 || along > hSpeed[i]) return false
        val perp = mulQ30(ry, c) - mulQ30(rx, s)
        return iabs(perp) <= fxMul(along, Tuning.BEACON_TAN_Q16) + ORB_R_FX
    }

    private fun phaseHit(i: Int): Boolean {
        if (cycleOf(i) >= Tuning.PHASE_SOLID) return false
        val rb = ORB_R_FX + fx(Tuning.PHASE_W_U)
        return segDistSq(hX[i], hY[i], hAng[i], hR[i]) <= rb.toLong() * rb
    }

    /** s12: the ricochet plate turns the orb round: it reflects the velocity about the plate's normal (when the orb is moving into it) and pushes the orb clear. */
    private fun ricochet(i: Int) {
        val rr = ORB_R_FX + fx(Tuning.RICO_T_U)
        val d2 = segDistSq(hX[i], hY[i], hAng[i], hR[i])
        if (d2 > rr.toLong() * rr) return
        val d = distFromSq(d2)
        val nlx = if (d <= 0) 0 else fxDiv(segAlong, d)
        val nly = if (d <= 0) ONE else fxDiv(segPerp, d)
        val nx = mulQ30(nlx, segC) - mulQ30(nly, segS)
        val ny = mulQ30(nlx, segS) + mulQ30(nly, segC)
        val vn = fxMul(velX, nx) + fxMul(velY, ny)
        if (vn < 0) {
            velX -= 2 * fxMul(vn, nx)
            velY -= 2 * fxMul(vn, ny)
            emit(EV_RICOCHET, i, 0)
        }
        val pen = rr - d
        if (pen > 0) {
            orbX += fxMul(pen, nx)
            orbY += fxMul(pen, ny)
        }
    }

    private fun testComets() {
        for (i in 0 until HCAP) {
            if (hKind[i] != H_COMET || hState[i] != 0) continue
            val rr = ORB_R_FX + hR[i]
            if (lenSq(hX[i] - orbX, hY[i] - orbY) <= rr.toLong() * rr) {
                hState[i] = 2
                state = RIDING
                rideSlot = i
                rideTicks = 0
                velX = 0
                velY = 0
                orbX = hX[i]
                orbY = hY[i]
                award(Tuning.PTS_COMET)
                emit(EV_COMET_RIDE, i, 0)
                return
            }
        }
    }

    private fun testCapture() {
        var n = hostIdx + 1
        while (n <= hostIdx + 4) {
            val slot = n and (PCAP - 1)
            if (pIdx[slot] == n && hideState(slot) != 2) {
                val rg = pRg[slot]
                if (lenSq(orbX - pX[slot], orbY - pY[slot]) <= rg.toLong() * rg) {
                    lock(n, slot)
                    return
                }
            }
            n++
        }
    }

    private fun testDrift() {
        if (state == FLYING && flightTicks > Tuning.FLIGHT_MAX_TICKS) {
            die(WHY_DRIFT)
        } else if (orbX < Tuning.DRIFT_X_MIN || orbX > Tuning.DRIFT_X_MAX ||
            orbY < Tuning.DRIFT_Y_MIN || orbY > Tuning.DRIFT_Y_MAX
        ) {
            die(WHY_DRIFT)
        }
    }

    // ---- near-miss -----------------------------------------------------------------------------------------------------------------

    private fun updateNearMiss() {
        for (i in 0 until HCAP) {
            val k = hKind[i]
            if (!nearKind(k)) continue
            val band = ORB_R_FX + hR[i] + fx(Tuning.NEAR_BAND_AST)
            val inside = lenSq(hX[i] - orbX, hY[i] - orbY) <= band.toLong() * band
            val st = hState[i]
            if (inside) {
                if (st == 0) hState[i] = 1
            } else if (st == 1) {
                hState[i] = 2
                nearMiss()
            }
        }
        var n = hostIdx + 1
        while (n <= hostIdx + 4) {
            val slot = n and (PCAP - 1)
            if (pIdx[slot] == n && hideState(slot) != 2) {
                val band = pRg[slot] + fx(Tuning.NEAR_BAND_RING)
                val inside = lenSq(orbX - pX[slot], orbY - pY[slot]) <= band.toLong() * band
                val st = pNear[slot]
                if (inside) {
                    if (st == 0) pNear[slot] = 1
                } else if (st == 1) {
                    pNear[slot] = 2
                    nearMiss()
                }
            }
            n++
        }
    }

    /** The solid, round hazards that score a near miss when the orb grazes them (s12: also the mine and the gate's pylons). */
    private fun nearKind(k: Int) = k == H_SINGLE || k == H_PAIR || k == H_BELT || k == H_MINE || k == H_GATE

    private fun nearMiss() {
        award(Tuning.PTS_NEAR)
        if (slowmo == 0) slowmo = 1
        emit(EV_NEAR_MISS, 0, 0)
    }

    private fun clearArmed() {
        for (i in 0 until HCAP) if (hState[i] == 1 && nearKind(hKind[i])) hState[i] = 0
        for (i in 0 until PCAP) if (pNear[i] == 1) pNear[i] = 0
    }

    // ---- capture and scoring ----------------------------------------------------------------------------------------------------------

    private fun lock(n: Int, slot: Int) {
        val skip = n >= hostIdx + 2
        catches++
        if (skip) {
            streak++
            if (streak > maxStreak) maxStreak = streak
            if (streak >= Tuning.FEVER_STREAK && !fever) {
                fever = true
                emit(EV_FEVER_ON, 0, 0)
            }
            award(Tuning.PTS_SKIP)
            hitStop = Tuning.HIT_STOP_TICKS
        } else {
            streak = 0
            if (fever) {
                fever = false
                emit(EV_FEVER_OFF, 0, 0)
            }
            award(Tuning.PTS_STANDARD)
        }
        emit(EV_LOCK, n, if (skip) 1 else 0)

        val px = pX[slot]
        val py = pY[slot]
        val rg = pRg[slot]
        val th = Trig.atan2Brad(orbY - py, orbX - px)
        // the planet freezes where it was caught
        pX0[slot] = px
        pKind[slot] = M_NONE
        pR0[slot] = rg
        // snap the orb onto the ring before rebasing
        orbX = px + mulQ30(rg, Trig.cosQ30(th))
        orbY = py + mulQ30(rg, Trig.sinQ30(th))
        enterHost(n, slot, rg, th, true)

        val newTier = if (mode == MODE_DAILY) Tuning.tierOf(n) else Tuning.tierOf(score)
        if (newTier != tier) {
            tier = newTier
            emit(EV_TIER, newTier, 0)
        }
    }

    /** Make planet [n] the host: rebase y, retire, spawn ahead, set orbit parameters. */
    private fun enterHost(n: Int, slot: Int, rg: Int, th: Int, rebaseOrb: Boolean) {
        val dy = pY0[slot]
        // freeze motion on the host (a no-op for a planet already frozen)
        pX0[slot] = pX[slot]
        pKind[slot] = M_NONE
        pR0[slot] = rg
        hostIdx = n
        hostSlot = slot
        hostX = pX0[slot]
        hostSigma = pRev[slot]
        hostVt = pVt[slot]
        hostKappa = pKappa[slot]
        hostRcore = pRcore[slot]
        hostR0 = rg
        hostTheta0 = th
        theta = th
        ringR = rg
        hostSweetOn = pSweet[slot] != 0

        // rebase every stored y so the host sits at y = 0
        if (dy != 0) {
            for (i in 0 until PCAP) if (pIdx[i] >= 0) pY0[i] -= dy
            for (i in 0 until HCAP) if (hKind[i] != H_NONE) hY0[i] -= dy
            lastY -= dy
            if (rebaseOrb) {
                orbY -= dy
                prevOrbY -= dy
            }
            for (i in 0 until PCAP) pPrevY[i] -= dy
            for (i in 0 until HCAP) hPrevY[i] -= dy
            yOrigin += dy.toLong()
        }
        // retire what is behind, spawn what is ahead
        for (i in 0 until PCAP) if (pIdx[i] in 0 until n) pIdx[i] = -1
        for (i in 0 until HCAP) if (hKind[i] != H_NONE && hGap[i] < n) hKind[i] = H_NONE
        while (spawned < n + 4) spawnPlanet(spawned + 1)
        updatePoses()

        refreshSweet()
        state = ORBITING
        velX = 0
        velY = 0
        flightTicks = 0
        rideSlot = -1
        clearArmed()
        placeOnRing()
        if (!rebaseOrb) {
            prevOrbX = orbX
            prevOrbY = orbY
        }
    }

    private fun award(base: Int) {
        if (base <= 0) return
        val pts = if (fever) base * 2 else base
        score += pts
        emit(EV_SCORE, pts, score)
    }

    private fun die(why: Int) {
        state = DEAD
        endWhy = why
        emit(EV_DEATH, why, score)
    }

    /**
     * Revive after a death: back to the last host with a fresh ring and a one-hit shield. At most [Tuning.MAX_REVIVES] times per run,
     * never after the run cap. The revive tick is the frozen [tick] and is stored for the replay.
     */
    fun revive(): Boolean {
        if (state != DEAD || endWhy == WHY_CAP || reviveCount >= Tuning.MAX_REVIVES) return false
        reviveTicks[reviveLogged++] = tick
        reviveCount++
        killKind = 0
        state = ORBITING
        endWhy = WHY_NONE
        ringR = hostR0
        theta = hostTheta0
        shield = 1
        hitStop = 0
        slowmo = 0
        timeScale = ONE
        velX = 0
        velY = 0
        flightTicks = 0
        rideSlot = -1
        clearArmed()
        placeOnRing()
        prevOrbX = orbX
        prevOrbY = orbY
        emit(EV_REVIVE, 0, 0)
        return true
    }

    // =========================================================================================================
    // events
    // =========================================================================================================

    private fun emit(type: Int, a: Int, b: Int) {
        if (evCount < EV_CAP) {
            evType[evCount] = type
            evA[evCount] = a
            evB[evCount] = b
            evTick[evCount] = tick
            evCount++
        } else {
            evDropped++
        }
    }

    fun clearEvents() {
        evCount = 0
    }

    // =========================================================================================================
    // state hash (FNV-1a over a canonical int sequence)
    // =========================================================================================================

    private fun mix(v: Int) {
        var h = hacc
        h = (h xor (v and 0xFF)) * 16777619
        h = (h xor ((v ushr 8) and 0xFF)) * 16777619
        h = (h xor ((v ushr 16) and 0xFF)) * 16777619
        h = (h xor ((v ushr 24) and 0xFF)) * 16777619
        hacc = h
    }

    private fun mix(v: Long) {
        mix(v.toInt())
        mix((v ushr 32).toInt())
    }

    /** FNV-1a 32-bit hash of the complete simulation state. Must match between phone and server. */
    fun stateHash(): Int {
        hacc = -0x7ee3623b // 0x811C9DC5
        mix(seed)
        mix(mode)
        mix(tick)
        mix(worldClock)
        mix(state)
        mix(endWhy)
        mix(score)
        mix(streak)
        mix(maxStreak)
        mix(catches)
        mix(if (fever) 1 else 0)
        mix(shield)
        mix(reviveCount)
        mix(tier)
        mix(yOrigin)
        mix(timeScale)
        mix(hitStop)
        mix(slowmo)
        mix(orbX)
        mix(orbY)
        mix(velX)
        mix(spin)
        mix(velY)
        mix(flightTicks)
        mix(rideTicks)
        mix(rideSlot)
        mix(hostIdx)
        mix(hostX)
        mix(hostSigma)
        mix(hostR0)
        mix(hostTheta0)
        mix(hostSweetCentre)
        mix(ringR)
        mix(theta)
        mix(spawned)
        mix(lastX)
        mix(lastY)
        for (i in 0 until PCAP) {
            mix(pIdx[i])
            if (pIdx[i] < 0) continue
            mix(pX0[i]); mix(pY0[i]); mix(pKind[i]); mix(pRev[i]); mix(pR0[i]); mix(pRcore[i])
            mix(pVt[i]); mix(pKappa[i]); mix(pAmp[i]); mix(pOmega[i]); mix(pPh0[i])
            mix(pSweet[i]); mix(pJit[i]); mix(pNear[i])
        }
        for (i in 0 until HCAP) {
            mix(hKind[i])
            if (hKind[i] == H_NONE) continue
            mix(hGap[i]); mix(hX0[i]); mix(hY0[i]); mix(hR[i]); mix(hAmp[i]); mix(hOmega[i])
            mix(hPh0[i]); mix(hDir[i]); mix(hSpeed[i]); mix(hState[i])
        }
        return hacc
    }

    // =========================================================================================================
    // world generation (counter-based: everything is a function of seed, planet index and tier)
    // =========================================================================================================

    private fun tierForSpawn(n: Int): Int = if (mode == MODE_DAILY) Tuning.tierOf(n) else Tuning.tierOf(score)

    private fun spawnPlanet(n: Int) {
        val t = tierForSpawn(n)
        val r = rng
        r.reseed(hashN(seed, n, Tuning.SALT_PLANET))
        val slot = n and (PCAP - 1)
        val r0 = Tuning.r0(t)
        val prevX = lastX
        val prevY = lastY

        // type rolls come first so the draw order is fixed
        val kindRoll = r.below(100)
        val revRoll = r.below(100)
        var kind = M_NONE
        if (kindRoll < Tuning.DRIFT_PCT[t]) {
            kind = M_DRIFT
        } else if (kindRoll < Tuning.DRIFT_PCT[t] + Tuning.PULSE_PCT[t]) {
            kind = M_PULSE
        }
        val reverse = revRoll < Tuning.REVERSE_PCT[t]
        val driftAmp = fx(Tuning.DRIFT_AMP_U)

        var x: Int
        var y: Int
        if (n == 0) {
            x = fx(CORRIDOR_W_U / 2)
            y = 0
        } else {
            val spacing = r.range(Tuning.SPACING_MIN[t], Tuning.SPACING_MAX[t])
            val cap = Tuning.DX_CAP[t]
            // s3: a zig-zag around the middle of the corridor. The size of each sideways step is drawn first, then its direction;
            // a planet that is already well off-centre always steps back toward the middle, so the chain cannot drift to one side.
            val mag = r.range(cap * 35 / 100, cap)
            var dir = r.sign()
            val off = prevX - fx(CORRIDOR_W_U / 2)
            if (off > fx(120)) dir = -1 else if (off < -fx(120)) dir = 1
            val dx = fx(mag) * dir
            val margin = if (kind == M_DRIFT) driftAmp else 0
            val lo = r0 + fx(40) + margin
            val hi = fx(CORRIDOR_W_U) - r0 - fx(40) - margin
            x = iclamp(prevX + dx, lo, hi)
            // s10: the distance between two neighbours stays in a band. A big sideways step used to stretch the throw well past the
            // vertical spacing; now the distance is capped, so planets are never too far apart, and the vertical spacing floor keeps them from crowding.
            val sx = (x - prevX).toLong()
            val dMax = fx(Tuning.SPACING_MAX[t] + Tuning.DIST_SLACK).toLong()
            var sy = fx(spacing).toLong()
            if (sx * sx + sy * sy > dMax * dMax) sy = maxOf(fx(Tuning.SPACING_MIN[t]).toLong(), isqrt(maxOf(0L, dMax * dMax - sx * sx)))
            y = prevY + sy.toInt()
        }
        if (n == 0 && kind == M_DRIFT) kind = M_NONE

        pIdx[slot] = n
        pX0[slot] = x
        pY0[slot] = y
        pKind[slot] = kind
        pRev[slot] = if (reverse) 1 else -1
        pR0[slot] = r0
        pRcore[slot] = Tuning.rcore(t)
        pVt[slot] = Tuning.vtTick(t)
        pKappa[slot] = Tuning.kappaTick(t)
        pAmp[slot] = 0
        pOmega[slot] = 0
        val sgn = r.sign()
        pPh0[slot] = (r.nextLong() ushr 32).toInt()
        if (kind == M_DRIFT) {
            pAmp[slot] = driftAmp
            pOmega[slot] = sgn * ((1L shl 32) * 1000 / (Tuning.HZ.toLong() * r.range(4000, 7000))).toInt()
        } else if (kind == M_PULSE) {
            pAmp[slot] = fx(Tuning.PULSE_DEPTH_U) / 2
            pOmega[slot] = sgn * ((1L shl 32) * 1000 / (Tuning.HZ.toLong() * r.range(2000, 3000))).toInt()
        }
        pSweet[slot] = if (t >= Tuning.SWEET_MIN_TIER) 1 else 0
        pJit[slot] = (((r.nextLong() ushr 1) % (2L * Tuning.SWEET_JITTER + 1)) - Tuning.SWEET_JITTER).toInt()
        pNear[slot] = 0

        // s11: from sector 21 every other planet may play hide and seek. Its own seeded draw comes after all the s10 draws, so they are unchanged.
        if (kind == M_NONE && n >= 2 && (n and 1) == 0 && Tuning.hidePct(t) > 0) {
            r.reseed(hashN(seed, n, Tuning.SALT_HIDE))
            if (r.chance(Tuning.hidePct(t))) {
                pKind[slot] = M_HIDE
                pPh0[slot] = (r.nextLong() ushr 32).toInt()
                pOmega[slot] = ((1L shl 32) * 1000 / (Tuning.HZ.toLong() * r.range(2800, 4000))).toInt()
                pAmp[slot] = 0
            }
        }

        if (n >= 1) spawnHazard(n, t, prevX, prevY, x, y)
        lastX = x
        lastY = y
        spawned = n
    }

    private fun freeHazard(): Int {
        for (i in 0 until HCAP) if (hKind[i] == H_NONE) return i
        return -1
    }

    private fun freeCount(): Int {
        var c = 0
        for (i in 0 until HCAP) if (hKind[i] == H_NONE) c++
        return c
    }

    /**
     * s11: a belt, a black hole or a pirate ship takes the place of the gap's ordinary hazards. Returns false when the draw says no or there
     * is no room for it (the ordinary roll then runs as in s10).
     */
    private fun spawnSpecial(n: Int, t: Int, ax: Int, ay: Int, bx: Int, by: Int): Boolean {
        val pct = Tuning.specialPct(t)
        if (pct <= 0) return false
        val r = rng
        r.reseed(hashN(seed, n, Tuning.SALT_SPECIAL))
        if (!r.chance(pct)) return false
        val roll = r.below(100)
        // s12: belts (the asteroid field in bulk) from world 2, pirates from sector 23 (world 3), black holes from sector 41 and cascades from sector 44 (world 5)
        val kind = when {
            t < 22 -> H_BELT
            t < 40 -> if (roll < 50) H_BELT else H_PIRATE
            t < 43 -> if (roll < 30) H_BELT else if (roll < 60) H_PIRATE else H_HOLE
            else -> if (roll < 20) H_BELT else if (roll < 45) H_PIRATE else if (roll < 75) H_HOLE else H_CASC
        }
        val ramp = Tuning.ramp(t)
        val hy = ay + ((by - ay).toLong() * 50 / 100).toInt()
        val midX = ax + ((bx - ax).toLong() * 50 / 100).toInt()
        val side = r.sign()
        when (kind) {
            H_BELT -> {
                val rows = if (t >= 40) 2 else 1
                val perDraw = r.below(2)
                // s13: a belt in world 2 has two or three rocks, from world 3 on three or four
                val per = if (rows == 2) 3 else if (t < 20) 2 + perDraw else 3 + perDraw
                if (freeCount() < rows * per) return false
                val span = Tuning.COMET_SPAN_U
                val beltRamp = 100 + (ramp - 100) / 2
                var dir = r.sign()
                for (row in 0 until rows) {
                    val sp = r.range(60, 95) * beltRamp / 100
                    val rowY = hy + (if (rows == 1) 0 else (row * 2 - 1) * fx(46))
                    val base = r.below(span)
                    val rad = fx(r.range(Tuning.BELT_R_MIN, if (rows == 2) Tuning.BELT_R_MAX - 3 else Tuning.BELT_R_MAX))
                    for (k in 0 until per) {
                        val i = freeHazard()
                        fillHazard(i, H_BELT, n - 1, 0, rowY)
                        hR[i] = rad
                        hSpeed[i] = fx(sp) / Tuning.HZ
                        hDir[i] = dir
                        hPh0[i] = fx((base + k * span / per + r.range(-span / (per * 6), span / (per * 6)) + span) % span)
                    }
                    dir = -dir
                }
            }
            H_HOLE -> {
                val off = side * fx(r.range(0, 70))
                val i = freeHazard()
                if (i < 0) return false
                fillHazard(i, H_HOLE, n - 1, iclamp(midX + off, fx(210), fx(CORRIDOR_W_U - 210)), hy)
                hR[i] = fx(Tuning.HOLE_RADIUS_U)
                hAmp[i] = fx(Tuning.HOLE_CORE_U)
                hSpeed[i] = (Tuning.WELL_G_TICK2.toLong() * ramp / 100 * 12 / 5).toInt()
            }
            H_CASC -> {
                // three small black holes across the flight line, staggered up and down; their pull swells and fades one after another
                if (freeCount() < 3) return false
                val spacing = r.range(140, 160)
                val rad = fx(r.range(150, 170))
                val omega = r.sign() * ((1L shl 32) * 1000 / (Tuning.HZ.toLong() * r.range(2200, 3000))).toInt()
                val ph0 = (r.nextLong() ushr 32).toInt()
                val centre = iclamp(midX + side * fx(r.range(0, 50)), fx(spacing + 120), fx(CORRIDOR_W_U - spacing - 120))
                for (k in 0 until 3) {
                    val i = freeHazard()
                    fillHazard(i, H_CASC, n - 1, centre + (k - 1) * fx(spacing), hy + (if (k == 1) fx(-48) else fx(36)))
                    hR[i] = rad
                    hAmp[i] = fx(Tuning.CASC_CORE_U)
                    hSpeed[i] = (Tuning.WELL_G_TICK2.toLong() * ramp / 100 * 2).toInt()
                    hOmega[i] = omega
                    hPh0[i] = ph0 + k * BRAD_THIRD
                }
            }
            else -> { // pirate
                if (freeCount() < 2) return false
                val i = freeHazard()
                hKind[i] = H_PIRATE // reserve i so the second search skips it
                val j = freeHazard()
                hKind[i] = H_NONE
                val aU = r.range(120, 200)
                val v = r.range(50, 90) * ramp / 100
                val period = r.range(110, 150)
                fillHazard(i, H_PIRATE, n - 1, iclamp(midX, fx(aU) + fx(Tuning.PIRATE_R_U) + fx(60), fx(CORRIDOR_W_U) - fx(aU) - fx(Tuning.PIRATE_R_U) - fx(60)), hy)
                hR[i] = fx(Tuning.PIRATE_R_U)
                hAmp[i] = fx(aU)
                hOmega[i] = r.sign() * (v.toLong() * INV_TWO_PI_Q32 / (aU.toLong() * Tuning.HZ)).toInt()
                hPh0[i] = (r.nextLong() ushr 32).toInt()
                hSpeed[i] = period
                hState[i] = period * 40 / 100
                hDir[i] = j
                fillHazard(j, H_SHOT, n - 1, 0, hy)
                hR[j] = fx(Tuning.SHOT_R_U)
            }
        }
        return true
    }

    private fun spawnHazard(n: Int, t: Int, ax: Int, ay: Int, bx: Int, by: Int) {
        if (t >= 10 && spawnSpecial(n, t, ax, ay, bx, by)) return
        placedKind = H_NONE
        val side = spawnHazardOne(n, t, ax, ay, bx, by, Tuning.SALT_HAZARD, 0)
        if (side == 0) return
        // s12: a large hazard (ring, flare, tether, beacon, gate, EMP field, plate, storm, barrier) has its gap to itself
        if (!isSmall(placedKind)) return
        // s6: from level 6 a gap can hold a second hazard, on the other side of the corridor, from its own seeded draw
        val r = rng
        r.reseed(hashN(seed, n, Tuning.SALT_HAZARD2))
        if (r.chance(Tuning.DOUBLE_PCT[t])) {
            spawnHazardOne(n, t, ax, ay, bx, by, Tuning.SALT_HAZARD3, -side)
            // s8, world 5: a storm can put a third hazard in the gap, from its own seeded draw
            r.reseed(hashN(seed, n, Tuning.SALT_HAZARD4))
            if (r.chance(Tuning.triplePct(t))) spawnHazardOne(n, t, ax, ay, bx, by, Tuning.SALT_HAZARD5, side)
        }
    }

    /** s12: the ordinary hazard for [roll] (0 to 99) at tier [t]: a weighted pick among the kinds introduced by then; a second or third hazard comes only from the small ones. */
    /** The kind placed by the last [spawnHazardOne]; only read right after it. */
    private var placedKind = H_NONE

    private fun isSmall(kind: Int): Boolean {
        for (k in Tuning.POOL_KIND.indices) if (Tuning.POOL_KIND[k] == kind) return Tuning.POOL_SMALL[k] == 1
        return false
    }

    private fun pickKind(t: Int, roll: Int, smallOnly: Boolean): Int {
        var total = 0
        for (k in Tuning.POOL_KIND.indices) total += poolWeight(k, t, smallOnly)
        if (total <= 0) return H_NONE
        var at = roll * total / 100
        for (k in Tuning.POOL_KIND.indices) {
            val w = poolWeight(k, t, smallOnly)
            if (at < w) return Tuning.POOL_KIND[k]
            at -= w
        }
        return H_NONE
    }

    private fun poolWeight(k: Int, t: Int, smallOnly: Boolean): Int {
        val from = Tuning.POOL_FROM[k]
        if (t < from || (smallOnly && Tuning.POOL_SMALL[k] == 0)) return 0
        return Tuning.POOL_WEIGHT[k] * (if (t - from < Tuning.POOL_NEW_TIERS) 2 else 1)
    }

    /** Places one hazard in the gap before planet [n]. Returns the side of the corridor it was placed on (-1 or 1), or 0 when nothing was placed. */
    private fun spawnHazardOne(n: Int, t: Int, ax: Int, ay: Int, bx: Int, by: Int, salt: Int, forceSide: Int): Int {
        val r = rng
        r.reseed(hashN(seed, n, salt))
        if (forceSide == 0 && !r.chance(Tuning.HAZARD_PCT[t])) return 0
        val roll = r.below(100)
        val kind = pickKind(t, roll, forceSide != 0)
        if (kind == H_NONE) return 0
        placedKind = kind
        // s10: the hazard sits on the flight line between the two planets, not beside it. The first hazard of a gap is in the middle band; a
        // second or third one takes the band nearer the planet it flanks, and sits a little to the side, so two never overlap.
        val frac = if (kind == H_WELL || kind == H_REPEL) 50 else if (forceSide == 0) 42 + r.below(17) else if (forceSide < 0) 33 + r.below(8) else 60 + r.below(8)
        val hy = ay + ((by - ay).toLong() * frac / 100).toInt()
        val midX = ax + ((bx - ax).toLong() * frac / 100).toInt()
        val rolledSide = r.sign()
        val side = if (forceSide != 0) forceSide else rolledSide
        val lateral = if (forceSide == 0) fx(r.range(0, 60)) * side else fx(r.range(70, 150)) * side
        val i = freeHazard()
        if (i < 0) return 0
        val ramp = Tuning.ramp(t)
        val hr = 100 + (ramp - 100) / 2 // cycle-timed hazards (flare, beacon, gate, plate, storm) speed up at half the rate of the movers
        when (kind) {
            H_SINGLE -> {
                val aU = r.range(60, 140)
                val v = r.range(40, 90) * ramp / 100
                val radius = fx(r.range(Tuning.AST_R_MIN, Tuning.AST_R_MAX))
                val amp = fx(aU)
                fillHazard(i, H_SINGLE, n - 1, iclamp(midX + lateral, amp + radius + fx(60), fx(CORRIDOR_W_U) - amp - radius - fx(60)), hy)
                hR[i] = radius
                hAmp[i] = amp
                hOmega[i] = r.sign() * (v.toLong() * INV_TWO_PI_Q32 / (aU.toLong() * Tuning.HZ)).toInt()
                hPh0[i] = (r.nextLong() ushr 32).toInt()
            }
            H_PAIR -> {
                val j = run {
                    hKind[i] = H_PAIR // reserve i so the second search skips it
                    val f = freeHazard()
                    hKind[i] = H_NONE
                    f
                }
                if (j < 0) return 0
                val radius = fx(r.range(Tuning.AST_R_MIN, Tuning.PAIR_R_MAX))
                val arm = fx(Tuning.PAIR_ARM_U)
                val mil = r.range(250, 500) * ramp / 100
                val omega = r.sign() * ((1L shl 32) * mil / (Tuning.HZ * 1000L)).toInt()
                val ph0 = (r.nextLong() ushr 32).toInt()
                val cx = iclamp(midX + lateral, arm + radius + fx(60), fx(CORRIDOR_W_U) - arm - radius - fx(60))
                // s8, world 3: some rotors have three arms. The extra draw comes last, so earlier draws are unchanged.
                val triad = r.chance(Tuning.triadPct(t))
                if (triad) {
                    val k = run {
                        hKind[i] = H_PAIR; hKind[j] = H_PAIR
                        val f = freeHazard()
                        hKind[i] = H_NONE; hKind[j] = H_NONE
                        f
                    }
                    if (k >= 0) {
                        rotorArm(i, n, cx, hy, radius, arm, omega, ph0, 3, 0)
                        rotorArm(j, n, cx, hy, radius, arm, omega, ph0 + BRAD_THIRD, 3, 1)
                        rotorArm(k, n, cx, hy, radius, arm, omega, ph0 + 2 * BRAD_THIRD, 3, 2)
                        return side
                    }
                }
                rotorArm(i, n, cx, hy, radius, arm, omega, ph0, 2, 0)
                rotorArm(j, n, cx, hy, radius, arm, omega, ph0 + BRAD_HALF, 2, 1)
            }
            H_WELL -> {
                val off = fx(r.range(-60, 60))
                fillHazard(i, H_WELL, n - 1, iclamp(midX + off, fx(150), fx(CORRIDOR_W_U - 150)), hy)
                hR[i] = fx(Tuning.WELL_RADIUS_U)
                hSpeed[i] = (Tuning.WELL_G_TICK2.toLong() * ramp / 100).toInt()
            }
            H_RING -> {
                // around the planet ahead; a gap of 120 degrees turns slowly round it
                fillHazard(i, H_RING, n - 1, bx, by)
                hR[i] = fx(Tuning.RING_BAND_U)
                hAmp[i] = Tuning.r0(t) + fx(Tuning.RING_OUT_U)
                hOmega[i] = r.sign() * ((1L shl 32) * (r.range(60, 110) * hr / 100) / (Tuning.HZ * 1000L)).toInt()
                hPh0[i] = (r.nextLong() ushr 32).toInt()
            }
            H_FLARE -> {
                fillHazard(i, H_FLARE, n - 1, bx, by)
                hR[i] = Tuning.r0(t)
                hAmp[i] = fx(Tuning.FLARE_REACH_U)
                hOmega[i] = ((1L shl 32) / (r.range(300, 380) * 100 / hr)).toInt()
                hPh0[i] = (r.nextLong() ushr 32).toInt()
            }
            H_MINE -> {
                val ax2 = fx(r.range(50, 110))
                val ay2 = fx(r.range(30, 70))
                val rad = fx(Tuning.MINE_R_U)
                fillHazard(i, H_MINE, n - 1, iclamp(midX + lateral, ax2 + rad + fx(60), fx(CORRIDOR_W_U) - ax2 - rad - fx(60)), hy)
                hR[i] = rad
                hAmp[i] = ax2
                hSpeed[i] = ay2
                hOmega[i] = r.sign() * ((1L shl 32) * (r.range(250, 450) * ramp / 100) / (Tuning.HZ * 1000L)).toInt()
                hPh0[i] = (r.nextLong() ushr 32).toInt()
            }
            H_TETHER -> {
                val half = fx(r.range(70, 95))
                val node = fx(Tuning.TETHER_NODE_U)
                fillHazard(i, H_TETHER, n - 1, iclamp(midX + lateral, half + node + fx(60), fx(CORRIDOR_W_U) - half - node - fx(60)), hy)
                hR[i] = node
                hAmp[i] = half
                hOmega[i] = r.sign() * ((1L shl 32) * (r.range(220, 420) * ramp / 100) / (Tuning.HZ * 1000L)).toInt()
                hPh0[i] = (r.nextLong() ushr 32).toInt()
            }
            H_BEACON -> {
                // the lighthouse stands to one side of the flight line and sweeps its cone across it
                val nodeSide = side
                fillHazard(i, H_BEACON, n - 1, iclamp(midX + nodeSide * fx(r.range(150, 230)), fx(70), fx(CORRIDOR_W_U - 70)), hy)
                hR[i] = fx(Tuning.BEACON_NODE_U)
                hAmp[i] = Tuning.BEACON_SWEEP
                hSpeed[i] = fx(r.range(250, 320))
                hDir[i] = if (nodeSide > 0) BRAD_HALF else 0
                hOmega[i] = r.sign() * ((1L shl 32) * 1000 / (Tuning.HZ.toLong() * (r.range(3000, 4400) * 100 / hr))).toInt()
                hPh0[i] = (r.nextLong() ushr 32).toInt()
            }
            H_GATE -> {
                val j = run {
                    hKind[i] = H_GATE
                    val f = freeHazard()
                    hKind[i] = H_NONE
                    f
                }
                if (j < 0) return 0
                val pylon = fx(Tuning.GATE_R_U)
                val base = fx(r.range(60, 80))
                val amp = fx(r.range(60, 100))
                val omega = r.sign() * ((1L shl 32) * 1000 / (Tuning.HZ.toLong() * (r.range(2200, 3400) * 100 / hr))).toInt()
                val ph0 = (r.nextLong() ushr 32).toInt()
                val cx = iclamp(midX + lateral, fx(280), fx(CORRIDOR_W_U - 280))
                fillHazard(i, H_GATE, n - 1, cx, hy)
                hR[i] = pylon; hAmp[i] = amp; hSpeed[i] = base; hOmega[i] = omega; hPh0[i] = ph0; hDir[i] = -1
                fillHazard(j, H_GATE, n - 1, cx, hy)
                hR[j] = pylon; hAmp[j] = amp; hSpeed[j] = base; hOmega[j] = omega; hPh0[j] = ph0; hDir[j] = 1
            }
            H_EMP -> {
                val rad = fx(r.range(110, 140))
                fillHazard(i, H_EMP, n - 1, iclamp(midX + lateral, rad + fx(60), fx(CORRIDOR_W_U) - rad - fx(60)), hy)
                hR[i] = rad
                hOmega[i] = ((1L shl 32) / r.range(260, 340)).toInt()
                hPh0[i] = (r.nextLong() ushr 32).toInt()
            }
            H_RICO -> {
                val half = fx(r.range(45, 65))
                val slide = fx(r.range(40, 110))
                fillHazard(i, H_RICO, n - 1, iclamp(midX + lateral, slide + half + fx(60), fx(CORRIDOR_W_U) - slide - half - fx(60)), hy)
                hR[i] = half
                hAmp[i] = slide
                hSpeed[i] = r.sign() * r.range(35, 55) * Tuning.ONE_DEGREE_BRAD
                hOmega[i] = r.sign() * ((1L shl 32) * 1000 / (Tuning.HZ.toLong() * (r.range(2400, 3800) * 100 / hr))).toInt()
                hPh0[i] = (r.nextLong() ushr 32).toInt()
            }
            H_ION -> {
                val halfW = fx(r.range(330, 460))
                fillHazard(i, H_ION, n - 1, iclamp(midX + lateral, fx(280), fx(CORRIDOR_W_U - 280)), hy)
                hAmp[i] = halfW
                hR[i] = fx(r.range(55, 75))
                hSpeed[i] = (fx(Tuning.ION_ACCEL_U).toLong() / (Tuning.HZ * Tuning.HZ) * ramp / 100).toInt()
                hOmega[i] = r.sign() * ((1L shl 32) * 1000 / (Tuning.HZ.toLong() * (r.range(2000, 3200) * 100 / hr))).toInt()
                hPh0[i] = (r.nextLong() ushr 32).toInt()
            }
            H_PHASE -> {
                val half = fx(r.range(80, 120))
                fillHazard(i, H_PHASE, n - 1, iclamp(midX + lateral, half + fx(60), fx(CORRIDOR_W_U) - half - fx(60)), hy)
                hR[i] = half
                hSpeed[i] = r.range(-30, 30) * Tuning.ONE_DEGREE_BRAD
                hOmega[i] = ((1L shl 32) / r.range(330, 420)).toInt()
                hPh0[i] = (r.nextLong() ushr 32).toInt()
            }
            H_REPEL -> {
                val off = fx(r.range(-60, 60))
                fillHazard(i, H_REPEL, n - 1, iclamp(midX + off, fx(150), fx(CORRIDOR_W_U - 150)), hy)
                hR[i] = fx(r.range(120, 170))
                hSpeed[i] = -(Tuning.WELL_G_TICK2.toLong() * ramp / 100 * 2).toInt()
            }
            else -> { // comet
                val sp = r.range(900, 1100) * ramp / 100
                val dir = r.sign()
                val span = Tuning.COMET_SPAN_U
                fillHazard(i, H_COMET, n - 1, 0, hy)
                hR[i] = fx(Tuning.COMET_R_U)
                hSpeed[i] = fx(sp) / Tuning.HZ
                hDir[i] = dir
                hPh0[i] = fx(r.below(span))
                // s8, world 4: a second comet crosses the other way a little further along (drawn last, earlier draws unchanged)
                if (r.chance(Tuning.cometTwinPct(t))) {
                    val j = freeHazard()
                    if (j >= 0) {
                        val away = if (frac < 50) 1 else -1
                        fillHazard(j, H_COMET, n - 1, 0, hy + away * fx(r.range(90, 130)))
                        hR[j] = fx(Tuning.COMET_R_U)
                        hSpeed[j] = hSpeed[i]
                        hDir[j] = -dir
                        hPh0[j] = fx(r.below(span))
                    }
                }
            }
        }
        return side
    }

    /** One arm of a rotor: [arms] 2 or 3 and the arm's number [idx] go in hDir (arms + 16 * idx, plus 256 when it turns clockwise) so the renderer can draw the whole rotor and its leading edges. */
    private fun rotorArm(i: Int, n: Int, cx: Int, hy: Int, radius: Int, arm: Int, omega: Int, ph0: Int, arms: Int, idx: Int) {
        fillHazard(i, H_PAIR, n - 1, cx, hy)
        hR[i] = radius; hAmp[i] = arm; hOmega[i] = omega; hPh0[i] = ph0
        hDir[i] = arms + 16 * idx + (if (omega < 0) 256 else 0)
    }

    private fun fillHazard(i: Int, kind: Int, gap: Int, x: Int, y: Int) {
        hKind[i] = kind
        hGap[i] = gap
        hX0[i] = x
        hY0[i] = y
        hR[i] = 0
        hAmp[i] = 0
        hOmega[i] = 0
        hPh0[i] = 0
        hDir[i] = 1
        hSpeed[i] = 0
        hState[i] = 0
    }

    private val ORB_R_FX = Tuning.ORB_R
}
