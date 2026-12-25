package app.arcskip.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import app.arcskip.design.AeroIcons
import app.arcskip.design.Theme

enum class Icon {
    PLAY, GEAR, HELP, TROPHY, BAG, HOME, RESTART, BACK, CLOSE, DUEL, SHARE, HEART, AD, CHECK, EDIT, STAR, CALENDAR, TARGET, GEM, LOCK, RUBY,
    MUSIC, MUSIC_OFF, SPEAKER, SPEAKER_OFF, CROWN, PAUSE, PRO, LOCKER, SKIP, CONTINUE, INFO, ORBIT, PILOT,
}

/**
 * Icons drawn on a 24 x 24 grid from SVG path strings: outline only, a 2 dp stroke with round caps and joins, never filled and never an
 * emoji. They take the tint of the screen and cost no assets. Each path is parsed once and shared.
 */
class IconView(ctx: Context, icon: Icon, tint: Int = Ui.TEXT) : View(ctx) {
    var icon: Icon = icon
        set(v) { field = v; invalidate() }
    var tint: Int = tint
        set(v) { field = v; invalidate() }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rect = RectF()

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onDraw(c: Canvas) {
        val s = minOf(width, height) / 24f
        c.save()
        c.translate((width - 24f * s) / 2f, (height - 24f * s) / 2f)
        c.scale(s, s)
        draw(c, icon, tint, p, path, rect, Theme.ICON_STROKE_DP * resources.displayMetrics.density / s)
        c.restore()
    }

    companion object {
        private fun circ(cx: Float, cy: Float, r: Float): String {
            val k = r * 0.5523f
            fun f(v: Float) = "%.2f".format(java.util.Locale.US, v)
            return "M ${f(cx + r)} ${f(cy)} C ${f(cx + r)} ${f(cy + k)} ${f(cx + k)} ${f(cy + r)} ${f(cx)} ${f(cy + r)} " +
                "C ${f(cx - k)} ${f(cy + r)} ${f(cx - r)} ${f(cy + k)} ${f(cx - r)} ${f(cy)} " +
                "C ${f(cx - r)} ${f(cy - k)} ${f(cx - k)} ${f(cy - r)} ${f(cx)} ${f(cy - r)} " +
                "C ${f(cx + k)} ${f(cy - r)} ${f(cx + r)} ${f(cy - k)} ${f(cx + r)} ${f(cy)} Z"
        }

        private fun star(): String {
            val sb = StringBuilder()
            for (i in 0 until 10) {
                val r = if (i % 2 == 0) 9.5f else 4.2f
                val a = -1.5707964 + i * 0.62831855
                val x = 12f + Math.cos(a).toFloat() * r
                val y = 12.4f + Math.sin(a).toFloat() * r
                sb.append(if (i == 0) "M " else "L ").append("%.2f %.2f ".format(java.util.Locale.US, x, y))
            }
            return sb.append("Z").toString()
        }

        /** The path of every icon, in [Icon] order. The shared ones come from the HUD's icon set so the two never disagree. */
        private val DATA: Array<String> = Array(Icon.values().size) { i ->
            when (Icon.values()[i]) {
                Icon.PLAY -> AeroIcons.DATA[AeroIcons.PLAY]
                Icon.GEAR -> AeroIcons.DATA[AeroIcons.SETTINGS]
                Icon.HELP -> circ(12f, 12f, 9f) + " M 9.6 9.6 C 9.6 8.2 10.6 7.2 12 7.2 C 13.4 7.2 14.4 8.1 14.4 9.3 C 14.4 11 12 11.4 12 13.4 M 12 16.6 V 16.7"
                Icon.TROPHY -> AeroIcons.DATA[AeroIcons.RANKS]
                Icon.BAG -> AeroIcons.DATA[AeroIcons.SHOP]
                Icon.HOME -> AeroIcons.DATA[AeroIcons.HOME]
                Icon.RESTART -> AeroIcons.DATA[AeroIcons.CONTINUE]
                Icon.BACK -> AeroIcons.DATA[AeroIcons.BACK]
                Icon.CLOSE -> AeroIcons.DATA[AeroIcons.CLOSE]
                Icon.DUEL -> circ(9f, 12f, 5f) + " " + circ(15f, 12f, 5f)
                Icon.SHARE -> circ(6f, 12f, 2.4f) + " " + circ(18f, 5.5f, 2.4f) + " " + circ(18f, 18.5f, 2.4f) + " M 8.1 10.9 L 15.9 6.6 M 8.1 13.1 L 15.9 17.4"
                Icon.HEART -> "M 12 20 C 5 14.5 3.5 10.5 5.5 7.5 C 7.5 4.8 10.8 5.3 12 7.8 C 13.2 5.3 16.5 4.8 18.5 7.5 C 20.5 10.5 19 14.5 12 20 Z"
                Icon.AD -> "M 4 6 H 20 V 18 H 4 Z M 10 9 L 15 12 L 10 15 Z"
                Icon.CHECK -> AeroIcons.DATA[AeroIcons.CHECK]
                Icon.EDIT -> "M 4.5 19.5 L 5.5 15 L 15.5 5 L 19 8.5 L 9 18.5 Z M 13.5 7 L 17 10.5"
                Icon.STAR -> star()
                Icon.CALENDAR -> "M 4 6.5 H 20 V 20 H 4 Z M 4 10.5 H 20 M 8.5 4 V 8 M 15.5 4 V 8"
                Icon.TARGET -> circ(12f, 12f, 9f) + " " + circ(12f, 12f, 4.8f) + " M 12 12 V 12.1"
                Icon.GEM -> "M 12 3 L 19 12 L 12 21 L 5 12 Z M 5 12 H 19"
                Icon.LOCK -> AeroIcons.DATA[AeroIcons.LOCK]
                Icon.RUBY -> AeroIcons.DATA[AeroIcons.RUBY]
                Icon.MUSIC, Icon.MUSIC_OFF -> "M 9 17.5 V 5.5 L 19 4 V 16 " + circ(6.6f, 17.6f, 2.4f) + " " + circ(16.6f, 15.8f, 2.4f) + (if (Icon.values()[i] == Icon.MUSIC_OFF) " M 3.5 3.5 L 20.5 20.5" else "")
                Icon.SPEAKER -> "M 4 9.5 H 8 L 13 5.5 V 18.5 L 8 14.5 H 4 Z M 16 9 C 17.3 10.3 17.3 13.7 16 15 M 18.5 6.5 C 21 9.5 21 14.5 18.5 17.5"
                Icon.SPEAKER_OFF -> "M 4 9.5 H 8 L 13 5.5 V 18.5 L 8 14.5 H 4 Z M 16 9.5 L 21 14.5 M 21 9.5 L 16 14.5"
                Icon.CROWN -> AeroIcons.DATA[AeroIcons.CROWN]
                Icon.PAUSE -> AeroIcons.DATA[AeroIcons.PAUSE]
                Icon.PRO -> AeroIcons.DATA[AeroIcons.PRO]
                Icon.LOCKER -> AeroIcons.DATA[AeroIcons.LOCKER]
                Icon.SKIP -> AeroIcons.DATA[AeroIcons.SKIP]
                Icon.CONTINUE -> "M 5 12 H 17 M 12 6 L 18 12 L 12 18"
                Icon.ORBIT -> circ(12f, 12f, 4.4f) + " M 16.2 7.2 C 19.2 5 21.4 4.4 22 5.4 C 23 7.1 19.4 11.8 14 15.2 C 8.6 18.6 3 20.4 2 18.6 C 1.4 17.5 2.7 15.2 5.4 12.6"
                Icon.PILOT -> circ(12f, 8.2f, 4f) + " M 4.5 20 C 5.2 15.9 8.2 14.2 12 14.2 C 15.8 14.2 18.8 15.9 19.5 20"
                Icon.INFO -> AeroIcons.DATA[AeroIcons.INFO]
            }
        }

        private val PATHS: Array<Path> by lazy { Array(DATA.size) { AeroIcons.parse(DATA[it]) } }

        /**
         * Draw [icon] into the 24 x 24 box at the canvas origin. Shared with buttons that paint their own icon. [stroke] is the pen width in grid
         * units: callers that scale the canvas pass the stroke divided by their scale so the line keeps its weight at any size. [path] and [rect]
         * are kept in the signature for older callers and are not used.
         */
        @Suppress("UNUSED_PARAMETER")
        fun draw(c: Canvas, icon: Icon, tint: Int, p: Paint, path: Path, rect: RectF, stroke: Float = Theme.ICON_STROKE_DP) {
            p.color = tint
            p.style = Paint.Style.STROKE
            p.strokeWidth = stroke
            p.strokeCap = Paint.Cap.ROUND
            p.strokeJoin = Paint.Join.ROUND
            p.shader = null
            c.drawPath(PATHS[icon.ordinal], p)
        }

        /** Draw [icon] centred on ([cx], [cy]) at [sizePx] pixels square with the shared stroke, for views that do not scale their canvas. */
        fun drawAt(c: Canvas, icon: Icon, cx: Float, cy: Float, sizePx: Float, density: Float, tint: Int, p: Paint) {
            val s = sizePx / 24f
            c.save()
            c.translate(cx - sizePx / 2f, cy - sizePx / 2f)
            c.scale(s, s)
            draw(c, icon, tint, p, TMP_PATH, TMP_RECT, Theme.ICON_STROKE_DP * density / s)
            c.restore()
        }

        private val TMP_PATH = Path()
        private val TMP_RECT = RectF()
    }
}
