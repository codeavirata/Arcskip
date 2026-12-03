package app.arcskip.adaptive

import app.arcskip.testkit.Harness
import java.util.Random
import kotlin.math.abs

fun main(): Unit = kotlin.system.exitProcess(LayoutTests.run())

object LayoutTests {
    private val h = Harness("adaptive layout tests")

    private fun near(a: Float, b: Float, tol: Float, msg: String) = h.check(abs(a - b) <= tol, "$msg: expected $b +-$tol but was $a")

    private fun fold(
        vertical: Boolean, at: Int, span: Int, state: FoldState,
        occluding: Boolean = false, separating: Boolean = false, thick: Int = 0,
    ): FoldInfo {
        val a = at - thick / 2
        return if (vertical) FoldInfo(IRect(a, 0, a + thick, span), FoldOrientation.VERTICAL, state, occluding, separating)
        else FoldInfo(IRect(0, a, span, a + thick), FoldOrientation.HORIZONTAL, state, occluding, separating)
    }

    // The six devices of design doc section 5.3.
    private val phone = LayoutInput(1080, 2400, 2.625f, Insets(0, 110, 0, 72))
    private val tablet = LayoutInput(2560, 1600, 2.0f)
    private val foldFlat = LayoutInput(2160, 1856, 2.5f, folds = listOf(fold(true, 1080, 1856, FoldState.FLAT)), hand = Hand.LEFT)
    private val tabletop = LayoutInput(
        2160, 1856, 2.5f,
        folds = listOf(fold(false, 928, 2160, FoldState.HALF_OPENED, separating = true)),
    )

    init {
        // ---- ViewTransform -----------------------------------------------------------------------------------

        h.test("transform: rotation 0 maps the corners and ahead is up") {
            val t = ViewTransform(0.5f, 0, 100f, 200f)
            near(t.mapX(0f, 0f), 100f, 1e-3f, "tl x"); near(t.mapY(0f, 0f), 200f, 1e-3f, "tl y")
            near(t.mapX(1080f, 1920f), 640f, 1e-3f, "br x"); near(t.mapY(1080f, 1920f), 1160f, 1e-3f, "br y")
            h.check(t.mapY(540f, 100f) < t.mapY(540f, 900f), "smaller logical y is higher on screen")
        }

        h.test("transform: rotation 90 turns the window clockwise, so ahead is right") {
            val t = ViewTransform(0.5f, 90, 100f, 200f)
            near(t.widthPx, 960f, 1e-3f, "bounding width"); near(t.heightPx, 540f, 1e-3f, "bounding height")
            near(t.mapX(0f, 0f), 1060f, 1e-3f, "top-left goes to top-right x"); near(t.mapY(0f, 0f), 200f, 1e-3f, "y")
            near(t.mapX(1080f, 1920f), 100f, 1e-3f, "bottom-right goes to bottom-left x"); near(t.mapY(1080f, 1920f), 740f, 1e-3f, "y")
            near(t.mapX(0f, 1920f), 100f, 1e-3f, "bottom-left goes to top-left x"); near(t.mapY(0f, 1920f), 200f, 1e-3f, "y")
            h.check(t.mapX(540f, 100f) > t.mapX(540f, 900f), "smaller logical y (further ahead) is further right")
        }

        h.test("transform: unmap inverts map, and values() applies the same mapping") {
            val rng = Random(7)
            for (rot in intArrayOf(0, 90)) {
                val t = ViewTransform(0.37f + rng.nextFloat(), rot, 13f, 29f)
                val m = FloatArray(9)
                t.values(m)
                for (i in 0 until 200) {
                    val lx = rng.nextFloat() * 1080f
                    val ly = rng.nextFloat() * 1920f
                    val sx = t.mapX(lx, ly)
                    val sy = t.mapY(lx, ly)
                    near(t.unmapX(sx, sy), lx, 0.05f, "unmapX rot $rot")
                    near(t.unmapY(sx, sy), ly, 0.05f, "unmapY rot $rot")
                    near(m[0] * lx + m[1] * ly + m[2], sx, 0.01f, "matrix x rot $rot")
                    near(m[3] * lx + m[4] * ly + m[5], sy, 0.01f, "matrix y rot $rot")
                }
            }
        }

        h.test("transform: bounds are the rounded screen box, rotation must be 0 or 90") {
            h.eq(ViewTransform(1f, 0, 0f, 408f).bounds(), IRect(0, 408, 1080, 2328), "phone bounds")
            h.eq(ViewTransform(0.859259f, 90, 255f, 0f).bounds(), IRect(255, 0, 1905, 928), "tabletop bounds")
            h.check(runCatching { ViewTransform(1f, 45, 0f, 0f) }.isFailure, "45 degrees is refused")
            h.check(runCatching { ViewTransform(0f, 0, 0f, 0f) }.isFailure, "zero scale is refused")
        }

        h.test("transform: the fade band") {
            val t = ViewTransform(1f, 0, 0f, 0f)
            near(t.fade(500f, 500f), 1f, 0f, "inside")
            near(t.fade(-48f, 500f), 0.5f, 1e-4f, "half way out")
            near(t.fade(500f, 1920f + 96f), 0f, 1e-4f, "end of band")
            near(t.fade(-200f, 500f), 0f, 0f, "beyond")
            near(t.fade(-24f, 1920f + 72f), 0.25f, 1e-4f, "the worse axis wins")
        }

        // ---- the six worked examples ---------------------------------------------------------------------------

        h.test("example 1: phone 1080x2400 with 110/72 insets") {
            val p = LayoutPlanner.plan(phone)
            h.eq(p.posture, Posture.NORMAL, "posture")
            near(p.playScale, 1.0f, 1e-6f, "scale")
            h.eq(p.corridors[0].window, IRect(0, 408, 1080, 2328), "window is 1080x1920, bottom aligned")
            h.eq(p.corridors[0].transform.rotation, 0, "upright")
            val band = IRect(0, 110, 1080, 408)
            h.check(band.contains(p.slot(HudKind.PAUSE)!!.rect), "pause sits in the 298 px top band")
            h.eq(p.tapZone, IRect(0, 110 + 2218 * 25 / 100, 1080, 2328), "tap zone is the lower 75% of the safe area")
            h.check(p.slot(HudKind.MISSIONS) == null, "no docked panels on a phone")
            h.check(!p.splitOrbitAvailable, "no Split-Orbit on a phone")
            HingeGuard.check(p)
        }

        h.test("example 2: tablet 2560x1600 landscape") {
            val p = LayoutPlanner.plan(tablet)
            near(p.playScale, 1600f / 1920f, 1e-5f, "scale 0.833")
            h.eq(p.corridors[0].window, IRect(830, 0, 1730, 1600), "900x1600 centred, 830 px each side")
            h.eq(p.corridors[0].transform.rotation, 0, "tablets stay upright")
            val left = IRect(0, 0, 830, 1600)
            val right = IRect(1730, 0, 2560, 1600)
            h.check(left.contains(p.slot(HudKind.PAUSE)!!.rect), "pause in the left dock for a right-handed player")
            h.check(left.contains(p.slot(HudKind.MISSIONS)!!.rect), "missions in the left dock")
            h.check(left.contains(p.slot(HudKind.MULTIPLIER)!!.rect), "multiplier graph in the left dock")
            h.check(right.contains(p.slot(HudKind.RANK)!!.rect), "rank ticker in the right dock")
            h.eq(p.tapZone, IRect(0, 0, 2560, 1600), "anywhere in the window taps")
            h.check(p.splitOrbitAvailable, "Split-Orbit is on offer")
            h.check(p.slot(HudKind.MODE_TOGGLE) != null, "and its button is placed")
            HingeGuard.check(p)
        }

        h.test("example 3: foldable inner 2160x1856, flat, central crease") {
            val p = LayoutPlanner.plan(foldFlat)
            h.eq(p.posture, Posture.FLAT_FOLD, "posture")
            h.eq(p.exclusions, listOf(IRect(1050, 0, 1110, 1856)), "24 dp crease band = 60 px centred on the crease")
            near(p.playScale, 1856f / 1920f, 1e-5f, "scale 0.967")
            h.eq(p.corridors[0].window, IRect(3, 0, 1047, 1856), "1044x1856 inside the 1050 px left pane (left-handed)")
            h.eq(p.corridors[0].pane, IRect(0, 0, 1050, 1856), "left pane")
            h.check(IRect(1110, 0, 2160, 1856).contains(p.slot(HudKind.MISSIONS)!!.rect), "right pane carries the HUD")
            HingeGuard.check(p)
            val q = LayoutPlanner.plan(foldFlat.copy(hand = Hand.RIGHT))
            h.eq(q.corridors[0].window, IRect(1113, 0, 2157, 1856), "right-handed: the mirror image")
            HingeGuard.check(q)
        }

        h.test("example 4: tabletop, top pane 2160x928 rotated") {
            val p = LayoutPlanner.plan(tabletop)
            h.eq(p.posture, Posture.TABLETOP, "posture")
            h.eq(p.panes[0], IRect(0, 0, 2160, 928), "top pane")
            near(p.playScale, 928f / 1080f, 1e-5f, "scale 0.859")
            h.eq(p.corridors[0].transform.rotation, 90, "rotated: the world scrolls left to right")
            h.eq(p.corridors[0].window, IRect(255, 0, 1905, 928), "1650x928")
            near(928f / 1920f, 0.4833f, 1e-3f, "upright would be 0.483")
            val deck = IRect(0, 929, 2160, 1856)
            h.check(deck.contains(p.slot(HudKind.LAUNCH_PAD)!!.rect), "launch pad in the bottom pane")
            h.check(deck.contains(p.slot(HudKind.TELEMETRY)!!.rect), "telemetry deck in the bottom pane")
            h.check(!p.splitOrbitAvailable, "no Split-Orbit in tabletop")
            HingeGuard.check(p)
        }

        h.test("example 5: Split-Orbit on a 2560x1600 tablet") {
            val p = LayoutPlanner.plan(tablet.copy(wantSplitOrbit = true))
            h.eq(p.mode, Mode.SPLIT_ORBIT, "mode")
            near(p.playScale, 1600f / 1920f, 1e-5f, "scale 0.833")
            h.eq(p.corridors.map { it.window }, listOf(IRect(0, 0, 900, 1600), IRect(1660, 0, 2560, 1600)), "2 x (900x1600)")
            h.eq(p.splitMid, 1280, "midline")
            val board = p.slot(HudKind.SCOREBOARD)!!.rect
            h.check(IRect(900, 0, 1660, 1600).contains(board), "scoreboard lives in the 760 px centre column")
            h.check(p.slot(HudKind.PAUSE) != null && p.slot(HudKind.MODE_TOGGLE) != null, "pause and exit buttons in the column")
            HingeGuard.check(p)
        }

        h.test("example 6: Split-Orbit on a 2160x1856 foldable, hinge in the 72 px gap") {
            val p = LayoutPlanner.plan(foldFlat.copy(wantSplitOrbit = true))
            h.eq(p.mode, Mode.SPLIT_ORBIT, "mode")
            near(p.playScale, 1856f / 1920f, 1e-5f, "scale 0.967")
            h.eq(p.corridors.map { it.window }, listOf(IRect(0, 0, 1044, 1856), IRect(1116, 0, 2160, 1856)), "2 x (1044x1856)")
            h.check(IRect(1044, 0, 1116, 1856).contains(p.exclusions[0]), "the crease band sits inside the gap")
            h.check(p.slot(HudKind.SCOREBOARD) == null, "no room for a scoreboard column")
            h.check(p.slot(HudKind.SCORE_P1) != null && p.slot(HudKind.SCORE_P2) != null, "scores overlay each corridor instead")
            HingeGuard.check(p)
        }

        // ---- postures and edge cases -----------------------------------------------------------------------------

        h.test("book posture: the play pane follows the dominant hand") {
            val book = LayoutInput(2160, 1856, 2.5f, folds = listOf(fold(true, 1080, 1856, FoldState.HALF_OPENED, separating = true)))
            val r = LayoutPlanner.plan(book.copy(hand = Hand.RIGHT))
            val l = LayoutPlanner.plan(book.copy(hand = Hand.LEFT))
            h.eq(r.posture, Posture.BOOK, "posture")
            h.check(r.corridors[0].window.left >= 1080, "right-handed plays on the right half")
            h.check(l.corridors[0].window.right <= 1080, "left-handed plays on the left half")
            h.check(IRect(0, 0, 1080, 1856).contains(r.slot(HudKind.MISSIONS)!!.rect), "HUD on the other half")
            HingeGuard.check(r); HingeGuard.check(l)
        }

        h.test("book posture: Split-Orbit puts one corridor on each half") {
            val book = LayoutInput(
                2160, 1856, 2.5f, wantSplitOrbit = true,
                folds = listOf(fold(true, 1080, 1856, FoldState.HALF_OPENED, separating = true)),
            )
            val p = LayoutPlanner.plan(book)
            h.eq(p.mode, Mode.SPLIT_ORBIT, "mode")
            h.check(p.corridors[0].window.right <= 1080 && p.corridors[1].window.left >= 1080, "one per half")
            HingeGuard.check(p)
        }

        h.test("dual-screen hinge: occluding hinge gets padding and the larger pane plays") {
            val duo = LayoutInput(
                2784, 1800, 2.5f, // the spanned window, hinge 84 px wide
                folds = listOf(fold(true, 1392, 1800, FoldState.FLAT, occluding = true, separating = true, thick = 84)),
            )
            val p = LayoutPlanner.plan(duo)
            h.eq(p.posture, Posture.DUAL_FLAT, "posture")
            h.eq(p.exclusions[0].width, 84 + 2 * 20, "hinge bounds plus 8 dp padding each side")
            HingeGuard.check(p)
        }

        h.test("phone in landscape rotates; a tablet in landscape does not") {
            val land = LayoutPlanner.plan(LayoutInput(2400, 1080, 2.625f))
            h.eq(land.corridors[0].transform.rotation, 90, "compact + wide: rotate")
            near(land.playScale, 1.0f, 1e-5f, "scale 1.0 instead of 0.5625")
            h.eq(land.tapZone, IRect(0, 0, 2400, 1080), "whole window taps in landscape")
            HingeGuard.check(land)
            h.eq(LayoutPlanner.plan(tablet).corridors[0].transform.rotation, 0, "tablet stays upright")
        }

        h.test("flat crease near an edge: the corridor keeps its scale and plays in the big pane") {
            // the 76 px sliver on the left is dropped; the window is not shrunk by a crease it never touches
            val inp = LayoutInput(3000, 1600, 2.0f, folds = listOf(fold(true, 100, 1600, FoldState.FLAT)))
            val p = LayoutPlanner.plan(inp)
            h.eq(p.posture, Posture.FLAT_FOLD, "posture")
            near(p.playScale, 1600f / 1920f, 1e-5f, "full height scale")
            h.eq(p.corridors[0].pane, IRect(124, 0, 3000, 1600), "the pane right of the crease band")
            h.eq(p.panes.size, 1, "one usable pane")
            HingeGuard.check(p)
        }

        h.test("a window that is too small is flagged, not hidden") {
            val p = LayoutPlanner.plan(LayoutInput(400, 300, 2.0f))
            h.check(p.tooSmall, "tooSmall")
            HingeGuard.check(p)
            h.check(!LayoutPlanner.plan(phone).tooSmall, "a phone is fine")
        }

        h.test("Split-Orbit needs a big window, both corridors at 0.6 or better, and no horizontal band") {
            h.check(!LayoutPlanner.plan(phone.copy(wantSplitOrbit = true)).splitOrbitAvailable, "phone")
            h.check(!LayoutPlanner.plan(LayoutInput(1200, 1000, 2.0f, wantSplitOrbit = true)).splitOrbitAvailable, "scale would be below 0.6")
            val flatH = LayoutInput(2560, 1600, 2.0f, folds = listOf(fold(false, 800, 2560, FoldState.FLAT)), wantSplitOrbit = true)
            h.check(!LayoutPlanner.plan(flatH).splitOrbitAvailable, "a horizontal crease crosses both corridors")
            h.check(!LayoutPlanner.plan(tabletop.copy(wantSplitOrbit = true)).splitOrbitAvailable, "tabletop")
            h.eq(LayoutPlanner.plan(tabletop.copy(wantSplitOrbit = true)).mode, Mode.SOLO, "and asking for it falls back to solo")
            val big = LayoutPlanner.plan(LayoutInput(1400, 1800, 2.0f, wantSplitOrbit = true))
            h.check(big.splitOrbitAvailable, "a tall tablet window qualifies")
            h.check(big.playScale >= 0.6f, "at 0.6 or better")
        }

        h.test("Split-Orbit centre column is capped on very wide windows") {
            val p = LayoutPlanner.plan(LayoutInput(3840, 1200, 2.0f, wantSplitOrbit = true))
            h.eq(p.mode, Mode.SPLIT_ORBIT, "mode")
            val a = p.corridors[0].window
            val b = p.corridors[1].window
            h.check(b.left - a.right <= 800, "gap is at most 400 dp = 800 px, was ${b.left - a.right}")
            h.check(abs((3840 - b.right) - a.left) <= 1, "symmetric margins")
            HingeGuard.check(p)
        }

        h.test("insets that swallow the window fall back to the whole window") {
            val p = LayoutPlanner.plan(LayoutInput(500, 500, 2.0f, Insets(300, 300, 300, 300)))
            h.eq(p.safe, IRect(0, 0, 500, 500), "safe rect")
            HingeGuard.check(p)
        }

        h.test("folds that cover the window are dropped and flagged") {
            val p = LayoutPlanner.plan(LayoutInput(300, 300, 2.0f, folds = listOf(fold(true, 150, 300, FoldState.FLAT, occluding = true, thick = 280))))
            h.check(p.tooSmall, "tooSmall")
            h.check(p.exclusions.isEmpty(), "bands dropped so the plan is self-consistent")
            HingeGuard.check(p)
        }

        h.test("significance: bar jitter is ignored, a fold or a rotation is not") {
            val a = LayoutPlanner.plan(phone)
            val jitter = LayoutPlanner.plan(phone.copy(insets = Insets(0, 112, 0, 72)))
            h.check(!jitter.differsSignificantly(a, 5), "2 px inset change")
            h.check(LayoutPlanner.plan(foldFlat).differsSignificantly(LayoutPlanner.plan(tabletop), 5), "flat to tabletop")
            h.check(LayoutPlanner.plan(LayoutInput(2400, 1080, 2.625f)).differsSignificantly(a, 5), "portrait to landscape")
            h.check(LayoutPlanner.plan(tablet.copy(wantSplitOrbit = true)).differsSignificantly(LayoutPlanner.plan(tablet), 5), "solo to Split-Orbit")
            h.check(!a.differsSignificantly(a, 5), "a plan does not differ from itself")
        }

        h.test("the planner is deterministic: equal input, equal plan") {
            h.eq(LayoutPlanner.plan(foldFlat), LayoutPlanner.plan(foldFlat.copy()), "foldable")
            h.eq(LayoutPlanner.plan(tabletop), LayoutPlanner.plan(tabletop.copy()), "tabletop")
        }

        // ---- the hinge guard, fuzzed ------------------------------------------------------------------------------

        h.test("fuzz: 40,000 random windows and folds never put anything on a hinge") {
            val rng = Random(20260202)
            val postures = IntArray(Posture.values().size)
            var splits = 0
            var rotated = 0
            var bad = 0
            for (n in 0 until 40_000) {
                val inp = randomInput(rng)
                val p = LayoutPlanner.plan(inp)
                val v = HingeGuard.violations(p)
                if (v.isNotEmpty()) {
                    bad++
                    if (bad <= 5) h.check(false, "violation for $inp: ${v.joinToString("; ")}")
                }
                postures[p.posture.ordinal]++
                if (p.mode == Mode.SPLIT_ORBIT) splits++
                if (p.corridors[0].transform.rotated) rotated++
                for (c in p.corridors) {
                    val wl = if (c.transform.rotated) Logical.H else Logical.W
                    h.check(abs(c.window.width - Math.round(wl * c.transform.scale)) <= 1, "window width follows the scale")
                    h.check(c.transform.scale > 0f, "scale positive")
                }
                h.eq(p, LayoutPlanner.plan(inp), "deterministic")
            }
            h.eq(bad, 0, "plans with violations")
            for (po in Posture.values()) h.check(postures[po.ordinal] > 200, "fuzz reached $po: ${postures[po.ordinal]} times")
            h.check(splits > 200, "fuzz reached Split-Orbit: $splits")
            h.check(rotated > 200, "fuzz reached a rotated corridor: $rotated")
        }

        // ---- ResumeGate --------------------------------------------------------------------------------------------

        h.test("gate: a significant change mid-run starts a 3 second countdown, then runs again") {
            val g = ResumeGate()
            g.onLayoutChanged(significant = true, runInProgress = true)
            h.eq(g.phase, ResumeGate.Phase.COUNTDOWN, "phase")
            h.eq(g.secondsLeft, 3, "starts at 3")
            h.check(!g.simMayRun, "sim frozen")
            var t = 1_000_000_000L
            g.onFrame(t)
            val seen = ArrayList<Int>()
            for (i in 0 until 400) {
                t += 10_000_000L
                g.onFrame(t)
                if (seen.isEmpty() || seen.last() != g.secondsLeft) seen.add(g.secondsLeft)
                if (g.simMayRun) break
            }
            h.eq(seen.take(3), listOf(3, 2, 1), "digits count down")
            h.eq(g.phase, ResumeGate.Phase.RUNNING, "running again")
            h.check(g.consumeResumed(), "resume flag raised")
            h.check(!g.consumeResumed(), "and only once")
        }

        h.test("gate: the countdown takes 3 seconds of frames, no more and no less") {
            val g = ResumeGate()
            g.onLayoutChanged(true, true)
            var t = 5_000_000_000L
            g.onFrame(t)
            var frames = 0
            while (!g.simMayRun && frames < 1000) { t += 8_333_333L; g.onFrame(t); frames++ }
            val ms = frames * 8.333333
            h.check(ms in 2990.0..3010.0, "took $ms ms")
        }

        h.test("gate: a stalled frame cannot skip the countdown") {
            val g = ResumeGate()
            g.onLayoutChanged(true, true)
            g.onFrame(1_000_000_000L)
            g.onFrame(11_000_000_000L) // 10 s stall
            h.eq(g.phase, ResumeGate.Phase.COUNTDOWN, "still counting")
            h.check(g.secondsLeft == 3, "only 100 ms went by, ${g.secondsLeft} left")
        }

        h.test("gate: small changes and idle sims do not pause; repeated changes restart the count") {
            val g = ResumeGate()
            g.onLayoutChanged(false, true)
            h.eq(g.phase, ResumeGate.Phase.RUNNING, "insignificant")
            g.onLayoutChanged(true, false)
            h.eq(g.phase, ResumeGate.Phase.RUNNING, "no run in progress")
            g.onLayoutChanged(true, true)
            var t = 1_000_000_000L
            g.onFrame(t)
            for (i in 0 until 150) { t += 10_000_000L; g.onFrame(t) }
            h.eq(g.secondsLeft, 2, "1.5 s in")
            g.onLayoutChanged(true, true)
            h.eq(g.secondsLeft, 3, "a second fold restarts it")
        }

        h.test("gate: leaving the app pauses, coming back counts down") {
            val g = ResumeGate()
            g.onHostStopped(runInProgress = true)
            h.eq(g.phase, ResumeGate.Phase.PAUSED_HOST, "paused")
            g.onLayoutChanged(true, true)
            h.eq(g.phase, ResumeGate.Phase.PAUSED_HOST, "layout changes while away do not restart anything")
            g.onFrame(1_000_000_000L); g.onFrame(9_000_000_000L)
            h.eq(g.phase, ResumeGate.Phase.PAUSED_HOST, "no time passes while away")
            g.onHostStarted()
            h.eq(g.phase, ResumeGate.Phase.COUNTDOWN, "countdown on return")
            val dead = ResumeGate()
            dead.onHostStopped(runInProgress = false)
            h.eq(dead.phase, ResumeGate.Phase.RUNNING, "a finished run needs no pause")
        }

        h.test("gate: user pause survives folds and app switches, resume goes through the countdown") {
            val g = ResumeGate()
            g.userPause(true)
            h.eq(g.phase, ResumeGate.Phase.PAUSED_USER, "paused")
            g.onLayoutChanged(true, true); g.onHostStopped(true); g.onHostStarted()
            h.eq(g.phase, ResumeGate.Phase.PAUSED_USER, "still paused")
            g.userResume()
            h.eq(g.phase, ResumeGate.Phase.COUNTDOWN, "countdown")
            g.userPause(true)
            h.eq(g.phase, ResumeGate.Phase.PAUSED_USER, "can pause again during the countdown")
            g.reset()
            h.eq(g.phase, ResumeGate.Phase.RUNNING, "a new run clears it")
        }

        // ---- input ---------------------------------------------------------------------------------------------------

        h.test("router: phone tap zone, pause button, tablet anywhere") {
            val p = LayoutPlanner.plan(phone)
            val pause = p.slot(HudKind.PAUSE)!!.rect
            h.eq(TapRouter.route(p, pause.centerX, pause.centerY), Route.PAUSE, "pause button")
            h.eq(TapRouter.route(p, 540, 300), Route.NONE, "top 25% of the safe area is not a tap zone")
            h.eq(TapRouter.route(p, 540, 700), Route.TAP, "just inside the zone")
            h.eq(TapRouter.route(p, 540, 2000), Route.TAP, "lower area")
            h.eq(TapRouter.route(p, 540, 2390), Route.NONE, "under the safe area (gesture bar)")
            val t = LayoutPlanner.plan(tablet)
            h.eq(TapRouter.route(t, 1, 1), Route.TAP, "tablet corner")
            val panel = t.slot(HudKind.MISSIONS)!!.rect
            h.eq(TapRouter.route(t, panel.centerX, panel.centerY), Route.TAP, "docked panels do not swallow taps")
            val toggle = t.slot(HudKind.MODE_TOGGLE)!!.rect
            h.eq(TapRouter.route(t, toggle.centerX, toggle.centerY), Route.MODE_TOGGLE, "mode toggle")
        }

        h.test("router: Split-Orbit divides at the midline; buttons still win") {
            val p = LayoutPlanner.plan(tablet.copy(wantSplitOrbit = true))
            h.eq(TapRouter.route(p, 10, 800), Route.TAP_P1, "left")
            h.eq(TapRouter.route(p, p.splitMid - 1, 800), Route.TAP_P1, "last pixel left of the midline")
            h.eq(TapRouter.route(p, p.splitMid, 800), Route.TAP_P2, "the midline itself is P2")
            h.eq(TapRouter.route(p, 2500, 800), Route.TAP_P2, "right")
            val pause = p.slot(HudKind.PAUSE)!!.rect
            h.eq(TapRouter.route(p, pause.centerX, pause.centerY), Route.PAUSE, "pause in the centre column")
        }

        h.test("keys: solo mapping") {
            for (k in intArrayOf(KeyCodes.SPACE, KeyCodes.ENTER, KeyCodes.NUMPAD_ENTER, KeyCodes.DPAD_CENTER, KeyCodes.BUTTON_A, 97, 99, 102, 105, 106, KeyCodes.BUTTON_1, KeyCodes.BUTTON_16)) {
                h.eq(KeyMap.action(k, Mode.SOLO, -1), KeyAction.TAP, "key $k taps")
            }
            for (k in intArrayOf(KeyCodes.BACK, KeyCodes.ESCAPE, KeyCodes.P, KeyCodes.BUTTON_START, KeyCodes.BUTTON_SELECT, KeyCodes.BUTTON_MODE)) {
                h.eq(KeyMap.action(k, Mode.SOLO, -1), KeyAction.PAUSE, "key $k pauses")
            }
            h.eq(KeyMap.action(KeyCodes.A, Mode.SOLO, -1), KeyAction.NONE, "letters mean nothing in solo")
        }

        h.test("keys: Split-Orbit mapping") {
            h.eq(KeyMap.action(KeyCodes.A, Mode.SPLIT_ORBIT, -1), KeyAction.TAP_P1, "A")
            h.eq(KeyMap.action(KeyCodes.SHIFT_LEFT, Mode.SPLIT_ORBIT, -1), KeyAction.TAP_P1, "left shift")
            h.eq(KeyMap.action(KeyCodes.L, Mode.SPLIT_ORBIT, -1), KeyAction.TAP_P2, "L")
            h.eq(KeyMap.action(KeyCodes.SHIFT_RIGHT, Mode.SPLIT_ORBIT, -1), KeyAction.TAP_P2, "right shift")
            h.eq(KeyMap.action(KeyCodes.SPACE, Mode.SPLIT_ORBIT, -1), KeyAction.NONE, "space is nobody's")
            h.eq(KeyMap.action(KeyCodes.ENTER, Mode.SPLIT_ORBIT, -1), KeyAction.NONE, "enter is nobody's")
            h.eq(KeyMap.action(KeyCodes.BUTTON_A, Mode.SPLIT_ORBIT, 0), KeyAction.TAP_P1, "first pad")
            h.eq(KeyMap.action(97, Mode.SPLIT_ORBIT, 1), KeyAction.TAP_P2, "second pad")
            h.eq(KeyMap.action(KeyCodes.BUTTON_A, Mode.SPLIT_ORBIT, -1), KeyAction.NONE, "a third pad has no player")
            h.eq(KeyMap.action(KeyCodes.BUTTON_START, Mode.SPLIT_ORBIT, 1), KeyAction.PAUSE, "start pauses for either")
            h.eq(KeyMap.action(KeyCodes.ESCAPE, Mode.SPLIT_ORBIT, -1), KeyAction.PAUSE, "escape pauses")
        }

        h.test("keys: gamepad button ranges and slot assignment") {
            h.check(!KeyCodes.isGamepadButton(95) && KeyCodes.isGamepadButton(96), "lower edge")
            h.check(KeyCodes.isGamepadButton(110) && !KeyCodes.isGamepadButton(111), "upper edge")
            h.check(!KeyCodes.isGamepadButton(187) && KeyCodes.isGamepadButton(188), "generic block start")
            h.check(KeyCodes.isGamepadButton(203) && !KeyCodes.isGamepadButton(204), "generic block end")
            val s = GamepadSlots()
            h.eq(s.slotFor(41), 0, "first device")
            h.eq(s.slotFor(87), 1, "second device")
            h.eq(s.slotFor(41), 0, "stable")
            h.eq(s.slotFor(5), -1, "third device")
            s.remove(41)
            h.eq(s.slotFor(5), 0, "freed slot is reused")
            h.eq(s.slotFor(87), 1, "other slot untouched")
            s.clear()
            h.eq(s.slotFor(87), 0, "clear forgets everyone")
        }
    }

    private fun randomInput(r: Random): LayoutInput {
        val w = 300 + r.nextInt(3300)
        val hh = 300 + r.nextInt(3300)
        val d = 1.0f + r.nextFloat() * 2.5f
        fun ins() = r.nextInt(maxOf(1, minOf(w, hh) / 10))
        val folds = ArrayList<FoldInfo>()
        val n = when (val x = r.nextInt(100)) { in 0..49 -> 0; in 50..89 -> 1; else -> 2 + x % 1 }
        for (i in 0 until n) {
            val vertical = r.nextBoolean()
            val span = if (vertical) hh else w
            val cross = if (vertical) w else hh
            val at = (cross * (0.25 + r.nextDouble() * 0.5)).toInt()
            val state = if (r.nextInt(3) == 0) FoldState.HALF_OPENED else FoldState.FLAT
            val occ = r.nextInt(4) == 0
            val sep = state == FoldState.HALF_OPENED || r.nextInt(3) == 0
            val thick = if (occ) r.nextInt(minOf(120, cross / 12) + 1) else if (r.nextBoolean()) 0 else r.nextInt(30)
            folds.add(fold(vertical, at, span, state, occ, sep, thick))
        }
        return LayoutInput(
            w, hh, d, Insets(ins(), ins(), ins(), ins()), folds,
            if (r.nextBoolean()) Hand.LEFT else Hand.RIGHT, r.nextInt(3) != 0,
        )
    }

    fun run(): Int = h.run()
}
