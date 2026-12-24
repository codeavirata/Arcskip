import android.graphics.Canvas
import android.graphics.Paint
import app.arcskip.adaptive.Logical
import app.arcskip.design.RimPlanet
import app.arcskip.design.Theme
import app.arcskip.engine.render.HazardArt
import app.arcskip.engine.render.Sprites
import app.arcskip.sim.Sim
import app.arcskip.sim.SimSnapshot
import java.awt.Color as JColor
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/**
 * Dev-only: draws each of the 18 hazards (and the states that matter: a flare's warning and burst, an EMP field up and down, a phase barrier solid and
 * ghost, a gate's two pylons, a pirate locked on) straight through HazardArt on a plain background, one sheet per world -> /tmp/preview/hazards_w1..w5.png.
 * Sizes are the sim's own (1 sim unit = 1 pixel here, density 2.75), so what is drawn is the size the sim kills at.
 */
private const val DPL = 2.75f
private const val U = 65536
private val HY = Logical.HOST_Y.toFloat()

private class Sheet(val w: Int, val h: Int) {
    val img = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
    val g = img.createGraphics()
    val c = Canvas(g)
    val sprites = Sprites()
    val art = HazardArt(sprites)
    val snap = SimSnapshot()
    val host = object : HazardArt.Host { override fun fade(x: Float, y: Float): Float = 1f }
    val labels = ArrayList<Triple<String, Int, Int>>()
    var orbX = 0f
    var orbY = 0f

    init {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Theme.VOID_EDGE }
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        sprites.sync()
    }

    fun deg(d: Double): Int = ((d / 360.0) * 4294967296.0).toLong().toInt()
    fun u(px: Float): Int = (px * U).toInt()
    fun uy(py: Float): Int = ((HY - py) * U).toInt()

    /** Add a hazard at pixel ([x], [y]). [dx] is how far it moved in the last tick (pixels), for comets and cannonballs. */
    fun add(kind: Int, x: Float, y: Float, r: Float, ext: Float = 0f, aux: Float = 0f, angDeg: Double = 0.0, cyc: Int = 0, vr: Int = 0,
            hubX: Float = x, hubY: Float = y, dx: Float = 0f, used: Int = 0) {
        val i = snap.hazardCount++
        snap.hKind[i] = kind
        snap.hX[i] = u(x); snap.hY[i] = uy(y)
        snap.hPrevX[i] = u(x + dx); snap.hPrevY[i] = uy(y)
        snap.hR[i] = u(r)
        snap.hExt[i] = u(ext)
        snap.hAux[i] = if (kind == Sim.H_PIRATE) aux.toInt() else u(aux)
        snap.hAng[i] = deg(angDeg)
        snap.hCycle[i] = cyc
        snap.hVar[i] = vr
        snap.hCx[i] = u(hubX); snap.hCy[i] = uy(hubY)
        snap.hUsed[i] = used
    }

    fun planet(x: Float, y: Float, core: Float) {
        RimPlanet().draw(c, x, y, core, Theme.RIM_DP * DPL, 0.8f)
    }

    fun label(text: String, x: Int, y: Int) { labels.add(Triple(text, x, y)) }

    fun render(nowS: Float, orbPx: Float = w / 2f, orbPy: Float = h / 2f) {
        art.begin(host, nowS, DPL, orbPx, orbPy)
        art.drawFields(c, snap, 1f)
        art.drawSolids(c, snap, 1f)
        g.transform = java.awt.geom.AffineTransform()
        g.setClip(null)
        g.font = Font("SansSerif", Font.PLAIN, 22)
        g.color = JColor(0xF1, 0xF5, 0xF9, 200)
        for ((t, x, y) in labels) g.drawString(t, x, y)
    }

    fun save(name: String) { ImageIO.write(img, "png", File("/tmp/preview/$name.png")) }
}

fun main() {
    System.setProperty("java.awt.headless", "true")
    File("/tmp/preview").mkdirs()
    val T = 2.0 * 1.0

    // ---- world 1 ----
    run {
        val s = Sheet(1080, 1000)
        // asteroid field: a few rocks of different sizes
        s.add(Sim.H_BELT, 130f, 210f, 40f); s.add(Sim.H_BELT, 250f, 150f, 28f); s.add(Sim.H_SINGLE, 360f, 260f, 34f); s.add(Sim.H_BELT, 420f, 160f, 22f)
        s.label("1 Asteroid Field", 20, 40)
        // debris ring round a planet: radius 210, shard half-size 7, the gap centred at 40 degrees
        s.planet(810f, 250f, 62f)
        s.add(Sim.H_RING, 810f, 250f, 7f, ext = 205f, angDeg = 40.0)
        s.label("2 Debris Ring (120 degree gap)", 580, 40)
        // solar flare: the warning, then the burst
        s.planet(270f, 700f, 55f)
        s.add(Sim.H_FLARE, 270f, 700f, 100f, ext = 110f, cyc = 620)
        s.label("3 Solar Flare: warning", 20, 520)
        s.planet(810f, 700f, 55f)
        s.add(Sim.H_FLARE, 810f, 700f, 100f, ext = 110f, cyc = 1000)
        s.label("burst", 580, 520)
        // mine
        s.add(Sim.H_MINE, 540f, 880f, 22f)
        s.add(Sim.H_MINE, 640f, 880f, 22f)
        s.label("4 Drift Mine", 420, 960)
        s.render(0.05f)
        s.save("hazards_w1")
    }

    // ---- world 2 ----
    run {
        val s = Sheet(1080, 1000)
        s.add(Sim.H_TETHER, 270f, 230f, 14f, ext = 90f, angDeg = 25.0)
        s.label("5 Orbital Tether", 20, 40)
        s.add(Sim.H_WELL, 810f, 250f, 220f)
        s.label("6 Gravity Well", 580, 40)
        s.add(Sim.H_BEACON, 100f, 650f, 16f, ext = 300f, angDeg = 20.0)
        s.label("7 Sweeping Beacon (18 degree)", 20, 520)
        // gate: two pylons, opening 140 wide
        s.add(Sim.H_GATE, 700f, 700f, 26f, vr = -1, hubX = 810f, hubY = 700f)
        s.add(Sim.H_GATE, 920f, 700f, 26f, vr = 1, hubX = 810f, hubY = 700f)
        s.label("8 Split Gate", 580, 520)
        s.render(0.3f, orbPx = 540f, orbPy = 900f)
        s.save("hazards_w2")
    }

    // ---- world 3 ----
    run {
        val s = Sheet(1080, 1000)
        // rotor: three arms around a hub (arm 100, tip radius 22), counter-clockwise; and a clockwise two-arm one
        val hx = 270f; val hy = 250f
        for (k in 0 until 3) {
            val a = Math.toRadians(20.0 + k * 120.0)
            s.add(Sim.H_PAIR, hx + (Math.cos(a) * 105).toFloat(), hy - (Math.sin(a) * 105).toFloat(), 26f, hubX = hx, hubY = hy, vr = 3 + 16 * k)
        }
        s.label("9 Three-Armed Rotor (counter-clockwise)", 20, 40)
        val hx2 = 810f
        for (k in 0 until 2) {
            val a = Math.toRadians(70.0 + k * 180.0)
            s.add(Sim.H_PAIR, hx2 + (Math.cos(a) * 105).toFloat(), hy - (Math.sin(a) * 105).toFloat(), 26f, hubX = hx2, hubY = hy, vr = 2 + 16 * k + 256)
        }
        s.label("(clockwise, two arms)", 580, 40)
        // pirate: searching, then locked on
        s.add(Sim.H_PIRATE, 270f, 650f, 34f, aux = 10f)
        s.add(Sim.H_PIRATE, 810f, 650f, 34f, aux = 95f)
        s.add(Sim.H_SHOT, 700f, 760f, 12f, dx = 10f)
        s.label("10 Space Pirates: searching / locked", 20, 520)
        // EMP up and down
        s.add(Sim.H_EMP, 200f, 910f, 125f, cyc = 800)
        s.add(Sim.H_EMP, 540f, 910f, 125f, cyc = 3200)
        s.label("11 EMP Disruptor: up / down", 20, 800)
        // ricochet plate
        s.add(Sim.H_RICO, 900f, 900f, 55f, angDeg = 35.0)
        s.label("12 Ricochet Shield", 800, 800)
        s.render(0.4f, orbPx = 540f, orbPy = 450f)
        s.save("hazards_w3")
    }

    // ---- world 4 ----
    run {
        val s = Sheet(1080, 1500)
        // twin comets crossing opposite ways
        s.add(Sim.H_COMET, 330f, 170f, 18f, dx = 12f)
        s.add(Sim.H_COMET, 780f, 260f, 18f, dx = -12f)
        s.add(Sim.H_COMET, 330f, 340f, 18f, dx = 12f, used = 1)
        s.label("13 Twin Comets (rideable; dim once used)", 20, 40)
        // ion storm, gust one way and the other
        s.add(Sim.H_ION, 540f, 520f, 65f, ext = 420f, cyc = 300)
        s.add(Sim.H_ION, 540f, 700f, 65f, ext = 420f, cyc = 3000)
        s.label("14 Ion Storm Corridor (gust right / left)", 20, 430)
        // phase barrier solid, then ghost
        s.add(Sim.H_PHASE, 270f, 1000f, 100f, angDeg = 20.0, cyc = 900)
        s.add(Sim.H_PHASE, 810f, 1000f, 100f, angDeg = 20.0, cyc = 3300)
        s.label("15 Phase Barrier: solid / ghost", 20, 880)
        s.add(Sim.H_REPEL, 540f, 1330f, 150f)
        s.label("16 Magnetic Repulsor", 20, 1200)
        s.render(0.45f, orbPx = 540f, orbPy = 800f)
        s.save("hazards_w4")
    }

    // ---- world 5 ----
    run {
        val s = Sheet(1080, 1000)
        s.add(Sim.H_HOLE, 330f, 300f, 250f, aux = 30f)
        s.label("17 Black Hole", 20, 40)
        s.add(Sim.H_CASC, 700f, 220f, 150f, aux = 22f, cyc = 400)
        s.add(Sim.H_CASC, 860f, 420f, 150f, aux = 22f, cyc = 400 + 1365)
        s.add(Sim.H_CASC, 700f, 620f, 150f, aux = 22f, cyc = 400 + 2730)
        s.label("18 Singularity Cascade (three, pulsing in turn)", 560, 40)
        s.render(0.2f, orbPx = 540f, orbPy = 900f)
        s.save("hazards_w5")
    }
    println("hazard sheets done")
}
