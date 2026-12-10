import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.View
import android.view.WindowInsets
import app.arcskip.design.Theme
import app.arcskip.engine.render.UiState
import app.arcskip.policy.FlightLog
import app.arcskip.ui.*
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/**
 * Dev-only: lays out and draws a whole menu screen of app/.../ui at 390 x 844 dp with the working toolkit in engine/render/preview/toolkit, a
 * Java2D canvas and sample data, and writes /tmp/screens/<name>.png (the first screen's worth) and <name>_full.png (the whole scroll length).
 * Fonts are the closest installed ones (Inter, DejaVu Sans Mono), animations stand still. A look at the layout, not a device screenshot.
 */
private const val DENSITY = 2f
private const val W_DP = 390
private const val H_DP = 844

class FakeHost(val variant: String) : UiLayer.Host {
    private fun item(id: String, kind: String, name: String, price: Int, argb: Int, owned: Boolean = false, equipped: Boolean = false, founder: Boolean = false, rubies: Int = 0, style: Int = 0, pro: Boolean = false, loadout: String = "") =
        LockerItem(id, kind, name, price, argb, owned, equipped, 0, founder, canBuy = !owned && rubies == 0 && !founder && !pro, canTrial = !owned, rubies = rubies, canBuyRubies = false, style = style, pro = pro, loadout = loadout)
    override fun play() {}
    override fun duel() {}
    override fun resume() {}
    override fun restart() {}
    override fun toMenu() {}
    override fun setHand(left: Boolean) {}
    override val duelAvailable = false
    override var playerName = "Pilot-9A58"
    override fun loadBoard(scope: BoardScope, assisted: Boolean, done: (BoardPage) -> Unit) {
        val rows = listOf(BoardRow(1, "V_KESTREL", 2740, false), BoardRow(2, "F_ORION", 2720, false, founder = true), BoardRow(3, "AERO_PULSE", 2580, false), BoardRow(4, "ORBIT_HEX", 2410, false), BoardRow(7, "Pilot-9A58", 1090, true))
        done(if (variant == "empty") BoardPage(emptyList(), null, 0, notConnected = true) else BoardPage(rows, null, 30))
    }
    override val playGamesAvailable = false
    override fun openPlayGames() {}
    override fun coachFinished() {}
    override fun startTutorial(done: () -> Unit) {}
    override fun googleName(done: (String?) -> Unit) { done(null) }
    override fun shopState() = ShopState(removeAds = variant == "owned", founders = variant == "owned", removeAdsPrice = "₹199", foundersPrice = "₹499", testMode = true)
    override fun buy(removeAds: Boolean, done: (String) -> Unit) {}
    override fun restorePurchases(done: (String) -> Unit) {}
    override val adPreviewAvailable = false
    override fun previewAd(kind: AdPreview) {}
    override val bannerSpace = variant == "banner"
    override fun reviveAvailable(score: Int, previousBest: Int) = true
    override fun watchAdToContinue(done: (Boolean) -> Unit) {}
    override fun continuesLeft() = 3
    override fun videoContinueOffered() = true
    override fun continuesUsed() = 0
    override fun canPayContinue() = false
    override val continueShardCost = 0
    override fun payToContinue() = false
    override fun isPro() = variant == "owned"
    override fun founderSince(): String? = if (variant == "owned") "07.12.2026" else null
    override fun runReport(): RunReport? = null
    override fun flightLog() = FlightLog()
    override fun canPayContinueRubies() = false
    override val continueRubyCost = 5
    override fun payToContinueRubies() = false
    override val rubies = 0L
    override fun rubyState() = RubyState(0, 0, 2, false, 100)
    override fun exchangeRubies() = ""
    override fun lockerBuyRubies(id: String) = ""
    override fun rubyPacks() = listOf(RubyPack("r25", 25, "₹49"), RubyPack("r75", 75, "₹129"), RubyPack("r200", 200, "₹299"))
    override fun grantRubies(events: List<Pair<String, Long>>) {}
    override fun buyRubyPack(productId: String, done: (String) -> Unit) {}
    override fun leaveGameOver(retry: Boolean) {}
    override fun share(score: Int) {}
    override fun shareApp() = 10
    override val feedbackAvailable = false
    override fun sendFeedback(stars: Int, comment: String, done: (Boolean) -> Unit) {}
    override fun openPlayListing() {}
    override var soundOn = true
    override var musicOn = true
    override var muteAll = false
    override val runIsDaily = false
    override val runIsPractice = false
    override fun dailyView() = DailyView("2026-12-10", "10.12.2026", DailyView.FREE, 0, 1, 5, 0, true)
    override fun playDaily(practice: Boolean) = true
    override fun buyDailyAttempt(done: (String) -> Unit) {}
    override val shards = 0L
    override fun missions() = listOf(
        MissionRow(0, "Score 25 in one run", 25, 25, 50, done = true, claimed = false, boosted = false, canBoost = true),
        MissionRow(1, "Play 5 runs", 3, 5, 25, done = false, claimed = false, boosted = false, canBoost = false),
        MissionRow(2, "Score 70 points in total", 18, 70, 45, done = false, claimed = false, boosted = false, canBoost = false),
    )
    override fun claimMission(index: Int, boost: Boolean, done: (String) -> Unit) {}
    override fun runShards(score: Int) = score / 10
    override fun locker() = LockerState(0, listOf(
        item("silver", "ORB", "Silver", 0, 0xFFE2E8F0.toInt(), owned = true, equipped = true),
        item("copper", "ORB", "Copper", 300, 0xFFD97706.toInt()),
        item("violet", "ORB", "Violet", 450, 0xFF8B5CF6.toInt()),
        item("crown", "ORB", "Sovereign Crown", 0, 0xFFE5C17B.toInt(), founder = true, style = 9),
        item("ruby", "ORB", "Firewall", 0, 0xFFEF4444.toInt(), rubies = 25, style = 3),
        item("neutron", "ORB", "Neutron Star", 0, 0xFF38BDF8.toInt(), pro = true, style = 5),
        item("t1", "TRAIL", "Ion", 200, 0xFF38BDF8.toInt()),
        item("g1", "GLOW", "Halo", 200, 0xFF22D3EE.toInt()),
        item("p1", "PALETTE", "Dusk", 200, 0xFF3B2A6B.toInt()),
    ), true, 0)
    override fun lockerBuy(id: String) = ""
    override fun lockerEquip(id: String) {}
    override fun lockerEquipSet(loadoutId: String) {}
    override fun lockerTrial(id: String, done: (String) -> Unit) {}
    override fun loadLeague(done: (LeagueView) -> Unit) { done(LeagueView(true, division = "Asteroid", rank = 7, total = 30, week = "50")) }
    override fun testShards() {}
}

private class Insets : WindowInsets() {
    override fun getSystemWindowInsetTop() = (28 * DENSITY).toInt()
    override fun getSystemWindowInsetBottom() = (20 * DENSITY).toInt()
}

private fun render(layer: UiLayer, w: Int, h: Int, full: Boolean, out: File) {
    var ph = h
    layer.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
    layer.layout(0, 0, w, h)
    if (full) {
        // a page scrolls inside a fixed header and footer: grow the window by what the body overflows, so the whole page shows (pages that
        // size themselves from the window height, like the Locker stage, get a taller stage too)
        val sv = UiLayer::class.java.getDeclaredField("pageScroll").apply { isAccessible = true }.get(layer) as? android.widget.ScrollView
        val body = sv?.getChildAt(0)
        if (sv != null && body != null && sv.visibility == View.VISIBLE) {
            val extra = body.measuredHeight - sv.measuredHeight
            if (extra > 0) {
                ph = h + extra
                // twice: the first pass makes the layer rebuild its page for the new size, the second lays the new page out
                repeat(2) {
                    layer.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(ph, View.MeasureSpec.EXACTLY))
                    layer.layout(0, 0, w, ph)
                }
            }
        }
    }
    layer.dispatchAttached()
    val img = BufferedImage(w, ph, BufferedImage.TYPE_INT_ARGB)
    val g2 = img.createGraphics()
    val c = Canvas(g2)
    val bg = Paint(Paint.ANTI_ALIAS_FLAG)
    bg.color = Theme.VOID_EDGE
    c.drawRect(0f, 0f, w.toFloat(), ph.toFloat(), bg)
    bg.shader = RadialGradient(w / 2f, ph * 0.3f, w * 1.2f, intArrayOf(Theme.VOID_CENTRE, Theme.VOID_EDGE), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
    c.drawRect(0f, 0f, w.toFloat(), ph.toFloat(), bg)
    layer.draw(c)
    File(out.parent).mkdirs()
    ImageIO.write(img, "png", out)
    println("wrote ${out.path} ${w}x$ph")
}

fun main(args: Array<String>) {
    System.setProperty("java.awt.headless", "true")
    val screens = if (args.isNotEmpty() && args[0] != "all") args[0].split(",") else listOf("HOME", "HOWTO", "SETTINGS", "RANKS", "SHOP", "DAILY", "MISSIONS", "LOCKER", "SECTORS")
    val variant = if (args.size > 1) args[1] else "default"
    val ctx = Context()
    ctx.resources.displayMetrics.density = DENSITY
    val w = (W_DP * DENSITY).toInt()
    val h = (H_DP * DENSITY).toInt()
    for (name in screens) {
        val host = FakeHost(variant)
        val store = UiStore(ctx)
        val layer = UiLayer(ctx, host, store)
        layer.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        layer.layout(0, 0, w, h)
        val ins = UiLayer::class.java.getDeclaredMethod("applyInsets", WindowInsets::class.java).apply { isAccessible = true }
        ins.invoke(layer, Insets())
        layer.onGameState(UiState.MENU, 0, 0, 0, 0, false)
        val screenCls = Class.forName("app.arcskip.ui.UiLayer\$Screen")
        val target = screenCls.enumConstants.first { it.toString() == name }
        UiLayer::class.java.getDeclaredMethod("goto", screenCls).apply { isAccessible = true }.invoke(layer, target)
        val tag = name.lowercase() + (if (variant == "default") "" else "_$variant")
        render(layer, w, h, false, File("/tmp/screens/$tag.png"))
        render(layer, w, h, true, File("/tmp/screens/${tag}_full.png"))
    }
}
