package app.arcskip.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.LinearLayout
import kotlin.math.PI
import kotlin.math.sin

/**
 * A leaderboard line for a Founder. Gold, and alive: a border that breathes, a bar of gold down the left edge, a glint that sweeps across now and
 * then, and (for the top three) a few sparks rising from the line. With animations switched off in the system settings the line stays lit at full
 * glow and nothing moves. It animates only while it is on screen, and draws inside its own bounds, so a long list costs nothing off screen.
 */
class FounderRow(ctx: Context, private val sparks: Boolean) : LinearLayout(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.5f * d }
    private val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shine = Paint(Paint.ANTI_ALIAS_FLAG)
    private val spark = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()
    private val barBox = RectF()
    private val clip = Path()
    private val shineMatrix = Matrix()
    private val shineW = 90f * d
    private val shineShader = LinearGradient(
        0f, 0f, shineW, shineW * 0.3f,
        intArrayOf(Color.argb(0, 255, 240, 170), Color.argb(110, 255, 240, 170), Color.argb(0, 255, 240, 170)),
        floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP,
    )
    private var phase = STILL
    private var moving = false
    private var anim: ValueAnimator? = null

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setWillNotDraw(false)
        setPadding((13f * d).toInt(), (9f * d).toInt(), (18f * d).toInt(), (9f * d).toInt())
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        val inset = INSET * d
        fill.shader = LinearGradient(0f, inset, 0f, h - inset, Color.argb(74, 255, 208, 0), Color.argb(16, 255, 140, 0), Shader.TileMode.CLAMP)
        bar.shader = LinearGradient(0f, inset, 0f, h - inset, Color.rgb(255, 232, 120), Color.rgb(230, 150, 0), Shader.TileMode.CLAMP)
    }

    override fun dispatchDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val inset = INSET * d
        val r = 4f * d
        box.set(inset, inset, w - inset, h - inset)
        val pulse = 0.5f + 0.5f * sin(2f * PI.toFloat() * phase)
        val glow = 0.55f + 0.45f * pulse
        for (i in 3 downTo 1) {
            halo.strokeWidth = i * 2.2f * d
            halo.color = Color.argb((40f / i * glow).toInt().coerceIn(0, 255), 255, 208, 0)
            c.drawRoundRect(box, r, r, halo)
        }
        c.drawRoundRect(box, r, r, fill)
        if (moving) {
            val t = phase / SWEEP
            if (t in 0f..1f) {
                shineMatrix.setTranslate(-shineW + t * (w + shineW), 0f)
                shineShader.setLocalMatrix(shineMatrix)
                shine.shader = shineShader
                clip.reset()
                clip.addRoundRect(box, r, r, Path.Direction.CW)
                c.save()
                c.clipPath(clip)
                c.drawRect(box, shine)
                c.restore()
            }
        }
        edge.color = Color.argb((150f + 105f * pulse).toInt().coerceIn(0, 255), 255, 208, 0)
        c.drawRoundRect(box, r, r, edge)
        barBox.set(box.left, box.top, box.left + 4f * d, box.bottom)
        c.drawRoundRect(barBox, r, r, bar)
        super.dispatchDraw(c)
        if (moving && sparks) {
            for (i in 0 until SPARKS) {
                val life = (phase + i / SPARKS.toFloat()) % 1f
                val a = sin(PI.toFloat() * life)
                val x = box.left + box.width() * (0.14f + 0.14f * i + 0.03f * sin(i * 2.3f))
                val y = box.bottom - box.height() * 0.95f * life
                spark.color = Color.argb((210f * a).toInt().coerceIn(0, 255), 255, 238, 160)
                c.drawCircle(x, y, (1f + 0.9f * ((i * 7) % 3) / 2f) * d * (0.6f + 0.4f * a), spark)
            }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        start()
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) start() else stop()
    }

    private fun start() {
        if (anim != null || !isAttachedToWindow) return
        moving = ValueAnimator.areAnimatorsEnabled()
        if (!moving) { phase = STILL; invalidate(); return }
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 2800
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { phase = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    private fun stop() {
        anim?.cancel()
        anim = null
    }

    private companion object {
        /** Where the glow is drawn from the edge of the line, so the halo is never cut off by the list around it. */
        const val INSET = 4f
        /** The phase at which the border is at full strength: the picture when animations are off. */
        const val STILL = 0.25f
        /** The glint crosses the line during the first part of each cycle, then rests. */
        const val SWEEP = 0.45f
        const val SPARKS = 6
    }
}

/**
 * The rank of a Founder: the usual round badge with a small gold crown on top. Top three keep their medal colour; the others are dark gold.
 */
class CrownBadge(ctx: Context, private val rank: Int, private val medal: Int) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val disc = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.5f * d; color = Ui.GOLD }
    private val crownFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Ui.GOLD }
    private val crownLine = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f * d; color = Color.BLACK; strokeJoin = Paint.Join.ROUND }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif-medium", Typeface.BOLD) }
    private val crown = Path()

    init { contentDescription = "Founder, rank $rank" }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        setMeasuredDimension((34f * d).toInt(), (38f * d).toInt())
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        val cy = 22f * d
        val r = 14f * d
        disc.color = if (medal != 0) medal else Color.rgb(58, 42, 0)
        c.drawCircle(cx, cy, r, disc)
        c.drawCircle(cx, cy, r - ring.strokeWidth / 2f, ring)
        label.color = if (medal != 0) Ui.NAVY else Ui.GOLD
        label.textSize = (if (rank >= 1000) 9f else if (rank >= 100) 11f else 13f) * d
        c.drawText(rank.toString(), cx, cy - (label.descent() + label.ascent()) / 2f, label)
        val top = 1f * d
        val half = 9f * d
        crown.reset()
        crown.moveTo(cx - half, top + 10f * d)
        crown.lineTo(cx - half, top + 3f * d)
        crown.lineTo(cx - half / 2f, top + 6.5f * d)
        crown.lineTo(cx, top)
        crown.lineTo(cx + half / 2f, top + 6.5f * d)
        crown.lineTo(cx + half, top + 3f * d)
        crown.lineTo(cx + half, top + 10f * d)
        crown.close()
        c.drawPath(crown, crownFill)
        c.drawPath(crown, crownLine)
    }
}
