package app.arcskip.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import app.arcskip.design.Theme

/**
 * A leaderboard line for a Legacy pilot (a server-verified Founder's Pack). Quietly gold: a 1 dp gold border, a 3 dp gold bar down the left
 * edge and a faint gold-to-void gradient across the line. Nothing moves, so a long list costs nothing. It draws inside its own bounds and
 * is tappable: tapping opens the Pilot Card.
 */
class LegacyRow(ctx: Context) : LinearLayout(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f * d; color = Theme.HAIR_GOLD }
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Ui.GOLD }
    private val box = RectF()
    private val radius = 14f * d

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setWillNotDraw(false)
        isClickable = true
        setPadding((14f * d).toInt(), (10f * d).toInt(), (14f * d).toInt(), (10f * d).toInt())
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        fill.shader = LinearGradient(0f, 0f, w.toFloat(), 0f, intArrayOf(Theme.alpha(Ui.GOLD, 0.16f), Theme.alpha(Theme.SLATE, 0.55f), Theme.alpha(Theme.VOID_EDGE, 0.40f)), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        box.set(0f, 0f, w, h)
        c.drawRoundRect(box, radius, radius, fill)
        box.set(0.5f * d, 0.5f * d, w - 0.5f * d, h - 0.5f * d)
        c.drawRoundRect(box, radius, radius, edge)
        // the 3 dp bar, inset from the corners so it follows the curve rather than poking out of it
        box.set(0f, h * 0.16f, 3f * d, h * 0.84f)
        c.drawRoundRect(box, 1.5f * d, 1.5f * d, bar)
        super.onDraw(c)
    }
}

/** The rank in a hairline ring, with a gold crown over it for a Legacy pilot. [medal] is the colour of the ring for the top three, or 0 for none. */
class RankBadge(ctx: Context, private val rank: Int, private val medal: Int, private val legacy: Boolean) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f * d }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG)
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Ui.NUMBERS; fontFeatureSettings = "tnum" }

    init { contentDescription = if (legacy) "Legacy pilot, rank $rank" else "Rank $rank" }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        setMeasuredDimension((36f * d).toInt(), (40f * d).toInt())
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        val cy = (if (legacy) 23f else 20f) * d
        val r = 13.5f * d
        val tint = if (medal != 0) medal else if (legacy) Ui.GOLD else Theme.INK
        fill.color = Theme.alpha(tint, if (medal != 0) 0.14f else 0.05f)
        c.drawCircle(cx, cy, r, fill)
        ring.color = if (medal != 0) Theme.alpha(medal, 0.8f) else if (legacy) Theme.HAIR_GOLD else Theme.alpha(Theme.INK, 0.22f)
        c.drawCircle(cx, cy, r, ring)
        label.color = if (medal != 0) medal else if (legacy) Ui.GOLD else Ui.TEXT
        label.textSize = (if (rank >= 1000) 9f else if (rank >= 100) 10.5f else 12.5f) * d
        c.drawText(rank.toString(), cx, cy - (label.descent() + label.ascent()) / 2f, label)
        if (legacy) IconView.drawAt(c, Icon.CROWN, cx, 6.5f * d, 13f * d, d, Ui.GOLD, pen)
    }
}
