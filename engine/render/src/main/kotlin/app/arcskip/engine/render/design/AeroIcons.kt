package app.arcskip.engine.render.design

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path

/**
 * The icon set: 24 x 24 outlines drawn with a 1.5dp stroke and round caps and joins, never filled. Each icon is a short SVG path string
 * (absolute M L H V C Q Z only) parsed once into a [Path]; drawing allocates nothing. The same strings are used for the SVG sheet in
 * docs/design, so what you see there is exactly what the canvas draws.
 *
 * One instance per thread that draws (it owns a Paint).
 */
class AeroIcons {
    private val paths: Array<Path> = Array(DATA.size) { parse(DATA[it]) }
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    /** Draws icon [id] centred at ([cx], [cy]), [size] pixels square (24dp is the design size), in [argb]. [density] is pixels per dp. */
    fun draw(c: Canvas, id: Int, cx: Float, cy: Float, size: Float, density: Float, argb: Int) {
        val s = size / Theme.ICON_DP
        pen.color = argb
        pen.strokeWidth = Theme.ICON_STROKE_DP * density / s // the stroke stays 1.5dp whatever the size
        c.save()
        c.translate(cx - size / 2f, cy - size / 2f)
        c.scale(s, s)
        c.drawPath(paths[id], pen)
        c.restore()
    }

    companion object {
        const val HOME = 0
        const val RANKS = 1
        const val SHOP = 2
        const val LOCKER = 3
        const val SETTINGS = 4
        const val CLOSE = 5
        const val BACK = 6
        const val PLAY = 7
        const val PAUSE = 8
        const val SKIP = 9
        const val RUBY = 10
        const val PRO = 11
        const val CHECK = 12
        const val LOCK = 13
        const val CROWN = 14
        const val INFO = 15
        const val CONTINUE = 16

        /** Index matches the constants above. */
        val NAMES = arrayOf("home", "ranks", "shop", "locker", "settings", "close", "back", "play", "pause", "skip", "ruby", "pro", "check", "lock", "crown", "info", "continue")
        val DATA = arrayOf(
            "M4 11 L12 4 L20 11 M6 9.5 V19.5 H18 V9.5 M10 19.5 V14 H14 V19.5",
            "M4 20 H20 M5 20 V13 H9 V20 M10 20 V6 H14 V20 M15 20 V10 H19 V20",
            "M5 8 H19 L18 20 H6 Z M9 8 V7 C9 5.3 10.3 4 12 4 C13.7 4 15 5.3 15 7 V8",
            "M5 4 H19 V20 H5 Z M12 4 V20 M9.5 11 V13 M14.5 11 V13",
            "M4 7 H7 M11 7 H20 M4 17 H13 M17 17 H20 M11 7 C11 8.1 10.1 9 9 9 C7.9 9 7 8.1 7 7 C7 5.9 7.9 5 9 5 C10.1 5 11 5.9 11 7 Z M17 17 C17 18.1 16.1 19 15 19 C13.9 19 13 18.1 13 17 C13 15.9 13.9 15 15 15 C16.1 15 17 15.9 17 17 Z",
            "M6 6 L18 18 M18 6 L6 18",
            "M14.5 5.5 L8 12 L14.5 18.5",
            "M8 5.5 L18 12 L8 18.5 Z",
            "M8.5 5.5 V18.5 M15.5 5.5 V18.5",
            "M6 6 L12 12 L6 18 M12 6 L18 12 L12 18",
            "M7 4 H17 L21 9.5 L12 20.5 L3 9.5 Z M3 9.5 H21 M9.5 4 L8 9.5 L12 20.5 M14.5 4 L16 9.5 L12 20.5",
            "M12 3.5 L19 6 V11.5 C19 15.7 16.2 19 12 20.5 C7.8 19 5 15.7 5 11.5 V6 Z M8.8 11.8 L11 14 L15.2 9.6",
            "M5 12.5 L10 17.5 L19 7",
            "M6 11 H18 V20 H6 Z M8.5 11 V8 C8.5 6.1 10 4.5 12 4.5 C14 4.5 15.5 6.1 15.5 8 V11 M12 14.5 V16.5",
            "M4 18 H20 M4 18 L3.5 8 L8.5 12 L12 6 L15.5 12 L20.5 8 L20 18",
            "M21 12 C21 16.97 16.97 21 12 21 C7.03 21 3 16.97 3 12 C3 7.03 7.03 3 12 3 C16.97 3 21 7.03 21 12 Z M12 11 V16.5 M12 7.6 V7.7",
            "M19 12 C19 15.9 15.9 19 12 19 C8.1 19 5 15.9 5 12 C5 8.1 8.1 5 12 5 C14.2 5 16.2 6 17.5 7.6 M17.5 3.5 V7.6 H13.4",
        )

        /** A tiny SVG path-data reader: absolute M L H V C Q Z, the command letter written straight in front of its first number. Runs once per icon, at start-up. */
        internal fun parse(d: String): Path {
            val p = Path()
            val t = d.replace(Regex("([MLHVCQZ])"), " $1 ").trim().split(' ').filter { it.isNotEmpty() }
            var i = 0
            var x = 0f
            var y = 0f
            fun n(): Float = t[i++].toFloat()
            while (i < t.size) {
                when (t[i++]) {
                    "M" -> { x = n(); y = n(); p.moveTo(x, y) }
                    "L" -> { x = n(); y = n(); p.lineTo(x, y) }
                    "H" -> { x = n(); p.lineTo(x, y) }
                    "V" -> { y = n(); p.lineTo(x, y) }
                    "C" -> { val a = n(); val b = n(); val c = n(); val e = n(); x = n(); y = n(); p.cubicTo(a, b, c, e, x, y) }
                    "Q" -> { val a = n(); val b = n(); x = n(); y = n(); p.quadTo(a, b, x, y) }
                    "Z" -> p.close()
                    else -> error("bad path data: $d")
                }
            }
            return p
        }
    }
}
