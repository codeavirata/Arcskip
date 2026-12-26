import android.content.Context
import android.graphics.Canvas
import android.view.View
import android.view.WindowInsets
import app.arcskip.engine.render.UiState
import app.arcskip.policy.FlightLog
import app.arcskip.ui.*
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/**
 * Dev-only: lays out and draws a whole menu screen of app/.../ui at 390 x 844 dp (or the size given) with the working toolkit in tools/screen-preview/toolkit, a
 * Java2D canvas and sample data, and writes /tmp/screens/<name>.png (the first screen's worth) and <name>_full.png (the whole scroll length).
 * Fonts are the app's own, animations stand still. A look at the layout, not a device screenshot.
 */
private const val DENSITY = 2f
private var wDp = 390
private var hDp = 844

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
    override var playerName = if (variant == "signed") "NovaPilot" else "Pilot-9A58"
    override fun loadBoard(scope: BoardScope, assisted: Boolean, done: (BoardPage) -> Unit) {
        val rows = listOf(BoardRow(1, "V_KESTREL", 2740, false), BoardRow(2, "F_ORION", 2720, false, founder = true), BoardRow(3, "AERO_PULSE", 2580, false), BoardRow(4, "ORBIT_HEX", 2410, false), BoardRow(7, playerName, 1090, true))
        done(if (variant == "empty") BoardPage(emptyList(), null, 0, notConnected = true) else BoardPage(rows, null, 30))
    }
    override val playGamesAvailable = variant != "banner"
    override val playGamesBoardAvailable = false
    override fun openPlayGames() {}
    override fun coachFinished() {}
    override fun startTutorial(done: () -> Unit) {}
    // "signed" has a player with a picture, "owned" one without; everyone else is signed out
    override val googleProfile = when (variant) {
        "signed" -> GoogleProfile("NovaPilot", android.graphics.drawable.PosterDrawable("/tmp/scrshim/poster.png"))
        "owned" -> GoogleProfile("NovaPilot", null)
        else -> null
    }
    override val googleSignedOut = false
    override fun googleSignIn(done: (GoogleProfile?) -> Unit) { done(null) }
    override fun shopState() = ShopState(removeAds = variant == "owned", founders = variant == "owned", removeAdsPrice = "₹199", foundersPrice = "₹499", testMode = true)
    override fun buy(removeAds: Boolean, done: (String) -> Unit) {}
    override val adPrivacyAvailable = false
    override fun openAdPrivacy(done: (Boolean) -> Unit) {}
    override fun openPrivacyPolicy() {}
    override fun restorePurchases(done: (String) -> Unit) {}
    override val adPreviewAvailable = false
    override fun previewAd(kind: AdPreview) {}
    override val bannerSpace = variant == "banner"
    override val bannerSpaceDp = app.arcskip.monetization.BannerSlot.SPACE_DP.toFloat()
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
        item("silver", "ORB", "Silver", 0, 0xFFDDE6FF.toInt(), owned = true, equipped = true),
        item("orb.ember", "ORB", "Ember", 150, 0xFFFF9A5A.toInt()),
        item("orb.nova", "ORB", "Nova", 200, 0xFFFF6ED2.toInt()),
        item("orb.founder", "ORB", "Founder Crown", 0, 0xFFFFD23C.toInt(), founder = true, style = 7),
        item("orb.ruby", "ORB", "Ruby Core", 0, 0xFFFF3B5C.toInt(), rubies = 80, style = 5),
        item("orb.fireball", "ORB", "Fireball", 0, 0xFFFF8A1E.toInt(), rubies = 110, style = 1),
        item("orb.diamond", "ORB", "Diamond", 0, 0xFFBFEFFF.toInt(), rubies = 140, style = 2),
        item("orb.prism", "ORB", "Prism", 0, 0xFFA8F0FF.toInt(), rubies = 160, style = 6),
        item("orb.neutron", "ORB", "Neutron Star", 0, 0xFF9CCBFF.toInt(), rubies = 190, style = 3),
        item("orb.starship", "ORB", "Starship", 0, 0xFF7CC8FF.toInt(), rubies = 240, style = 4),
        item("neutron_star", "ORB", "Neutron Star", 0, 0xFF38BDF8.toInt(), pro = true, style = 8, loadout = "neutron_star"),
        item("glowing_firewall", "ORB", "Glowing Firewall", 0, 0xFFF97316.toInt(), rubies = 25, style = 9, loadout = "glowing_firewall"),
        item("valkyrie_ship", "ORB", "Valkyrie Interceptor", 0, 0xFF38BDF8.toInt(), pro = true, style = 10, loadout = "valkyrie_ship"),
        item("sovereign_crown", "ORB", "Sovereign Crown", 0, 0xFFE5C17B.toInt(), founder = true, style = 11, loadout = "sovereign_crown"),
        item("solar_eclipse", "ORB", "Solar Eclipse", 0, 0xFFE5C17B.toInt(), founder = true, style = 12, loadout = "solar_eclipse"),
        item("quantum_prism", "ORB", "Quantum Prism", 0, 0xFF818CF8.toInt(), rubies = 20, style = 13, loadout = "quantum_prism"),
        item("t0", "TRAIL", "Ice", 0, 0xFF6FE7FF.toInt(), owned = true, equipped = true),
        item("pulsar_beam", "TRAIL", "Pulsar Beam", 0, 0xFF38BDF8.toInt(), pro = true, style = 1, loadout = "neutron_star"),
        item("solar_firewall", "TRAIL", "Solar Firewall", 0, 0xFFEF4444.toInt(), rubies = 25, style = 2, loadout = "glowing_firewall"),
        item("twin_afterburner", "TRAIL", "Twin Afterburner", 0, 0xFF38BDF8.toInt(), pro = true, style = 3, loadout = "valkyrie_ship"),
        item("gilded_flame", "TRAIL", "Gilded Flame", 0, 0xFFE5C17B.toInt(), founder = true, style = 4, loadout = "sovereign_crown"),
        item("accretion_warp", "TRAIL", "Accretion Warp", 0, 0xFFE5C17B.toInt(), founder = true, style = 5, loadout = "solar_eclipse"),
        item("double_helix", "TRAIL", "Double Helix", 0, 0xFF818CF8.toInt(), rubies = 20, style = 6, loadout = "quantum_prism"),
        item("g0", "GLOW", "Soft Halo", 0, 0xFF6FE7FF.toInt(), owned = true, equipped = true),
        item("magnetar_corona", "GLOW", "Magnetar Corona", 0, 0xFF38BDF8.toInt(), pro = true, style = 1, loadout = "neutron_star"),
        item("p1", "PALETTE", "Dusk", 200, 0xFF3B2A6B.toInt()),
    ), true, 0)
    override fun lockerBuy(id: String) = ""
    override fun lockerEquip(id: String) {}
    override fun lockerEquipSet(loadoutId: String) {}
    override fun lockerTrial(id: String, done: (String) -> Unit) {}
    override fun loadLeague(done: (LeagueView) -> Unit) { done(LeagueView(true, division = "Asteroid", rank = 7, total = 30, week = "50")) }
    override fun testShards() {}
}

/** The two states of a run that are drawn by the layer and not by a menu page: name to (state, score). */
private val STATES = mapOf("PAUSE" to (UiState.PAUSED to 47), "OVER" to (UiState.OVER to 47), "OVERBEST" to (UiState.OVER to 136), "OVERDUEL" to (UiState.OVER to 47))

private class Insets : WindowInsets() {
    override fun getSystemWindowInsetTop() = (28 * DENSITY).toInt()
    override fun getSystemWindowInsetBottom() = (20 * DENSITY).toInt()
}

private fun render(layer: UiLayer, w: Int, h: Int, full: Boolean, out: File, warm: Int = 0) {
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
    // the game's own sky, which is what shows behind the menus on a phone
    app.arcskip.engine.render.Starfield().draw(c, w, ph, 1_000_000_000L, 0, DENSITY)
    // live stages (the Locker) fill their trail from the clock: step it so the picture shows a trail
    for (i in 0 until warm) { android.os.SystemClock.fakeMs += 16; val tmp = Canvas(BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB).createGraphics()); layer.draw(tmp) }
    layer.draw(c)
    File(out.parent).mkdirs()
    ImageIO.write(img, "png", out)
    println("wrote ${out.path} ${w}x$ph")
}

fun main(args: Array<String>) {
    System.setProperty("java.awt.headless", "true")
    val screens = if (args.isNotEmpty() && args[0] != "all") args[0].split(",") else listOf("HOME", "HOWTO", "SETTINGS", "RANKS", "SHOP", "DAILY", "MISSIONS", "LOCKER", "SECTORS", "PAUSE", "OVER", "OVERBEST", "OVERDUEL")
    val variant = if (args.size > 1) args[1] else "default"
    if (args.size > 2) { val (a, b) = args[2].split("x").map { it.toInt() }; wDp = a; hDp = b }
    val sizeTag = if (args.size > 2) "_" + args[2] else ""
    android.graphics.Typeface.installAppFonts()
    val ctx = Context()
    ctx.resources.displayMetrics.density = DENSITY
    val w = (wDp * DENSITY).toInt()
    val h = (hDp * DENSITY).toInt()
    for (name in screens) {
        val host = FakeHost(variant)
        val store = UiStore(ctx)
        val layer = UiLayer(ctx, host, store)
        layer.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        layer.layout(0, 0, w, h)
        val ins = UiLayer::class.java.getDeclaredMethod("applyInsets", WindowInsets::class.java).apply { isAccessible = true }
        ins.invoke(layer, Insets())
        layer.onGameState(UiState.MENU, 0, 0, 0, 0, false)
        val state = STATES[name]
        if (state != null) {
            val tag = name.lowercase() + (if (variant == "default") "" else "_$variant") + sizeTag
            layer.onGameState(UiState.PLAYING, 0, 0, 0, 0, false)
            layer.onGameState(state.first, state.second, 4, if (name == "OVERDUEL") 1 else 0, 31, name == "OVERDUEL")
            render(layer, w, h, false, File("/tmp/screens/$tag.png"))
            render(layer, w, h, true, File("/tmp/screens/${tag}_full.png"))
            continue
        }
        val screenCls = Class.forName("app.arcskip.ui.UiLayer\$Screen")
        if (name == "OFFER" || name == "OFFERFAILED") { // the sign-in offer over Home
            store.best = 1090
            UiLayer::class.java.getDeclaredMethod("goto", screenCls).apply { isAccessible = true }.invoke(layer, screenCls.enumConstants.first { it.toString() == "HOME" })
            UiLayer::class.java.getDeclaredMethod("showSignInSheet", Boolean::class.javaPrimitiveType).apply { isAccessible = true }.invoke(layer, name == "OFFERFAILED")
            render(layer, w, h, false, File("/tmp/screens/${name.lowercase()}$sizeTag.png"))
            continue
        }
        val target = screenCls.enumConstants.first { it.toString() == name }
        UiLayer::class.java.getDeclaredMethod("goto", screenCls).apply { isAccessible = true }.invoke(layer, target)
        if (variant.startsWith("set")) UiLayer::class.java.getDeclaredField("lockerIdx").apply { isAccessible = true }.setInt(layer, variant.substring(3).toInt())
        val tag = name.lowercase() + (if (variant == "default") "" else "_$variant") + sizeTag
        val warm = if (name == "LOCKER") 40 else 0
        UiLayer::class.java.getDeclaredMethod("goto", screenCls).apply { isAccessible = true }.invoke(layer, target)
        render(layer, w, h, false, File("/tmp/screens/$tag.png"), warm)
        render(layer, w, h, true, File("/tmp/screens/${tag}_full.png"))
    }
}
