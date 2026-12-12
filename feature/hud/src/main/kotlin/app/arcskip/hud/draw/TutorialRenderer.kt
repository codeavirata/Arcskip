package app.arcskip.hud.draw

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import app.arcskip.adaptive.HudKind
import app.arcskip.adaptive.Logical
import app.arcskip.adaptive.LayoutPlan
import app.arcskip.adaptive.Mode
import app.arcskip.adaptive.Posture
import app.arcskip.design.AeroIcons
import app.arcskip.design.GlassPainter
import app.arcskip.design.Theme
import app.arcskip.hud.TutorialCoach
import app.arcskip.sim.Sim
import app.arcskip.sim.SimSnapshot

/**
 * Draws the finger tutorial over the world, in screen space, from a [TutorialCoach]. It only reads the coach and the snapshot.
 *
 *  - a hairline fingertip silhouette (1.5dp stroke #F1F5F9, translucent slate fill) that hovers while you wait and presses when the
 *    release window opens;
 *  - a soft radial contact halo under the fingertip;
 *  - two capacitive ripple rings, 900 ms each and 250 ms apart, born when the window opens (accent blue; gold on a skip);
 *  - the s9 curved dotted line: where a release this instant would go, under gravity and spin;
 *  - while the orb is held at a release window: a dim scrim with a clear spot on the orb, hairline rings round the orb, a "TAP TO RELEASE" chip
 *    at the top, and the finger's ripples running on the wall clock (the run is frozen, so the sim's own timing no longer moves);
 *  - the throw card with its four progress ticks, and the "Calibration Complete" card.
 *
 * Where the finger goes follows the posture: the Haptic Deck's launch pad on a Tabletop Flex, the lower part of the play window
 * on a phone or tablet (in whichever orientation the window is turned), and Player 1's half in Split-Orbit. Allocation-free per frame.
 */
class TutorialRenderer {
    private val glass = GlassPainter()
    private val icons = AeroIcons()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL); letterSpacing = 0.12f }
    private val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif", Typeface.NORMAL) }
    private val num = Theme.tabular(Paint(Paint.ANTI_ALIAS_FLAG))
    private val buf = TextBuf(48)
    private val box = RectF()

    // unit-radius halo gradients, scaled with the canvas, so nothing is built per frame
    private val haloBlue = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = RadialGradient(0f, 0f, 1f, intArrayOf(Theme.alpha(Theme.ACCENT, 0.38f), Theme.alpha(Theme.ACCENT, 0.12f), 0), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP) }
    private val haloGold = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = RadialGradient(0f, 0f, 1f, intArrayOf(Theme.alpha(Theme.GOLD, 0.38f), Theme.alpha(Theme.GOLD, 0.12f), 0), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP) }

    // the fingertip, drawn in dp units with the contact point at (0, 0) and the finger running down the screen
    private val fingerPath = Path()
    private val fingerFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; shader = LinearGradient(0f, 0f, 0f, FINGER_LEN, intArrayOf(FINGER_FILL, FINGER_FILL, 0), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP) }
    private val fingerLine = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeWidth = Theme.RIM_DP; shader = LinearGradient(0f, 0f, 0f, FINGER_LEN, intArrayOf(Theme.INK, Theme.INK, 0), floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP) }
    private val nailLine = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = Theme.HAIR_DP; color = Theme.alpha(Theme.INK, 0.35f) }

    // a unit-radius spotlight: clear over the orb, dark beyond, scaled with the canvas
    private val scrim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; shader = RadialGradient(0f, 0f, 1f, intArrayOf(0, 0, Theme.alpha(Theme.VOID_EDGE, 0.58f)), floatArrayOf(0f, 0.24f, 0.62f), Shader.TileMode.CLAMP) }

    private var press = 0f
    // the world camera's offset this frame, added to every world position the overlay follows
    private var wx = 0f
    private var wy = 0f
    private var lastMs = 0L

    // finger contact point of the current frame
    private var cx = 0f
    private var cy = 0f
    // the Haptic Deck's launch pad on a Tabletop Flex, else null: the fingertip is kept inside it
    private var pad: app.arcskip.adaptive.IRect? = null

    init {
        // contact at the origin, the tip's cap above it, two straight sides running down
        val w = FINGER_W / 2f
        fingerPath.moveTo(-w, FINGER_LEN)
        fingerPath.lineTo(-w, w - 6f)
        box.set(-w, -6f, w, 2f * w - 6f)
        fingerPath.arcTo(box, 180f, 180f, false)
        fingerPath.lineTo(w, FINGER_LEN)
    }

    fun draw(c: Canvas, plan: LayoutPlan, coach: TutorialCoach, s: SimSnapshot, nowMs: Long, camX: Float = 0f, camY: Float = 0f) {
        wx = camX
        wy = camY
        val d = plan.density
        val dt = if (lastMs == 0L) 16L else (nowMs - lastMs).coerceIn(1L, 100L)
        lastMs = nowMs
        val target = if (coach.inWindow) 1f else 0f
        press += (target - press) * (1f - Math.exp(-dt / 55.0).toFloat())

        if (coach.complete) {
            drawComplete(c, plan, coach, nowMs)
            return
        }
        placeFinger(plan)
        pad = launchPad(plan)
        if (coach.holding) drawHold(c, plan, coach, s, d, nowMs)
        drawZone(c, plan, d, coach)
        if (coach.hintOn && coach.windowKnown) drawTarget(c, plan, coach, s, d, nowMs)
        if (coach.showPath) drawPath(c, plan, coach, d)
        drawFinger(c, coach, d, nowMs)
        drawToast(c, plan, coach, s, d, nowMs)
        drawCard(c, plan, coach, d)
        if (coach.died) drawRetry(c, plan, d)
    }

    // ---- where the finger goes -----------------------------------------------------------------------------------------

    private fun placeFinger(plan: LayoutPlan) {
        if (plan.posture == Posture.TABLETOP) {
            val hud = plan.hud
            for (i in 0 until hud.size) {
                if (hud[i].kind == HudKind.LAUNCH_PAD) {
                    val r = hud[i].rect
                    cx = r.centerX.toFloat()
                    cy = r.top + r.height * 0.70f
                    return
                }
            }
        }
        val t = plan.corridors[0].transform
        val lx = Logical.W * 0.5f
        val ly = Logical.H * 0.80f
        cx = t.mapX(lx, ly)
        cy = t.mapY(lx, ly)
    }

    private fun launchPad(plan: LayoutPlan): app.arcskip.adaptive.IRect? {
        if (plan.posture != Posture.TABLETOP) return null
        val hud = plan.hud
        for (i in 0 until hud.size) if (hud[i].kind == HudKind.LAUNCH_PAD) return hud[i].rect
        return null
    }

    /** A faint outline of the part of the screen that takes the touch when it is not "anywhere": the launch pad, or Player 1's half. */
    private fun drawZone(c: Canvas, plan: LayoutPlan, d: Float, coach: TutorialCoach) {
        val pulse = if (coach.inWindow) 1f else 0.45f
        if (plan.posture == Posture.TABLETOP) {
            val hud = plan.hud
            for (i in 0 until hud.size) {
                if (hud[i].kind != HudKind.LAUNCH_PAD) continue
                val r = hud[i].rect
                line.strokeWidth = Theme.HAIR_DP * d
                line.color = Theme.alpha(if (coach.targetIsSkip) Theme.HAIR_GOLD else Theme.HAIR_ACTIVE, pulse)
                c.drawRoundRect(r.left + d, r.top + d, r.right - d, r.bottom - d, 20f * d, 20f * d, line)
            }
        } else if (plan.mode == Mode.SPLIT_ORBIT) {
            val p = plan.corridors[0].window
            line.strokeWidth = Theme.HAIR_DP * d
            line.color = Theme.alpha(Theme.HAIR_ACTIVE, pulse)
            c.drawRoundRect(p.left + 6f * d, p.top + 6f * d, p.right - 6f * d, p.bottom - 6f * d, Theme.CARD_RADIUS_DP * d, Theme.CARD_RADIUS_DP * d, line)
        }
    }

    // ---- the held orb --------------------------------------------------------------------------------------------------

    /** The orb waits for the tap: the world dims except round the orb, the orb gets two slow rings, and a chip says what to do. */
    private fun drawHold(c: Canvas, plan: LayoutPlan, coach: TutorialCoach, s: SimSnapshot, d: Float, nowMs: Long) {
        val w = plan.corridors[0].pane
        val t = plan.corridors[0].transform
        val lx = s.orbX * INV + wx
        val ly = Logical.HOST_Y - s.orbY * INV + wy
        val ox = t.mapX(lx, ly)
        val oy = t.mapY(lx, ly)
        val r = 520f * d
        c.save()
        c.translate(ox, oy)
        c.scale(r, r)
        c.drawRect((w.left - ox) / r, (w.top - oy) / r, (w.right - ox) / r, (w.bottom - oy) / r, scrim)
        c.restore()

        val gold = coach.stage >= 2
        val ink = if (gold) Theme.GOLD else Theme.ACCENT
        val age = ((nowMs - coach.holdSinceMs).coerceAtLeast(0L) % 1500L).toFloat()
        for (k in 0 until 2) {
            val a = (age - k * 380f) / 1100f
            if (a < 0f || a > 1f) continue
            line.strokeWidth = Theme.RIM_DP * d
            line.color = Theme.alpha(ink, 0.9f * (1f - a) * (1f - a))
            c.drawCircle(ox, oy, (13f + 30f * a) * d, line)
        }
        line.strokeWidth = Theme.HAIR_DP * d
        line.color = Theme.alpha(ink, 0.7f)
        c.drawCircle(ox, oy, 13f * d, line)

        // the chip at the top of the play window
        val chipW = 190f * d
        val cl = w.centerX - chipW / 2f
        val ct = w.top + 22f * d
        glass.pill(c, cl, ct, cl + chipW, ct + 30f * d, d, if (gold) Theme.HAIR_GOLD else Theme.HAIR_ACTIVE)
        label.textSize = 10.5f * d
        label.textAlign = Paint.Align.CENTER
        label.color = Theme.INK
        c.drawText("TAP TO RELEASE", w.centerX.toFloat(), ct + 19.5f * d, label)
    }

    // ---- finger, halo, ripples -----------------------------------------------------------------------------------------

    private fun drawFinger(c: Canvas, coach: TutorialCoach, d: Float, nowMs: Long) {
        val gold = coach.targetIsSkip || coach.stage >= 2
        val orbiting = coach.hintOn
        val lift = (1f - press) * 14f
        val a = if (orbiting) 0.78f + 0.22f * press else 0.35f
        val x = cx
        val y = cy - lift * d

        // contact halo: breathes while waiting, swells when the finger presses
        val breathe = 1f + 0.06f * Math.sin(nowMs / 480.0).toFloat()
        val haloR = (40f + 14f * press) * breathe * d
        c.save()
        c.translate(cx, cy)
        c.scale(haloR, haloR)
        val halo = if (gold) haloGold else haloBlue
        halo.alpha = ((if (orbiting) 0.55f + 0.45f * press else 0.25f) * 255f).toInt()
        c.drawCircle(0f, 0f, 1f, halo)
        c.restore()

        // ripples: born when the window opens, two rings 250 ms apart, 900 ms each
        if (coach.hintOn && coach.windowKnown) {
            val ink = if (gold) Theme.GOLD else Theme.ACCENT
            if (coach.inWindow) {
                // held: the sim is frozen, so the ripples run on the wall clock and keep going until the tap
                val age = if (coach.holding) ((nowMs - coach.holdSinceMs).coerceAtLeast(0L) % 1300L).toFloat() else coach.msIntoWindow
                ring(c, cx, cy, age, ink, d)
                ring(c, cx, cy, age - Theme.RIPPLE_STAGGER_MS, ink, d)
            } else if (coach.msToWindow < ANTICIPATE_MS) {
                // the lead-in: a thin ring closing on the fingertip, so the tap is a rhythm, not a reaction
                val k = 1f - coach.msToWindow / ANTICIPATE_MS
                line.strokeWidth = Theme.HAIR_DP * d
                line.color = Theme.alpha(ink, 0.15f + 0.5f * k)
                c.drawCircle(cx, cy, (74f - 62f * k) * d, line)
            }
        }

        // the fingertip itself
        c.save()
        val p = pad
        if (p != null) c.clipRect(p.left.toFloat(), p.top.toFloat(), p.right.toFloat(), p.bottom.toFloat() - 3f * d)
        c.translate(x, y + press * 3f * d)
        val sc = d * (1f - 0.05f * press)
        c.scale(sc, sc)
        fingerFill.alpha = (a * 255f).toInt()
        fingerLine.alpha = (a * 255f).toInt()
        nailLine.alpha = (a * 90f).toInt()
        c.drawPath(fingerPath, fingerFill)
        c.drawPath(fingerPath, fingerLine)
        c.drawRoundRect(-FINGER_W * 0.24f, 1f, FINGER_W * 0.24f, 21f, 9f, 9f, nailLine)
        c.restore()
    }

    /** One expanding capacitive ring [ageMs] after it was born. */
    private fun ring(c: Canvas, x: Float, y: Float, ageMs: Float, ink: Int, d: Float) {
        if (ageMs < 0f || ageMs >= Theme.RIPPLE_MS) return
        val t = ageMs / Theme.RIPPLE_MS
        val e = 1f - (1f - t) * (1f - t) // ease-out: quick at first, settling
        line.strokeWidth = Theme.RIM_DP * d * (1f - 0.55f * t)
        line.color = Theme.alpha(ink, 0.85f * (1f - t) * (1f - t))
        c.drawCircle(x, y, (10f + 62f * e) * d, line)
    }

    // ---- the curved dotted line -----------------------------------------------------------------------------------------

    private fun drawPath(c: Canvas, plan: LayoutPlan, coach: TutorialCoach, d: Float) {
        val pv = coach.preview
        val n = pv.count
        if (n < 2) return
        val t = plan.corridors[0].transform
        val catches = coach.pathCatch >= 0
        val skip = catches && coach.pathIsSkip
        val ink = if (skip) Theme.GOLD else if (catches) Theme.ACCENT else Theme.SECONDARY
        for (i in 1 until n) {
            val f = i / n.toFloat()
            val x = t.mapX(pv.px[i] + wx, Logical.HOST_Y - pv.py[i] + wy)
            val y = t.mapY(pv.px[i] + wx, Logical.HOST_Y - pv.py[i] + wy)
            fill.color = Theme.alpha(ink, (if (catches) 0.95f else 0.55f) * (1f - 0.7f * f))
            c.drawCircle(x, y, (1.5f + 0.5f * (1f - f)) * d, fill)
        }
        if (catches) {
            val x = t.mapX(pv.px[n - 1] + wx, Logical.HOST_Y - pv.py[n - 1] + wy)
            val y = t.mapY(pv.px[n - 1] + wx, Logical.HOST_Y - pv.py[n - 1] + wy)
            line.strokeWidth = Theme.HAIR_DP * d
            line.color = Theme.alpha(ink, 0.9f)
            c.drawCircle(x, y, 7f * d, line)
        }
    }

    /** A hairline ring around the planet the window will catch, so the lesson's goal is never a guess. */
    private fun drawTarget(c: Canvas, plan: LayoutPlan, coach: TutorialCoach, s: SimSnapshot, d: Float, nowMs: Long) {
        val idx = coach.targetIdx
        if (idx < 0) return
        val t = plan.corridors[0].transform
        for (i in 0 until s.planetCount) {
            if (s.pIdx[i] != idx) continue
            val lx = s.pX[i] * INV + wx
            val ly = Logical.HOST_Y - s.pY[i] * INV + wy
            val x = t.mapX(lx, ly)
            val y = t.mapY(lx, ly)
            val r = s.pRg[i] * INV * t.scale + (7f + 2f * Math.sin(nowMs / 300.0).toFloat()) * d
            line.strokeWidth = Theme.HAIR_DP * d
            line.color = Theme.alpha(if (coach.targetIsSkip) Theme.GOLD else Theme.ACCENT, if (coach.inWindow) 0.9f else 0.45f)
            c.drawCircle(x, y, r, line)
            return
        }
    }

    // ---- toast, card, retry ---------------------------------------------------------------------------------------------

    private fun drawToast(c: Canvas, plan: LayoutPlan, coach: TutorialCoach, s: SimSnapshot, d: Float, nowMs: Long) {
        val age = nowMs - coach.toastMs
        if (coach.toastPts <= 0 || age < 0 || age > TOAST_MS) return
        val k = age / TOAST_MS.toFloat()
        val t = plan.corridors[0].transform
        val x = t.mapX(s.hostX * INV + wx, Logical.HOST_Y + wy)
        val y = t.mapY(s.hostX * INV + wx, Logical.HOST_Y + wy) - (66f + 26f * k) * d
        num.textSize = 26f * d
        num.textAlign = Paint.Align.CENTER
        num.color = Theme.alpha(if (coach.toastPts >= 3) Theme.GOLD else Theme.ACCENT, 1f - k * k)
        c.drawText(buf.clear().add('+').add(coach.toastPts).chars, 0, buf.len, x, y, num)
    }

    private fun drawCard(c: Canvas, plan: LayoutPlan, coach: TutorialCoach, d: Float) {
        var w = plan.corridors[0].window
        val st = coach.stage.coerceIn(0, TutorialCoach.STAGES - 1)
        val h = 84f * d
        var top: Float
        var bottom: Float
        val padR = pad
        if (padR != null) {
            // Tabletop Flex: the top pane belongs to the world, so the card sits at the top of the Haptic Deck, above the fingertip
            w = padR
            top = padR.top + 14f * d
            bottom = top + h
        } else {
            bottom = minOf(w.bottom, plan.safe.bottom) - 12f * d
            top = bottom - h
        }
        val cw = minOf(w.width - 24f * d, 330f * d)
        val l = w.centerX - cw / 2f
        glass.card(c, l, top, l + cw, bottom, d, if (st >= 2) Theme.HAIR_GOLD else Theme.HAIR_ACTIVE, fillAlpha = 0.97f) // near-opaque: the finger tucks behind it

        // row 1: "THROW 2 / 4" and four ticks
        label.textSize = 10.5f * d
        label.textAlign = Paint.Align.LEFT
        label.color = if (st >= 2) Theme.GOLD else Theme.ACCENT
        c.drawText(buf.clear().add("THROW ").add(st + 1).add(" / ").add(TutorialCoach.STAGES).chars, 0, buf.len, l + 16f * d, top + 22f * d, label)
        val tx = l + cw - 16f * d
        for (i in 0 until TutorialCoach.STAGES) {
            val x = tx - (TutorialCoach.STAGES - 1 - i) * 14f * d
            val y = top + 18.5f * d
            if (i < st) {
                fill.color = Theme.ACCENT
                c.drawCircle(x, y, 3.2f * d, fill)
            } else {
                line.strokeWidth = Theme.HAIR_DP * d
                line.color = if (i == st) Theme.ACCENT else Theme.alpha(Theme.INK, 0.3f)
                c.drawCircle(x, y, 3.2f * d, line)
            }
        }
        // row 2: the lesson
        label.textSize = 14f * d
        label.color = Theme.INK
        c.drawText(TutorialCoach.TITLES[st], l + 16f * d, top + 46f * d, label)
        // row 3: the instruction, one line
        body.textSize = 12.5f * d
        body.textAlign = Paint.Align.LEFT
        body.color = Theme.SECONDARY
        lines(c, TutorialCoach.BODIES[st], l + 16f * d, top + 66f * d, 17f * d, body)
    }

    private fun lines(c: Canvas, text: String, x: Float, y: Float, step: Float, p: Paint) {
        var start = 0
        var yy = y
        while (start <= text.length) {
            var end = text.indexOf('\n', start)
            if (end < 0) end = text.length
            if (end > start) c.drawText(text, start, end, x, yy, p)
            yy += step
            start = end + 1
        }
    }

    private fun drawRetry(c: Canvas, plan: LayoutPlan, d: Float) {
        val w = plan.corridors[0].window
        val cxm = w.centerX.toFloat()
        val cym = w.centerY.toFloat()
        label.textSize = 12f * d
        label.textAlign = Paint.Align.CENTER
        label.color = Theme.INK
        glass.pill(c, cxm - 60f * d, cym - 18f * d, cxm + 60f * d, cym + 18f * d, d, Theme.HAIR_DEFAULT)
        c.drawText("TRY AGAIN", cxm, cym + 4.5f * d, label)
    }

    // ---- the last card ---------------------------------------------------------------------------------------------------

    private fun drawComplete(c: Canvas, plan: LayoutPlan, coach: TutorialCoach, nowMs: Long) {
        val d = plan.density
        val w = plan.corridors[0].pane
        val k = ((nowMs - coach.stageChangedMs) / 420f).coerceIn(0f, 1f)
        val e = 1f - (1f - k) * (1f - k)
        fill.color = Theme.alpha(Theme.VOID_EDGE, 0.55f * e)
        c.drawRect(w.left.toFloat(), w.top.toFloat(), w.right.toFloat(), w.bottom.toFloat(), fill)
        val cw = minOf(w.width - 32f * d, 320f * d)
        val l = w.centerX - cw / 2f
        val ct = w.centerY - 92f * d + (1f - e) * 14f * d
        glass.card(c, l, ct, l + cw, ct + 184f * d, d, Theme.HAIR_GOLD, fillAlpha = 0.97f, alpha = e)

        // a hairline gold ring with a check, the one place the tutorial uses the prestige colour for itself
        line.strokeWidth = Theme.RIM_DP * d
        line.color = Theme.alpha(Theme.GOLD, e)
        c.drawCircle(w.centerX.toFloat(), ct + 48f * d, 24f * d, line)
        icons.draw(c, AeroIcons.CHECK, w.centerX.toFloat(), ct + 48f * d, 24f * d, d, Theme.alpha(Theme.GOLD, e))

        label.textSize = 14f * d
        label.textAlign = Paint.Align.CENTER
        label.color = Theme.alpha(Theme.INK, e)
        c.drawText(TutorialCoach.COMPLETE_TITLE, w.centerX.toFloat(), ct + 106f * d, label)
        body.textSize = 12.5f * d
        body.textAlign = Paint.Align.CENTER
        body.color = Theme.alpha(Theme.SECONDARY, e)
        lines(c, TutorialCoach.COMPLETE_BODY, w.centerX.toFloat(), ct + 130f * d, 17f * d, body)
    }

    private companion object {
        const val INV = 1f / 65536f
        const val FINGER_W = 46f
        const val FINGER_LEN = 150f
        val FINGER_FILL = 0x730F172A
        const val ANTICIPATE_MS = 480f
        const val TOAST_MS = 900L
    }
}
