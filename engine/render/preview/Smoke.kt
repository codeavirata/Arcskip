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

fun main() {
    val icons = AeroIcons()
    for (id in AeroIcons.DATA.indices) icons.draw(Canvas(), id, 12f, 12f, 24f, 2.75f, -1)
    println("icons ok: " + AeroIcons.DATA.size)
    val g = GlassDrawable(2.75f, GlassDrawable.Border.GOLD); g.draw(Canvas()); println("glass ok")
    var maxHost = 0
    var deaths = 0
    for (trailStyle in 0..6) for (rot in intArrayOf(0, 90)) {
        val sprites = Sprites()
        sprites.trailStyle = trailStyle
        sprites.setTints(0, if (trailStyle == 3) 0x00FF8800 else 0, 0)
        val world = WorldRenderer(sprites)
        world.density = 2.75f
        world.legacyGhosts = trailStyle % 2 == 0
        val stars = Starfield()
        val canvas = Canvas()
        val ss = SoloSession()
        ss.newRun("free", 4242L + trailStyle)
        val corridor = Corridor(IRect(0, 0, 1080, 1920), IRect(0, 0, 1080, 1920), ViewTransform(1f, rot, 0f, 0f))
        var now = 1_000_000_000L
        var tick = 0
        for (f in 0 until 60 * 60) {
            for (k in 0 until 2) {
                ss.stepper.stepOnce(); tick++
                if (tick % (60 + (trailStyle * 7) % 50) == 0) ss.tap(0)
            }
            ss.fillSnapshots()
            val snap = ss.snapshot(0)
            if (snap.hostIdx > maxHost) maxHost = snap.hostIdx
            world.ghostIdx = 3
            sprites.sync()
            stars.draw(canvas, 1080, 1920, now, rot, 2.75f, world.scroll(0))
            world.draw(canvas, corridor, 0, snap, (f % 4) / 4f, now)
            now += 16_666_667L
            if (!ss.inProgress) { deaths++; if (f % 5 == 0) ss.newRun("free", 99L + f + deaths) }
        }
    }
    println("smoke ok: maxHost=$maxHost deaths=$deaths")
}
