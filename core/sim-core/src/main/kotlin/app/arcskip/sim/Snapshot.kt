package app.arcskip.sim

import app.arcskip.sim.fx.ONE

/**
 * Read-only view of the simulation for renderers, audio and the HUD. Filled in place by [Sim.fill], so
 * publishing a frame allocates nothing. Positions are Q16.16 sim units; the renderer interpolates between
 * the previous and current pose with the runner's alpha.
 */
class SimSnapshot {
    @JvmField var tick = 0
    @JvmField var state = Sim.ORBITING
    @JvmField var endWhy = Sim.WHY_NONE
    @JvmField var score = 0
    @JvmField var streak = 0
    @JvmField var maxStreak = 0
    @JvmField var fever = false
    @JvmField var shield = 0
    @JvmField var tier = 0
    @JvmField var timeScale = ONE
    @JvmField var slowmo = 0
    @JvmField var hitStop = 0
    @JvmField var reviveCount = 0
    @JvmField var hostIdx = 0
    @JvmField var hostX = 0
    @JvmField var ringR = 0
    @JvmField var ringR0 = 0
    @JvmField var ringCore = 0
    @JvmField var theta = 0
    @JvmField var sweetOn = false
    @JvmField var sweetCentre = 0
    @JvmField var orbX = 0
    @JvmField var orbY = 0
    @JvmField var prevOrbX = 0
    @JvmField var prevOrbY = 0
    @JvmField var spin = 0

    @JvmField var planetCount = 0
    @JvmField val pIdx = IntArray(Sim.PCAP)
    @JvmField val pX = IntArray(Sim.PCAP)
    @JvmField val pY = IntArray(Sim.PCAP)
    @JvmField val pPrevX = IntArray(Sim.PCAP)
    @JvmField val pPrevY = IntArray(Sim.PCAP)
    @JvmField val pRg = IntArray(Sim.PCAP)
    @JvmField val pCore = IntArray(Sim.PCAP)
    @JvmField val pRev = IntArray(Sim.PCAP)
    @JvmField val pKind = IntArray(Sim.PCAP)
    /** s11: 0 solid, 1 about to vanish, 2 hidden (hide-and-seek planets only). */
    @JvmField val pHide = IntArray(Sim.PCAP)

    @JvmField var hazardCount = 0
    @JvmField val hKind = IntArray(Sim.HCAP)
    @JvmField val hX = IntArray(Sim.HCAP)
    @JvmField val hY = IntArray(Sim.HCAP)
    @JvmField val hPrevX = IntArray(Sim.HCAP)
    @JvmField val hPrevY = IntArray(Sim.HCAP)
    @JvmField val hR = IntArray(Sim.HCAP)
    @JvmField val hUsed = IntArray(Sim.HCAP)
    /** s11: a black hole's core radius, a pirate's charge (0 to 100), a cannonball's heading is its hX/hY change. */
    @JvmField val hAux = IntArray(Sim.HCAP)
    /** s12: the hub a rotor or a gate turns about / slides from (everything else: its own position). */
    @JvmField val hCx = IntArray(Sim.HCAP)
    @JvmField val hCy = IntArray(Sim.HCAP)
    /** s12: heading in Brad (a rotor's first arm, a tether's axis, a beacon's cone axis, a plate's tilt, a ring's gap centre). */
    @JvmField val hAng = IntArray(Sim.HCAP)
    /** s12: the main size of the hazard besides its hit radius: a rotor's arm, a tether's half length, a ring's radius, a flare's reach, a beacon's cone length, an ion band's half width. */
    @JvmField val hExt = IntArray(Sim.HCAP)
    /** s12: where the hazard is in its cycle, 0 to 4095 (flares, EMP fields, ion storms, phase barriers, cascades). */
    @JvmField val hCycle = IntArray(Sim.HCAP)
    /** s12: a rotor's arms and arm number (arms + 16 * number), a gate pylon's side (-1 or 1). */
    @JvmField val hVar = IntArray(Sim.HCAP)
    /** The world clock in whole sim ticks (slow motion slows it), for animations that follow the world. */
    @JvmField var worldTicks = 0
}

/** Copy the visible state into [out]. Allocation-free. */
fun Sim.fill(out: SimSnapshot) {
    out.tick = tick
    out.state = state
    out.endWhy = endWhy
    out.score = score
    out.streak = streak
    out.maxStreak = maxStreak
    out.fever = fever
    out.shield = shield
    out.tier = tier
    out.timeScale = timeScale
    out.slowmo = slowmo
    out.hitStop = hitStop
    out.reviveCount = reviveCount
    out.hostIdx = hostIdx
    out.hostX = hostX
    out.ringR = ringR
    out.ringR0 = hostR0
    out.ringCore = hostRcore
    out.theta = theta
    out.spin = spin
    out.sweetOn = hostSweetOn
    out.sweetCentre = hostSweetCentre
    out.orbX = orbX
    out.orbY = orbY
    out.prevOrbX = prevOrbX
    out.prevOrbY = prevOrbY
    out.worldTicks = (worldClock shr 16).toInt()

    var n = 0
    for (i in 0 until Sim.PCAP) {
        if (pIdx[i] < 0) continue
        out.pIdx[n] = pIdx[i]
        out.pX[n] = pX[i]
        out.pY[n] = pY[i]
        out.pPrevX[n] = pPrevX[i]
        out.pPrevY[n] = pPrevY[i]
        out.pRg[n] = pRg[i]
        out.pCore[n] = pRcore[i]
        out.pRev[n] = pRev[i]
        out.pKind[n] = pKind[i]
        out.pHide[n] = hideState(i)
        n++
    }
    out.planetCount = n

    var m = 0
    for (i in 0 until Sim.HCAP) {
        if (hKind[i] == Sim.H_NONE || (hKind[i] == Sim.H_SHOT && hState[i] == 0)) continue
        out.hKind[m] = hKind[i]
        out.hX[m] = hX[i]
        out.hY[m] = hY[i]
        out.hPrevX[m] = hPrevX[i]
        out.hPrevY[m] = hPrevY[i]
        out.hR[m] = hR[i]
        out.hUsed[m] = if (hState[i] == 2) 1 else 0
        out.hAux[m] = when (hKind[i]) {
            Sim.H_HOLE -> hAmp[i]
            Sim.H_PIRATE -> if (hSpeed[i] > 0) (hState[i] * 100 / hSpeed[i]).coerceIn(0, 100) else 0
            Sim.H_CASC -> hAmp[i]
            else -> 0
        }
        out.hCx[m] = hCx[i]
        out.hCy[m] = hCy[i]
        out.hAng[m] = hAng[i]
        out.hExt[m] = when (hKind[i]) {
            Sim.H_BEACON -> hSpeed[i]
            Sim.H_GATE -> hSpeed[i]
            else -> hAmp[i]
        }
        out.hCycle[m] = when (hKind[i]) {
            Sim.H_FLARE, Sim.H_EMP, Sim.H_PHASE, Sim.H_ION, Sim.H_CASC -> cycleOf(i)
            else -> 0
        }
        out.hVar[m] = hDir[i]
        m++
    }
    out.hazardCount = m
}
