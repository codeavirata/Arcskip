package app.arcskip.hud.draw

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import app.arcskip.adaptive.HudKind
import app.arcskip.adaptive.IRect
import app.arcskip.adaptive.LayoutPlan
import app.arcskip.adaptive.Mode
import app.arcskip.adaptive.ResumeGate
import app.arcskip.design.AeroIcons
import app.arcskip.design.GlassPainter
import app.arcskip.design.Theme
import app.arcskip.hud.HudDataSource
import app.arcskip.hud.HudMath
import app.arcskip.hud.RingGlide
import app.arcskip.hud.MultiplierHistory
import app.arcskip.hud.PlaceholderHudData
import app.arcskip.sim.Sim
import app.arcskip.sim.SimSnapshot
import app.arcskip.sim.Tuning

/**
 * Draws the HUD in screen space, over the world, in the "Orbit" look: solid indigo panels without hairlines, scores in the display
 * face, the accent for progress, ignition orange for Fever, and progress drawn as pips or an orbit arc. Digits are all one width, so
 * scores and timers never jitter. It only reads: the numbers come from [HudMath] and [MultiplierHistory], the positions from the
 * plan's slots, which the planner has already kept off every hinge and crease.
 *
 * It serves all four postures from the same code: a phone (score and pause over one corridor), a tablet (the same plus docked
 * mission, multiplier and rank panels), a Tabletop Flex (the telemetry deck and the launch pad on the lower half), and Split-Orbit
 * (two corridors, a scoreboard between them, P1 in the accent and P2 in indigo). Allocation-free per frame (text goes through [TextBuf]).
 */
class HudRenderer(private val data: HudDataSource = PlaceholderHudData) {
    private val glass = GlassPainter()
    private val icons = AeroIcons()
    private val tutorial = TutorialRenderer()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val numPaint = Theme.tabular(Paint(Paint.ANTI_ALIAS_FLAG))
    private val labPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Theme.strong }
    private val buf = TextBuf(64)
    private val oval = RectF()
    private val spark = Path()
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
                HudKind.SCORE_P1 -> drawSideScore(c, r, s0, P1, Theme.ACCENT, Paint.Align.LEFT)
                HudKind.SCORE_P2 -> drawSideScore(c, r, s1, P2, Theme.HAZARD_INDIGO, Paint.Align.RIGHT)
            }
        }
        val coach = f.coach
        if (coach != null && !plan.tooSmall && f.phase == ResumeGate.Phase.RUNNING) tutorial.draw(c, plan, coach, s0, f.nowMs, f.camX, f.camY)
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
        num(c, buf.clear().add(s.score), cx, top + 58f * dp, 60f, Theme.INK, Paint.Align.CENTER)
        val y = top + 88f * dp
        if (s.fever) feverChip(c, cx, y) else if (s.streak > 0) streakPips(c, cx, y, s.streak)
    }

    /** One pip per clean skip on the way to Fever: the filled ones are the streak so far, so what the next skip is worth is always in view. */
    private fun streakPips(c: Canvas, cx: Float, cy: Float, streak: Int) {
        val n = Tuning.FEVER_STREAK
        val lit = minOf(streak, n)
        val step = 16f * dp
        val x0 = cx - step * (n - 1) / 2f
        for (i in 0 until n) {
            val x = x0 + step * i
            if (i < lit) {
                fill.color = Theme.ACCENT
                c.drawCircle(x, cy, 4.5f * dp, fill)
            } else {
                line.strokeWidth = 1.5f * dp
                line.color = Theme.alpha(Theme.INK, 0.45f)
                c.drawCircle(x, cy, 3.75f * dp, line)
            }
        }
    }

    /** The solid orange chip that says every skip counts double. */
    private fun feverChip(c: Canvas, cx: Float, cy: Float) {
        labPaint.textSize = 15f * dp
        labPaint.textAlign = Paint.Align.CENTER
        val hw = labPaint.measureText(FEVER) / 2f + 16f * dp
        val hh = 15f * dp
        fill.color = Theme.IGNITION
        c.drawRoundRect(cx - hw, cy - hh, cx + hw, cy + hh, hh, hh, fill)
        labPaint.color = Theme.VOID_EDGE
        c.drawText(FEVER, cx, cy + 5.5f * dp, labPaint)
    }

    private fun drawSideScore(c: Canvas, r: IRect, s: SimSnapshot, label: String, ink: Int, align: Paint.Align) {
        val x = if (align == Paint.Align.LEFT) r.left.toFloat() else r.right.toFloat()
        lab(c, label, x, r.top + 14f * dp, 13f, ink, align)
        val dead = s.state == Sim.DEAD
        num(c, buf.clear().add(s.score), x, r.bottom - 8f * dp, 30f, if (dead) Theme.SECONDARY else Theme.INK, align)
    }

    // ---- buttons -----------------------------------------------------------------------------------------------

    private fun drawPause(c: Canvas, r: IRect, f: HudFrame) {
        val cx = r.centerX.toFloat()
        val cy = r.centerY.toFloat()
        val d = minOf(r.width, r.height).toFloat()
        val paused = f.phase == ResumeGate.Phase.PAUSED_USER
        glass.disc(c, cx, cy, d, dp, if (paused) Theme.HAIR_ACTIVE else Theme.HAIR_DEFAULT)
        icons.draw(c, if (paused) AeroIcons.PLAY else AeroIcons.PAUSE, cx, cy, Theme.ICON_DP * dp, dp, if (paused) Theme.ACCENT else Theme.INK)
    }

    private fun drawModeToggle(c: Canvas, r: IRect, duel: Boolean) {
        glass.pill(c, r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat(), dp, if (duel) Theme.HAIR_ACTIVE else Theme.HAIR_DEFAULT)
        lab(c, if (duel) "Solo" else "1v1", r.centerX.toFloat(), r.centerY + 4f * dp, 11.5f, if (duel) Theme.ACCENT else Theme.INK, Paint.Align.CENTER)
    }

    // ---- docked panels (tablets, wide windows) -------------------------------------------------------------------

    private fun panel(c: Canvas, r: IRect, title: String) {
        glass.card(c, r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat(), dp)
        lab(c, title, r.left + 16f * dp, r.top + 24f * dp, 13f, Theme.SECONDARY, Paint.Align.LEFT)
    }

    private fun drawMissions(c: Canvas, r: IRect) {
        panel(c, r, "Missions")
        val n = data.missionCount
        val rowH = (r.height - 44f * dp) / maxOf(1, n)
        for (i in 0 until n) {
            val y = r.top + 44f * dp + rowH * i
            val target = data.missionTarget(i)
            val prog = data.missionProgress(i)
            val done = target > 0 && prog >= target
            body(c, data.missionTitle(i), r.left + 16f * dp, y + 12f * dp, 13f, Theme.INK, Paint.Align.LEFT)
            num(c, buf.clear().add(minOf(prog, target)).add('/').add(target), r.right - 16f * dp, y + 12f * dp, 12f, if (done) Theme.INK else Theme.SECONDARY, Paint.Align.RIGHT)
            val barL = r.left + 16f * dp
            val barR = r.right - 16f * dp
            val barY = y + 22f * dp
            fill.color = Theme.HAIR_DEFAULT
            c.drawRoundRect(barL, barY, barR, barY + 5f * dp, 2.5f * dp, 2.5f * dp, fill)
            val frac = if (target <= 0) 0f else minOf(1f, prog.toFloat() / target)
            if (frac > 0f) {
                fill.color = if (done) Theme.INK else Theme.ACCENT
                c.drawRoundRect(barL, barY, barL + (barR - barL) * frac, barY + 5f * dp, 2.5f * dp, 2.5f * dp, fill)
            }
        }
    }

    private fun drawMultiplier(c: Canvas, r: IRect, s: SimSnapshot) {
        panel(c, r, "Multiplier")
        num(c, buf.clear().add('x').add(HudMath.scoreMultiplier(s)), r.right - 16f * dp, r.top + 26f * dp, 16f, if (s.fever) Theme.IGNITION else Theme.INK, Paint.Align.RIGHT)
        val left = r.left + 16f * dp
        val right = r.right - 16f * dp
        val top = r.top + 44f * dp
        val bottom = r.bottom - 16f * dp
        if (bottom <= top) return
        line.strokeWidth = Theme.HAIR_DP * dp
        line.color = Theme.HAIR_DEFAULT
        c.drawLine(left, bottom, right, bottom, line)
        val n = hist.count
        if (n < 2) return
        val peak = hist.peak().toFloat()
        val step = (right - left) / (hist.capacity - 1)
        spark.reset()
        for (i in 0 until n) {
            val x = right - step * (n - 1 - i)
            val y = bottom - (bottom - top) * minOf(1f, hist.streakAt(i) / peak)
            if (i == 0) spark.moveTo(x, y) else spark.lineTo(x, y)
        }
        line.strokeWidth = Theme.ICON_STROKE_DP * dp
        line.color = if (s.fever) Theme.IGNITION else Theme.ACCENT
        c.drawPath(spark, line)
    }

    private fun drawRank(c: Canvas, r: IRect) {
        panel(c, r, "Live rank")
        body(c, data.rankLine, r.left + 16f * dp, r.top + 56f * dp, 17f, Theme.INK, Paint.Align.LEFT)
        icons.draw(c, AeroIcons.CROWN, r.right - 28f * dp, r.top + 24f * dp, 20f * dp, dp, Theme.GOLD)
    }

    // ---- tabletop deck -----------------------------------------------------------------------------------------------

    private val glide = RingGlide() // so the gauge follows the ring on screen, which goes on shrinking in flight

    private fun drawTelemetry(c: Canvas, r: IRect, s: SimSnapshot) {
        glass.card(c, r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat(), dp)
        val pad = 16f * dp
        val left = r.left + pad
        val right = r.right - pad
        val rowH = (r.height - pad) / 3f
        // 1) ring life
        var y = r.top + pad
        lab(c, "Ring", left, y + 11f * dp, 13f, Theme.SECONDARY, Paint.Align.LEFT)
        gauge(c, left + 60f * dp, y + 4f * dp, right, y + 9f * dp, HudMath.ringLeft(s, glide.update(s)), Theme.ACCENT)
        // 2) sweet spot: the gold band is the arc, the marker is the orb
        y += rowH
        lab(c, "Sweet", left, y + 11f * dp, 13f, Theme.SECONDARY, Paint.Align.LEFT)
        val gl = left + 60f * dp
        val mid = (gl + right) / 2f
        val half = (right - gl) / 2f
        fill.color = Theme.HAIR_DEFAULT
        c.drawRoundRect(gl, y + 4f * dp, right, y + 9f * dp, 2.5f * dp, 2.5f * dp, fill)
        val sweet = HudMath.inSweet(s)
        fill.color = if (sweet) Theme.GOLD else Theme.alpha(Theme.GOLD, 0.45f)
        c.drawRoundRect(mid - half * 0.18f, y + 2f * dp, mid + half * 0.18f, y + 11f * dp, 3f * dp, 3f * dp, fill)
        if (s.sweetOn && s.state == Sim.ORBITING) {
            val off = HudMath.sweetOffset(s).coerceIn(-4f, 4f)
            fill.color = Theme.INK
            c.drawCircle(mid + half * 0.18f * off, y + 6.5f * dp, 4f * dp, fill)
        }
        // 3) numbers, three columns
        y += rowH
        val colW = (right - left) / 3f
        column(c, "Score", buf.clear().add(s.score), left, y, Theme.INK)
        column(c, "Streak", buf.clear().add(s.streak), left + colW, y, Theme.INK)
        column(c, "Multiplier", buf.clear().add('x').add(HudMath.scoreMultiplier(s)), left + colW * 2f, y, if (s.fever) Theme.IGNITION else Theme.INK)
    }

    private fun column(c: Canvas, title: String, b: TextBuf, x: Float, y: Float, ink: Int) {
        lab(c, title, x, y + 12f * dp, 13f, Theme.SECONDARY, Paint.Align.LEFT)
        num(c, b, x + labPaint.measureText(title) + 10f * dp, y + 13f * dp, 18f, ink, Paint.Align.LEFT)
    }

    private fun gauge(c: Canvas, l: Float, t: Float, r: Float, b: Float, frac: Float, ink: Int) {
        fill.color = Theme.HAIR_DEFAULT
        c.drawRoundRect(l, t, r, b, (b - t) / 2f, (b - t) / 2f, fill)
        if (frac > 0f) {
            fill.color = ink
            c.drawRoundRect(l, t, l + (r - l) * frac, b, (b - t) / 2f, (b - t) / 2f, fill)
        }
    }

    private fun drawLaunchPad(c: Canvas, r: IRect, f: HudFrame) {
        val l = r.left.toFloat()
        val t = r.top.toFloat()
        val rr = r.right.toFloat()
        val b = r.bottom.toFloat()
        glass.card(c, l, t, rr, b, dp, Theme.alpha(Theme.ACCENT, 0.35f + 0.5f * f.padFlash), 20f * dp)
        if (f.padFlash > 0f) {
            fill.color = Theme.alpha(Theme.ACCENT, 0.18f * f.padFlash)
            c.drawRoundRect(l, t, rr, b, 20f * dp, 20f * dp, fill)
        }
        if (f.coach != null) return // the tutorial's own fingertip and card take the pad
        val cx = r.centerX.toFloat()
        val cy = r.centerY.toFloat() - 8f * dp
        line.strokeWidth = Theme.HAIR_DP * dp
        line.color = Theme.alpha(Theme.ACCENT, 0.5f)
        c.drawCircle(cx, cy, 26f * dp, line)
        line.color = Theme.alpha(Theme.ACCENT, 0.25f + 0.5f * (1f - f.padFlash))
        c.drawCircle(cx, cy, (26f + 18f * f.padFlash) * dp, line)
        fill.color = Theme.ACCENT
        c.drawCircle(cx, cy, 3f * dp, fill)
        lab(c, "Tap to launch", cx, cy + 52f * dp, 13f, Theme.SECONDARY, Paint.Align.CENTER)
    }

    // ---- Split-Orbit ------------------------------------------------------------------------------------------------------

    private fun drawScoreboard(c: Canvas, r: IRect, s0: SimSnapshot, s1: SimSnapshot) {
        glass.card(c, r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat(), dp)
        val cx = r.centerX.toFloat()
        var y = r.top + 30f * dp
        lab(c, P1, cx, y, 13f, Theme.ACCENT, Paint.Align.CENTER)
        num(c, buf.clear().add(s0.score), cx, y + 36f * dp, 30f, if (s0.state == Sim.DEAD) Theme.SECONDARY else Theme.INK, Paint.Align.CENTER)
        note(c, buf.clear().add("Best streak ").add(s0.maxStreak), cx, y + 56f * dp, 12f, Theme.SECONDARY, Paint.Align.CENTER)
        y += 100f * dp
        line.strokeWidth = Theme.HAIR_DP * dp
        line.color = Theme.HAIR_DEFAULT
        c.drawLine(r.left + 20f * dp, y - 26f * dp, r.right - 20f * dp, y - 26f * dp, line)
        lab(c, P2, cx, y, 13f, Theme.HAZARD_INDIGO, Paint.Align.CENTER)
        num(c, buf.clear().add(s1.score), cx, y + 36f * dp, 30f, if (s1.state == Sim.DEAD) Theme.SECONDARY else Theme.INK, Paint.Align.CENTER)
        note(c, buf.clear().add("Best streak ").add(s1.maxStreak), cx, y + 56f * dp, 12f, Theme.SECONDARY, Paint.Align.CENTER)
    }

    // ---- overlays: countdown, pause, game over, duel result, too small --------------------------------------------------

    private fun drawOverlays(c: Canvas, plan: LayoutPlan, f: HudFrame, s0: SimSnapshot, s1: SimSnapshot, duel: Boolean) {
        if (plan.tooSmall) {
            scrim(c, plan.safe, 0.82f)
            val cx = plan.safe.centerX.toFloat()
            val cy = plan.safe.centerY.toFloat()
            glass.card(c, cx - 150f * dp, cy - 46f * dp, cx + 150f * dp, cy + 46f * dp, dp, Theme.HAIR_DEFAULT)
            lab(c, "Window too small", cx, cy - 4f * dp, 13f, Theme.INK, Paint.Align.CENTER)
            body(c, "Enlarge the window to play", cx, cy + 22f * dp, 12.5f, Theme.SECONDARY, Paint.Align.CENTER)
            return
        }
        val corridors = plan.corridors
        when (f.phase) {
            ResumeGate.Phase.COUNTDOWN -> for (i in 0 until corridors.size) {
                val w = corridors[i].pane
                scrim(c, w, 0.62f)
                val cx = w.centerX.toFloat()
                val cy = w.centerY.toFloat()
                num(c, buf.clear().add(f.secondsLeft), cx, cy + 25f * dp, 68f, Theme.INK, Paint.Align.CENTER)
                val rad = 74f * dp
                oval.set(cx - rad, cy - rad, cx + rad, cy + rad)
                line.strokeWidth = 7f * dp
                line.color = Theme.SLATE_LIFT
                c.drawCircle(cx, cy, rad, line)
                line.color = Theme.ACCENT
                c.drawArc(oval, -90f, 360f * f.fractionLeft, false, line)
                lab(c, "Get ready", cx, cy + rad + 28f * dp, 13f, Theme.SECONDARY, Paint.Align.CENTER)
            }
            ResumeGate.Phase.PAUSED_USER, ResumeGate.Phase.PAUSED_HOST -> if (!f.hideEndCards || f.phase == ResumeGate.Phase.PAUSED_HOST) for (i in 0 until corridors.size) {
                val w = corridors[i].pane
                scrim(c, w, 0.70f)
                val cx = w.centerX.toFloat()
                val cy = w.centerY.toFloat()
                glass.card(c, cx - 120f * dp, cy - 52f * dp, cx + 120f * dp, cy + 52f * dp, dp, Theme.HAIR_DEFAULT)
                icons.draw(c, AeroIcons.PAUSE, cx, cy - 20f * dp, Theme.ICON_DP * dp, dp, Theme.ACCENT)
                lab(c, "Paused", cx, cy + 14f * dp, 13f, Theme.INK, Paint.Align.CENTER)
                lab(c, "Tap to resume", cx, cy + 34f * dp, 13f, Theme.SECONDARY, Paint.Align.CENTER)
            }
            ResumeGate.Phase.RUNNING -> {
                if (duel) drawDuelStatus(c, plan, f, s0, s1) else if (s0.state == Sim.DEAD && !f.hideEndCards) drawGameOver(c, plan, f, s0)
            }
        }
    }

    private fun drawGameOver(c: Canvas, plan: LayoutPlan, f: HudFrame, s: SimSnapshot) {
        val w = plan.corridors[0].pane
        scrim(c, w, 0.45f)
        val cx = w.centerX.toFloat()
        val cy = w.centerY.toFloat()
        glass.card(c, cx - 140f * dp, cy - 78f * dp, cx + 140f * dp, cy + 78f * dp, dp, Theme.HAIR_DEFAULT)
        lab(c, "Orbit lost", cx, cy - 46f * dp, 13f, Theme.SECONDARY, Paint.Align.CENTER)
        num(c, buf.clear().add(s.score), cx, cy + 8f * dp, 44f, Theme.INK, Paint.Align.CENTER)
        note(c, buf.clear().add("Best streak ").add(s.maxStreak), cx, cy + 34f * dp, 12f, Theme.SECONDARY, Paint.Align.CENTER)
        if (f.sinceDeathMs > RESTART_HINT_MS) lab(c, "Tap to retry", cx, cy + 62f * dp, 13f, Theme.ACCENT, Paint.Align.CENTER)
    }

    private fun drawDuelStatus(c: Canvas, plan: LayoutPlan, f: HudFrame, s0: SimSnapshot, s1: SimSnapshot) {
        val corridors = plan.corridors
        if (corridors.size < 2) return
        if (s0.state == Sim.DEAD) drawOut(c, corridors[0].pane)
        if (s1.state == Sim.DEAD) drawOut(c, corridors[1].pane)
        if (f.outcome == 0 || f.hideEndCards) return
        val cx = if (plan.splitMid < 0) plan.safe.centerX.toFloat() else plan.splitMid.toFloat()
        val cy = plan.safe.centerY.toFloat()
        val ink = if (f.outcome == 1) Theme.ACCENT else if (f.outcome == 2) Theme.HAZARD_INDIGO else Theme.INK
        glass.card(c, cx - 140f * dp, cy - 56f * dp, cx + 140f * dp, cy + 56f * dp, dp, if (f.outcome == 3) Theme.HAIR_DEFAULT else Theme.alpha(ink, 0.55f))
        lab(c, if (f.outcome == 1) "Player 1 wins" else if (f.outcome == 2) "Player 2 wins" else "A draw", cx, cy + 6f * dp, 22f, ink, Paint.Align.CENTER)
        if (f.sinceDeathMs > RESTART_HINT_MS) lab(c, "Tap for a rematch", cx, cy + 36f * dp, 13f, Theme.SECONDARY, Paint.Align.CENTER)
    }

    private fun drawOut(c: Canvas, w: IRect) {
        scrim(c, w, 0.40f)
        lab(c, "Out", w.centerX.toFloat(), w.centerY.toFloat(), 18f, Theme.SECONDARY, Paint.Align.CENTER)
    }

    private fun scrim(c: Canvas, r: IRect, a: Float) {
        fill.color = Theme.alpha(Theme.VOID_EDGE, a)
        c.drawRect(r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat(), fill)
    }

    // ---- text ---------------------------------------------------------------------------------------------------------------

    /** Tabular numerals, [sizeDp] tall, baseline at [y]. */
    private fun num(c: Canvas, b: TextBuf, x: Float, y: Float, sizeDp: Float, color: Int, align: Paint.Align) {
        numPaint.textSize = sizeDp * dp
        numPaint.color = color
        numPaint.textAlign = align
        c.drawText(b.chars, 0, b.len, x, y, numPaint)
    }

    /** Words with a number in them, in the reading face. */
    private fun note(c: Canvas, b: TextBuf, x: Float, y: Float, sizeDp: Float, color: Int, align: Paint.Align) {
        labPaint.textSize = sizeDp * dp
        labPaint.color = color
        labPaint.textAlign = align
        c.drawText(b.chars, 0, b.len, x, y, labPaint)
    }

    /** A label in the bold reading face. */
    private fun lab(c: Canvas, s: String, x: Float, y: Float, sizeDp: Float, color: Int, align: Paint.Align) {
        labPaint.textSize = sizeDp * dp
        labPaint.color = color
        labPaint.textAlign = align
        c.drawText(s, x, y, labPaint)
    }

    /** Sentence-case body text (mission titles, hints). */
    private fun body(c: Canvas, s: String, x: Float, y: Float, sizeDp: Float, color: Int, align: Paint.Align) {
        lab(c, s, x, y, sizeDp, color, align)
    }

    private companion object {
        const val P1 = "Player 1"
        const val P2 = "Player 2"
        const val FEVER = "Fever ×2"
        const val RESTART_HINT_MS = 120L
    }
}
