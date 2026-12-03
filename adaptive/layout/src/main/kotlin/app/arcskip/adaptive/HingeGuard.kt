package app.arcskip.adaptive

/**
 * The structural check behind "never spawn planets or HUD buttons intersecting hinge or crease bounds".
 *
 * The sim cannot know where a hinge is, so the guarantee is geometric: every corridor and every HUD slot sits
 * inside a pane, and panes are what is left after the exclusion bands are cut out. [violations] proves that for
 * a concrete plan; the tests run it over tens of thousands of random windows and folds, and debug builds run it
 * on every plan the app swaps in.
 */
object HingeGuard {
    fun violations(plan: LayoutPlan): List<String> {
        val out = ArrayList<String>()
        val whole = IRect(0, 0, plan.windowW, plan.windowH)
        fun onBand(r: IRect): Boolean = plan.exclusions.any { it.intersects(r) }

        if (!whole.contains(plan.safe)) out += "safe rect leaves the window"
        if (plan.corridors.isEmpty()) out += "no corridor"
        for ((i, c) in plan.corridors.withIndex()) {
            if (!plan.safe.contains(c.pane)) out += "corridor $i pane leaves the safe rect"
            if (!c.pane.contains(c.window)) out += "corridor $i window ${c.window} leaves its pane ${c.pane}"
            if (onBand(c.window)) out += "corridor $i window touches a hinge band"
            if (onBand(c.pane)) out += "corridor $i pane touches a hinge band"
            val tb = c.transform.bounds()
            if (tb != c.window) out += "corridor $i transform bounds $tb differ from window ${c.window}"
        }
        for ((i, s) in plan.hud.withIndex()) {
            if (s.rect.isEmpty) out += "${s.kind} slot is empty"
            if (!plan.safe.contains(s.rect)) out += "${s.kind} slot ${s.rect} leaves the safe rect"
            if (onBand(s.rect)) out += "${s.kind} slot ${s.rect} touches a hinge band"
            for (j in i + 1 until plan.hud.size) {
                if (s.rect.intersects(plan.hud[j].rect)) out += "${s.kind} overlaps ${plan.hud[j].kind}"
            }
        }
        if (!whole.contains(plan.tapZone)) out += "tap zone leaves the window"
        when (plan.mode) {
            Mode.SOLO -> {
                if (plan.corridors.size != 1) out += "solo plan must have one corridor"
                if (plan.splitMid != -1) out += "solo plan must not have a split midline"
            }
            Mode.SPLIT_ORBIT -> {
                if (plan.corridors.size != 2) {
                    out += "split plan must have two corridors"
                } else {
                    val a = plan.corridors[0].window
                    val b = plan.corridors[1].window
                    if (a.intersects(b)) out += "split corridors overlap"
                    if (plan.splitMid < a.right || plan.splitMid > b.left) out += "split midline is not between the corridors"
                    if (plan.corridors[0].transform.scale != plan.corridors[1].transform.scale) out += "split corridors differ in scale"
                    if (plan.playScale < LayoutTuning.MIN_SPLIT_SCALE - 1e-4f) out += "split scale ${plan.playScale} below minimum"
                }
            }
        }
        return out
    }

    /** Throws with every violation listed. For debug builds and tests. */
    fun check(plan: LayoutPlan) {
        val v = violations(plan)
        check(v.isEmpty()) { "layout plan violates the hinge guard:\n  " + v.joinToString("\n  ") }
    }
}
