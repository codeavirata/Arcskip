import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import app.arcskip.design.GlassDrawable
import app.arcskip.design.Theme
import app.arcskip.ui.GlowButton
import app.arcskip.ui.HomeArt
import app.arcskip.ui.HowToArt
import app.arcskip.ui.Icon
import app.arcskip.ui.IconView
import app.arcskip.ui.LockerStage
import app.arcskip.ui.Meter
import app.arcskip.ui.OrbThumb
import app.arcskip.ui.PillTag
import app.arcskip.ui.Bar
import app.arcskip.ui.DiamondBadge
import app.arcskip.ui.MedalDot
import app.arcskip.ui.RUBY_RED
import app.arcskip.ui.currencyPill
import app.arcskip.ui.RoundButton
import app.arcskip.ui.SectorRow
import app.arcskip.ui.SectorTrack
import app.arcskip.ui.SegBar
import app.arcskip.ui.Tile
import app.arcskip.ui.Ui
import app.arcskip.ui.Wordmark
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/** Dev-only: a component sheet of the custom-drawn views of the Phase 3 screens, drawn by their own onDraw through the Java2D shim. */
private const val DENSITY = 2.625f
private const val PAGE_DP = 411

private lateinit var g: Canvas
private var y = 0f
private lateinit var ctx: Context
private val cap = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Ui.NUMBERS; textSize = 10f * DENSITY; color = Theme.SECONDARY; letterSpacing = 0.14f }

private fun dp(v: Float) = v * DENSITY

private fun section(name: String) {
    y += dp(18f)
    g.drawText(name.uppercase(), dp(20f), y, cap)
    y += dp(10f)
}

/** Measures [v] to [wDp] (and [hDp] when it does not size itself), draws it at ([xDp], current y) and returns its height in px. */
private fun place(v: View, xDp: Float, wDp: Float, hDp: Float = 0f): Float {
    val wpx = (wDp * DENSITY).toInt()
    v.__measure(wpx)
    val w = if (v.__mw() > 0) v.__mw() else wpx
    val h = if (v.__mh() > 0) v.__mh() else (hDp * DENSITY).toInt()
    v.__layout(w, h)
    v.__attach()
    g.save()
    g.translate(dp(xDp), y)
    v.__draw(g)
    g.restore()
    return h.toFloat()
}

private fun row(vararg items: Triple<View, Float, Float>, gapDp: Float = 8f, xDp: Float = 20f) {
    var x = xDp
    var tall = 0f
    for ((v, w, h) in items) {
        tall = maxOf(tall, place(v, x, w, h))
        x += w + gapDp
    }
    y += tall + dp(10f)
}

fun main() {
    System.setProperty("java.awt.headless", "true")
    ctx = Context()
    ctx.resources.displayMetrics.density = DENSITY
    val w = (PAGE_DP * DENSITY).toInt()
    val hTotal = 9000
    val img = BufferedImage(w, hTotal, BufferedImage.TYPE_INT_ARGB)
    val g2 = img.createGraphics()
    g = Canvas(g2)
    // the void
    val bg = Paint(Paint.ANTI_ALIAS_FLAG)
    bg.color = Theme.VOID_EDGE
    g.drawRect(0f, 0f, w.toFloat(), hTotal.toFloat(), bg)
    bg.shader = RadialGradient(w / 2f, hTotal * 0.06f, w * 1.3f, intArrayOf(Theme.VOID_CENTRE, Theme.VOID_EDGE), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
    g.drawRect(0f, 0f, w.toFloat(), hTotal.toFloat(), bg)

    val full = PAGE_DP - 40f
    section("Wordmark and home emblem")
    row(Triple(Wordmark(ctx), full, 62f))
    row(Triple(HomeArt(ctx), full, 210f))

    section("Buttons: primary, accent, secondary, prestige, ghost")
    row(Triple(GlowButton(ctx, "PLAY", GlowButton.Kind.PRIMARY, Icon.PLAY), full, 0f))
    row(Triple(GlowButton(ctx, "CONTINUE 1/3 · 5 RUBIES", GlowButton.Kind.PRIMARY, Icon.RUBY, "You have 120"), full, 0f))
    row(Triple(GlowButton(ctx, "CONTINUE 1/3", GlowButton.Kind.ACCENT, Icon.AD, "Watch a short video"), full, 0f))
    row(Triple(GlowButton(ctx, "DAILY SEED", GlowButton.Kind.SECONDARY, Icon.CALENDAR), 180f, 0f), Triple(GlowButton(ctx, "DUEL", GlowButton.Kind.SECONDARY, Icon.DUEL), 183f, 0f))
    row(Triple(GlowButton(ctx, "FOUNDER'S PACK", GlowButton.Kind.PRESTIGE, Icon.CROWN), full, 0f))
    row(Triple(GlowButton(ctx, "+500 TEST SHARDS", GlowButton.Kind.GHOST), full, 0f))
    row(Triple(GlowButton(ctx, "UNLOCK", GlowButton.Kind.PRIMARY, Icon.GEM, "600 shards").also { it.dimmed = true }, full, 0f))
    // a guard just armed: the sweep at its start (the shim clock stands still)
    row(Triple(GlowButton(ctx, "CONTINUE 2/3 · 15 RUBIES", GlowButton.Kind.ACCENT, Icon.RUBY).also { it.armGuard(600L) }, full, 0f))

    section("Round buttons and icons")
    val icons = listOf(Icon.HOME, Icon.TROPHY, Icon.SHARE, Icon.GEAR, Icon.HELP, Icon.MUSIC, Icon.SPEAKER_OFF, Icon.BACK)
    row(*icons.map { Triple<View, Float, Float>(RoundButton(ctx, it, 44f), 44f, 44f) }.toTypedArray(), gapDp = 6f)
    row(Triple(RoundButton(ctx, Icon.PLAY, 56f, true), 56f, 56f), Triple(RoundButton(ctx, Icon.CLOSE, 56f), 56f, 56f))
    val all = Icon.values().toList()
    row(*all.take(8).map { Triple<View, Float, Float>(IconView(ctx, it), 40f, 40f) }.toTypedArray(), gapDp = 5f)
    row(*all.drop(8).take(8).map { Triple<View, Float, Float>(IconView(ctx, it), 40f, 40f) }.toTypedArray(), gapDp = 5f)
    row(*all.drop(16).take(8).map { Triple<View, Float, Float>(IconView(ctx, it), 40f, 40f) }.toTypedArray(), gapDp = 5f)
    row(*all.drop(24).map { Triple<View, Float, Float>(IconView(ctx, it), 40f, 40f) }.toTypedArray(), gapDp = 5f)

    section("Home tiles, tabs, tags, meters")
    row(
        Triple(Tile(ctx, Icon.TROPHY, "Ranks", Ui.ACCENT), 85f, 0f), Triple(Tile(ctx, Icon.TARGET, "Missions", Ui.ACCENT, badge = 1), 85f, 0f),
        Triple(Tile(ctx, Icon.LOCKER, "Locker", Ui.ACCENT), 85f, 0f), Triple(Tile(ctx, Icon.BAG, "Shop", Ui.ACCENT), 85f, 0f), gapDp = 7f,
    )
    row(Triple(SegBar(ctx, listOf("MAIN BOARD", "ASSISTED"), 0, SegBar.Style.SOLID) {}, full, 0f))
    row(Triple(SegBar(ctx, listOf("TODAY", "WEEK", "ALL TIME"), 1, SegBar.Style.OUTLINE) {}, full, 0f))
    row(Triple(SegBar(ctx, listOf("1", "2", "3", "4", "5"), 2, SegBar.Style.PILL) {}, full, 0f))
    row(Triple(SegBar(ctx, listOf("ORBS", "TRAILS", "GLOWS", "PALETTES"), 1, SegBar.Style.UNDERLINE) {}, full, 0f))
    row(Triple(PillTag(ctx, "Legacy", Ui.GOLD, filled = true), 60f, 0f), Triple(PillTag(ctx, "Assisted  ·  1 continue", Ui.AMBER, sizeSp = 9f), 150f, 0f), Triple(PillTag(ctx, "Equipped", Ui.ACCENT, filled = true, sizeSp = 11f), 90f, 0f))
    row(Triple(Meter(ctx, 3, 10), full, 0f))
    row(Triple(Meter(ctx, 10, 10), full, 0f))
    row(Triple(SectorTrack(ctx, 14, 0.45f), full, 0f))

    section("Sector rows")
    row(Triple(SectorRow(ctx, "13", "Rotors and hazards", 5200, SectorRow.REACHED, 2), full, 0f))
    row(Triple(SectorRow(ctx, "14", "Faster rotors", 6100, SectorRow.BEST, 3), full, 0f))
    row(Triple(SectorRow(ctx, "15", "Narrow rotor gaps", 7000, SectorRow.AHEAD), full, 0f))
    row(Triple(SectorRow(ctx, "21", "Comets in pairs", 12000, SectorRow.LOCKED), full, 0f))

    section("Currency pills, diamond badges, medals, bars")
    row(Triple<View, Float, Float>(currencyPill(ctx, Icon.GEM, Ui.ACCENT, 1250, "Star Shards"), 110f, 0f), Triple<View, Float, Float>(currencyPill(ctx, Icon.RUBY, RUBY_RED, 12, "Rubies"), 90f, 0f), gapDp = 8f)
    row(Triple<View, Float, Float>(DiamondBadge(ctx, "07", Ui.ACCENT, true), 38f, 38f), Triple<View, Float, Float>(DiamondBadge(ctx, "14", Ui.GOLD, true), 38f, 38f), Triple<View, Float, Float>(DiamondBadge(ctx, "21", Ui.DIM, false), 38f, 38f), Triple<View, Float, Float>(MedalDot(ctx, 3, 18f), 18f, 18f), Triple<View, Float, Float>(MedalDot(ctx, 1, 18f), 18f, 18f), gapDp = 12f)
    row(Triple(Bar(ctx, 0.62f, Ui.ACCENT, true), full, 0f))

    section("Locker stage")
    row(Triple(LockerStage(ctx, "ORB", 3, 0xFFE5C17B.toInt(), 0.5f), full, 150f))
    row(Triple(LockerStage(ctx, "TRAIL", 4, 0xFF38BDF8.toInt(), 0.5f), full, 150f))
    row(Triple(LockerStage(ctx, "GLOW", 2, 0xFFF1F5F9.toInt(), 0.5f), full, 150f))
    row(Triple(LockerStage(ctx, "PALETTE", 0, 0xFF3B2A6B.toInt(), 0.5f), full, 150f))

    section("Orb thumbs: owned, selected, locked, legacy")
    row(
        Triple(OrbThumb(ctx, 0xFF38BDF8.toInt(), false, false, "Ion orb", 1), 112f, 0f), Triple(OrbThumb(ctx, 0xFFF1F5F9.toInt(), true, false, "Bone orb", 2), 112f, 0f), Triple(OrbThumb(ctx, 0xFFEF4444.toInt(), false, true, "Locked orb", 3), 112f, 0f), gapDp = 7f,
    )
    row(
        Triple(OrbThumb(ctx, 0xFFE5C17B.toInt(), false, false, "Crown orb", 4, true), 112f, 0f), Triple(OrbThumb(ctx, 0xFF818CF8.toInt(), false, false, "Flame trail", 5, false, "TRAIL"), 112f, 0f), Triple(OrbThumb(ctx, 0xFF22D3EE.toInt(), true, false, "Halo glow", 3, false, "GLOW"), 112f, 0f), gapDp = 7f,
    )

    section("Glass borders: default, active, gold")
    for (b in listOf(GlassDrawable.Border.DEFAULT, GlassDrawable.Border.ACTIVE, GlassDrawable.Border.GOLD)) {
        val gd = GlassDrawable(DENSITY, b)
        gd.setBounds(dp(20f).toInt(), y.toInt(), dp(20f + full).toInt(), (y + dp(56f)).toInt())
        gd.draw(g)
        g.drawText(b.name, dp(36f), y + dp(32f), cap)
        y += dp(66f)
    }

    section("How to play scenes")
    row(*(0..4).map { Triple<View, Float, Float>(HowToArt(ctx, it), 64f, 0f) }.take(4).toTypedArray(), gapDp = 12f)
    row(Triple(HowToArt(ctx, 4), 64f, 0f))

    val used = (y + dp(24f)).toInt().coerceAtMost(hTotal)
    val out = img.getSubimage(0, 0, w, used)
    File("/tmp/uipreview").mkdirs()
    ImageIO.write(out, "png", File("/tmp/uipreview/sheet.png"))
    println("wrote /tmp/uipreview/sheet.png ${w}x$used")
}
