package app.arcskip.hud.draw

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import app.arcskip.adaptive.HudKind
import app.arcskip.adaptive.IRect
import app.arcskip.adaptive.LayoutPlan
import app.arcskip.adaptive.Mode
import app.arcskip.adaptive.ResumeGate
import app.arcskip.hud.HudDataSource
import app.arcskip.hud.HudMath
import app.arcskip.hud.MultiplierHistory
import app.arcskip.hud.PlaceholderHudData
import app.arcskip.sim.Sim
import app.arcskip.sim.SimSnapshot

/**
 * Draws the HUD in screen space, over the world, from a [LayoutPlan] and the snapshots. It only reads: the numbers
 * come from [HudMath] and [MultiplierHistory], the positions from the plan's slots, which the planner has already
 * kept off every hinge and crease. Allocation-free per frame (text goes through [TextBuf]).
 */
class HudRenderer(private val data: HudDataSource = PlaceholderHudData) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD_ITALIC) } // the arcade display face
    private val buf = TextBuf(64)
    private val oval = RectF()
    private val hist = MultiplierHistory()
    private var dp = 1f

    fun draw(c: Canvas, plan: LayoutPlan, f: HudFrame, s0: SimSnapshot, s1: SimSnapshot) {
        dp = plan.density
        val duel = plan.mode == Mode.SPLIT_ORBIT
        hist.update(s0.tick, s0.streak, s0.fever)

        if (!duel) drawSoloScore(c, plan, s0)
        val hud = plan.hud
        for (i in 0 until hud.size) {
            val slot = hud[i]
            val r = slot.rect
            when (slot.kind) {
                HudKind.PAUSE -> drawPause(c, r, f)
                HudKind.MODE_TOGGLE -> drawModeToggle(c, r, duel)
                HudKind.MISSION_CHIP -> {} // no missions yet: the chip would only show placeholder numbers
                HudKind.MISSIONS -> drawMissions(c, r)
                HudKind.MULTIPLIER -> drawMultiplier(c, r, s0)
                HudKind.RANK -> drawRank(c, r)
                HudKind.TELEMETRY -> drawTelemetry(c, r, s0)
                HudKind.LAUNCH_PAD -> drawLaunchPad(c, r, f)
                HudKind.SCOREBOARD -> drawScoreboard(c, r, s0, s1)
                HudKind.SCORE_P1 -> drawSideScore(c, r, s0, P1, ICE, Paint.Align.LEFT)
                HudKind.SCORE_P2 -> drawSideScore(c, r, s1, P2, PINK, Paint.Align.RIGHT)
            }
        }
        drawOverlays(c, plan, f, s0, s1, duel)
    }

    // ---- score -------------------------------------------------------------------------------------------------

    private fun drawSoloScore(c: Canvas, plan: LayoutPlan, s: SimSnapshot) {
        val w = plan.corridors[0].window
        val cx = w.centerX.toFloat()
        // under the pause button row when there is one at the top of the screen, otherwise at the top of the safe area
        var top = maxOf(w.top, plan.safe.top).toFloat()
        val hud = plan.hud
        for (i in 0 until hud.size) {
            val r = hud[i].rect
            if (hud[i].kind == HudKind.PAUSE && r.top <= plan.safe.top + 40f * dp) top = r.bottom.toFloat()
        }
        txt.setShadowLayer(10f * dp, 0f, 2f * dp, Color.argb(170, 92, 225, 255)) // a soft cyan glow under the score
        text(c, buf.clear().add(s.score), cx, top + 62f * dp, 60f * dp, WHITE, Paint.Align.CENTER, false)
        txt.clearShadowLayer()
        val y = top + 98f * dp
        if (s.fever) {
            pill(c, cx, y, buf.clear().add("FEVER  x2"), FEVER)
        } else if (s.streak > 1) {
            pill(c, cx, y, buf.clear().add("STREAK  x").add(s.streak), ICE)
        }
    }

    /** A small rounded tag with [b] inside, centred on ([cx], [cy]). */
    private fun pill(c: Canvas, cx: Float, cy: Float, b: TextBuf, color: Int) {
        txt.textSize = 13f * dp
        txt.isFakeBoldText = true
        val tw = txt.measureText(b.chars, 0, b.len)
        val hw = tw / 2f + 14f * dp
        val hh = 14f * dp
        fill.color = Color.argb(60, Color.red(color), Color.green(color), Color.blue(color))
        c.drawRoundRect(cx - hw, cy - hh, cx + hw, cy + hh, hh, hh, fill)
        line.color = Color.argb(200, Color.red(color), Color.green(color), Color.blue(color))
        line.strokeWidth = 1.4f * dp
        c.drawRoundRect(cx - hw, cy - hh, cx + hw, cy + hh, hh, hh, line)
        text(c, b, cx, cy + 4.6f * dp, 13f * dp, color, Paint.Align.CENTER, true)
    }

    private fun drawSideScore(c: Canvas, r: IRect, s: SimSnapshot, label: String, color: Int, align: Paint.Align) {
        val x = if (align == Paint.Align.LEFT) r.left.toFloat() else r.right.toFloat()
        text(c, buf.clear().add(label), x, r.top + 16f * dp, 13f * dp, color, align, true)
        val dead = s.state == Sim.DEAD
        text(c, buf.clear().add(s.score), x, r.bottom - 8f * dp, 30f * dp, if (dead) DIM_TEXT else WHITE, align, true)
    }

    // ---- buttons -----------------------------------------------------------------------------------------------

    private fun panel(c: Canvas, r: IRect, alpha: Int) {
        fill.color = Color.argb(alpha, 255, 255, 255)
        c.drawRoundRect(r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat(), 12f * dp, 12f * dp, fill)
    }

    private fun drawPause(c: Canvas, r: IRect, f: HudFrame) {
        val cx = r.centerX.toFloat()
        val cy = r.centerY.toFloat()
        val rad = minOf(r.width, r.height) * 0.5f
        fill.color = Color.argb(48, 140, 165, 255)
        c.drawCircle(cx, cy, rad, fill)
        line.color = Color.argb(130, 160, 205, 255)
        line.strokeWidth = 1.6f * dp
        c.drawCircle(cx, cy, rad - dp, line)
        val h = r.height * 0.17f
        fill.color = if (f.phase == ResumeGate.Phase.PAUSED_USER) ICE else WHITE
        c.drawRoundRect(cx - h * 0.9f, cy - h, cx - h * 0.2f, cy + h, 2f * dp, 2f * dp, fill)
        c.drawRoundRect(cx + h * 0.2f, cy - h, cx + h * 0.9f, cy + h, 2f * dp, 2f * dp, fill)
    }

    private fun drawModeToggle(c: Canvas, r: IRect, duel: Boolean) {
        fill.color = Color.argb(48, 140, 165, 255)
        c.drawRoundRect(r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat(), r.height * 0.5f, r.height * 0.5f, fill)
        line.color = Color.argb(130, 160, 205, 255)
        line.strokeWidth = 1.6f * dp
        c.drawRoundRect(r.left + dp, r.top + dp, r.right - dp, r.bottom - dp, r.height * 0.5f, r.height * 0.5f, line)
        text(c, buf.clear().add(if (duel) "1P" else "1v1"), r.centerX.toFloat(), r.centerY + 5f * dp, 14f * dp, WHITE, Paint.Align.CENTER, true)
    }

    private fun drawMissionChip(c: Canvas, r: IRect) {
        panel(c, r, 30)
        buf.clear().add("M1  ").add(data.missionProgress(0)).add('/').add(data.missionTarget(0))
        text(c, buf, r.centerX.toFloat(), r.centerY + 5f * dp, 13f * dp, WHITE, Paint.Align.CENTER, false)
    }

    // ---- docked panels (tablets, wide windows) -------------------------------------------------------------------

    private fun header(c: Canvas, r: IRect, label: String) {
        text(c, buf.clear().add(label), r.left + 12f * dp, r.top + 22f * dp, 12f * dp, DIM_TEXT, Paint.Align.LEFT, true)
    }

    private fun drawMissions(c: Canvas, r: IRect) {
        panel(c, r, 22)
        header(c, r, "LIVE MICRO-MISSIONS")
        val n = data.missionCount
        val rowH = (r.height - 36f * dp) / maxOf(1, n)
        for (i in 0 until n) {
            val y = r.top + 36f * dp + rowH * i
            text(c, buf.clear().add(data.missionTitle(i)), r.left + 12f * dp, y + 14f * dp, 14f * dp, WHITE, Paint.Align.LEFT, false)
            val barL = r.left + 12f * dp
            val barR = r.right - 12f * dp
            val barY = y + 24f * dp
            fill.color = Color.argb(50, 255, 255, 255)
            c.drawRoundRect(barL, barY, barR, barY + 6f * dp, 3f * dp, 3f * dp, fill)
            val t = data.missionTarget(i)
            val frac = if (t <= 0) 0f else minOf(1f, data.missionProgress(i).toFloat() / t)
            if (frac > 0f) {
                fill.color = ICE
                c.drawRoundRect(barL, barY, barL + (barR - barL) * frac, barY + 6f * dp, 3f * dp, 3f * dp, fill)
            }
        }
    }

    private fun drawMultiplier(c: Canvas, r: IRect, s: SimSnapshot) {
        panel(c, r, 22)
        header(c, r, "MULTIPLIER")
        buf.clear().add("x").add(HudMath.scoreMultiplier(s))
        text(c, buf, r.right - 12f * dp, r.top + 22f * dp, 16f * dp, if (s.fever) FEVER else WHITE, Paint.Align.RIGHT, true)
        val left = r.left + 12f * dp
        val right = r.right - 12f * dp
        val top = r.top + 36f * dp
        val bottom = r.bottom - 12f * dp
        val n = hist.count
        if (n < 2 || bottom <= top) return
        val peak = hist.peak().toFloat()
        val bw = (right - left) / hist.capacity
        for (i in 0 until n) {
            val h = (bottom - top) * minOf(1f, hist.streakAt(i) / peak)
            fill.color = if (hist.feverAt(i)) FEVER else ICE
            fill.alpha = 70 + (150 * i / n)
            val x = right - bw * (n - i)
            c.drawRect(x, bottom - maxOf(h, 1f), x + maxOf(bw - 1f, 1f), bottom, fill)
        }
        fill.alpha = 255
    }

    private fun drawRank(c: Canvas, r: IRect) {
        panel(c, r, 22)
        header(c, r, "LIVE RANK CLIMB")
        text(c, buf.clear().add(data.rankLine), r.left + 12f * dp, r.top + 52f * dp, 18f * dp, WHITE, Paint.Align.LEFT, false)
    }

    // ---- tabletop deck -----------------------------------------------------------------------------------------------

    private fun drawTelemetry(c: Canvas, r: IRect, s: SimSnapshot) {
        panel(c, r, 22)
        val pad = 12f * dp
        val left = r.left + pad
        val right = r.right - pad
        val rowH = (r.height - pad) / 3f
        // 1) ring life
        var y = r.top + pad
        text(c, buf.clear().add("RING"), left, y + 14f * dp, 12f * dp, DIM_TEXT, Paint.Align.LEFT, true)
        bar(c, left + 56f * dp, y + 4f * dp, right, y + 14f * dp, HudMath.ringLeft(s), ICE)
        // 2) sweet spot gauge: the marker sits left or right of centre, the highlighted middle is the arc
        y += rowH
        text(c, buf.clear().add("SWEET"), left, y + 14f * dp, 12f * dp, DIM_TEXT, Paint.Align.LEFT, true)
        val gl = left + 56f * dp
        val mid = (gl + right) / 2f
        val half = (right - gl) / 2f
        fill.color = Color.argb(50, 255, 255, 255)
        c.drawRoundRect(gl, y + 4f * dp, right, y + 14f * dp, 5f * dp, 5f * dp, fill)
        fill.color = if (HudMath.inSweet(s)) GOLD else Color.argb(120, 255, 210, 60)
        c.drawRoundRect(mid - half * 0.18f, y + 2f * dp, mid + half * 0.18f, y + 16f * dp, 4f * dp, 4f * dp, fill)
        if (s.sweetOn && s.state == Sim.ORBITING) {
            val off = HudMath.sweetOffset(s).coerceIn(-4f, 4f)
            fill.color = WHITE
            c.drawCircle(mid + half * 0.18f * off, y + 9f * dp, 5f * dp, fill)
        }
        // 3) numbers
        y += rowH
        buf.clear().add("SCORE ").add(s.score).add("   STREAK ").add(s.streak).add("   x").add(HudMath.scoreMultiplier(s))
        text(c, buf, left, y + 18f * dp, 14f * dp, if (s.fever) FEVER else WHITE, Paint.Align.LEFT, true)
    }

    private fun bar(c: Canvas, l: Float, t: Float, r: Float, b: Float, frac: Float, color: Int) {
        fill.color = Color.argb(50, 255, 255, 255)
        c.drawRoundRect(l, t, r, b, (b - t) / 2f, (b - t) / 2f, fill)
        if (frac > 0f) {
            fill.color = color
            c.drawRoundRect(l, t, l + (r - l) * frac, b, (b - t) / 2f, (b - t) / 2f, fill)
        }
    }

    private fun drawLaunchPad(c: Canvas, r: IRect, f: HudFrame) {
        fill.color = Color.argb(34 + (90 * f.padFlash).toInt(), 90, 230, 255)
        c.drawRoundRect(r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat(), 20f * dp, 20f * dp, fill)
        line.color = Color.argb(140, 90, 230, 255)
        line.strokeWidth = 2f * dp
        c.drawRoundRect(r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat(), 20f * dp, 20f * dp, line)
        text(c, buf.clear().add("TAP TO LAUNCH"), r.centerX.toFloat(), r.centerY + 7f * dp, 20f * dp, Color.argb(190, 255, 255, 255), Paint.Align.CENTER, true)
    }

    // ---- Split-Orbit ------------------------------------------------------------------------------------------------------

    private fun drawScoreboard(c: Canvas, r: IRect, s0: SimSnapshot, s1: SimSnapshot) {
        panel(c, r, 22)
        val cx = r.centerX.toFloat()
        var y = r.top + 28f * dp
        text(c, buf.clear().add(P1), cx, y, 13f * dp, ICE, Paint.Align.CENTER, true)
        text(c, buf.clear().add(s0.score), cx, y + 34f * dp, 30f * dp, if (s0.state == Sim.DEAD) DIM_TEXT else WHITE, Paint.Align.CENTER, true)
        text(c, buf.clear().add("best x").add(s0.maxStreak), cx, y + 54f * dp, 12f * dp, DIM_TEXT, Paint.Align.CENTER, false)
        y += 96f * dp
        text(c, buf.clear().add(P2), cx, y, 13f * dp, PINK, Paint.Align.CENTER, true)
        text(c, buf.clear().add(s1.score), cx, y + 34f * dp, 30f * dp, if (s1.state == Sim.DEAD) DIM_TEXT else WHITE, Paint.Align.CENTER, true)
        text(c, buf.clear().add("best x").add(s1.maxStreak), cx, y + 54f * dp, 12f * dp, DIM_TEXT, Paint.Align.CENTER, false)
    }

    // ---- overlays: countdown, pause, game over, duel result, too small --------------------------------------------------

    private fun drawOverlays(c: Canvas, plan: LayoutPlan, f: HudFrame, s0: SimSnapshot, s1: SimSnapshot, duel: Boolean) {
        if (plan.tooSmall) {
            scrim(c, plan.safe, 200)
            text(c, buf.clear().add("WINDOW TOO SMALL"), plan.safe.centerX.toFloat(), plan.safe.centerY.toFloat(), 22f * dp, WHITE, Paint.Align.CENTER, true)
            text(c, buf.clear().add("make it bigger to play"), plan.safe.centerX.toFloat(), plan.safe.centerY + 28f * dp, 14f * dp, DIM_TEXT, Paint.Align.CENTER, false)
            return
        }
        val corridors = plan.corridors
        when (f.phase) {
            ResumeGate.Phase.COUNTDOWN -> for (i in 0 until corridors.size) {
                val w = corridors[i].window
                scrim(c, w, 150)
                val cx = w.centerX.toFloat()
                val cy = w.centerY.toFloat()
                text(c, buf.clear().add(f.secondsLeft), cx, cy + 36f * dp, 110f * dp, WHITE, Paint.Align.CENTER, true)
                val rad = 70f * dp
                oval.set(cx - rad, cy - rad, cx + rad, cy + rad)
                line.color = ICE
                line.strokeWidth = 6f * dp
                c.drawArc(oval, -90f, 360f * f.fractionLeft, false, line)
            }
            ResumeGate.Phase.PAUSED_USER, ResumeGate.Phase.PAUSED_HOST -> if (!f.hideEndCards || f.phase == ResumeGate.Phase.PAUSED_HOST) for (i in 0 until corridors.size) {
                val w = corridors[i].window
                scrim(c, w, 170)
                text(c, buf.clear().add("PAUSED"), w.centerX.toFloat(), w.centerY.toFloat(), 40f * dp, WHITE, Paint.Align.CENTER, true)
                text(c, buf.clear().add("tap to resume"), w.centerX.toFloat(), w.centerY + 32f * dp, 16f * dp, DIM_TEXT, Paint.Align.CENTER, false)
            }
            ResumeGate.Phase.RUNNING -> {
                if (duel) drawDuelStatus(c, plan, f, s0, s1) else if (s0.state == Sim.DEAD && !f.hideEndCards) drawGameOver(c, plan, f, s0)
            }
        }
    }

    private fun drawGameOver(c: Canvas, plan: LayoutPlan, f: HudFrame, s: SimSnapshot) {
        val w = plan.corridors[0].window
        scrim(c, w, 120)
        val cx = w.centerX.toFloat()
        val cy = w.centerY.toFloat()
        text(c, buf.clear().add("GAME OVER"), cx, cy - 8f * dp, 38f * dp, WHITE, Paint.Align.CENTER, true)
        text(c, buf.clear().add("score ").add(s.score).add("   best x").add(s.maxStreak), cx, cy + 24f * dp, 16f * dp, ICE, Paint.Align.CENTER, false)
        if (f.sinceDeathMs > RESTART_HINT_MS) text(c, buf.clear().add("tap to retry"), cx, cy + 56f * dp, 16f * dp, DIM_TEXT, Paint.Align.CENTER, false)
    }

    private fun drawDuelStatus(c: Canvas, plan: LayoutPlan, f: HudFrame, s0: SimSnapshot, s1: SimSnapshot) {
        val corridors = plan.corridors
        if (corridors.size < 2) return
        if (s0.state == Sim.DEAD) drawOut(c, corridors[0].window)
        if (s1.state == Sim.DEAD) drawOut(c, corridors[1].window)
        if (f.outcome == 0 || f.hideEndCards) return
        val cx = if (plan.splitMid < 0) plan.safe.centerX.toFloat() else plan.splitMid.toFloat()
        val cy = plan.safe.centerY.toFloat()
        val rad = 150f * dp
        fill.color = Color.argb(215, 8, 8, 24)
        c.drawRoundRect(cx - rad, cy - 62f * dp, cx + rad, cy + 62f * dp, 18f * dp, 18f * dp, fill)
        val label = when (f.outcome) { 1 -> "P1 WINS"; 2 -> "P2 WINS"; else -> "DRAW" }
        text(c, buf.clear().add(label), cx, cy + 6f * dp, 34f * dp, if (f.outcome == 1) ICE else if (f.outcome == 2) PINK else WHITE, Paint.Align.CENTER, true)
        if (f.sinceDeathMs > RESTART_HINT_MS) text(c, buf.clear().add("tap for a rematch"), cx, cy + 40f * dp, 15f * dp, DIM_TEXT, Paint.Align.CENTER, false)
    }

    private fun drawOut(c: Canvas, w: IRect) {
        scrim(c, w, 90)
        text(c, buf.clear().add("OUT"), w.centerX.toFloat(), w.centerY.toFloat(), 34f * dp, DIM_TEXT, Paint.Align.CENTER, true)
    }

    private fun scrim(c: Canvas, r: IRect, alpha: Int) {
        fill.color = Color.argb(alpha, 4, 4, 14)
        c.drawRect(r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat(), fill)
    }

    private fun text(c: Canvas, b: TextBuf, x: Float, y: Float, size: Float, color: Int, align: Paint.Align, bold: Boolean) {
        txt.textSize = size
        txt.color = color
        txt.textAlign = align
        txt.isFakeBoldText = bold
        c.drawText(b.chars, 0, b.len, x, y, txt)
    }

    private companion object {
        const val P1 = "P1"
        const val P2 = "P2"
        const val RESTART_HINT_MS = 120L
        val WHITE = Color.WHITE
        val ICE = Color.rgb(120, 235, 255)
        val PINK = Color.rgb(255, 110, 210)
        val FEVER = Color.rgb(255, 160, 60)
        val GOLD = Color.rgb(255, 210, 60)
        val DIM_TEXT = Color.argb(170, 220, 225, 255)
    }
}
