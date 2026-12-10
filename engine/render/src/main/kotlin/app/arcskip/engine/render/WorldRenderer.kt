package app.arcskip.engine.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import app.arcskip.adaptive.Corridor
import app.arcskip.adaptive.Logical
import app.arcskip.adaptive.ViewTransform
import app.arcskip.design.RimPlanet
import app.arcskip.design.Theme
import app.arcskip.sim.Sim
import app.arcskip.sim.SimSnapshot

/**
 * Draws one play corridor: the fixed 1080 x 1920 logical window, placed on screen by the plan's ViewTransform.
 * It is the only place sim coordinates become picture coordinates, and it works in two steps so the fairness
 * lock cannot be broken by accident:
 *
 *  1. sim units to logical units: lx = x / 65536, ly = 1248 - y / 65536 (the host planet sits 35% from the bottom);
 *  2. logical units to pixels: one Matrix from [ViewTransform], applied with Canvas.concat, so scale, rotation and
 *     offset are the transform's business and nothing here knows about the device.
 *
 * Nothing outside the logical window can be seen beyond a short fade band, so a taller or wider screen never shows
 * more of the track ahead. Clipped to the corridor's pane, which never crosses a hinge. Allocation-free.
 * Reads only [SimSnapshot].
 *
 * Looks: shaded planets with a glowing atmosphere, orbit rings with moving pips, a host ring that turns from cyan to red as it shrinks,
 * a gold Sweet Spot arc, lumpy rotating asteroids, comets with tails, swirling wells, a chrome orb with a fading trail, and a few
 * particle bursts (a lock ripple, a crash). All of that is decoration driven by the snapshot and the wall clock; none of it feeds back.
 */
class WorldRenderer(private val sprites: Sprites) {
    /** Told about launches, locks and deaths (from the game thread). Set by the app; null means silent. */
    @Volatile var cues: GameCues? = null

    /** The planet number of the player's personal best in this kind of run; a gold marker is drawn on it until it is passed. 0 = none. */
    @Volatile var ghostIdx = 0
    /** Pixels per dp of the current plan; set by the surface each frame. All of this renderer's new sizes are in dp and converted with it. */
    @Volatile var density = 1f
    /** Legacy tint for the ghost planets (the player has unlocked Legacy): gold instead of accent blue. */
    @Volatile var legacyGhosts = false

    private val rim = RimPlanet()
    private val labelText = Theme.tabular(Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; style = Paint.Style.FILL; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL); letterSpacing = 0.16f })
    private val pill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val ghostDash = android.graphics.DashPathEffect(floatArrayOf(18f, 14f), 0f)
    private var bestDash = android.graphics.DashPathEffect(floatArrayOf(10f, 8f), 0f)
    private var hiddenDash = android.graphics.DashPathEffect(floatArrayOf(3f, 5f), 0f)
    private var dashFor = 1f
    private val ribbon = Path()
    private val ribbonFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private var dpL = 1f // logical units per dp for the corridor being drawn

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val matrix = Matrix()
    private val m9 = FloatArray(9)
    private val arc = RectF()
    private var t: ViewTransform = ViewTransform(1f, 0, 0f, 0f)

    private val rock = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        shader = RadialGradient(-0.4f, -0.45f, 1.5f, intArrayOf(Color.rgb(196, 190, 200), Color.rgb(110, 104, 122), Color.rgb(40, 36, 52)), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
    }
    private val rockEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.argb(230, 255, 96, 96); strokeJoin = Paint.Join.ROUND }
    private val rockPaths = Array(ROCKS) { lumpy(it) }
    private val wellCore = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        shader = RadialGradient(0f, 0f, 1f, intArrayOf(Color.argb(235, 4, 2, 20), Color.argb(150, 40, 20, 110), Color.argb(0, 80, 50, 200)), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
    }

    private val shipPath = Path().apply {
        moveTo(0f, -1f); lineTo(0.5f, -0.2f); lineTo(1.1f, 0.5f); lineTo(0.5f, 0.3f); lineTo(0.22f, 0.85f)
        lineTo(-0.22f, 0.85f); lineTo(-0.5f, 0.3f); lineTo(-1.1f, 0.5f); lineTo(-0.5f, -0.2f); close()
    }
    private val hull = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        shader = RadialGradient(-0.3f, -0.4f, 1.6f, intArrayOf(Color.rgb(120, 110, 140), Color.rgb(52, 46, 68), Color.rgb(18, 14, 28)), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
    }
    private val hullEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.argb(240, 255, 70, 110); strokeJoin = Paint.Join.ROUND }

    // trail of the orb, per corridor (at most two), sampled by wall clock so it looks the same at 60 and 120 Hz
    private val ribX = Array(2) { FloatArray(TRAIL) }   // ring buffers: the newest sample is at ribHead
    private val ribY = Array(2) { FloatArray(TRAIL) }
    private val ribHead = IntArray(2)
    private val ribN = IntArray(2)
    private val trailAt = LongArray(2)
    private val lineX = FloatArray(TRAIL)                // newest-first copies, only filled for the loadout trails ([CosmeticFx])
    private val lineY = FloatArray(TRAIL)
    private fun rx(ci: Int, k: Int): Float = ribX[ci][(ribHead[ci] - k + TRAIL) % TRAIL]
    private fun ry(ci: Int, k: Int): Float = ribY[ci][(ribHead[ci] - k + TRAIL) % TRAIL]
    // visual spin of the orb, per corridor: angle in radians, advanced by wall clock from the sim's spin (heading turn rate)
    private val orbAng = FloatArray(2)
    // level banner: the tier last seen, when it went up, per corridor
    private val lastTier = intArrayOf(-1, -1)
    private val bannerAt = LongArray(2)
    private val bannerLv = IntArray(2)
    private val bannerStr = arrayOf("SECTOR 01", "SECTOR 01")
    private val orbAngAt = LongArray(2)

    // per-corridor memory used only to notice a lock or a crash
    private val lastHost = IntArray(2) { -1 }
    private val lastState = IntArray(2) { -1 }
    private val lastTick = IntArray(2)
    private val lastOrbX = FloatArray(2)
    private val lastOrbY = FloatArray(2)
    private val rippleAt = LongArray(2)
    private val rippleX = FloatArray(2)
    private val rippleY = FloatArray(2)
    private val rippleR = FloatArray(2)

    // ---- camera -------------------------------------------------------------------------------------------------------------
    // The sim re-bases every y so the host planet sits at one fixed height. Drawn raw that is a one-frame jump of the whole
    // world, so on each lock the picture is shifted back by the same amount and a critically damped spring pulls it to rest.
    private val camY = FloatArray(2)
    private val camV = FloatArray(2)
    private val camX = FloatArray(2)      // the spring is two-dimensional: it also eases sideways towards the new host
    private val camVX = FloatArray(2)
    private val camTX = FloatArray(2)
    // the capture blend: where the orb was when it was caught, and when
    private val capAt = LongArray(2)
    private val capX = FloatArray(2)
    private val capY = FloatArray(2)
    private val travelSum = FloatArray(2)
    private var curCi = 0

    private class Memo {
        var pn = 0
        val pIdx = IntArray(Sim.PCAP)
        val pX = FloatArray(Sim.PCAP)
        val pY = FloatArray(Sim.PCAP)
        val pCore = FloatArray(Sim.PCAP)
        val pRing = FloatArray(Sim.PCAP)
        val pRev = IntArray(Sim.PCAP)
        val pHost = BooleanArray(Sim.PCAP)
        var hn = 0
        val hKind = IntArray(Sim.HCAP)
        val hX = FloatArray(Sim.HCAP)
        val hY = FloatArray(Sim.HCAP)
        val hR = FloatArray(Sim.HCAP)
    }
    private val memo = Array(2) { Memo() }

    // planets and hazards that were retired by the last lock(s), kept on screen while they slide away and fade
    private val gKind = Array(2) { IntArray(GHOSTS) } // 0 planet, 1 host planet, 2 hazard
    private val gX = Array(2) { FloatArray(GHOSTS) }
    private val gY = Array(2) { FloatArray(GHOSTS) }
    private val gR = Array(2) { FloatArray(GHOSTS) }
    private val gRing = Array(2) { FloatArray(GHOSTS) }
    private val gPal = Array(2) { IntArray(GHOSTS) }
    private val gDir = Array(2) { FloatArray(GHOSTS) }
    private val gAt = Array(2) { LongArray(GHOSTS) }
    private val gN = IntArray(2)

    /** The camera's current offset for corridor [ci], in logical units: what the world is translated by after the view transform. Overlays that follow world objects add it. */
    fun camOffsetX(ci: Int = 0): Float = camX[ci]
    fun camOffsetY(ci: Int = 0): Float = camY[ci]

    /** How far the world has scrolled, in logical units, for the parallax background. Continuous across locks. */
    fun scroll(ci: Int = 0): Float = travelSum[ci] + camY[ci]

    // particles (logical units)
    private val px = FloatArray(PARTS)
    private val py = FloatArray(PARTS)
    private val vx = FloatArray(PARTS)
    private val vy = FloatArray(PARTS)
    private val life = FloatArray(PARTS)
    private val kindOf = IntArray(PARTS)
    private val partCi = IntArray(PARTS)
    private var partNext = 0
    private var seed = 0x1F3D5B79
    private var lastNs = 0L
    private var dt = 0.016f
    private var nowS = 0f

    /** Draw [s] into [corridor] number [ci] (0 or 1). [a] is the runner's interpolation fraction; [nowNs] is any monotonic clock. */
    fun draw(c: Canvas, corridor: Corridor, ci: Int, s: SimSnapshot, a: Float, nowNs: Long) {
        t = corridor.transform
        dpL = density / t.scale
        if (dpL != dashFor) {
            dashFor = dpL
            bestDash = android.graphics.DashPathEffect(floatArrayOf(Theme.BEST_DASH_ON_DP * dpL, Theme.BEST_DASH_OFF_DP * dpL), 0f)
            hiddenDash = android.graphics.DashPathEffect(floatArrayOf(3f * dpL, 5f * dpL), 0f)
        }
        nowS = (nowNs / 1_000_000L) * 0.001f
        if (ci == 0) {
            dt = if (lastNs == 0L) 0.016f else ((nowNs - lastNs) / 1e9f).coerceIn(0.001f, 0.05f)
            lastNs = nowNs
        }
        val p = corridor.pane
        val w = corridor.window
        c.save()
        c.clipRect(p.left.toFloat(), p.top.toFloat(), p.right.toFloat(), p.bottom.toFloat())
        t.values(m9)
        matrix.setValues(m9)
        c.concat(matrix)
        curCi = ci
        watch(ci, s, a, nowNs)
        stepCamera(ci)
        c.translate(camX[ci], camY[ci])
        drawWells(c, s, a)
        drawHoles(c, s, a)
        drawGhosts(c, ci, nowNs)
        drawPlanets(c, s, a)
        drawHazards(c, s, a)
        drawOrb(c, ci, s, a, nowNs)
        drawEffects(c, ci, nowNs)
        drawLevelBanner(c, ci, nowNs)
        remember(ci, s, a)
        c.restore()
    }

    /** "SECTOR nn" for about two seconds after the run climbs to a new tier: a small spaced label between two hairlines, in screen-fixed logical space. */
    private fun drawLevelBanner(c: Canvas, ci: Int, nowNs: Long) {
        val age = (nowNs - bannerAt[ci]) * 1e-9f
        if (bannerAt[ci] == 0L || age < 0f || age > 2.2f) return
        val fadeIn = (age / 0.25f).coerceIn(0f, 1f)
        val fadeOut = ((2.2f - age) / 0.6f).coerceIn(0f, 1f)
        val k = minOf(fadeIn, fadeOut)
        c.save()
        c.translate(-camX[ci], -camY[ci])
        val rise = (1f - fadeIn) * 8f * dpL
        val cx = Logical.W / 2f
        val cy = Logical.H * 0.30f + rise
        labelText.textSize = 13f * dpL
        labelText.color = Theme.withAlpha(Theme.INK, 0.92f * k)
        val label = bannerStr[ci]
        val half = labelText.measureText(label) / 2f + 14f * dpL
        c.drawText(label, cx, cy + labelText.textSize * 0.34f, labelText)
        stroke.pathEffect = null
        stroke.strokeWidth = Theme.HAIR_DP * dpL
        stroke.color = Theme.withAlpha(Theme.GOLD, 0.55f * k)
        c.drawLine(cx - half - 44f * dpL, cy, cx - half, cy, stroke)
        c.drawLine(cx + half, cy, cx + half + 44f * dpL, cy, stroke)
        c.restore()
    }

    /** Window fade for a point in world (pre-camera) logical coordinates: what matters is where it lands on screen. */
    private fun fd(x: Float, y: Float): Float = t.fade(x + camX[curCi], y + camY[curCi])

    private fun lx(fx: Int): Float = fx * INV
    private fun ly(fy: Int): Float = HOST_Y - fy * INV
    private fun lerp(a: Int, b: Int, f: Float): Int = a + ((b - a) * f).toInt()
    private fun r(fx: Int): Float = fx * INV

    private fun faded(argb: Int, f: Float): Int {
        val a = ((argb ushr 24) * f).toInt()
        return (a shl 24) or (argb and 0x00FFFFFF)
    }

    private fun rnd(): Float {
        seed = seed * 1664525 + 1013904223
        return ((seed ushr 8) and 0xFFFF) / 65536f
    }

    // ---- wells ---------------------------------------------------------------------------------------------------------------

    private fun drawWells(c: Canvas, s: SimSnapshot, a: Float) {
        for (i in 0 until s.hazardCount) {
            if (s.hKind[i] != Sim.H_WELL) continue
            val x = lx(lerp(s.hPrevX[i], s.hX[i], a))
            val y = ly(lerp(s.hPrevY[i], s.hY[i], a))
            val f = fd(x, y)
            if (f <= 0f) continue
            val rad = r(s.hR[i])
            c.save()
            c.translate(x, y)
            c.scale(rad * 0.5f, rad * 0.5f)
            wellCore.alpha = (255 * f).toInt()
            c.drawCircle(0f, 0f, 1f, wellCore)
            c.restore()
            sprites.glow(c, Sprites.VIOLET, x, y, rad * 0.9f, 0.22f * f)
            // three arms swirling inwards
            stroke.strokeWidth = 3f
            for (k in 0 until 3) {
                val rr = rad * (0.34f + 0.26f * k)
                arc.set(x - rr, y - rr, x + rr, y + rr)
                stroke.color = faded(Color.argb(150 - k * 30, 150, 120, 255), f)
                c.drawArc(arc, nowS * (70f - k * 18f) + k * 120f, 80f, false, stroke)
                c.drawArc(arc, nowS * (70f - k * 18f) + k * 120f + 180f, 50f, false, stroke)
            }
        }
    }

    /** Black holes: a lensing glow, accretion arcs in orange and white spiralling in, a black disc with a bright rim. The faint circle is where the pull starts. */
    private fun drawHoles(c: Canvas, s: SimSnapshot, a: Float) {
        for (i in 0 until s.hazardCount) {
            if (s.hKind[i] != Sim.H_HOLE) continue
            val x = lx(lerp(s.hPrevX[i], s.hX[i], a))
            val y = ly(lerp(s.hPrevY[i], s.hY[i], a))
            val f = fd(x, y)
            if (f <= 0f) continue
            val rad = r(s.hR[i])
            val core = r(s.hAux[i])
            sprites.glow(c, Sprites.VIOLET, x, y, rad * 0.8f, 0.2f * f)
            stroke.strokeWidth = 2f
            stroke.color = faded(Color.argb(60, 190, 160, 255), f)
            stroke.pathEffect = ghostDash
            c.drawCircle(x, y, rad, stroke)
            stroke.pathEffect = null
            for (k in 0 until 4) {
                val rr = core * (1.5f + 0.75f * k)
                arc.set(x - rr, y - rr, x + rr, y + rr)
                stroke.strokeWidth = 5f - k
                stroke.color = faded(if (k % 2 == 0) Color.argb(200 - k * 30, 255, 170, 70) else Color.argb(170 - k * 30, 255, 245, 230), f)
                val sp = nowS * (140f - k * 22f) + k * 90f
                c.drawArc(arc, sp, 110f, false, stroke)
                c.drawArc(arc, sp + 180f, 70f, false, stroke)
            }
            sprites.glow(c, Sprites.ORANGE, x, y, core * 2.6f, 0.45f * f)
            fill.color = faded(Color.argb(255, 0, 0, 4), f)
            c.drawCircle(x, y, core * 1.1f, fill)
            stroke.strokeWidth = 3f
            stroke.color = faded(Color.argb(255, 255, 220, 160), f)
            c.drawCircle(x, y, core * 1.12f, stroke)
        }
    }

    // ---- planets ------------------------------------------------------------------------------------------------------------

    private fun drawPlanets(c: Canvas, s: SimSnapshot, a: Float) {
        for (i in 0 until s.planetCount) {
            val idx = s.pIdx[i]
            if (idx < s.hostIdx) continue
            val x = lx(lerp(s.pPrevX[i], s.pX[i], a))
            val y = ly(lerp(s.pPrevY[i], s.pY[i], a))
            var f = fd(x, y)
            if (f <= 0f) continue
            val isHost = idx == s.hostIdx
            val hide = s.pHide[i]
            if (hide == 2) { drawHiddenPlanet(c, x, y, r(s.pRg[i]), f); continue }
            if (hide == 1) f *= (0.45f + 0.4f * Math.sin((nowS * 28f).toDouble()).toFloat()).coerceIn(0.1f, 1f)
            val core = r(s.pCore[i])
            val ringR = if (isHost) r(s.ringR) else r(s.pRg[i])
            val dir = if (s.pRev[i] > 0) -1f else 1f

            // the body: a dark slate sphere lit from the top left, with a 1.5dp rim; no atmosphere, no glow
            rim.draw(c, x, y, core, Theme.RIM_DP * dpL, f * (if (isHost) 1f else 0.8f))

            if (isHost) {
                drawHostRing(c, x, y, ringR, s, f)
                if (s.sweetOn && s.state == Sim.ORBITING) drawSweetArc(c, x, y, ringR, s, f)
            } else {
                // a hairline orbit ring (1dp, 20 % accent; 30 % gold in Fever) with a few small ticks travelling round it in the planet's direction
                stroke.pathEffect = null
                stroke.strokeWidth = Theme.ORBIT_RING_DP * dpL
                stroke.color = Theme.withAlpha(if (s.fever) Theme.GOLD else Theme.ACCENT, (if (s.fever) Theme.ORBIT_RING_FEVER_ALPHA else Theme.ORBIT_RING_ALPHA) * f)
                c.drawCircle(x, y, ringR, stroke)
                fill.color = Theme.withAlpha(Theme.SECONDARY, 0.6f * f)
                for (k in 0 until PIPS) {
                    val ang = (k.toFloat() / PIPS) * TWO_PI + dir * nowS * 0.55f
                    c.drawCircle(x + Math.cos(ang.toDouble()).toFloat() * ringR, y + Math.sin(ang.toDouble()).toFloat() * ringR, 1.1f * dpL, fill)
                }
                if (idx == ghostIdx && idx > 0) drawBestMarker(c, x, y, core, f)
            }
        }
    }

    /** A hide-and-seek planet while it is gone: only a dim dashed ring and a question mark are left, so the player can see where it will come back. */
    private fun drawHiddenPlanet(c: Canvas, x: Float, y: Float, ringR: Float, f: Float) {
        val pulse = 0.55f + 0.45f * Math.sin((nowS * 4f).toDouble()).toFloat()
        stroke.pathEffect = hiddenDash
        stroke.strokeWidth = Theme.HAIR_DP * dpL
        stroke.color = Theme.withAlpha(Theme.SECONDARY, (0.2f + 0.3f * pulse) * f)
        c.drawCircle(x, y, ringR, stroke)
        stroke.pathEffect = null
        labelText.textSize = 14f * dpL
        labelText.color = Theme.withAlpha(Theme.SECONDARY, (0.3f + 0.4f * pulse) * f)
        c.drawText("?", x, y + labelText.textSize * 0.34f, labelText)
    }

    /**
     * Your best run ended on this planet: a dashed gold ring 10dp outside its edge (dashes 10dp on, 8dp off) and a small BEST pill above it.
     * It disappears once you have passed it (the planet is no longer ahead).
     */
    private fun drawBestMarker(c: Canvas, x: Float, y: Float, core: Float, f: Float) {
        val rr = core + Theme.BEST_GAP_DP * dpL
        stroke.pathEffect = bestDash
        stroke.strokeWidth = Theme.HAIR_DP * 1.2f * dpL
        stroke.color = Theme.withAlpha(Theme.GOLD, 0.85f * f)
        c.drawCircle(x, y, rr, stroke)
        stroke.pathEffect = null
        // the pill: slate fill, gold hairline, spaced gold letters
        labelText.textSize = 8.5f * dpL
        val w = labelText.measureText("BEST") + 12f * dpL
        val h = 15f * dpL
        val top = y - rr - 7f * dpL - h
        pill.color = Theme.withAlpha(Theme.SLATE, 0.86f * f)
        c.drawRoundRect(x - w / 2f, top, x + w / 2f, top + h, h / 2f, h / 2f, pill)
        stroke.strokeWidth = Theme.HAIR_DP * dpL
        stroke.color = Theme.withAlpha(Theme.GOLD, 0.65f * f)
        c.drawRoundRect(x - w / 2f, top, x + w / 2f, top + h, h / 2f, h / 2f, stroke)
        labelText.color = Theme.withAlpha(Theme.GOLD, f)
        c.drawText("BEST", x, top + h / 2f + labelText.textSize * 0.34f, labelText)
    }

    /** The ring you are riding. Accent blue (gold in Fever) while it is wide, then amber, then a pulsing red as it closes on the core. */
    private fun drawHostRing(c: Canvas, x: Float, y: Float, ringR: Float, s: SimSnapshot, f: Float) {
        val core = r(s.ringCore)
        val span = (r(s.ringR0) - core).coerceAtLeast(1f)
        val left = ((ringR - core) / span).coerceIn(0f, 1f) // 1 fresh, 0 about to hit the core
        val red = (1f - left * 1.6f).coerceIn(0f, 1f)
        val amber = (1f - left * 0.9f).coerceIn(0f, 1f)
        val base = if (s.fever) Theme.GOLD else Theme.ACCENT
        val col = Theme.mix(Theme.mix(base, Theme.HAZARD_AMBER, amber), Theme.HAZARD_RED, red)
        val pulse = if (left < 0.3f) 0.65f + 0.35f * Math.sin((nowS * 14f).toDouble()).toFloat() else 1f
        stroke.pathEffect = null
        // a soft underlay, then the 1.5dp ring itself
        stroke.strokeWidth = 5f * dpL
        stroke.color = Theme.withAlpha(col, 0.10f * pulse * f)
        c.drawCircle(x, y, ringR, stroke)
        stroke.strokeWidth = Theme.RIM_DP * dpL
        stroke.color = Theme.withAlpha(col, 0.95f * pulse * f)
        c.drawCircle(x, y, ringR, stroke)
        // the core limit: touch it and the run is over
        stroke.strokeWidth = Theme.HAIR_DP * dpL
        stroke.color = Theme.withAlpha(Theme.INK, 0.28f * f)
        c.drawCircle(x, y, core, stroke)
    }

    /** The 20 degree Sweet Spot arc. Sim angles run counter-clockwise from 2^32 = one turn; logical space is y-down, so clockwise. */
    private fun drawSweetArc(c: Canvas, x: Float, y: Float, ringR: Float, s: SimSnapshot, f: Float) {
        val centreDeg = s.sweetCentre.toLong() * 360.0f / 4294967296.0f
        val rad = ringR + 6f * dpL
        arc.set(x - rad, y - rad, x + rad, y + rad)
        stroke.pathEffect = null
        stroke.strokeWidth = 9f * dpL
        stroke.color = Theme.withAlpha(Theme.GOLD, 0.16f * f)
        c.drawArc(arc, -centreDeg - 10f, 20f, false, stroke)
        stroke.strokeWidth = 3f * dpL
        stroke.color = Theme.withAlpha(Theme.GOLD, f)
        c.drawArc(arc, -centreDeg - 10f, 20f, false, stroke)
    }

    // ---- hazards ---------------------------------------------------------------------------------------------------------------

    private fun drawHazards(c: Canvas, s: SimSnapshot, a: Float) {
        for (i in 0 until s.hazardCount) {
            val k = s.hKind[i]
            if (k == Sim.H_WELL || k == Sim.H_HOLE) continue
            val px0 = lerp(s.hPrevX[i], s.hX[i], a)
            val py0 = lerp(s.hPrevY[i], s.hY[i], a)
            val x = lx(px0)
            val y = ly(py0)
            val f = fd(x, y)
            if (f <= 0f) continue
            val rad = r(s.hR[i])
            if (k == Sim.H_COMET) {
                drawComet(c, s, i, x, y, rad, f)
            } else if (k == Sim.H_PIRATE) {
                drawPirate(c, s, i, x, y, rad, f)
            } else if (k == Sim.H_SHOT) {
                drawShot(c, s, i, x, y, rad, f)
            } else {
                // an asteroid: red halo, lumpy rock turning slowly, red rim
                sprites.glow(c, Sprites.RED, x, y, rad * 2.4f, 0.30f * f)
                c.save()
                c.translate(x, y)
                c.rotate(nowS * (16f + (i % 5) * 7f) * (if (i % 2 == 0) 1f else -1f) + i * 37f)
                c.scale(rad, rad)
                rock.alpha = (255 * f).toInt()
                c.drawPath(rockPaths[i % ROCKS], rock)
                rockEdge.strokeWidth = 2.6f / rad
                rockEdge.alpha = (230 * f).toInt()
                c.drawPath(rockPaths[i % ROCKS], rockEdge)
                c.restore()
            }
        }
    }

    /** A pirate ship: a dark winged hull with a red rim; a ring closes round it as the cannon charges, and the eye glows when it is about to fire. */
    private fun drawPirate(c: Canvas, s: SimSnapshot, i: Int, x: Float, y: Float, rad: Float, f: Float) {
        val charge = s.hAux[i] / 100f
        val hot = if (charge > 0.8f) 0.55f + 0.45f * Math.sin((nowS * 26f).toDouble()).toFloat() else 0f
        sprites.glow(c, Sprites.RED, x, y, rad * (2.4f + charge), (0.22f + 0.3f * charge) * f)
        c.save()
        c.translate(x, y)
        c.scale(rad, rad)
        hull.alpha = (255 * f).toInt()
        c.drawPath(shipPath, hull)
        hullEdge.strokeWidth = 2.6f / rad
        hullEdge.alpha = (240 * f).toInt()
        c.drawPath(shipPath, hullEdge)
        c.restore()
        // the eye
        fill.color = faded(Color.argb(255, 255, (80 + 120 * hot).toInt().coerceIn(0, 255), (60 + 60 * hot).toInt().coerceIn(0, 255)), f)
        c.drawCircle(x, y - rad * 0.12f, rad * (0.16f + 0.08f * hot), fill)
        // charge ring
        if (charge > 0.05f) {
            arc.set(x - rad * 1.45f, y - rad * 1.45f, x + rad * 1.45f, y + rad * 1.45f)
            stroke.strokeWidth = 4f
            stroke.color = faded(Color.argb(210, 255, (200 - 150 * charge).toInt(), 70), f)
            c.drawArc(arc, -90f, 360f * charge, false, stroke)
        }
    }

    /** A cannonball: a hot core with a short tail opposite to its heading. */
    private fun drawShot(c: Canvas, s: SimSnapshot, i: Int, x: Float, y: Float, rad: Float, f: Float) {
        var dx = lx(s.hPrevX[i]) - lx(s.hX[i])
        var dy = ly(s.hPrevY[i]) - ly(s.hY[i])
        val len = Math.sqrt((dx * dx + dy * dy).toDouble()).toFloat()
        if (len < 0.01f) { dx = 0f; dy = -1f } else { dx /= len; dy /= len }
        for (k in 1..4) sprites.glow(c, Sprites.ORANGE, x + dx * k * rad * 1.3f, y + dy * k * rad * 1.3f, rad * (2.2f - 0.4f * k), 0.5f * (1f - k / 5f) * f)
        sprites.glow(c, Sprites.RED, x, y, rad * 3.2f, 0.7f * f)
        fill.color = faded(Color.argb(255, 255, 240, 200), f)
        c.drawCircle(x, y, rad * 0.9f, fill)
    }

    private fun drawComet(c: Canvas, s: SimSnapshot, i: Int, x: Float, y: Float, rad: Float, f: Float) {
        val used = s.hUsed[i] != 0
        val dim = if (used) 0.3f else 1f
        var dx = lx(s.hPrevX[i]) - lx(s.hX[i])
        var dy = ly(s.hPrevY[i]) - ly(s.hY[i])
        val len = Math.sqrt((dx * dx + dy * dy).toDouble()).toFloat()
        if (len < 0.01f) { dx = 0f; dy = 1f } else { dx /= len; dy /= len }
        for (k in 1..TAIL) {
            val q = k.toFloat() / TAIL
            val rr = rad * (1f - 0.75f * q)
            sprites.glow(c, Sprites.GOLD, x + dx * k * rad * 1.1f, y + dy * k * rad * 1.1f, rr * 1.8f, 0.5f * (1f - q) * f * dim)
        }
        sprites.glow(c, Sprites.GOLD, x, y, rad * 3.2f, 0.55f * f * dim)
        fill.color = faded(Color.argb((255 * dim).toInt(), 255, 248, 220), f)
        c.drawCircle(x, y, rad * 0.62f, fill)
    }

    // ---- the orb ------------------------------------------------------------------------------------------------------------------

    private val orbHeading = FloatArray(2)

    private fun drawOrb(c: Canvas, ci: Int, s: SimSnapshot, a: Float, nowNs: Long) {
        if (s.state == Sim.DEAD) {
            ribN[ci] = 0
            capAt[ci] = 0L
            return
        }
        var x = lx(lerp(s.prevOrbX, s.orbX, a))
        var y = ly(lerp(s.prevOrbY, s.orbY, a))
        // the capture blend: for 160 ms after a lock the orb eases from where it was caught onto its orbit, round the host and in the
        // direction it arrived, so it never cuts through the planet. Angle and radius are blended separately; the ease is a cubic ease-out.
        if (capAt[ci] != 0L) {
            val age = (nowNs - capAt[ci]) / 1e6f
            if (age >= Theme.CAPTURE_BLEND_MS || s.state != Sim.ORBITING) {
                capAt[ci] = 0L
            } else {
                for (i in 0 until s.planetCount) {
                    if (s.pIdx[i] != s.hostIdx) continue
                    val hx = lx(lerp(s.pPrevX[i], s.pX[i], a))
                    val hy = ly(lerp(s.pPrevY[i], s.pY[i], a))
                    val u = 1f - age / Theme.CAPTURE_BLEND_MS
                    val e = 1f - u * u * u
                    val a0 = Math.atan2((capY[ci] - hy).toDouble(), (capX[ci] - hx).toDouble()).toFloat()
                    val a1 = Math.atan2((y - hy).toDouble(), (x - hx).toDouble()).toFloat()
                    var da = a1 - a0
                    if (da > Math.PI.toFloat()) da -= TWO_PI else if (da < -Math.PI.toFloat()) da += TWO_PI
                    val r0 = Math.hypot((capX[ci] - hx).toDouble(), (capY[ci] - hy).toDouble()).toFloat()
                    val r1 = Math.hypot((x - hx).toDouble(), (y - hy).toDouble()).toFloat()
                    val ang = a0 + da * e
                    val rad = r0 + (r1 - r0) * e
                    x = hx + Math.cos(ang.toDouble()).toFloat() * rad
                    y = hy + Math.sin(ang.toDouble()).toFloat() * rad
                }
            }
        }
        lastOrbX[ci] = x
        lastOrbY[ci] = y
        val f = fd(x, y)
        if (f <= 0f) return
        val rad = ORB_DRAW_R
        val fever = s.fever

        // sample the trail by wall clock into the ring buffer, so it looks the same at 60 and 120 Hz
        if (nowNs - trailAt[ci] > TRAIL_EVERY_NS || ribN[ci] == 0) {
            trailAt[ci] = nowNs
            ribHead[ci] = (ribHead[ci] + 1) % TRAIL
            ribN[ci] = minOf(ribN[ci] + 1, TRAIL)
        }
        ribX[ci][ribHead[ci]] = x
        ribY[ci][ribHead[ci]] = y
        val n = ribN[ci]
        val trailStyle = sprites.trailStyle
        if (trailStyle != 0) {
            for (k in 0 until n) { lineX[k] = rx(ci, k); lineY[k] = ry(ci, k) }
            CosmeticFx.trail(c, sprites, trailStyle, lineX, lineY, n, rad, f, fever, nowS)
        } else {
            drawRibbon(c, ci, f, if (fever) Theme.GOLD else sprites.trailColor)
        }

        val glowStyle = sprites.glowStyle
        if (glowStyle != 0) {
            val gx = x - (if (ribN[ci] > 1) rx(ci, 1) else x)
            val gy = y - (if (ribN[ci] > 1) ry(ci, 1) else y)
            if (gx * gx + gy * gy > 0.25f) orbHeading[ci] = Math.atan2(gy.toDouble(), gx.toDouble()).toFloat()
            CosmeticFx.glow(c, sprites, glowStyle, x, y, rad, f, fever, s.state == Sim.FLYING, orbHeading[ci], nowS)
        } else {
            sprites.glow(c, if (fever) Sprites.ORANGE else Sprites.ORB_GLOW, x, y, rad * (if (fever) 6.5f else 4.4f), (if (fever) 0.85f else 0.6f) * f)
        }
        val style = sprites.orbStyle
        if (style != OrbStyles.PLAIN) {
            // a premium design: heading comes from the last trail sample, so the ship and the flames point the way it flies
            val hx = x - (if (ribN[ci] > 1) rx(ci, 1) else x)
            val hy = y - (if (ribN[ci] > 1) ry(ci, 1) else y)
            if (hx * hx + hy * hy > 0.25f) orbHeading[ci] = Math.atan2(hy.toDouble(), hx.toDouble()).toFloat()
            OrbStyles.draw(c, style, x, y, rad, sprites.orbTint, orbHeading[ci], nowS, f)
            if (s.shield > 0) {
                val pulse = 0.75f + 0.25f * Math.sin((nowS * 8f).toDouble()).toFloat()
                stroke.strokeWidth = 3.4f
                stroke.color = faded(Color.argb((230 * pulse).toInt(), 100, 255, 255), f)
                c.drawCircle(x, y, rad * 1.9f, stroke)
            }
            return
        }
        sprites.sphere(c, Sprites.BODY_ORB, x, y, rad, f)
        stroke.strokeWidth = 2f
        stroke.color = faded(Color.argb(200, 150, 235, 255), f)
        c.drawCircle(x, y, rad, stroke)
        // surface marks that turn with the orb's spin (spin is the heading turn rate per tick; shown about 10x faster so it reads)
        val dt = if (orbAngAt[ci] == 0L) 0f else minOf((nowNs - orbAngAt[ci]) * 1e-9f, 0.05f)
        orbAngAt[ci] = nowNs
        val spinRadS = s.spin / 65536f * HZ_F * SPIN_VIS
        orbAng[ci] += spinRadS * dt
        for (k in 0 until 3) {
            val ang = orbAng[ci] + k * (TWO_PI / 3f)
            val depth = Math.cos(ang.toDouble()).toFloat() // marks on the far side fade out, as if they were wrapped round a ball
            if (depth < -0.1f) continue
            fill.color = faded(Color.argb((150 * (0.35f + 0.65f * depth.coerceIn(0f, 1f))).toInt(), 170, 215, 255), f)
            c.drawCircle(x + rad * 0.62f * Math.sin(ang.toDouble()).toFloat(), y + rad * 0.3f * Math.cos(ang.toDouble()).toFloat(), rad * 0.13f * (0.6f + 0.4f * depth.coerceIn(0f, 1f)), fill)
        }
        // small specular dot
        fill.color = faded(Color.argb(230, 255, 255, 255), f)
        c.drawCircle(x - rad * 0.35f, y - rad * 0.4f, rad * 0.2f, fill)
        if (s.shield > 0) {
            val pulse = 0.75f + 0.25f * Math.sin((nowS * 8f).toDouble()).toFloat()
            stroke.strokeWidth = 3.4f
            stroke.color = faded(Color.argb((230 * pulse).toInt(), 100, 255, 255), f)
            c.drawCircle(x, y, rad * 1.9f, stroke)
            sprites.glow(c, Sprites.CYAN, x, y, rad * 3.1f, 0.25f * f)
        }
    }

    /**
     * The orb's trail as a tapered ribbon: 80 samples from the ring buffer, width falling with the square of the distance from the head
     * (5.5dp to 0.5dp) and opacity falling in a line (0.75 to 0). Each section is a flat quad sharing its edge points with its neighbours,
     * so there are no gaps and no overlapping round caps to show as beads. Reuses one Path; nothing is allocated.
     */
    private fun drawRibbon(c: Canvas, ci: Int, f: Float, tint: Int) {
        val n = ribN[ci]
        if (n < 2) return
        val wHead = Theme.RIBBON_WIDTH_HEAD_DP * dpL
        val wTail = Theme.RIBBON_WIDTH_TAIL_DP * dpL
        var pLx = 0f; var pLy = 0f; var pRx = 0f; var pRy = 0f
        for (k in 0 until n) {
            val x = rx(ci, k)
            val y = ry(ci, k)
            val xa = rx(ci, if (k > 0) k - 1 else 0)
            val ya = ry(ci, if (k > 0) k - 1 else 0)
            val xb = rx(ci, if (k < n - 1) k + 1 else n - 1)
            val yb = ry(ci, if (k < n - 1) k + 1 else n - 1)
            var dx = xa - xb
            var dy = ya - yb
            val len = Math.sqrt((dx * dx + dy * dy).toDouble()).toFloat()
            if (len < 1e-3f) { dx = 1f; dy = 0f } else { dx /= len; dy /= len }
            val q = k.toFloat() / (TRAIL - 1)
            val half = (wTail + (wHead - wTail) * (1f - q) * (1f - q)) * 0.5f
            val lxp = x - dy * half
            val lyp = y + dx * half
            val rxp = x + dy * half
            val ryp = y - dx * half
            if (k > 0) {
                val al = Theme.RIBBON_ALPHA_HEAD * (1f - (k - 0.5f) / (TRAIL - 1)) * f
                if (al > 0.01f) {
                    ribbon.reset()
                    ribbon.moveTo(pLx, pLy)
                    ribbon.lineTo(pRx, pRy)
                    ribbon.lineTo(rxp, ryp)
                    ribbon.lineTo(lxp, lyp)
                    ribbon.close()
                    ribbonFill.color = Theme.withAlpha(tint, al)
                    c.drawPath(ribbon, ribbonFill)
                }
            }
            pLx = lxp; pLy = lyp; pRx = rxp; pRy = ryp
        }
    }

    // ---- effects: lock ripple, crash burst -------------------------------------------------------------------------------------

    /** Notice a new lock or a crash from the snapshot, and start the matching effect. */
    private var lastScore = -1

    private fun watch(ci: Int, s: SimSnapshot, a: Float, nowNs: Long) {
        if (s.tick < lastTick[ci] || (s.tick <= 1 && lastState[ci] == Sim.DEAD)) {
            // a new run: forget the old trail and effects
            ribN[ci] = 0
            lastTier[ci] = -1
            bannerAt[ci] = 0L
            lastHost[ci] = -1
            lastState[ci] = -1
            camY[ci] = 0f
            camV[ci] = 0f
            camX[ci] = 0f
            camVX[ci] = 0f
            camTX[ci] = 0f
            capAt[ci] = 0L
            travelSum[ci] = 0f
            gN[ci] = 0
            memo[ci].pn = 0
            memo[ci].hn = 0
            if (ci == 0) cues?.runStarted()
        }
        lastTick[ci] = s.tick
        if (lastTier[ci] >= 0 && s.tier > lastTier[ci]) { bannerAt[ci] = nowNs; bannerLv[ci] = s.tier + 1; bannerStr[ci] = "SECTOR " + String.format("%02d", s.tier + 1) }
        lastTier[ci] = s.tier
        if (ci == 0 && s.score != lastScore) { lastScore = s.score; cues?.score(s.score) }
        if (ci == 0 && lastState[ci] == Sim.ORBITING && s.state == Sim.FLYING) cues?.launched()
        if (lastHost[ci] != -1 && s.hostIdx > lastHost[ci]) {
            if (ci == 0) cues?.locked(s.hostIdx - lastHost[ci] > 1, s.fever)
            panTo(ci, s, a, nowNs)
            for (i in 0 until s.planetCount) {
                if (s.pIdx[i] == s.hostIdx) {
                    rippleX[ci] = lx(s.pX[i])
                    rippleY[ci] = ly(s.pY[i])
                    rippleR[ci] = r(s.ringR)
                    rippleAt[ci] = nowNs
                    burst(ci, rippleX[ci], rippleY[ci], 6, 150f, if (s.fever) Theme.GOLD else Theme.ACCENT)
                    camTX[ci] = (Logical.W / 2f - rippleX[ci]) * FOLLOW_X // the camera eases a little towards the new host
                    capAt[ci] = nowNs
                    capX[ci] = lastOrbX[ci]
                    capY[ci] = lastOrbY[ci]
                }
            }
        }
        lastHost[ci] = s.hostIdx
        if (s.state == Sim.DEAD && lastState[ci] != Sim.DEAD && lastState[ci] != -1) {
            if (ci == 0) cues?.died()
            burst(ci, lastOrbX[ci], lastOrbY[ci], Theme.SPARKS, 300f, Theme.INK)
        }
        lastState[ci] = s.state
    }

    /**
     * The sim has just re-based its y axis onto a new host. Find how far the host moved on screen, shift everything that
     * lives in world coordinates by that much, and offset the camera by the opposite amount so nothing visibly moves yet.
     */
    private fun panTo(ci: Int, s: SimSnapshot, a: Float, nowNs: Long) {
        val m = memo[ci]
        var oldY = Float.NaN
        for (k in 0 until m.pn) if (m.pIdx[k] == s.hostIdx) oldY = m.pY[k]
        if (oldY.isNaN()) return
        val shift = HOST_Y - oldY
        if (shift > -1f && shift < 1f) return
        camY[ci] -= shift
        travelSum[ci] += shift
        // what already exists lives in the old frame
        for (i in 0 until PARTS) if (life[i] > 0f && partCi[i] == ci) py[i] += shift
        for (k in 0 until TRAIL) ribY[ci][k] += shift
        capY[ci] += shift
        lastOrbY[ci] += shift
        rippleY[ci] += shift
        for (k in 0 until gN[ci]) gY[ci][k] += shift
        // retire: keep the planets and hazards that vanish with this lock as fading ghosts
        for (k in 0 until m.pn) {
            if (m.pIdx[k] >= s.hostIdx) continue
            addGhost(ci, if (m.pHost[k]) 1 else 0, m.pX[k], m.pY[k] + shift, m.pCore[k], m.pRing[k], ((m.pIdx[k] % Sprites.BODY_COUNT) + Sprites.BODY_COUNT) % Sprites.BODY_COUNT, if (m.pRev[k] > 0) -1f else 1f, nowNs)
        }
        for (k in 0 until m.hn) {
            val hy = m.hY[k] + shift
            var alive = false
            for (i in 0 until s.hazardCount) {
                if (s.hKind[i] != m.hKind[k]) continue
                val dx = lx(lerp(s.hPrevX[i], s.hX[i], a)) - m.hX[k]
                val dy = ly(lerp(s.hPrevY[i], s.hY[i], a)) - hy
                if (dx * dx + dy * dy < 3600f) { alive = true; break }
            }
            if (!alive) addGhost(ci, 2, m.hX[k], hy, m.hR[k], 0f, m.hKind[k], 1f, nowNs)
        }
    }

    private fun addGhost(ci: Int, kind: Int, x: Float, y: Float, rad: Float, ring: Float, pal: Int, dir: Float, nowNs: Long) {
        val n = gN[ci]
        val i = if (n < GHOSTS) { gN[ci] = n + 1; n } else 0
        gKind[ci][i] = kind; gX[ci][i] = x; gY[ci][i] = y; gR[ci][i] = rad; gRing[ci][i] = ring; gPal[ci][i] = pal; gDir[ci][i] = dir; gAt[ci][i] = nowNs
    }

    /** A critically damped spring on both axes: y settles back to 0 after a re-base, x settles on a gentle follow of the new host. */
    private fun stepCamera(ci: Int) {
        val d = dt
        val acc = -SPRING * SPRING * camY[ci] - 2f * SPRING * camV[ci]
        camV[ci] += acc * d
        camY[ci] += camV[ci] * d
        if (camY[ci] > -0.05f && camY[ci] < 0.05f && camV[ci] > -0.5f && camV[ci] < 0.5f) {
            camY[ci] = 0f
            camV[ci] = 0f
        }
        val ax = -SPRING * SPRING * (camX[ci] - camTX[ci]) - 2f * SPRING * camVX[ci]
        camVX[ci] += ax * d
        camX[ci] += camVX[ci] * d
        if (camX[ci] - camTX[ci] > -0.05f && camX[ci] - camTX[ci] < 0.05f && camVX[ci] > -0.5f && camVX[ci] < 0.5f) {
            camX[ci] = camTX[ci]
            camVX[ci] = 0f
        }
    }

    /** Remember where everything was drawn, so the next lock can tell how far the world was re-based. */
    private fun remember(ci: Int, s: SimSnapshot, a: Float) {
        val m = memo[ci]
        var n = 0
        for (i in 0 until s.planetCount) {
            val idx = s.pIdx[i]
            if (idx < s.hostIdx || n >= Sim.PCAP) continue
            val host = idx == s.hostIdx
            m.pIdx[n] = idx
            m.pX[n] = lx(lerp(s.pPrevX[i], s.pX[i], a))
            m.pY[n] = ly(lerp(s.pPrevY[i], s.pY[i], a))
            m.pCore[n] = r(s.pCore[i])
            m.pRing[n] = if (host) r(s.ringR) else r(s.pRg[i])
            m.pRev[n] = s.pRev[i]
            m.pHost[n] = host
            n++
        }
        m.pn = n
        var h = 0
        for (i in 0 until s.hazardCount) {
            if (h >= Sim.HCAP) break
            m.hKind[h] = s.hKind[i]
            m.hX[h] = lx(lerp(s.hPrevX[i], s.hX[i], a))
            m.hY[h] = ly(lerp(s.hPrevY[i], s.hY[i], a))
            m.hR[h] = r(s.hR[i])
            h++
        }
        m.hn = h
    }

    private fun drawGhosts(c: Canvas, ci: Int, nowNs: Long) {
        var k = 0
        while (k < gN[ci]) {
            val age = (nowNs - gAt[ci][k]) / 1e9f
            if (age >= GHOST_S) { // expired: swap with the last
                val last = gN[ci] - 1
                gKind[ci][k] = gKind[ci][last]; gX[ci][k] = gX[ci][last]; gY[ci][k] = gY[ci][last]; gR[ci][k] = gR[ci][last]
                gRing[ci][k] = gRing[ci][last]; gPal[ci][k] = gPal[ci][last]; gDir[ci][k] = gDir[ci][last]; gAt[ci][k] = gAt[ci][last]
                gN[ci] = last
                continue
            }
            val q = 1f - age / GHOST_S // fades in a straight line from 0.35 to 0 over 450 ms
            val x = gX[ci][k]
            val y = gY[ci][k]
            val f = fd(x, y) * Theme.GHOST_ALPHA_START * q
            if (f > 0f) {
                val rad = gR[ci][k]
                if (gKind[ci][k] == 2) {
                    val hk = gPal[ci][k]
                    val tint = if (hk == Sim.H_COMET) Theme.HAZARD_AMBER else if (hk == Sim.H_WELL) Theme.HAZARD_INDIGO else Theme.HAZARD_RED
                    stroke.pathEffect = null
                    stroke.strokeWidth = Theme.HAIR_DP * dpL
                    stroke.color = Theme.withAlpha(tint, f)
                    c.drawCircle(x, y, rad * 0.9f, stroke)
                } else {
                    rim.draw(c, x, y, rad, Theme.RIM_DP * dpL, f, legacyGhosts)
                    stroke.pathEffect = null
                    stroke.strokeWidth = Theme.ORBIT_RING_DP * dpL
                    stroke.color = Theme.withAlpha(if (legacyGhosts) Theme.GOLD else Theme.ACCENT, f)
                    c.drawCircle(x, y, gRing[ci][k], stroke)
                }
            }
            k++
        }
    }

    /** [n] micro-sparks of colour [argb] flying out from ([x], [y]) at up to [speed] logical units a second; each lives 320 ms. */
    private fun burst(ci: Int, x: Float, y: Float, n: Int, speed: Float, argb: Int) {
        for (k in 0 until n) {
            val i = partNext
            partNext = (partNext + 1) % PARTS
            val ang = rnd() * TWO_PI
            val sp = speed * (0.35f + 0.65f * rnd())
            px[i] = x
            py[i] = y
            vx[i] = Math.cos(ang.toDouble()).toFloat() * sp
            vy[i] = Math.sin(ang.toDouble()).toFloat() * sp
            life[i] = 1f // 1 down to 0 over SPARK_MS
            kindOf[i] = argb
            partCi[i] = ci
        }
    }

    private fun drawEffects(c: Canvas, ci: Int, nowNs: Long) {
        // the lock ripple: one expanding accent ring, 1.5dp thinning to a hair
        val age = (nowNs - rippleAt[ci]) / 1e9f
        if (rippleAt[ci] != 0L && age in 0f..0.55f) {
            val q = age / 0.55f
            stroke.pathEffect = null
            stroke.strokeWidth = (Theme.RIM_DP * (1f - q) + 0.5f) * dpL
            stroke.color = Theme.withAlpha(Theme.ACCENT, 0.7f * (1f - q))
            c.drawCircle(rippleX[ci], rippleY[ci], rippleR[ci] * (1f + 0.5f * q), stroke)
        }
        val damp = (1f - 2.4f * dt).coerceAtLeast(0f)
        val fade = dt / (Theme.SPARK_MS * 0.001f)
        stroke.pathEffect = null
        stroke.strokeWidth = 1.3f * dpL
        for (i in 0 until PARTS) { // one shared pool; each spark belongs to one corridor and is moved and drawn once per frame, there
            if (life[i] <= 0f || partCi[i] != ci) continue
            life[i] -= fade
            px[i] += vx[i] * dt
            py[i] += vy[i] * dt
            vx[i] *= damp
            vy[i] *= damp
            val q = life[i].coerceIn(0f, 1f)
            stroke.color = Theme.withAlpha(kindOf[i], q * fd(px[i], py[i]))
            c.drawLine(px[i], py[i], px[i] - vx[i] * 0.035f, py[i] - vy[i] * 0.035f, stroke)
        }
    }

    private fun lumpy(seedIdx: Int): Path {
        val p = Path()
        var s = 0x9E3779B1.toInt() xor (seedIdx * 7919)
        val n = 9
        for (k in 0 until n) {
            s = s * 1664525 + 1013904223
            val rr = 0.78f + 0.22f * (((s ushr 8) and 0xFFFF) / 65536f)
            val ang = k.toFloat() / n * TWO_PI
            val x = Math.cos(ang.toDouble()).toFloat() * rr
            val y = Math.sin(ang.toDouble()).toFloat() * rr
            if (k == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        p.close()
        return p
    }

    private companion object {
        const val INV = 1f / 65536f
        const val HOST_Y = Logical.HOST_Y.toFloat()
        const val SPIN_VIS = 10f
        const val HZ_F = 120f
        const val ORB_DRAW_R = 19f // a little larger than the sim's 14, so the orb reads at a glance; the hit test uses the sim's size
        const val TWO_PI = 6.2831855f
        const val ROCKS = 6
        const val PIPS = 8
        const val TAIL = 7
        const val TRAIL = Theme.RIBBON_SAMPLES // samples kept in the ring buffer
        const val TRAIL_EVERY_NS = 16_000_000L
        const val PARTS = 120
        const val GHOSTS = Sim.PCAP + Sim.HCAP
        const val GHOST_S = Theme.GHOST_FADE_MS * 0.001f
        const val FOLLOW_X = 0.25f // how far the camera leans towards a new host's sideways offset
        const val SPRING = 8f
    }
}
