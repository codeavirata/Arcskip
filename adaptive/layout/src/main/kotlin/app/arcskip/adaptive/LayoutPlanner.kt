package app.arcskip.adaptive

import kotlin.math.max
import kotlin.math.min

/** Every provisional number the planner uses, in one place. Distances are dp unless the name says otherwise. */
object LayoutTuning {
    /** Padding either side of a real (occluding) hinge. */
    const val HINGE_PAD_DP = 8

    /** A flat inner screen with a visible crease excludes at least this wide a band, centred on it. */
    const val CREASE_BAND_DP = 24

    /** Panes narrower or shorter than this cannot host anything and are dropped. */
    const val MIN_PANE_DP = 96

    /** A play area whose shortest side is below this is "compact": phone-like, bottom-aligned, may rotate. */
    const val COMPACT_DP = 600

    /** Rotate to 90 degrees only when it beats the upright scale by at least this factor. */
    const val ROTATE_GAIN = 1.05f

    /** Below this scale the host shows "window too small" instead of a game nobody can read. */
    const val MIN_PLAY_SCALE = 0.30f

    /** Split-Orbit is offered only when both corridors fit at this scale or better. */
    const val MIN_SPLIT_SCALE = 0.60f

    /** Split-Orbit is for tablets and unfolded foldables: the window's shortest side must reach this. */
    const val SPLIT_MIN_SIDE_DP = 600

    const val BUTTON_DP = 48
    const val EDGE_DP = 8
    const val DOCK_MIN_W_DP = 220
    const val DOCK_MIN_H_DP = 280
    const val PANEL_MIN_H_DP = 120
    const val PANEL_MAX_H_DP = 240
    const val BAND_MIN_H_DP = 64

    /** The scoreboard column between the two Split-Orbit corridors never grows past this. */
    const val SPLIT_CENTRE_MAX_DP = 400
    const val SCOREBOARD_MIN_W_DP = 200
    const val SCORE_W_DP = 120
    const val SCORE_H_DP = 64
    const val TELEMETRY_MIN_H_DP = 88
    const val DECK_MIN_H_DP = 200
    const val PAD_MIN_H_DP = 96

    /** Phones: the lower share of the safe area that counts as the tap zone (percent). */
    const val PHONE_TAP_ZONE_PCT = 75

    /** A corridor that moves or resizes by more than this counts as a real layout change (pauses a live run). */
    const val SIGNIFICANT_DP = 8
}

/**
 * Turns a window, its insets and its folding features into a [LayoutPlan]. Pure and deterministic: the same
 * input always gives an equal plan. It never imports sim-core; the only thing it knows about the game is the
 * 1080 x 1920 logical window (section 5.1, the fairness lock).
 */
object LayoutPlanner {
    private class Band(val rect: IRect, val vertical: Boolean, val fold: FoldInfo)

    /** A logical window placed in [pane]: centred, or bottom-aligned when upright and compact, or at an explicit spot. */
    private class Fit(
        val pane: IRect,
        val scale: Float,
        val rotated: Boolean,
        val compact: Boolean,
        fixedX: Int = Int.MIN_VALUE,
        fixedY: Int = Int.MIN_VALUE,
    ) {
        val transform: ViewTransform
        val window: IRect

        init {
            val wl = if (rotated) Logical.H else Logical.W
            val hl = if (rotated) Logical.W else Logical.H
            val w = Math.round(wl * scale)
            val h = Math.round(hl * scale)
            val x = if (fixedX != Int.MIN_VALUE) fixedX else pane.left + (pane.width - w) / 2
            val y = if (fixedY != Int.MIN_VALUE) fixedY
            else if (!rotated && compact) pane.bottom - h else pane.top + (pane.height - h) / 2
            transform = ViewTransform(scale, if (rotated) 90 else 0, x.toFloat(), y.toFloat())
            window = IRect(x, y, x + w, y + h)
        }
    }

    private class Ctx(val inp: LayoutInput, val d: Float, val safe: IRect, val bands: List<Band>, val panes: List<IRect>) {
        fun dp(v: Int): Int = Math.round(v * d)
    }

    fun plan(input: LayoutInput): LayoutPlan {
        val d = if (input.density < 0.5f) 0.5f else input.density
        val w = max(input.windowW, 1)
        val h = max(input.windowH, 1)
        val ins = input.insets
        var safe = IRect(max(ins.left, 0), max(ins.top, 0), w - max(ins.right, 0), h - max(ins.bottom, 0))
        if (safe.isEmpty) safe = IRect(0, 0, w, h)
        val inp = if (input.windowW == w && input.windowH == h && input.density == d) input else input.copy(windowW = w, windowH = h, density = d)

        // Exclusion bands: a fold always runs the full length of the window along its axis.
        val bands = ArrayList<Band>()
        for (f in input.folds) {
            val b = band(f, w, h, d)
            if (b.rect.intersects(safe)) bands.add(b)
        }
        var ctx = Ctx(inp, d, safe, bands, splitPanes(safe, bands, Math.round(LayoutTuning.MIN_PANE_DP * d)))
        if (ctx.panes.isEmpty()) {
            // Folds ate the whole window. Plan as if they were not there and say so through tooSmall.
            ctx = Ctx(inp, d, safe, emptyList(), listOf(safe))
            return finish(ctx, forcedTooSmall = true)
        }
        return finish(ctx, forcedTooSmall = false)
    }

    private fun finish(ctx: Ctx, forcedTooSmall: Boolean): LayoutPlan {
        val posture = postureOf(ctx)
        val split = splitGeometry(ctx, posture)
        val available = split != null
        val base = if (ctx.inp.wantSplitOrbit && split != null) planSplit(ctx, posture, split) else planSolo(ctx, posture, available)
        return if (forcedTooSmall) base.copy(tooSmall = true) else base
    }

    // ---- exclusions ---------------------------------------------------------------------------------------------

    private fun band(f: FoldInfo, w: Int, h: Int, d: Float): Band {
        val vertical = f.orientation == FoldOrientation.VERTICAL
        val thickness0 = if (vertical) f.bounds.width else f.bounds.height
        val t = when {
            f.occluding -> thickness0 + 2 * Math.round(LayoutTuning.HINGE_PAD_DP * d)
            f.state == FoldState.FLAT && !f.separating -> max(thickness0, Math.round(LayoutTuning.CREASE_BAND_DP * d))
            else -> thickness0
        }.coerceAtLeast(1)
        val rect = if (vertical) {
            val l = f.bounds.centerX - t / 2
            IRect(l, 0, l + t, h)
        } else {
            val tp = f.bounds.centerY - t / 2
            IRect(0, tp, w, tp + t)
        }
        return Band(rect, vertical, f)
    }

    /** Cuts [safe] along every band and drops pieces too small to use. Sorted by (top, left). */
    private fun splitPanes(safe: IRect, bands: List<Band>, minPx: Int): List<IRect> {
        var cur: List<IRect> = listOf(safe)
        for (b in bands) {
            val next = ArrayList<IRect>()
            for (r in cur) {
                if (!r.intersects(b.rect)) {
                    next.add(r)
                    continue
                }
                if (b.vertical) {
                    if (b.rect.left > r.left) next.add(IRect(r.left, r.top, min(b.rect.left, r.right), r.bottom))
                    if (b.rect.right < r.right) next.add(IRect(max(b.rect.right, r.left), r.top, r.right, r.bottom))
                } else {
                    if (b.rect.top > r.top) next.add(IRect(r.left, r.top, r.right, min(b.rect.top, r.bottom)))
                    if (b.rect.bottom < r.bottom) next.add(IRect(r.left, max(b.rect.bottom, r.top), r.right, r.bottom))
                }
            }
            cur = next
        }
        return cur.filter { min(it.width, it.height) >= minPx }.sortedWith(compareBy<IRect>({ it.top }, { it.left }))
    }

    private fun postureOf(ctx: Ctx): Posture {
        if (ctx.bands.isEmpty()) return Posture.NORMAL
        val folds = ctx.bands.map { it.fold }
        val p = folds.firstOrNull { it.state == FoldState.HALF_OPENED }
            ?: folds.firstOrNull { it.separating || it.occluding }
            ?: folds[0]
        return when {
            p.state == FoldState.HALF_OPENED -> if (p.orientation == FoldOrientation.HORIZONTAL) Posture.TABLETOP else Posture.BOOK
            p.separating || p.occluding -> Posture.DUAL_FLAT
            else -> Posture.FLAT_FOLD
        }
    }

    // ---- fitting the logical window into a pane ---------------------------------------------------------------

    private fun fit(ctx: Ctx, pane: IRect): Fit {
        val su = min(pane.width / Logical.W.toFloat(), pane.height / Logical.H.toFloat())
        val sr = min(pane.width / Logical.H.toFloat(), pane.height / Logical.W.toFloat())
        val compact = min(pane.width, pane.height) < ctx.dp(LayoutTuning.COMPACT_DP)
        val rotate = compact && sr > su * LayoutTuning.ROTATE_GAIN
        return Fit(pane, if (rotate) sr else su, rotate, compact)
    }

    /** Prefer the pane on the dominant-hand side, then the one nearer the top. */
    private fun handOrder(hand: Hand): Comparator<IRect> =
        if (hand == Hand.RIGHT) compareBy<IRect>({ -it.left }, { it.top }) else compareBy<IRect>({ it.left }, { it.top })

    private fun bestPane(ctx: Ctx, candidates: List<IRect>): IRect {
        var best = candidates[0]
        var bestScale = fit(ctx, best).scale
        for (i in 1 until candidates.size) {
            val s = fit(ctx, candidates[i]).scale
            val better = s > bestScale + 1e-6f ||
                (kotlin.math.abs(s - bestScale) <= 1e-6f && handOrder(ctx.inp.hand).compare(candidates[i], best) < 0)
            if (better) {
                best = candidates[i]
                bestScale = s
            }
        }
        return best
    }

    private fun playPane(ctx: Ctx, posture: Posture): IRect {
        return when (posture) {
            Posture.NORMAL -> ctx.safe
            Posture.TABLETOP -> ctx.panes[0] // sorted by top: the pane above the hinge
            Posture.BOOK -> {
                val byHand = ctx.panes.sortedWith(handOrder(ctx.inp.hand))[0]
                val best = bestPane(ctx, ctx.panes)
                if (fit(ctx, byHand).scale < 0.5f * fit(ctx, best).scale) best else byHand
            }
            Posture.DUAL_FLAT -> bestPane(ctx, ctx.panes)
            // A crease cuts the screen into panes; the corridor always lives wholly inside the best one, so it can
            // never straddle the crease even when the centred position would have happened to miss it.
            Posture.FLAT_FOLD -> bestPane(ctx, ctx.panes)
        }
    }

    // ---- solo -------------------------------------------------------------------------------------------------

    private fun planSolo(ctx: Ctx, posture: Posture, splitAvailable: Boolean): LayoutPlan {
        val pane = playPane(ctx, posture)
        val f = fit(ctx, pane)
        val corridor = Corridor(f.window, pane, f.transform)
        val hud = ArrayList<HudSlot>()
        val edge = ctx.dp(LayoutTuning.EDGE_DP)
        val btn = ctx.dp(LayoutTuning.BUTTON_DP)
        val hand = ctx.inp.hand

        // Docks: big free rectangles beside the window and the other panes.
        val docks = ArrayList<IRect>()
        val minDw = ctx.dp(LayoutTuning.DOCK_MIN_W_DP)
        val minDh = ctx.dp(LayoutTuning.DOCK_MIN_H_DP)
        if (posture != Posture.TABLETOP) {
            val left = IRect(pane.left, pane.top, f.window.left, pane.bottom).inset(edge)
            val right = IRect(f.window.right, pane.top, pane.right, pane.bottom).inset(edge)
            for (r in listOf(left, right)) if (r.width >= minDw && r.height >= minDh) docks.add(r)
            for (p in ctx.panes) if (p != pane) {
                val r = p.inset(edge)
                if (r.width >= minDw && r.height >= minDh) docks.add(r)
            }
        }
        // First dock is on the side opposite the dominant hand: it carries the pause button.
        val ordered = if (hand == Hand.RIGHT) docks.sortedBy { it.left } else docks.sortedByDescending { it.left }

        var pauseRect: IRect? = null
        if (ordered.isNotEmpty()) {
            val a = ordered[0]
            val outerLeft = a.centerX < ctx.inp.windowW / 2
            val px = if (outerLeft) a.left else a.right - btn
            pauseRect = IRect(px, a.top, px + btn, a.top + btn)
            hud.add(HudSlot(HudKind.PAUSE, pauseRect))
            if (splitAvailable) {
                val tx = if (outerLeft) pauseRect.right + edge else pauseRect.left - edge - btn
                hud.add(HudSlot(HudKind.MODE_TOGGLE, IRect(tx, a.top, tx + btn, a.top + btn)))
            }
            val stackTop = a.top + btn + edge
            val stackA = IRect(a.left, stackTop, a.right, a.bottom)
            val itemsA = if (ordered.size == 1) listOf(HudKind.MISSIONS, HudKind.RANK, HudKind.MULTIPLIER)
            else listOf(HudKind.MISSIONS, HudKind.MULTIPLIER)
            hud.addAll(stack(ctx, stackA, itemsA))
            if (ordered.size >= 2) hud.addAll(stack(ctx, ordered[1], listOf(HudKind.RANK)))
        } else {
            val bandRect = IRect(pane.left, pane.top, pane.right, f.window.top).inset(edge)
            val hasBand = bandRect.height >= btn && bandRect.width > 3 * btn
            val leftSide = hand == Hand.RIGHT // pause opposite the dominant hand
            val area = if (hasBand) bandRect else IRect(f.window.left, f.window.top, f.window.right, f.window.bottom).inset(edge)
            val px = if (leftSide) area.left else area.right - btn
            pauseRect = IRect(px, area.top, px + btn, area.top + btn)
            hud.add(HudSlot(HudKind.PAUSE, pauseRect))
            var next = if (leftSide) pauseRect.right + edge else pauseRect.left - edge
            if (splitAvailable) {
                val tx = if (leftSide) next else next - btn
                hud.add(HudSlot(HudKind.MODE_TOGGLE, IRect(tx, area.top, tx + btn, area.top + btn)))
                next = if (leftSide) tx + btn + edge else tx - edge
            }
            if (hasBand) {
                val chip = if (leftSide) IRect(next, area.top, area.right, area.top + btn) else IRect(area.left, area.top, next, area.top + btn)
                if (chip.width >= ctx.dp(120)) hud.add(HudSlot(HudKind.MISSION_CHIP, chip))
            }
        }

        if (posture == Posture.TABLETOP) addDeck(ctx, hud, pane)

        val tapZone = if (posture == Posture.NORMAL && f.compact && !f.rotated) {
            val s = ctx.safe
            IRect(s.left, s.top + s.height * (100 - LayoutTuning.PHONE_TAP_ZONE_PCT) / 100, s.right, s.bottom)
        } else {
            IRect(0, 0, ctx.inp.windowW, ctx.inp.windowH)
        }

        return LayoutPlan(
            windowW = ctx.inp.windowW, windowH = ctx.inp.windowH, density = ctx.d, safe = ctx.safe,
            posture = posture, mode = Mode.SOLO, corridors = listOf(corridor), hud = hud, tapZone = tapZone,
            exclusions = ctx.bands.map { it.rect }, panes = ctx.panes, splitMid = -1,
            splitOrbitAvailable = splitAvailable, tooSmall = f.scale < LayoutTuning.MIN_PLAY_SCALE,
        )
    }

    /** Tabletop: the pane below the hinge becomes a telemetry strip over a big launch pad. */
    private fun addDeck(ctx: Ctx, hud: MutableList<HudSlot>, playPane: IRect) {
        val deck = ctx.panes.filter { it != playPane && it.top >= playPane.bottom }.minByOrNull { it.top } ?: return
        val edge = ctx.dp(LayoutTuning.EDGE_DP)
        val r = deck.inset(edge)
        if (r.height < ctx.dp(LayoutTuning.PAD_MIN_H_DP)) return
        if (r.height >= ctx.dp(LayoutTuning.DECK_MIN_H_DP)) {
            val th = max(ctx.dp(LayoutTuning.TELEMETRY_MIN_H_DP), r.height * 28 / 100)
            hud.add(HudSlot(HudKind.TELEMETRY, IRect(r.left, r.top, r.right, r.top + th)))
            hud.add(HudSlot(HudKind.LAUNCH_PAD, IRect(r.left, r.top + th + edge, r.right, r.bottom)))
        } else {
            hud.add(HudSlot(HudKind.LAUNCH_PAD, r))
        }
    }

    /** Stacks panels top to bottom inside [r], dropping the lowest priority ones that do not fit. */
    private fun stack(ctx: Ctx, r: IRect, kinds: List<HudKind>): List<HudSlot> {
        val gap = ctx.dp(LayoutTuning.EDGE_DP)
        val minH = ctx.dp(LayoutTuning.PANEL_MIN_H_DP)
        val maxH = ctx.dp(LayoutTuning.PANEL_MAX_H_DP)
        var n = kinds.size
        while (n > 0 && n * minH + (n - 1) * gap > r.height) n--
        if (n == 0) return emptyList()
        val each = min(maxH, (r.height - (n - 1) * gap) / n)
        val out = ArrayList<HudSlot>(n)
        var y = r.top
        for (i in 0 until n) {
            out.add(HudSlot(kinds[i], IRect(r.left, y, r.right, y + each)))
            y += each + gap
        }
        return out
    }

    // ---- Split-Orbit --------------------------------------------------------------------------------------------

    private class SplitGeom(val left: Fit, val right: Fit)

    private fun splitGeometry(ctx: Ctx, posture: Posture): SplitGeom? {
        if (posture == Posture.TABLETOP) return null
        if (ctx.bands.any { !it.vertical }) return null
        val safe = ctx.safe
        if (min(safe.width, safe.height) < ctx.dp(LayoutTuning.SPLIT_MIN_SIDE_DP)) return null
        val pl: IRect
        val pr: IRect
        var margin = 0
        val s: Float
        if (ctx.bands.isEmpty()) {
            // floor(width / 2) so that two rounded windows can never overlap by a pixel
            s = min(safe.height / Logical.H.toFloat(), (safe.width / 2) / Logical.W.toFloat())
            pl = safe
            pr = safe
        } else {
            val byLeft = ctx.panes.sortedBy { it.left }
            if (byLeft.size < 2) return null
            pl = byLeft.first()
            pr = byLeft.last()
            if (pl == pr) return null
            s = min(safe.height / Logical.H.toFloat(), min(pl.width, pr.width) / Logical.W.toFloat())
        }
        if (s < LayoutTuning.MIN_SPLIT_SCALE) return null
        val w = Math.round(Logical.W * s)
        val hh = Math.round(Logical.H * s)
        val y = safe.top + (safe.height - hh) / 2
        val lx: Int
        val rx: Int
        if (ctx.bands.isEmpty()) {
            val leftover = safe.width - 2 * w
            val centre = min(leftover, ctx.dp(LayoutTuning.SPLIT_CENTRE_MAX_DP))
            margin = (leftover - centre) / 2
            lx = safe.left + margin
            rx = safe.right - margin - w
        } else {
            lx = pl.left
            rx = pr.right - w
        }
        val mid = (lx + w + rx) / 2
        val lPane = if (ctx.bands.isEmpty()) IRect(safe.left, safe.top, mid, safe.bottom) else pl
        val rPane = if (ctx.bands.isEmpty()) IRect(mid, safe.top, safe.right, safe.bottom) else pr
        return SplitGeom(Fit(lPane, s, false, false, lx, y), Fit(rPane, s, false, false, rx, y))
    }

    private fun planSplit(ctx: Ctx, posture: Posture, g: SplitGeom): LayoutPlan {
        val edge = ctx.dp(LayoutTuning.EDGE_DP)
        val btn = ctx.dp(LayoutTuning.BUTTON_DP)
        val lw = g.left.window
        val rw = g.right.window
        val mid = (lw.right + rw.left) / 2
        val gap = IRect(lw.right, ctx.safe.top, rw.left, ctx.safe.bottom)
        val hud = ArrayList<HudSlot>()
        val roomForBoard = gap.width >= ctx.dp(LayoutTuning.SCOREBOARD_MIN_W_DP) && ctx.bands.none { it.rect.intersects(gap) }
        if (roomForBoard) {
            val col = gap.inset(edge)
            val px = col.centerX - btn / 2
            hud.add(HudSlot(HudKind.PAUSE, IRect(px, col.top, px + btn, col.top + btn)))
            val ty = col.top + btn + edge
            hud.add(HudSlot(HudKind.MODE_TOGGLE, IRect(px, ty, px + btn, ty + btn)))
            hud.add(HudSlot(HudKind.SCOREBOARD, IRect(col.left, ty + btn + edge, col.right, col.bottom)))
        } else {
            val sw = max(1, min(ctx.dp(LayoutTuning.SCORE_W_DP), lw.width - btn - 3 * edge))
            val sh = ctx.dp(LayoutTuning.SCORE_H_DP)
            hud.add(HudSlot(HudKind.SCORE_P1, IRect(lw.left + edge, lw.top + edge, lw.left + edge + sw, lw.top + edge + sh)))
            hud.add(HudSlot(HudKind.SCORE_P2, IRect(rw.right - edge - sw, rw.top + edge, rw.right - edge, rw.top + edge + sh)))
            val px = lw.right - edge - btn
            hud.add(HudSlot(HudKind.PAUSE, IRect(px, lw.top + edge, px + btn, lw.top + edge + btn)))
            hud.add(HudSlot(HudKind.MODE_TOGGLE, IRect(px, lw.top + 2 * edge + btn, px + btn, lw.top + 2 * edge + 2 * btn)))
        }
        return LayoutPlan(
            windowW = ctx.inp.windowW, windowH = ctx.inp.windowH, density = ctx.d, safe = ctx.safe,
            posture = posture, mode = Mode.SPLIT_ORBIT,
            corridors = listOf(Corridor(lw, g.left.pane, g.left.transform), Corridor(rw, g.right.pane, g.right.transform)),
            hud = hud, tapZone = IRect(0, 0, ctx.inp.windowW, ctx.inp.windowH),
            exclusions = ctx.bands.map { it.rect }, panes = ctx.panes, splitMid = mid,
            splitOrbitAvailable = true, tooSmall = false,
        )
    }
}
