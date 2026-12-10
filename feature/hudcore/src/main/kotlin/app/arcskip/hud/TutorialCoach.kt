package app.arcskip.hud

import app.arcskip.sim.Sim
import app.arcskip.sim.SimSnapshot

/**
 * The four-stage finger tutorial, as a state machine that only reads snapshots. It runs over a real run, so the player learns on the
 * real game; it never writes to the sim, so a tutorial run cannot differ from a normal one and nothing here is part of any replay.
 *
 *   0  RELEASE & LOCK      let go inside the ring's pulse and lock onto the next planet (+1)
 *   1  GRAVITY & SPIN      the dotted line shows the throw curving under gravity and spin; lock again with it on screen
 *   2  PLANET SKIP         throw past the nearest planet for +3 (five skips in a row start Fever, which one lesson cannot force)
 *   3  CLEAR THE HAZARD    thread a drifting hazard and keep chaining; after the run reaches the hazards (they start at 10 points)
 *   4  DONE                "Calibration Complete"
 *
 * Stage 3 stands in for the 3-armed rotor, which is a sim feature that does not exist until the next sim version.
 *
 * The coach also finds the optimal release window (see [FlightPreview.startSearch]) and publishes the timing the finger animation
 * is synced to: [msToWindow], [inWindow], [msIntoWindow]. It spreads the search over several frames so no single frame pays for it.
 */
class TutorialCoach {
    val preview = FlightPreview()

    /** 0..3 while teaching, [DONE] when complete. */
    var stage = 0
        private set

    /** True from the moment the last lesson is passed. The surface shows "Calibration Complete" and then calls the app back. */
    val complete: Boolean get() = stage == DONE

    /** Elapsed-realtime milliseconds at which the stage last changed (for the flash and the completion card). */
    var stageChangedMs = 0L
        private set

    /** Points the last lock was worth, and when it happened: drives the "+1" / "+3" toast. 0 = none yet. */
    var toastPts = 0
        private set
    var toastMs = 0L
        private set

    /** True while a run is on screen and ORBITING with the orbit measured: only then are the fields below meaningful. */
    var hintOn = false
        private set

    /** A release window was found ahead (or is open now). */
    var windowKnown = false
        private set

    /** The orb is inside the window right now: letting go captures [targetIdx]. */
    var inWindow = false
        private set

    /** Milliseconds until the window opens (> 0), or 0 when it is open. */
    var msToWindow = 0f
        private set

    /** Milliseconds since the window opened (0 before it opens). Drives the expanding ripple rings. */
    var msIntoWindow = 0f
        private set

    /** Milliseconds left before the open window closes (0 when it is not open). */
    var msLeftInWindow = 0f
        private set

    /** Planet number the window catches, or -1. */
    var targetIdx = -1
        private set

    /** True when the planet the window catches is a skip (two or more ahead of the host). */
    var targetIsSkip = false
        private set

    /** Whether the path to draw (released this instant) is worth showing: stage 1 and later, and the orbit is known. */
    var showPath = false
        private set

    /** What the path of a release this instant ends in: a planet number, or -1 for a miss. Valid after [update]. */
    var pathCatch = -1
        private set

    /** True when that catch would be a skip (two or more planets past the host). */
    var pathIsSkip = false
        private set

    /** The run died; the surface restarts the tutorial run after a short pause. */
    var died = false
        private set

    // ---- bookkeeping -----------------------------------------------------------------------------------------------------
    private var lastHost = -1
    private var lastScore = 0
    private var lastTick = -1
    private var locksInStage = 0
    private var hazardSeen = false
    private var locksAfterHazard = 0
    private var nextRevalidate = 0
    private var needSearch = true
    private var searchActive = false
    private var retryAtTick = 0

    /** Restart tracking for a new run (the stage and its progress are kept; the player does not redo finished lessons). */
    fun onNewRun() {
        lastHost = -1
        lastScore = 0
        lastTick = -1
        died = false
        needSearch = true
        searchActive = false
        retryAtTick = 0
        windowKnown = false
        inWindow = false
        hazardSeen = false
        locksAfterHazard = 0
        locksInStage = 0
        hintOn = false
    }

    /** Force a stage (used by a skip button and by tests). */
    fun jumpTo(st: Int, nowMs: Long) {
        stage = st.coerceIn(0, DONE)
        stageChangedMs = nowMs
        locksInStage = 0
        hazardSeen = false
        locksAfterHazard = 0
        research()
    }

    /** Call once per rendered frame on the game thread, after the snapshot is filled. */
    fun update(s: SimSnapshot, nowMs: Long) {
        if (s.tick < lastTick || (lastHost >= 0 && s.hostIdx < lastHost)) onNewRun() // the run restarted under us
        lastTick = s.tick
        preview.observe(s)

        if (s.state == Sim.DEAD) {
            died = true
            hintOn = false
            windowKnown = false
            inWindow = false
            showPath = false
            lastHost = s.hostIdx
            return
        }

        // locks: the host moved on. A jump of two or more is a skip.
        if (lastHost >= 0 && s.hostIdx > lastHost) onLock(s.hostIdx - lastHost, s.score - lastScore, nowMs)
        lastHost = s.hostIdx
        lastScore = s.score

        if (stage == 3 && s.hazardCount > 0) hazardSeen = true

        updateHint(s)
    }

    private fun onLock(jump: Int, gained: Int, nowMs: Long) {
        toastPts = gained.coerceAtLeast(if (jump >= 2) 3 else 1)
        toastMs = nowMs
        locksInStage++
        research()
        when (stage) {
            0 -> advance(nowMs)
            1 -> advance(nowMs)
            2 -> if (jump >= 2) advance(nowMs)
            3 -> {
                if (hazardSeen) locksAfterHazard++
                if (locksAfterHazard >= 1 || locksInStage >= MAX_LOCKS_STAGE_3) advance(nowMs)
            }
        }
    }

    private fun advance(nowMs: Long) {
        stage++
        stageChangedMs = nowMs
        locksInStage = 0
        hazardSeen = false
        locksAfterHazard = 0
        research()
    }

    /** Drop the window and start looking afresh (a lock moved the host, a lesson changed, the window went by). */
    private fun research() {
        needSearch = true
        searchActive = false
        retryAtTick = 0
        windowKnown = false
    }

    private fun updateHint(s: SimSnapshot) {
        if (stage == DONE || s.state != Sim.ORBITING || !preview.ready) {
            hintOn = false
            inWindow = false
            showPath = false
            if (s.state != Sim.ORBITING) windowKnown = false
            return
        }
        hintOn = true
        val minAhead = if (stage == 2) 2 else 1
        val maxAhead = if (stage <= 1) 1 else 99 // the first two lessons teach the plain lock on the next planet

        // the window ahead has gone by (the player let it pass): look again, the orbit comes round
        if (windowKnown && s.tick > preview.winToTick + 1) {
            research()
        }
        // a cheap check now and then that the window still holds as the ring shrinks
        if (windowKnown && s.tick >= nextRevalidate) {
            nextRevalidate = s.tick + REVALIDATE_TICKS
            val mid = (preview.winFromTick + preview.winToTick) / 2
            val n = preview.trace(s, (mid - s.tick).coerceAtLeast(0))
            if (n != preview.winTarget) research()
        }
        if (!windowKnown) {
            if (needSearch && s.tick >= retryAtTick) {
                preview.startSearch(s, minAhead, SEARCH_HORIZON_TICKS, maxAhead, MIN_WINDOW_TICKS, LEAD_TICKS)
                needSearch = false
                searchActive = true
            }
            if (searchActive && preview.continueSearch(s, TRACES_PER_FRAME)) {
                searchActive = false
                val width = preview.winToTick - preview.winFromTick + FlightPreview.STEP
                if (preview.winFromTick >= 0 && width >= USABLE_WINDOW_TICKS) {
                    windowKnown = true
                    nextRevalidate = s.tick + REVALIDATE_TICKS
                } else {
                    // nothing a thumb could hit on this orbit: announce no timing (the dotted line still helps), and look again a little later
                    needSearch = true
                    retryAtTick = s.tick + RETRY_TICKS
                }
            }
        }

        if (windowKnown) {
            val tickMs = preview.tickMs
            targetIdx = preview.winTarget
            targetIsSkip = targetIdx >= s.hostIdx + 2
            val toStart = preview.winFromTick - s.tick
            inWindow = toStart <= 0 && s.tick <= preview.winToTick + 1
            msToWindow = if (toStart > 0) toStart * tickMs else 0f
            msIntoWindow = if (toStart <= 0) -toStart * tickMs else 0f
            msLeftInWindow = if (inWindow) (preview.winToTick + 1 - s.tick).coerceAtLeast(0) * tickMs else 0f
        } else {
            msLeftInWindow = 0f
            inWindow = false
            targetIdx = -1
            targetIsSkip = false
            msToWindow = 0f
            msIntoWindow = 0f
        }

        // last, so the preview's point arrays hold the path of a release this instant for the renderer
        showPath = stage >= 1
        pathCatch = if (showPath) preview.trace(s, 0) else -1
        pathIsSkip = pathCatch >= s.hostIdx + 2
    }

    companion object {
        const val DONE = 4
        const val STAGES = 4
        const val MAX_LOCKS_STAGE_3 = 9
        const val SEARCH_HORIZON_TICKS = 420
        const val TRACES_PER_FRAME = 10

        /** Windows that would open sooner than this (about 250 ms) are skipped: the search needs a few frames, and the lead-in ring needs time to show. */
        const val LEAD_TICKS = 30

        /** Below this (about 50 ms) a window is not announced at all: no ripples for a moment nobody can hit. */
        const val USABLE_WINDOW_TICKS = 6
        const val RETRY_TICKS = 60
        const val REVALIDATE_TICKS = 24

        /** A window must be open at least this many ticks (about 80 ms) before the coach picks it, if the orbit offers one. */
        const val MIN_WINDOW_TICKS = 10

        val TITLES = arrayOf("RELEASE & LOCK", "GRAVITY & SPIN", "PLANET SKIP", "CLEAR THE HAZARD")
        /** Body copy, pre-wrapped at about 40 characters a line (a '\n' ends a line) so the renderer never builds strings per frame. */
        val BODIES = arrayOf(
            "Tap when the ripple appears.\nLock onto the next planet for +1.",
            "The dotted line shows the curve.\nRelease when it meets a planet.",
            "Throw past the nearest planet for +3.\nFive skips in a row ignite Fever.",
            "Hazards drift between planets.\nTime the release to thread the gap.",
        )
        const val COMPLETE_TITLE = "CALIBRATION COMPLETE"
        const val COMPLETE_BODY = "You are ready.\nEvery planet is a new chance."
    }
}
