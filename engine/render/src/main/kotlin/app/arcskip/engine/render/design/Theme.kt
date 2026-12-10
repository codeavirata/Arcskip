package app.arcskip.engine.render.design

import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface

/**
 * Design tokens for the "Minimalist Aerospace Instrument" look. Every colour, size and timing the renderer and the screens use lives
 * here, so no screen invents its own. Sizes are in dp; multiply by the plan's density (pixels per dp) to get pixels.
 *
 * Rules the tokens encode: hairline borders only (never thicker than [MAX_BORDER_DP]), one accent, gold reserved for prestige
 * (Legacy, Best, Skip), hazards in red / amber / indigo, and every number drawn with tabular figures ([tabular]).
 */
object Theme {
    // ---- the void ------------------------------------------------------------------------------------------------------
    const val VOID_CENTRE = 0xFF0B111E.toInt()
    const val VOID_EDGE = 0xFF05070B.toInt()
    /** The void's radial gradient is centred at this fraction of the window height (and half its width). */
    const val VOID_CENTRE_Y = 0.35f

    // ---- ink and accents -----------------------------------------------------------------------------------------------
    const val INK = 0xFFF1F5F9.toInt()
    const val SECONDARY = 0xFF94A3B8.toInt()
    const val ACCENT = 0xFF38BDF8.toInt()
    /** Prestige: Legacy, Best, Skip. */
    const val GOLD = 0xFFE5C17B.toInt()
    const val HAZARD_RED = 0xFFEF4444.toInt()
    const val HAZARD_AMBER = 0xFFF59E0B.toInt()
    const val HAZARD_INDIGO = 0xFF818CF8.toInt()

    // ---- slate surfaces ------------------------------------------------------------------------------------------------
    const val SLATE = 0xFF0F172A.toInt()
    const val SLATE_LIFT = 0xFF1E293B.toInt()
    const val GLASS_FALLBACK_TOP = 0xE60B111E.toInt()
    const val GLASS_FALLBACK_BOTTOM = 0xD90F172A.toInt()
    const val GLASS_ALPHA_MIN = 0.78f
    const val GLASS_ALPHA_MAX = 0.86f
    const val GLASS_BLUR_PX = 28f

    // ---- hairlines -----------------------------------------------------------------------------------------------------
    const val HAIR_DEFAULT = 0x1AFFFFFF
    const val HAIR_ACTIVE = 0x8C38BDF8.toInt()
    const val HAIR_GOLD = 0xA6E5C17B.toInt()
    const val HIGHLIGHT = 0x14FFFFFF
    const val HAIR_DP = 1f
    const val MAX_BORDER_DP = 1.5f
    const val CARD_RADIUS_DP = 16f
    const val ICON_DP = 24f
    const val ICON_STROKE_DP = 1.5f

    // ---- world ---------------------------------------------------------------------------------------------------------
    const val RIM_DP = 1.5f
    const val ORBIT_RING_DP = 1f
    const val ORBIT_RING_ALPHA = 0.20f
    const val ORBIT_RING_FEVER_ALPHA = 0.30f
    const val BEST_GAP_DP = 10f
    const val BEST_DASH_ON_DP = 10f
    const val BEST_DASH_OFF_DP = 8f
    const val GHOST_ALPHA_START = 0.35f
    const val GHOST_FADE_MS = 450L
    const val CAPTURE_BLEND_MS = 160L
    const val RIBBON_SAMPLES = 80
    const val RIBBON_WIDTH_HEAD_DP = 5.5f
    const val RIBBON_WIDTH_TAIL_DP = 0.5f
    const val RIBBON_ALPHA_HEAD = 0.75f
    const val SPARKS = 14
    const val SPARK_MS = 320L
    const val RIPPLE_MS = 900L
    const val RIPPLE_STAGGER_MS = 250L

    /** Parallax layers: count, radius dp, alpha, and how much of the camera's travel each one follows. */
    val STAR_COUNT = intArrayOf(70, 35, 12)
    val STAR_RADIUS_DP = floatArrayOf(0.8f, 1.3f, 1.8f)
    val STAR_ALPHA = floatArrayOf(0.25f, 0.50f, 0.80f)
    val STAR_PARALLAX = floatArrayOf(0.12f, 0.30f, 0.55f)

    // ---- helpers -------------------------------------------------------------------------------------------------------
    fun alpha(argb: Int, a: Float): Int {
        val v = (((argb ushr 24) * a).toInt()).coerceIn(0, 255)
        return (v shl 24) or (argb and 0x00FFFFFF)
    }

    /** Opaque colour [argb] with alpha [a] in 0..1, ignoring any alpha already in [argb]. */
    fun withAlpha(argb: Int, a: Float): Int = (((a * 255f).toInt().coerceIn(0, 255)) shl 24) or (argb and 0x00FFFFFF)

    fun mix(a: Int, b: Int, t: Float): Int {
        fun ch(x: Int, y: Int) = (x + (y - x) * t).toInt().coerceIn(0, 255)
        return Color.rgb(ch(Color.red(a), Color.red(b)), ch(Color.green(a), Color.green(b)), ch(Color.blue(a), Color.blue(b)))
    }

    /** Numerals everywhere use one monospaced face with tabular figures, so scores and timers never jitter. */
    val NUMERALS: Typeface = Typeface.create("monospace", Typeface.NORMAL)

    fun tabular(p: Paint): Paint {
        p.typeface = NUMERALS
        p.fontFeatureSettings = "tnum"
        return p
    }
}
