package app.arcskip.adaptive

/** The fixed logical play window. Everything in the sim is expressed against this, on every device. */
object Logical {
    const val W = 1080
    const val H = 1920

    /** The host planet sits this far up from the bottom edge: 1,248 units of look-ahead, 672 behind. */
    const val HOST_FROM_BOTTOM_PCT = 35
    const val HOST_Y = H - H * HOST_FROM_BOTTOM_PCT / 100

    /** Gameplay objects outside the window fade out over this band, so a taller screen sees no further ahead. */
    const val FADE_BAND = 96
}

/**
 * Where the logical window lands on screen: a uniform scale, a rotation of 0 or 90 degrees, and the screen
 * position of the window's bounding box. Nothing else. It never learns about the sim.
 *
 * Logical coordinates have the origin at the window's top-left, x to the right and y downward, 1080 x 1920.
 * Rotation 90 turns the window clockwise, so "ahead" (up) becomes "right" and the world scrolls left to right.
 *
 *   rotation 0 :  sx = ox + lx*s            sy = oy + ly*s
 *   rotation 90:  sx = ox + (H - ly)*s      sy = oy + lx*s
 */
data class ViewTransform(val scale: Float, val rotation: Int, val ox: Float, val oy: Float) {
    init {
        require(rotation == 0 || rotation == 90) { "rotation must be 0 or 90" }
        require(scale > 0f) { "scale must be positive" }
    }

    val rotated: Boolean get() = rotation == 90

    /** Size of the window's bounding box on screen, in pixels. */
    val widthPx: Float get() = (if (rotated) Logical.H else Logical.W) * scale
    val heightPx: Float get() = (if (rotated) Logical.W else Logical.H) * scale

    fun mapX(lx: Float, ly: Float): Float = if (rotated) ox + (Logical.H - ly) * scale else ox + lx * scale
    fun mapY(lx: Float, ly: Float): Float = if (rotated) oy + lx * scale else oy + ly * scale

    /** Inverse: screen point to logical x. */
    fun unmapX(sx: Float, sy: Float): Float = if (rotated) (sy - oy) / scale else (sx - ox) / scale

    /** Inverse: screen point to logical y. */
    fun unmapY(sx: Float, sy: Float): Float = if (rotated) Logical.H - (sx - ox) / scale else (sy - oy) / scale

    /** Length in pixels of a logical length. */
    fun len(logical: Float): Float = logical * scale

    /**
     * The 3x3 matrix in android.graphics.Matrix.setValues order: [MSCALE_X, MSKEW_X, MTRANS_X, MSKEW_Y,
     * MSCALE_Y, MTRANS_Y, 0, 0, 1], mapping logical to screen. [out] must hold 9 floats.
     */
    fun values(out: FloatArray) {
        if (rotated) {
            out[0] = 0f; out[1] = -scale; out[2] = ox + Logical.H * scale
            out[3] = scale; out[4] = 0f; out[5] = oy
        } else {
            out[0] = scale; out[1] = 0f; out[2] = ox
            out[3] = 0f; out[4] = scale; out[5] = oy
        }
        out[6] = 0f; out[7] = 0f; out[8] = 1f
    }

    /** Bounding box of the window on screen, rounded to whole pixels. */
    fun bounds(): IRect {
        val l = Math.round(ox)
        val t = Math.round(oy)
        return IRect(l, t, l + Math.round(widthPx), t + Math.round(heightPx))
    }

    /** Fade factor in [0, 1] for a gameplay object at a logical point: 1 inside the window, 0 beyond the band. */
    fun fade(lx: Float, ly: Float): Float {
        val dx = maxOf(0f, -lx, lx - Logical.W)
        val dy = maxOf(0f, -ly, ly - Logical.H)
        val d = maxOf(dx, dy)
        return if (d <= 0f) 1f else if (d >= Logical.FADE_BAND) 0f else 1f - d / Logical.FADE_BAND
    }
}
