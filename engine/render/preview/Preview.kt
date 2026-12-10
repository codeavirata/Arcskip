import android.graphics.Canvas
import app.arcskip.adaptive.Corridor
import app.arcskip.adaptive.IRect
import app.arcskip.adaptive.ViewTransform
import app.arcskip.engine.loop.SoloSession
import app.arcskip.engine.render.Sprites
import app.arcskip.engine.render.Starfield
import app.arcskip.engine.render.WorldRenderer
import app.arcskip.engine.render.design.AeroIcons
import app.arcskip.engine.render.design.GlassDrawable
import app.arcskip.engine.render.design.RimPlanet
import app.arcskip.engine.render.design.Theme
import app.arcskip.sim.Sim
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

const val W = 1080
const val H = 1920
const val DENSITY = 2.75f

fun save(img: BufferedImage, name: String) { ImageIO.write(img, "png", File("/tmp/preview/$name.png")) }

fun main() {
    System.setProperty("java.awt.headless", "true")
    File("/tmp/preview").mkdirs()
    val img = BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB)
    val g = img.createGraphics()
    val canvas = Canvas(g)
    val sprites = Sprites()
    val world = WorldRenderer(sprites)
    world.density = DENSITY
    world.ghostIdx = 2
    val stars = Starfield()
    val corridor = Corridor(IRect(0, 0, W, H), IRect(0, 0, W, H), ViewTransform(1f, 0, 0f, 0f))
    fun frame(ss: SoloSession, f: Int, now: Long) {
        val snap = ss.snapshot(0)
        g.transform = java.awt.geom.AffineTransform()
        g.setClip(null)
        sprites.sync()
        stars.draw(canvas, W, H, now, 0, DENSITY, world.scroll(0))
        world.draw(canvas, corridor, 0, snap, (f % 4) / 4f, now)
    }
    // scenario A: tap on a rhythm until a lock happens, grab frames just after it
    var okA = false
    var interval = 55
    while (!okA && interval < 140) {
        val w2 = WorldRenderer(sprites); w2.density = DENSITY; w2.ghostIdx = 2
        // fresh renderer per attempt, so ghosts and camera start clean
        val ss = SoloSession(); ss.newRun("free", 4242L + interval)
        var now = 1_000_000_000L
        var tick = 0; var lastHost = 0; var since = -1; var flyN = 0
        val local = HashSet<String>()
        for (f in 0 until 60 * 25) {
            for (k in 0 until 2) { ss.stepper.stepOnce(); tick++; if (tick % interval == 0) ss.tap(0) }
            ss.fillSnapshots()
            val snap = ss.snapshot(0)
            val prevWorld = world
            g.transform = java.awt.geom.AffineTransform(); g.setClip(null); sprites.sync()
            stars.draw(canvas, W, H, now, 0, DENSITY, w2.scroll(0))
            w2.draw(canvas, corridor, 0, snap, (f % 4) / 4f, now)
            now += 16_666_667L
            if (snap.state == Sim.FLYING) flyN++ else flyN = 0
            if (snap.hostIdx > lastHost) { since = 0; lastHost = snap.hostIdx } else if (since >= 0) since++
            if (since == 3 && "c1" !in local) { save(img, "c_lock_t3"); local.add("c1") }
            if (since == 9 && "c2" !in local) { save(img, "c_lock_t9"); local.add("c2") }
            if (since == 24 && "c3" !in local) { save(img, "d_lock_t24"); local.add("c3") }
            if (since > 24 || snap.state == Sim.DEAD) break
        }
        if (local.size == 3) { okA = true; println("lock scenario: interval=$interval") }
        interval += 3
    }
    // scenario B: never tap; the ring closes on the core, turns red, and the run ends on screen
    run {
        val w2 = WorldRenderer(sprites); w2.density = DENSITY; w2.ghostIdx = 0
        val ss = SoloSession(); ss.newRun("free", 77L)
        var now = 1_000_000_000L
        var sinceDeath = -1
        val ring = ArrayList<Int>()
        for (f in 0 until 60 * 40) {
            for (k in 0 until 2) ss.stepper.stepOnce()
            ss.fillSnapshots()
            val snap = ss.snapshot(0)
            g.transform = java.awt.geom.AffineTransform(); g.setClip(null); sprites.sync()
            stars.draw(canvas, W, H, now, 0, DENSITY, w2.scroll(0))
            w2.draw(canvas, corridor, 0, snap, (f % 4) / 4f, now)
            now += 16_666_667L
            if (snap.state == Sim.DEAD && sinceDeath < 0) sinceDeath = 0 else if (sinceDeath >= 0) sinceDeath++
            if (sinceDeath == 2) save(img, "e_death_t2")
            if (sinceDeath == 8) save(img, "e_death_t8")
            if (sinceDeath > 8) break
            if (sinceDeath < 0 && f == 60 * 5) save(img, "e_ring_before")
        }
        println("death scenario sinceDeath=$sinceDeath")
    }

    // design sheet: icons, glass cards, rim planets drawn by the real classes
    val sheet = BufferedImage(1080, 700, BufferedImage.TYPE_INT_ARGB)
    val sg = sheet.createGraphics()
    val sc = Canvas(sg)
    stars.draw(sc, 1080, 700, 0L, 0, DENSITY, 0f)
    val icons = AeroIcons()
    for (i in AeroIcons.DATA.indices) {
        val cx = 90f + (i % 9) * 110f
        val cy = 80f + (i / 9) * 110f
        val gold = i == AeroIcons.CROWN || i == AeroIcons.RUBY
        icons.draw(sc, i, cx, cy, Theme.ICON_DP * DENSITY, DENSITY, if (gold) Theme.GOLD else Theme.INK)
    }
    val rp = RimPlanet()
    rp.draw(sc, 170f, 420f, 60f, Theme.RIM_DP * DENSITY, 1f)
    rp.draw(sc, 330f, 440f, 36f, Theme.RIM_DP * DENSITY, 1f)
    rp.draw(sc, 450f, 440f, 36f, Theme.RIM_DP * DENSITY, 0.35f, true)
    val kinds = arrayOf(GlassDrawable.Border.DEFAULT, GlassDrawable.Border.ACTIVE, GlassDrawable.Border.GOLD)
    for (i in 0 until 3) {
        val d = GlassDrawable(DENSITY, kinds[i])
        d.setBounds(560, 330 + i * 110, 1040, 420 + i * 110)
        d.draw(sc)
    }
    save(sheet, "design_sheet")
    println("done")
}
