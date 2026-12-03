package app.arcskip.adaptive

enum class Hand { LEFT, RIGHT }

enum class FoldOrientation { HORIZONTAL, VERTICAL }

enum class FoldState { FLAT, HALF_OPENED }

/**
 * One folding feature in window coordinates, already translated from androidx.window by the Android layer.
 * [occluding] is OcclusionType.FULL (a real hinge covers pixels); [separating] is FoldingFeature.isSeparating.
 */
data class FoldInfo(
    val bounds: IRect,
    val orientation: FoldOrientation,
    val state: FoldState,
    val occluding: Boolean,
    val separating: Boolean,
)

/** Everything the planner needs. Plain numbers, so it runs on a JVM and is trivially testable. */
data class LayoutInput(
    val windowW: Int,
    val windowH: Int,
    /** Pixels per dp. */
    val density: Float,
    val insets: Insets = Insets.NONE,
    val folds: List<FoldInfo> = emptyList(),
    val hand: Hand = Hand.RIGHT,
    val wantSplitOrbit: Boolean = false,
)

enum class Posture { NORMAL, FLAT_FOLD, DUAL_FLAT, BOOK, TABLETOP }

enum class Mode { SOLO, SPLIT_ORBIT }

enum class HudKind(val button: Boolean) {
    PAUSE(true),
    MODE_TOGGLE(true),
    MISSION_CHIP(false),
    MISSIONS(false),
    MULTIPLIER(false),
    RANK(false),
    TELEMETRY(false),
    LAUNCH_PAD(false),
    SCOREBOARD(false),
    SCORE_P1(false),
    SCORE_P2(false),
}

data class HudSlot(val kind: HudKind, val rect: IRect)

/**
 * One play corridor on screen. [window] is the rounded bounding box of the logical window; [pane] is the
 * region the renderer may draw into (clip), which never crosses a hinge.
 */
data class Corridor(val window: IRect, val pane: IRect, val transform: ViewTransform)

/** The result of planning: pure geometry, immutable. The game thread swaps one in at a frame boundary. */
data class LayoutPlan(
    val windowW: Int,
    val windowH: Int,
    val density: Float,
    val safe: IRect,
    val posture: Posture,
    val mode: Mode,
    val corridors: List<Corridor>,
    val hud: List<HudSlot>,
    /** Where a touch counts as a tap in solo mode. In Split-Orbit the whole window counts. */
    val tapZone: IRect,
    /** Hinge and crease bands, at least one pixel thick. Nothing is ever placed on them. */
    val exclusions: List<IRect>,
    val panes: List<IRect>,
    /** Screen x that divides P1 (left) from P2 (right); -1 outside Split-Orbit. */
    val splitMid: Int,
    val splitOrbitAvailable: Boolean,
    /** The play scale is too small to be fun; the host should say so instead of silently running. */
    val tooSmall: Boolean,
) {
    val playScale: Float get() = corridors[0].transform.scale

    fun slot(kind: HudKind): HudSlot? = hud.firstOrNull { it.kind == kind }

    /**
     * True when going from [o] to this plan changes the picture enough that a running game should pause and
     * count down: a different posture, mode, rotation or corridor count, or a corridor that moved or resized
     * by more than [tolPx]. Small inset changes (a bar auto-hiding by a few pixels) are not significant.
     */
    fun differsSignificantly(o: LayoutPlan, tolPx: Int): Boolean {
        if (posture != o.posture || mode != o.mode || corridors.size != o.corridors.size) return true
        for (i in corridors.indices) {
            val a = corridors[i]
            val b = o.corridors[i]
            if (a.transform.rotation != b.transform.rotation) return true
            if (kotlin.math.abs(a.window.left - b.window.left) > tolPx) return true
            if (kotlin.math.abs(a.window.top - b.window.top) > tolPx) return true
            if (kotlin.math.abs(a.window.width - b.window.width) > tolPx) return true
            if (kotlin.math.abs(a.window.height - b.window.height) > tolPx) return true
        }
        return false
    }
}
