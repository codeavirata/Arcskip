package app.arcskip.adaptive

/**
 * Integer pixel rectangle, half-open: [left, right) x [top, bottom). Immutable, so a [LayoutPlan] built from
 * these can be handed between threads without copying or locking.
 */
data class IRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
    val isEmpty: Boolean get() = right <= left || bottom <= top
    val centerX: Int get() = left + (right - left) / 2
    val centerY: Int get() = top + (bottom - top) / 2

    fun intersects(o: IRect): Boolean =
        !isEmpty && !o.isEmpty && left < o.right && o.left < right && top < o.bottom && o.top < bottom

    fun contains(x: Int, y: Int): Boolean = x >= left && x < right && y >= top && y < bottom

    /** True when [o] lies fully inside this rectangle (an empty [o] counts as inside). */
    fun contains(o: IRect): Boolean = o.isEmpty || (o.left >= left && o.right <= right && o.top >= top && o.bottom <= bottom)

    fun inset(d: Int): IRect = IRect(left + d, top + d, right - d, bottom - d)

    companion object {
        val EMPTY = IRect(0, 0, 0, 0)
    }
}

/** System-bar and display-cutout insets already merged (max of both) per edge, in pixels. */
data class Insets(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    companion object {
        val NONE = Insets(0, 0, 0, 0)
    }
}
