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
    private val ghostText = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = 30f; isFakeBoldText = true; style = Paint.Style.FILL }
    private val ghostDash = android.graphics.DashPathEffect(floatArrayOf(18f, 14f), 0f)

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(46, 140, 160, 255); style = Paint.Style.STROKE }
    private val panel = Paint().apply {
        style = Paint.Style.FILL
        shader = LinearGradient(0f, 0f, 0f, Logical.H.toFloat(), intArrayOf(Color.argb(0, 30, 40, 110), Color.argb(34, 30, 40, 110), Color.argb(8, 10, 12, 40)), floatArrayOf(0f, 0.3f, 1f), Shader.TileMode.CLAMP)
    }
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
    private val trailX = Array(2) { FloatArray(TRAIL) }
    private val trailY = Array(2) { FloatArray(TRAIL) }
    private val trailN = IntArray(2)
    private val trailAt = LongArray(2)
    // visual spin of the orb, per corridor: angle in radians, advanced by wall clock from the sim's spin (heading turn rate)
    private val orbAng = FloatArray(2)
    // level banner: the tier last seen, when it went up, per corridor
    private val lastTier = intArrayOf(-1, -1)
    private val bannerAt = LongArray(2)
    private val bannerLv = IntArray(2)
    private val bannerText = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = 68f; typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD_ITALIC); letterSpacing = 0.06f; style = Paint.Style.FILL }
    private val bannerBand = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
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
        drawPanel(c)
        curCi = ci
        watch(ci, s, a, nowNs)
        stepCamera(ci)
        c.translate(0f, camY[ci])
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

    /** "SECTOR nn" for about two seconds after the run climbs to a new tier: a yellow band slashing across with a hard red shadow, in screen-fixed logical space. */
    private fun drawLevelBanner(c: Canvas, ci: Int, nowNs: Long) {
        val age = (nowNs - bannerAt[ci]) * 1e-9f
        if (bannerAt[ci] == 0L || age < 0f || age > 2.2f) return
        val fadeIn = (age / 0.25f).coerceIn(0f, 1f)
        val fadeOut = ((2.2f - age) / 0.6f).coerceIn(0f, 1f)
        val k = minOf(fadeIn, fadeOut)
        val a = (255 * k).toInt()
        c.save()
        c.translate(0f, -camY[ci])
        val slide = (1f - fadeIn) * -Logical.W * 0.6f
        c.translate(Logical.W / 2f + slide, Logical.H * 0.30f)
        c.rotate(-6f)
        val hw = Logical.W * 0.8f
        val hh = 58f
        bannerBand.color = Color.argb(a, 255, 59, 31)
        c.drawRect(-hw + 10f, -hh + 10f, hw + 10f, hh + 10f, bannerBand)
        bannerBand.color = Color.argb(a, 255, 208, 0)
        c.drawRect(-hw, -hh, hw, hh, bannerBand)
        bannerText.color = Color.argb(a, 0, 0, 0)
        c.drawText("SECTOR " + String.format("%02d", bannerLv[ci]), 0f, bannerText.textSize * 0.34f, bannerText)
        c.restore()
    }

    /** A faint wash over the fair window, in logical space, fading in from nothing at the top so the window has no visible edge. */
    private fun drawPanel(c: Canvas) {
        c.drawRect(0f, 0f, Logical.W.toFloat(), Logical.H.toFloat(), panel)
    }

    /** Window fade for a point in world (pre-camera) logical coordinates: what matters is where it lands on screen. */
    private fun fd(x: Float, y: Float): Float = t.fade(x, y + camY[curCi])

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
            val pal = ((idx % Sprites.BODY_COUNT) + Sprites.BODY_COUNT) % Sprites.BODY_COUNT
            val glowKind = GLOW_FOR[pal]
            val ringR = if (isHost) r(s.ringR) else r(s.pRg[i])
            val dir = if (s.pRev[i] > 0) -1f else 1f

            // atmosphere, body
            sprites.glow(c, if (isHost) Sprites.WHITE else glowKind, x, y, core * 2.6f, (if (isHost) 0.5f else 0.38f) * f)
            sprites.sphere(c, if (isHost) Sprites.BODY_HOST else pal, x, y, core, f)
            stroke.strokeWidth = 2f
            stroke.color = faded(Color.argb(120, 230, 245, 255), f)
            c.drawCircle(x, y, core, stroke)

            if (isHost) {
                drawHostRing(c, x, y, ringR, s, f)
                if (s.sweetOn && s.state == Sim.ORBITING) drawSweetArc(c, x, y, ringR, s, f)
            } else {
                // a calm ring with pips travelling round it in the planet's direction
                val col = GLOW_RGB[glowKind]
                stroke.strokeWidth = 11f
                stroke.color = faded(Color.argb(26, Color.red(col), Color.green(col), Color.blue(col)), f)
                c.drawCircle(x, y, ringR, stroke)
                stroke.strokeWidth = 3f
                stroke.color = faded(Color.argb(150, Color.red(col), Color.green(col), Color.blue(col)), f)
                c.drawCircle(x, y, ringR, stroke)
                fill.color = faded(Color.argb(230, 255, 255, 255), f)
                for (k in 0 until PIPS) {
                    val ang = (k.toFloat() / PIPS) * TWO_PI + dir * nowS * 0.55f
                    c.drawCircle(x + Math.cos(ang.toDouble()).toFloat() * ringR, y + Math.sin(ang.toDouble()).toFloat() * ringR, 3.4f, fill)
                }
                if (idx == ghostIdx && idx > 0) drawGhostMarker(c, x, y, ringR, f)
            }
        }
    }

    /** A hide-and-seek planet while it is gone: only a dim dashed ring and a question mark are left, so the player can see where it will come back. */
    private fun drawHiddenPlanet(c: Canvas, x: Float, y: Float, ringR: Float, f: Float) {
        val pulse = 0.55f + 0.45f * Math.sin((nowS * 4f).toDouble()).toFloat()
        stroke.pathEffect = ghostDash
        stroke.strokeWidth = 3f
        stroke.color = faded(Color.argb((110 * pulse).toInt() + 30, 200, 190, 255), f)
        c.drawCircle(x, y, ringR, stroke)
        stroke.pathEffect = null
        ghostText.color = faded(Color.argb((150 * pulse).toInt() + 40, 220, 215, 255), f)
        c.drawText("?", x, y + 11f, ghostText)
    }

    /** Your best run ended here: a dashed gold ring and a small BEST tag. It disappears once you have passed it (the planet is no longer ahead). */
    private fun drawGhostMarker(c: Canvas, x: Float, y: Float, ringR: Float, f: Float) {
        val pulse = 0.75f + 0.25f * Math.sin((nowS * 3f).toDouble()).toFloat()
        stroke.pathEffect = ghostDash
        stroke.strokeWidth = 4f
        stroke.color = faded(Color.argb((230 * pulse).toInt(), 255, 214, 90), f)
        c.drawCircle(x, y, ringR + 16f, stroke)
        stroke.pathEffect = null
        ghostText.color = faded(Color.argb((235 * pulse).toInt(), 255, 214, 90), f)
        c.drawText("BEST", x, y - ringR - 30f, ghostText)
    }

    /** The ring you are riding. Cyan while it is wide, then amber, then a pulsing red as it closes on the core. */
    private fun drawHostRing(c: Canvas, x: Float, y: Float, ringR: Float, s: SimSnapshot, f: Float) {
        val core = r(s.ringCore)
        val span = (r(s.ringR0) - core).coerceAtLeast(1f)
        val left = ((ringR - core) / span).coerceIn(0f, 1f) // 1 fresh, 0 about to hit the core
        val red = (1f - left * 1.6f).coerceIn(0f, 1f)
        val amber = (1f - left * 0.9f).coerceIn(0f, 1f)
        val rr = lerpInt(lerpInt(120, 255, amber), 255, red)
        val gg = lerpInt(lerpInt(235, 190, amber), 70, red)
        val bb = lerpInt(lerpInt(255, 70, amber), 90, red)
        val pulse = if (left < 0.3f) 0.65f + 0.35f * Math.sin((nowS * 14f).toDouble()).toFloat() else 1f
        stroke.strokeWidth = 18f
        stroke.color = faded(Color.argb((46 * pulse).toInt(), rr, gg, bb), f)
        c.drawCircle(x, y, ringR, stroke)
        stroke.strokeWidth = 5f
        stroke.color = faded(Color.argb((235 * pulse).toInt(), rr, gg, bb), f)
        c.drawCircle(x, y, ringR, stroke)
        stroke.strokeWidth = 1.6f
        stroke.color = faded(Color.argb(150, 255, 255, 255), f)
        c.drawCircle(x, y, ringR, stroke)
        // the core limit: touch it and the run is over
        stroke.strokeWidth = 2f
        stroke.color = faded(Color.argb(70, 255, 255, 255), f)
        c.drawCircle(x, y, core, stroke)
    }

    private fun lerpInt(a: Int, b: Int, f: Float): Int = (a + (b - a) * f).toInt()

    /** The 20 degree Sweet Spot arc. Sim angles run counter-clockwise from 2^32 = one turn; logical space is y-down, so clockwise. */
    private fun drawSweetArc(c: Canvas, x: Float, y: Float, ringR: Float, s: SimSnapshot, f: Float) {
        val centreDeg = s.sweetCentre.toLong() * 360.0f / 4294967296.0f
        val rad = ringR + 14f
        arc.set(x - rad, y - rad, x + rad, y + rad)
        stroke.strokeWidth = 26f
        stroke.color = faded(Color.argb(60, 255, 205, 60), f)
        c.drawArc(arc, -centreDeg - 10f, 20f, false, stroke)
        stroke.strokeWidth = 9f
        stroke.color = faded(Color.rgb(255, 214, 70), f)
        c.drawArc(arc, -centreDeg - 10f, 20f, false, stroke)
        stroke.strokeWidth = 3f
        stroke.color = faded(Color.argb(220, 255, 255, 235), f)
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
            trailN[ci] = 0
            return
        }
        val x = lx(lerp(s.prevOrbX, s.orbX, a))
        val y = ly(lerp(s.prevOrbY, s.orbY, a))
        lastOrbX[ci] = x
        lastOrbY[ci] = y
        val f = fd(x, y)
        if (f <= 0f) return
        val rad = ORB_DRAW_R
        val fever = s.fever
        val tint = if (fever) Sprites.ORANGE else Sprites.CYAN

        // sample the trail by wall clock
        if (nowNs - trailAt[ci] > TRAIL_EVERY_NS || trailN[ci] == 0) {
            trailAt[ci] = nowNs
            val n = minOf(trailN[ci], TRAIL - 1)
            for (k in n downTo 1) { trailX[ci][k] = trailX[ci][k - 1]; trailY[ci][k] = trailY[ci][k - 1] }
            trailX[ci][0] = x
            trailY[ci][0] = y
            trailN[ci] = n + 1
        } else {
            trailX[ci][0] = x
            trailY[ci][0] = y
        }
        val trailStyle = sprites.trailStyle
        if (trailStyle != 0) {
            CosmeticFx.trail(c, sprites, trailStyle, trailX[ci], trailY[ci], trailN[ci], rad, f, fever, nowS)
        } else {
            for (k in minOf(trailN[ci], PLAIN_TRAIL) - 1 downTo 1) {
                val q = k.toFloat() / PLAIN_TRAIL
                val tf = (1f - q)
                sprites.glow(c, if (fever) Sprites.ORANGE else Sprites.TRAIL, trailX[ci][k], trailY[ci][k], rad * (0.6f + 1.5f * tf), 0.62f * tf * tf * f)
            }
        }

        val glowStyle = sprites.glowStyle
        if (glowStyle != 0) {
            val gx = x - (if (trailN[ci] > 1) trailX[ci][1] else x)
            val gy = y - (if (trailN[ci] > 1) trailY[ci][1] else y)
            if (gx * gx + gy * gy > 0.25f) orbHeading[ci] = Math.atan2(gy.toDouble(), gx.toDouble()).toFloat()
            CosmeticFx.glow(c, sprites, glowStyle, x, y, rad, f, fever, s.state == Sim.FLYING, orbHeading[ci], nowS)
        } else {
            sprites.glow(c, if (fever) Sprites.ORANGE else Sprites.ORB_GLOW, x, y, rad * (if (fever) 6.5f else 4.4f), (if (fever) 0.85f else 0.6f) * f)
        }
        val style = sprites.orbStyle
        if (style != OrbStyles.PLAIN) {
            // a premium design: heading comes from the last trail sample, so the ship and the flames point the way it flies
            val hx = x - (if (trailN[ci] > 1) trailX[ci][1] else x)
            val hy = y - (if (trailN[ci] > 1) trailY[ci][1] else y)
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

    // ---- effects: lock ripple, crash burst -------------------------------------------------------------------------------------

    /** Notice a new lock or a crash from the snapshot, and start the matching effect. */
    private var lastScore = -1

    private fun watch(ci: Int, s: SimSnapshot, a: Float, nowNs: Long) {
        if (s.tick < lastTick[ci] || (s.tick <= 1 && lastState[ci] == Sim.DEAD)) {
            // a new run: forget the old trail and effects
            trailN[ci] = 0
            lastTier[ci] = -1
            bannerAt[ci] = 0L
            lastHost[ci] = -1
            lastState[ci] = -1
            camY[ci] = 0f
            camV[ci] = 0f
            travelSum[ci] = 0f
            gN[ci] = 0
            memo[ci].pn = 0
            memo[ci].hn = 0
            if (ci == 0) cues?.runStarted()
        }
        lastTick[ci] = s.tick
        if (lastTier[ci] >= 0 && s.tier > lastTier[ci]) { bannerAt[ci] = nowNs; bannerLv[ci] = s.tier + 1 }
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
                    burst(ci, rippleX[ci], rippleY[ci], 10, 120f, if (s.fever) Sprites.ORANGE else Sprites.CYAN)
                }
            }
        }
        lastHost[ci] = s.hostIdx
        if (s.state == Sim.DEAD && lastState[ci] != Sim.DEAD && lastState[ci] != -1) {
            if (ci == 0) cues?.died()
            burst(ci, lastOrbX[ci], lastOrbY[ci], 34, 360f, Sprites.WHITE)
            burst(ci, lastOrbX[ci], lastOrbY[ci], 18, 220f, Sprites.PINK)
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
        for (k in 0 until trailN[ci]) trailY[ci][k] += shift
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

    private fun stepCamera(ci: Int) {
        val d = dt
        val acc = -SPRING * SPRING * camY[ci] - 2f * SPRING * camV[ci]
        camV[ci] += acc * d
        camY[ci] += camV[ci] * d
        if (camY[ci] > -0.05f && camY[ci] < 0.05f && camV[ci] > -0.5f && camV[ci] < 0.5f) {
            camY[ci] = 0f
            camV[ci] = 0f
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
            val q = 1f - age / GHOST_S
            val x = gX[ci][k]
            val y = gY[ci][k]
            val f = fd(x, y) * q * q
            if (f > 0f) {
                val rad = gR[ci][k]
                if (gKind[ci][k] == 2) {
                    val hk = gPal[ci][k]
                    val tint = if (hk == Sim.H_COMET) Sprites.GOLD else if (hk == Sim.H_WELL) Sprites.VIOLET else Sprites.RED
                    sprites.glow(c, tint, x, y, rad * 2.2f, 0.4f * f)
                    fill.color = faded(Color.argb(190, 200, 190, 210), f)
                    if (hk != Sim.H_WELL) c.drawCircle(x, y, rad * 0.8f, fill)
                } else {
                    val host = gKind[ci][k] == 1
                    val pal = gPal[ci][k]
                    val glowKind = GLOW_FOR[pal]
                    sprites.glow(c, if (host) Sprites.WHITE else glowKind, x, y, rad * 2.6f, (if (host) 0.5f else 0.38f) * f)
                    sprites.sphere(c, if (host) Sprites.BODY_HOST else pal, x, y, rad, f)
                    val col = GLOW_RGB[glowKind]
                    stroke.strokeWidth = 3f
                    stroke.color = faded(Color.argb(150, Color.red(col), Color.green(col), Color.blue(col)), f)
                    c.drawCircle(x, y, gRing[ci][k], stroke)
                    fill.color = faded(Color.argb(230, 255, 255, 255), f)
                    for (j in 0 until PIPS) {
                        val ang = (j.toFloat() / PIPS) * TWO_PI + gDir[ci][k] * nowS * 0.55f
                        c.drawCircle(x + Math.cos(ang.toDouble()).toFloat() * gRing[ci][k], y + Math.sin(ang.toDouble()).toFloat() * gRing[ci][k], 3.4f, fill)
                    }
                }
            }
            k++
        }
    }

    private fun burst(ci: Int, x: Float, y: Float, n: Int, speed: Float, kind: Int) {
        for (k in 0 until n) {
            val i = partNext
            partNext = (partNext + 1) % PARTS
            val ang = rnd() * TWO_PI
            val sp = speed * (0.35f + 0.65f * rnd())
            px[i] = x
            py[i] = y
            vx[i] = Math.cos(ang.toDouble()).toFloat() * sp
            vy[i] = Math.sin(ang.toDouble()).toFloat() * sp
            life[i] = 0.5f + 0.5f * rnd()
            kindOf[i] = kind
            partCi[i] = ci
        }
    }

    private fun drawEffects(c: Canvas, ci: Int, nowNs: Long) {
        val age = (nowNs - rippleAt[ci]) / 1e9f
        if (rippleAt[ci] != 0L && age in 0f..0.55f) {
            val q = age / 0.55f
            stroke.strokeWidth = 5f * (1f - q) + 1f
            stroke.color = Color.argb(((1f - q) * 200).toInt(), 150, 240, 255)
            c.drawCircle(rippleX[ci], rippleY[ci], rippleR[ci] * (1f + 0.9f * q), stroke)
        }
        for (i in 0 until PARTS) { // one shared pool; each particle belongs to one corridor and is moved and drawn once per frame, there
            if (life[i] <= 0f || partCi[i] != ci) continue
            life[i] -= dt
            px[i] += vx[i] * dt
            py[i] += vy[i] * dt
            vx[i] *= 0.96f
            vy[i] *= 0.96f
            val q = (life[i] / 1f).coerceIn(0f, 1f)
            sprites.glow(c, kindOf[i], px[i], py[i], 7f + 9f * q, 0.9f * q * fd(px[i], py[i]))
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
        const val PIPS = 12
        const val TAIL = 7
        const val TRAIL = 80          // samples kept for the loadout ribbons
        const val PLAIN_TRAIL = 16    // the plain trail keeps its short, classic length
        const val TRAIL_EVERY_NS = 16_000_000L
        const val PARTS = 120
        const val GHOSTS = Sim.PCAP + Sim.HCAP
        const val GHOST_S = 0.7f
        const val SPRING = 8f
        val GLOW_FOR = intArrayOf(Sprites.CYAN, Sprites.VIOLET, Sprites.PINK, Sprites.ORANGE, Sprites.BLUE)
        val GLOW_RGB = intArrayOf(
            Color.rgb(90, 225, 255), Color.rgb(150, 110, 255), Color.rgb(255, 100, 205), Color.rgb(255, 205, 70),
            Color.rgb(255, 130, 40), Color.rgb(235, 240, 255), Color.rgb(255, 60, 70), Color.rgb(70, 110, 255),
        )
    }
}
