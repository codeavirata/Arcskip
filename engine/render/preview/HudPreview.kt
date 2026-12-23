import android.graphics.Canvas
import app.arcskip.adaptive.FoldInfo
import app.arcskip.adaptive.FoldOrientation
import app.arcskip.adaptive.FoldState
import app.arcskip.adaptive.IRect
import app.arcskip.adaptive.Insets
import app.arcskip.adaptive.LayoutInput
import app.arcskip.adaptive.LayoutPlan
import app.arcskip.adaptive.LayoutPlanner
import app.arcskip.adaptive.ResumeGate
import app.arcskip.design.Theme
import app.arcskip.duel.DuelSession
import app.arcskip.engine.loop.GameSession
import app.arcskip.engine.loop.SoloSession
import app.arcskip.engine.render.Sprites
import app.arcskip.engine.render.Starfield
import app.arcskip.engine.render.WorldRenderer
import app.arcskip.hud.TutorialCoach
import app.arcskip.hud.draw.HudFrame
import app.arcskip.hud.draw.HudRenderer
import app.arcskip.sim.Sim
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/**
 * Dev-only: renders the real HUD and tutorial code (Java2D, not Skia) in the four postures from the real layout planner,
 * with a bot that taps where the coach says. Writes PNGs to /tmp/hudpreview.
 */
class Scene(val name: String, val input: LayoutInput, val duel: Boolean = false)

private fun fold(at: Int, span: Int) = FoldInfo(IRect(0, at, span, at), FoldOrientation.HORIZONTAL, FoldState.HALF_OPENED, false, true)

val SCENES = listOf(
    Scene("phone", LayoutInput(1080, 2400, 2.625f, Insets(0, 110, 0, 72))),
    Scene("tablet", LayoutInput(2560, 1600, 2.0f)),
    Scene("tabletop", LayoutInput(2160, 1856, 2.5f, folds = listOf(fold(928, 2160)))),
    Scene("split", LayoutInput(2560, 1600, 2.0f, wantSplitOrbit = true), duel = true),
)

fun main(args: Array<String>) {
    System.setProperty("java.awt.headless", "true")
    android.graphics.Typeface.installAppFonts()
    File("/tmp/hudpreview").mkdirs()
    val only = args.firstOrNull()
    for (sc in SCENES) if (only == null || only == sc.name) run(sc)
    println("done")
}

fun run(sc: Scene) {
    val plan: LayoutPlan = LayoutPlanner.plan(sc.input)
    val w = plan.windowW
    val h = plan.windowH
    val img = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
    val g = img.createGraphics()
    val canvas = Canvas(g)
    val sprites = Sprites()
    val world = WorldRenderer(sprites)
    world.density = plan.density
    val stars = Starfield()
    val hud = HudRenderer()
    val frame = HudFrame()
    val coach = TutorialCoach()
    val ss: GameSession = if (sc.duel) DuelSession() else SoloSession()
    var seed = 4242L
    ss.newRun("free", seed)
    var now = 1_000_000_000L
    val got = HashSet<String>()
    // the world keeps camera and ribbon state between frames, so every frame is drawn; off-screen ones go to a tiny canvas to keep this fast
    val tinyImg = BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB)
    val tiny = Canvas(tinyImg.createGraphics())

    fun draw(name: String, withCoach: Boolean, mut: (HudFrame) -> Unit = {}) {
        g.transform = java.awt.geom.AffineTransform()
        g.setClip(null)
        sprites.sync()
        stars.draw(canvas, w, h, now, plan.corridors[0].transform.rotation, plan.density, world.scroll(0))
        for (i in plan.corridors.indices) world.draw(canvas, plan.corridors[i], i, ss.snapshot(if (i < ss.playerCount) i else 0), 0.5f, now)
        frame.phase = ResumeGate.Phase.RUNNING
        frame.inProgress = ss.inProgress
        frame.sinceDeathMs = 0L
        frame.outcome = 0
        frame.padFlash = 0f
        frame.hideEndCards = false
        frame.nowMs = now / 1_000_000L
        frame.camX = world.camOffsetX(0)
        frame.camY = world.camOffsetY(0)
        frame.coach = if (withCoach) coach else null
        mut(frame)
        hud.draw(canvas, plan, frame, ss.snapshot(0), ss.snapshot(ss.playerCount - 1))
        ImageIO.write(img, "png", File("/tmp/hudpreview/${sc.name}_$name.png"))
        got.add(name)
        frame.coach = null
    }

    var tick = 0
    var plain = false
    for (f in 0 until 60 * 240) {
        for (k in 0 until 2) {
            val s = ss.snapshot(0)
            // a person lets go part-way into the window, so the ripples have time to show
            val tap = coach.inWindow && s.state == Sim.ORBITING && (coach.msIntoWindow >= 200f || coach.msLeftInWindow <= 12f)
            if (tap) ss.tap(0)
            ss.stepper.stepOnce(); tick++
        }
        ss.fillSnapshots()
        val s0 = ss.snapshot(0)
        now += 16_666_667L
        if (s0.state == Sim.DEAD) { seed += 1; ss.newRun("free", seed); coach.onNewRun(); continue }
        coach.update(s0, now / 1_000_000L)
        sprites.sync()
        for (i in plan.corridors.indices) world.draw(tiny, plan.corridors[i], i, ss.snapshot(if (i < ss.playerCount) i else 0), 0.5f, now)
        val st = coach.stage
        if (st == 0 && coach.hintOn && !coach.inWindow && coach.windowKnown && coach.msToWindow in 140f..260f && "a_lead" !in got) draw("a_lead", true)
        if (st == 0 && coach.inWindow && coach.msIntoWindow >= 110f && "b_ripples" !in got) draw("b_ripples", true)
        if (st >= 1 && coach.showPath && coach.pathCatch < 0 && s0.state == Sim.ORBITING && "c_path_miss" !in got) draw("c_path_miss", true)
        if (st == 1 && coach.showPath && coach.pathCatch >= 0 && "d_path_hit" !in got) draw("d_path_hit", true)
        if (st == 2 && coach.inWindow && coach.msIntoWindow >= 8f && "e_skip" !in got) draw("e_skip", true)
        if (st == 3 && coach.holding && "f_streak" !in got) draw("f_streak", true)
        if (st >= 1 && s0.score >= 3 && !plain && coach.stage < TutorialCoach.DONE) { plain = true; draw("g_plain_hud", false) }
        if (coach.complete && now / 1_000_000L - coach.stageChangedMs >= 700L && "h_complete" !in got) { draw("h_complete", true); break }
    }

    // overlays on the same posture: countdown, pause, game over (a run left to die) and the duel result
    for (kind in arrayOf("i_countdown", "j_paused")) draw(kind, false) {
        it.phase = if (kind == "i_countdown") ResumeGate.Phase.COUNTDOWN else ResumeGate.Phase.PAUSED_HOST
        it.secondsLeft = 2
        it.fractionLeft = 0.62f
    }
    seed += 1
    ss.newRun("free", seed)
    for (n in 0 until 120 * 90) {
        ss.stepper.stepOnce()
        ss.fillSnapshots()
        if (!ss.inProgress) break
    }
    ss.fillSnapshots()
    draw("k_over", false) {
        it.sinceDeathMs = 900L
        it.outcome = if (sc.duel) 1 else 0
    }
    println("${sc.name}: ${got.sorted()}")
}
