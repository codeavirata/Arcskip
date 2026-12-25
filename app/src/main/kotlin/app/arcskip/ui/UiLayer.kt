package app.arcskip.ui

import android.animation.ValueAnimator
import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.util.TypedValue
import android.view.WindowInsets
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import app.arcskip.BuildConfig
import app.arcskip.design.GlassDrawable
import app.arcskip.design.Theme
import app.arcskip.engine.render.UiState
import app.arcskip.policy.Economy
import app.arcskip.policy.RUBY_TAP_GUARD_MS
import app.arcskip.policy.SectorBook
import app.arcskip.sim.Tuning

/**
 * Every screen that is not the game itself: Home, Ranks, Shop, Settings, How to play, and the Pause and Game Over cards, in the "Orbit"
 * style (see [Ui]). Plain Android views over the game surface, so text, buttons and scrolling behave like the rest of the phone. It never touches
 * the sim: it is told what state the game is in ([onGameState], on the UI thread) and calls back through [Host].
 *
 * Finding your way: Missions, Locker, Home, Ranks and Shop are the five tabs of the bar at the bottom ([TABS]). Every other page is opened from
 * one of them, shows a Back arrow instead of the bar, and goes back to the page it was opened from.
 *
 * While the game is being played the whole layer is GONE, so every touch reaches the game view.
 */
class UiLayer(ctx: Context, private val host: Host, private val store: UiStore) : FrameLayout(ctx) {
    interface Host {
        fun play()
        fun duel()
        fun resume()
        fun restart()
        fun toMenu()
        fun setHand(left: Boolean)
        val duelAvailable: Boolean

        // Ranks
        var playerName: String
        fun loadBoard(scope: BoardScope, assisted: Boolean, done: (BoardPage) -> Unit)
        /** Google sign-in can be offered (Play Games has its project id). */
        val playGamesAvailable: Boolean
        /** Google's own leaderboard screen can be opened (the board id is set as well). */
        val playGamesBoardAvailable: Boolean
        fun openPlayGames()
        /** The guided first run was played through to its last step (not skipped): the place for its one-time reward. */
        fun coachFinished()
        /** Starts the playable four-stage tutorial over a fresh practice run (nothing recorded, no ads, no missions). [done] runs on the UI thread once, after "Calibration Complete". */
        fun startTutorial(done: () -> Unit)
        /** The signed-in Google Play Games player as last known, or null when nobody is signed in (or Google has not answered yet). */
        val googleProfile: GoogleProfile?
        /** Google was asked at launch and answered that nobody is signed in, so the game may offer it. False until it answers. */
        val googleSignedOut: Boolean
        /** Opens Google's sign-in for Play Games; answers the player on the main thread, or null when they did not sign in. */
        fun googleSignIn(done: (GoogleProfile?) -> Unit)

        // Shop and ads
        fun shopState(): ShopState
        fun buy(removeAds: Boolean, done: (String) -> Unit)
        fun restorePurchases(done: (String) -> Unit)
        /** True where the player must be able to change the choice made in Google's ad consent message. */
        val adPrivacyAvailable: Boolean
        fun openAdPrivacy(done: (Boolean) -> Unit)
        /** Opens the privacy policy in the browser. Google Play requires a link to it inside the app. */
        fun openPrivacyPolicy()
        val adPreviewAvailable: Boolean
        fun previewAd(kind: AdPreview)
        /** True when a banner ad takes the bottom of the menu screens, so the content leaves room for it. */
        val bannerSpace: Boolean
        /** How tall that room is, in dp: the banner, the gap above it and the edge below it. */
        val bannerSpaceDp: Float

        /** A solo run just ended: true when the Continue (watch an ad, keep playing) button should be offered. [previousBest] is the best before this run. */
        fun reviveAvailable(score: Int, previousBest: Int): Boolean
        fun watchAdToContinue(done: (Boolean) -> Unit)
        /** Continues this run may still use, counting the one on offer (1 to 3 while an offer is open). */
        fun continuesLeft(): Int
        /** The offer includes the rewarded video (not just Rubies). */
        fun videoContinueOffered(): Boolean
        /** Continues already used in this run (0 to 2 while an offer is open); the result card marks a run that used any. */
        fun continuesUsed(): Int
        /** True when the offer on screen is the last one of the run and the player has the Star Shards to pay for it. */
        fun canPayContinue(): Boolean
        /** Star Shards the last continue costs. */
        val continueShardCost: Int
        /** Pays for the offered continue with Star Shards and revives. False when it cannot be paid now. */
        fun payToContinue(): Boolean
        /** Any offered continue can be paid in Rubies when the player has them. The run still counts as assisted. */
        /** Pro is owned (it is the "remove ads" product, sold as ArcSkip Pro). */
        fun isPro(): Boolean
        /** "07.12.2026" when the Founder's Pack is owned, else null. */
        fun founderSince(): String?
        /** What the run that just ended did; null before the first. */
        fun runReport(): RunReport?
        fun flightLog(): app.arcskip.policy.FlightLog
        fun canPayContinueRubies(): Boolean
        val continueRubyCost: Int
        fun payToContinueRubies(): Boolean

        // Rubies
        val rubies: Long
        fun rubyState(): RubyState
        /** Exchanges 100 Star Shards for 1 Ruby (two a day). Returns a short message. */
        fun exchangeRubies(): String
        fun lockerBuyRubies(id: String): String
        fun rubyPacks(): List<RubyPack>
        /** Free Rubies earned by a finished run (first gold in a world, a finished world, a Daily streak week): (event id, rubies), idempotent by id. */
        fun grantRubies(events: List<Pair<String, Long>>)
        fun buyRubyPack(productId: String, done: (String) -> Unit)
        /** The player leaves the game-over card for a new run ([retry]) or the menu: the place for an interstitial. */
        fun leaveGameOver(retry: Boolean)
        fun share(score: Int)
        /** Opens the system share sheet with a general invitation (Settings). A first share each day pays a few Star Shards; the message says how many (0 when taken). */
        fun shareApp(): Int
        val feedbackAvailable: Boolean
        /** Private feedback to the developer. Never rewarded. [done] gets whether it was stored. */
        fun sendFeedback(stars: Int, comment: String, done: (Boolean) -> Unit)
        /** Opens the app's Google Play page. */
        fun openPlayListing()

        // Sound
        var soundOn: Boolean
        var musicOn: Boolean
        /** The speaker button: silences effects and music together, without touching the two settings. */
        var muteAll: Boolean

        // Daily Seed
        /** True while the run on screen (or just finished) is a Daily Seed run. */
        val runIsDaily: Boolean
        /** True while the Daily run on screen is practice, which counts for nothing. */
        val runIsPractice: Boolean
        fun dailyView(): DailyView
        /** Starts today's Daily Seed ([practice] = no attempt used, no rewards). False when no attempt is left. */
        fun playDaily(practice: Boolean): Boolean
        fun buyDailyAttempt(done: (String) -> Unit)

        // Missions and Star Shards
        val shards: Long
        fun missions(): List<MissionRow>
        fun claimMission(index: Int, boost: Boolean, done: (String) -> Unit)
        /** Star Shards the run that just ended is worth (0 for a practice run). */
        fun runShards(score: Int): Int

        // Locker
        fun locker(): LockerState
        fun lockerBuy(id: String): String
        fun lockerEquip(id: String)
        fun lockerEquipSet(loadoutId: String)
        fun lockerTrial(id: String, done: (String) -> Unit)

        // Weekly league
        fun loadLeague(done: (LeagueView) -> Unit)

        /** Test builds only: adds Star Shards so the Locker can be reviewed. */
        fun testShards()
    }

    private enum class Screen { HOME, HOWTO, SETTINGS, RANKS, SHOP, DAILY, MISSIONS, LOCKER, SECTORS, PILOT }

    private val trail = ArrayList<Screen>() // the pages under the one on show, for Back; empty on a tab
    private val scroll = ScrollView(ctx)
    private val holder = FrameLayout(ctx)
    private val scrim = View(ctx)
    private var kind = PLAYING
    private var screen = Screen.HOME
    private var boardScope = BoardScope.ALL
    /** The Ranks screen shows the board of runs that used a continue instead of the main one. */
    private var boardAssisted = false
    private var panelWidth = 0
    private var compact = false // a short window (small phone, landscape, split screen): smaller logo and tiles so the Home screen fits without scrolling
    private var counter: ValueAnimator? = null
    private var pausedScore = 0
    private var pausedStreak = 0
    private var openAfterMenu: Screen? = null // a screen to land on when the game reports the menu (set by Game Over's Ranks button)
    private var instant = false // the next screen swap skips the fade (flicking through the orbs)
    private var lockerKind = "ORB"
    private var lockerIdx = -1 // the orb on show in the Orbs screen; -1 picks the first one you can unlock, else the one you wear
    private val book = SectorBook(Tuning.TIER_FROM)
    private var sectorWorld = -1 // the world on show in the Sectors screen; -1 picks the one you are in
    private var heldRun: IntArray? = null // a run whose Game Over card offers a continue: score, streak, daily, practice, continues used. Recorded when the offer is settled
    private var modal: View? = null // the pilot-name sheet over the current page, when open
    private val pageHost = LinearLayout(ctx) // the pages: a fixed header, a body that scrolls and an optional bar at the bottom
    private var pageScroll: ScrollView? = null
    private var pageHeader: View? = null
    private var pageBottom: FrameLayout? = null
    private var pageBodyWrap: FrameLayout? = null
    private var pageNav: View? = null
    private var pageOnShow: Page? = null
    private var shownScreen: Screen? = null // what [pageScroll] holds, so building the same page again keeps its place
    private var insetL = 0
    private var insetT = 0
    private var insetR = 0
    private var insetB = 0
    private var shopNoteHidden = false // the test-mode note on the Shop page was dismissed
    private var pledgeOpen = false // the Fair Play Pledge at the foot of the Shop is unfolded
    private var googleBusy = false // Google's sign-in is open
    private var signInSheet: View? = null // the last sign-in offer; it is open while it is also [modal]
    private var googleFailed = false // the last try to sign in did not finish; the card says so until the next try
    private var token = 0 // bumped on every screen change so a late network answer cannot draw onto the wrong screen

    init {
        addView(scrim, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        scroll.isFillViewport = true
        scroll.isVerticalScrollBarEnabled = false
        scroll.overScrollMode = OVER_SCROLL_NEVER
        // WRAP_CONTENT (stretched to the window by isFillViewport when the card is shorter): a tall card then scrolls instead of spilling off both edges
        scroll.addView(holder, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        pageHost.orientation = LinearLayout.VERTICAL
        pageHost.visibility = GONE
        addView(pageHost, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        visibility = GONE
        isClickable = true // while a card is up, touches must not reach the game underneath
        scrim.isClickable = true
        setOnApplyWindowInsetsListener { _, insets -> applyInsets(insets); insets }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        requestApplyInsets() // the first screen is built before the insets arrive; this makes sure it is laid out inside them
    }

    @Suppress("DEPRECATION")
    private fun applyInsets(i: WindowInsets) {
        val l = maxOf(i.systemWindowInsetLeft, Ui.dp(context, 16f))
        val t = maxOf(i.systemWindowInsetTop, Ui.dp(context, 20f))
        val r = maxOf(i.systemWindowInsetRight, Ui.dp(context, 16f))
        val b = maxOf(i.systemWindowInsetBottom, Ui.dp(context, 16f))
        scroll.setPadding(l, t, r, b)
        insetL = i.systemWindowInsetLeft
        insetT = maxOf(i.systemWindowInsetTop, Ui.dp(context, 12f))
        insetR = i.systemWindowInsetRight
        insetB = maxOf(i.systemWindowInsetBottom, Ui.dp(context, 8f))
        applyPageInsets()
    }

    /** Fits the page on show to the system bars: the header under the status bar, the bottom bar (or the end of the list) above the navigation bar. */
    private fun applyPageInsets() {
        pageHost.setPadding(insetL, 0, insetR, 0)
        pageHeader?.setPadding(0, insetT, 0, 0)
        // the lowest bar takes the navigation bar's height; with a banner below it, the banner's room already covers it
        val low = if (host.bannerSpace) 0 else insetB
        pageNav?.setPadding(0, 0, 0, low)
        pageBottom?.setPadding(0, 0, 0, if (pageNav == null) low else 0)
        pageBodyWrap?.setPadding(0, 0, 0, if (pageBottom == null && pageNav == null) low else 0)
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        panelWidth = minOf(w - Ui.dp(context, 40f), Ui.dp(context, 400f))
        val hDp = h / resources.displayMetrics.density
        compact = hDp < 700f
        for (i in 0 until holder.childCount) {
            val c = holder.getChildAt(i)
            (c.layoutParams as LayoutParams).width = panelWidth
            c.requestLayout()
        }
        if (ow > 0 && (w != ow || h != oh) && visibility == VISIBLE) {
            // a page is built for one window size (its width and the height of the Locker stage): a turn or an unfold builds it again. The
            // result of a run is only fitted to the new width: building it records the run, which must happen once.
            if (kind == MENU) {
                val offering = modal != null && modal === signInSheet && !googleBusy
                instant = true
                goto(screen)
                if (offering) showSignInSheet()
            } else if (kind == OVER) fitPage()
        }
    }

    // ---- state from the game (UI thread) -------------------------------------------------------------------------

    /** [outcome]: 0 solo or undecided, 1 P1 won, 2 P2 won, 3 draw. [score2] is the second player's score in a duel. */
    fun onGameState(state: Int, score: Int, streak: Int, outcome: Int, score2: Int, duel: Boolean) {
        if (state == kind && state != OVER) return
        val was = kind
        kind = state
        counter?.cancel()
        token++
        closeModal()
        when (state) {
            PLAYING -> visibility = GONE
            MENU -> {
                settleHeld()
                dimBackground(false)
                val target = openAfterMenu ?: Screen.HOME
                openAfterMenu = null
                trail.clear()
                screen = Screen.HOME
                shownScreen = null
                goto(target)
                offerSignIn()
            }
            PAUSED -> {
                dimBackground(true)
                pausedScore = score
                pausedStreak = streak
                show(buildPause(score, streak))
            }
            OVER -> {
                if (was == OVER) return
                dimBackground(true)
                showPage(buildOver(score, streak, outcome, score2, duel))
            }
        }
    }

    private fun dimBackground(on: Boolean) {
        scrim.setBackgroundColor(if (on) Theme.alpha(Theme.VOID_EDGE, if (kind == OVER) 0.90f else 0.80f) else Color.TRANSPARENT)
    }

    /** The next time the game reports the menu, land on the Daily Seed screen (a Daily run's Retry and Restart go there). */
    fun openDailyAfterMenu() { openAfterMenu = Screen.DAILY }

    /** Back gesture. True when the layer used it. */
    fun handleBack(): Boolean {
        if (visibility != VISIBLE) return false
        if (modal != null) { closeModal(); return true }
        return when (kind) {
            MENU -> if (screen != Screen.HOME) { back(); true } else false
            PAUSED -> { host.resume(); true }
            OVER -> { settleHeld(); host.leaveGameOver(false); host.toMenu(); true }
            else -> false
        }
    }

    /** Back to the page this one was opened from; from a tab, to Home. */
    private fun back() {
        val to = if (trail.isEmpty()) Screen.HOME else trail.removeAt(trail.size - 1)
        screen = to
        goto(to)
    }

    private fun goto(s: Screen) {
        closeModal()
        if (s in TABS) trail.clear() else if (s != screen) trail.add(screen)
        screen = s
        token++
        when (s) {
            Screen.HOME -> showPage(buildHome())
            Screen.HOWTO -> showPage(buildHowTo())
            Screen.SETTINGS -> showPage(buildSettings())
            Screen.RANKS -> showPage(buildRanks())
            Screen.SHOP -> showPage(buildShop())
            Screen.DAILY -> showPage(buildDaily())
            Screen.MISSIONS -> showPage(buildMissions())
            Screen.LOCKER -> showPage(buildLocker())
            Screen.SECTORS -> showPage(buildSectors())
            Screen.PILOT -> showPage(buildPilot())
        }
    }

    private fun show(panel: LinearLayout) {
        pageHost.visibility = GONE
        scroll.visibility = VISIBLE
        holder.removeAllViews()
        val still = instant
        instant = false
        if (!still) {
            panel.alpha = 0f
            panel.translationY = Ui.dp(context, 14f).toFloat()
        }
        holder.addView(panel, LayoutParams(if (panelWidth > 0) panelWidth else Ui.dp(context, 340f), LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        visibility = VISIBLE
        if (!still) panel.animate().alpha(1f).translationY(0f).setDuration(220).start()
    }

    /**
     * What a page is made of: a [title] at the left of a header (null for a page with no header: Home and the result of a run), after a Back arrow
     * unless the page is a tab, and an optional [right] view; an optional [sub] strip fixed under the header (tabs); an optional [pinned] block that stays
     * put above the scrolling part (the Locker stage); the [body], which scrolls when it is taller than the window and is [centred] or
     * stretched to it otherwise; and an optional [bottom] bar for the one button of the page.
     */
    private class Page(
        val title: String?,
        val body: LinearLayout,
        val right: View? = null,
        val sub: View? = null,
        val pinned: View? = null,
        val bottom: View? = null,
        val centred: Boolean = false,
    )

    private fun layerW(): Int = if (width > 0) width else resources.displayMetrics.widthPixels
    private fun layerH(): Int = if (height > 0) height else resources.displayMetrics.heightPixels

    /** What the banner takes from the bottom of a menu screen, in pixels; 0 with no banner. */
    private fun bannerRoom(): Int = if (host.bannerSpace) Ui.dp(context, host.bannerSpaceDp) else 0

    /** The width of a page's column: the window less 16 dp a side, never wider than 480 dp, so a tablet or an unfolded phone gets a centred column. */
    private fun columnWidth(): Int = minOf(layerW() - insetL - insetR - Ui.dp(context, 32f), Ui.dp(context, 480f))

    /** Gives the column and the bars of the page on show the width of the window as it is now. */
    private fun fitPage() {
        val p = pageOnShow ?: return
        for (v in listOf(p.body, p.bottom)) if (v != null) {
            v.layoutParams?.width = columnWidth()
            v.requestLayout()
        }
    }

    private fun showPage(p: Page) {
        val still = instant
        instant = false
        val menu = kind == MENU
        val tab = menu && screen in TABS
        val again = menu && shownScreen == screen
        val keepY = if (again) pageScroll?.scrollY ?: 0 else 0
        val sameBar = tab && pageNav != null
        shownScreen = if (menu) screen else null
        pageOnShow = p
        if (menu) scrim.setBackgroundColor(if (screen == Screen.HOME) Color.TRANSPARENT else Theme.alpha(Theme.VOID_EDGE, 0.72f))
        scroll.visibility = GONE
        holder.removeAllViews()
        pageHost.removeAllViews()
        val colW = columnWidth()
        val rowLp = { LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT) }
        fun column(v: View, top: Float, bottom: Float): FrameLayout = FrameLayout(context).also {
            it.addView(v, FrameLayout.LayoutParams(colW, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL).also { lp -> lp.topMargin = Ui.dp(context, top); lp.bottomMargin = Ui.dp(context, bottom) })
        }

        // header: the title at the left, after Back when there is somewhere to go back to
        val header = FrameLayout(context)
        if (p.title != null) {
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            if (!tab) row.addView(FrameLayout(context).apply {
                isClickable = true
                isFocusable = true
                contentDescription = "Back"
                Ui.pressable(this)
                setOnClickListener { if (Ui.haptics) performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY); this@UiLayer.back() }
                addView(IconView(context, Icon.BACK, Ui.TEXT), FrameLayout.LayoutParams(Ui.dp(context, 26f), Ui.dp(context, 26f), Gravity.CENTER))
            }, LinearLayout.LayoutParams(Ui.dp(context, 48f), Ui.dp(context, 48f)).also { it.leftMargin = -Ui.dp(context, 12f) })
            row.addView(Ui.display(context, p.title, if (tab) 25f else 20f, gravity = Gravity.START).also { it.maxLines = 1; it.ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            p.right?.let { row.addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { lp -> lp.leftMargin = Ui.dp(context, 8f) }) }
            header.addView(row, FrameLayout.LayoutParams(colW, Ui.dp(context, if (compact) 56f else 64f), Gravity.CENTER_HORIZONTAL))
        }
        pageHeader = header
        pageHost.addView(header, rowLp())
        p.sub?.let { pageHost.addView(column(it, 0f, 8f), rowLp()) }
        // on a very short window (a phone on its side) nothing can afford to stay put, so the pinned block scrolls with the rest
        val pin = p.pinned != null && layerH() >= Ui.dp(context, 560f)
        if (pin) pageHost.addView(column(p.pinned!!, 0f, 8f), rowLp())

        // the body, which scrolls
        val sv = ScrollView(context).apply { isVerticalScrollBarEnabled = false; overScrollMode = OVER_SCROLL_NEVER; isFillViewport = true }
        val wrap = FrameLayout(context)
        p.body.setPadding(0, Ui.dp(context, 8f), 0, Ui.dp(context, if (menu && screen == Screen.HOME) 12f else 24f))
        if (p.pinned != null && !pin) p.body.addView(full(p.pinned), 0)
        wrap.addView(p.body, FrameLayout.LayoutParams(colW, if (p.centred) FrameLayout.LayoutParams.WRAP_CONTENT else FrameLayout.LayoutParams.MATCH_PARENT, Gravity.CENTER))
        sv.addView(wrap, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        if (keepY > 0) sv.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
            override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, or: Int, ob: Int) {
                sv.removeOnLayoutChangeListener(this)
                sv.scrollTo(0, keepY)
            }
        })
        pageScroll = sv
        pageBodyWrap = wrap
        pageHost.addView(sv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // the bar with the page's one button, then the tabs
        pageBottom = p.bottom?.let { column(it, 8f, 12f) }
        pageBottom?.let { pageHost.addView(it, rowLp()) }
        pageNav = if (tab) navBar() else null
        pageNav?.let { pageHost.addView(it, rowLp()) }
        // room for the banner, when one is on
        // a plain dark strip that takes touches and does nothing with them, so a tap that misses a tab does not land anywhere
        val strip = if (menu && host.bannerSpace) View(context).apply { setBackgroundColor(Theme.VOID_EDGE); isClickable = true } else null
        strip?.let { pageHost.addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, host.bannerSpaceDp))) }
        applyPageInsets()
        pageHost.visibility = VISIBLE
        visibility = VISIBLE
        // the page comes in; the tab bar stays where it is, so only what changed moves
        for (i in 0 until pageHost.childCount) {
            val v = pageHost.getChildAt(i)
            if (still || again || v === strip || (sameBar && v === pageNav)) continue
            v.alpha = 0f
            v.translationY = Ui.dp(context, 10f).toFloat()
            v.animate().alpha(1f).translationY(0f).setDuration(200).start()
        }
    }

    /** The five tabs. Missions carries the number of rewards waiting to be claimed. */
    private fun navBar(): FrameLayout {
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        for (t in TABS) {
            val (icon, name) = when (t) {
                Screen.MISSIONS -> Icon.TARGET to "Missions"
                Screen.LOCKER -> Icon.LOCKER to "Locker"
                Screen.RANKS -> Icon.TROPHY to "Ranks"
                Screen.SHOP -> Icon.BAG to "Shop"
                else -> Icon.ORBIT to "Home"
            }
            val item = NavItem(context, icon, name, if (t == Screen.MISSIONS) host.missions().count { it.done && !it.claimed } else 0, compact)
            item.isSelected = t == screen
            item.setOnClickListener { if (t == screen) pageScroll?.smoothScrollTo(0, 0) else goto(t) }
            row.addView(item, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        return FrameLayout(context).apply {
            setBackgroundColor(Theme.SLATE)
            isClickable = true
            addView(row, FrameLayout.LayoutParams(minOf(layerW() - insetL - insetR, Ui.dp(context, 520f)), FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL))
        }
    }

    // ---- building blocks -------------------------------------------------------------------------------------------------

    private fun column(): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
    }

    private fun full(v: View, topDp: Float = 0f): View {
        v.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also {
            it.topMargin = Ui.dp(context, topDp)
        }
        return v
    }

    private fun weighted(v: View, leftDp: Float = 0f, rightDp: Float = 0f): View {
        v.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).also {
            it.leftMargin = Ui.dp(context, leftDp)
            it.rightMargin = Ui.dp(context, rightDp)
        }
        return v
    }

    private fun card(padDp: Float = 16f, border: GlassDrawable.Border = GlassDrawable.Border.DEFAULT): LinearLayout = column().apply {
        val p = Ui.dp(context, padDp)
        setPadding(p, p, p, p)
        background = Ui.glass(context, border)
    }

    /** Silences effects and music together; the two separate switches are in Settings. */
    private fun muteButton(sizeDp: Float): RoundButton = RoundButton(context, if (host.muteAll) Icon.SPEAKER_OFF else Icon.SPEAKER, sizeDp).also {
        it.contentDescription = if (host.muteAll) "All sound muted, tap to unmute" else "Sound on, tap to mute everything"
        it.setOnClickListener { _ -> host.muteAll = !host.muteAll; refresh() }
    }

    private fun musicButton(sizeDp: Float): RoundButton = RoundButton(context, if (host.musicOn && !host.muteAll) Icon.MUSIC else Icon.MUSIC_OFF, sizeDp).also {
        it.contentDescription = if (host.musicOn) "Music on, tap to turn off" else "Music off, tap to turn on"
        it.setOnClickListener { _ -> host.musicOn = !host.musicOn; refresh() }
    }

    /** Builds what is on show again in place, so a control that was just used shows its new state. */
    private fun refresh() {
        instant = true
        if (kind == PAUSED) show(buildPause(pausedScore, pausedStreak)) else goto(screen)
    }

    private fun sectorName(score: Int): String = String.format("%02d", Tuning.tierOf(score) + 1)

    private fun medals(): IntArray = book.decode(store.sectorMedals)

    private fun dayNow(): Long = System.currentTimeMillis() / 86_400_000L

    // ---- Home ----------------------------------------------------------------------------------------------------------------

    private fun buildHome(): Page {
        val c = column()
        // top row: who is flying and what they can spend on the left; mute and settings on the right (help and the music switch are in Settings)
        val top = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val plate = FrameLayout(context)
        plate.addView(pilotPlate(context, host.playerName, host.googleProfile, host.shards, host.rubies).also { it.setOnClickListener { goto(Screen.PILOT) } }, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        top.addView(plate, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).also { it.rightMargin = Ui.dp(context, 8f) })
        top.addView(muteButton(48f))
        top.addView(RoundButton(context, Icon.GEAR).also { it.contentDescription = "Settings"; it.setOnClickListener { goto(Screen.SETTINGS) } }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.leftMargin = Ui.dp(context, 8f) })
        c.addView(full(top))
        val v = host.dailyView()
        val play = GlowButton(context, "Play", GlowButton.Kind.HERO, Icon.PLAY).also {
            if (compact) it.heightDp = 62f
            it.setOnClickListener { if (store.coachDone) host.play() else showCoach(true) { host.play() } }
        }
        val daily = GlowButton(context, "Daily seed", GlowButton.Kind.SECONDARY, Icon.CALENDAR, dailyStatus(v)).also { it.heightDp = 58f; it.setOnClickListener { goto(Screen.DAILY) } }

        // a phone on its side has no height for the emblem: the ways to play come first, side by side, so Play never needs a scroll
        if (layerH() - bannerRoom() < Ui.dp(context, 480f)) {
            daily.heightDp = 62f
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(weighted(play, 0f, 5f))
            row.addView(weighted(daily, 5f, 0f))
            c.addView(full(row, 14f))
            c.addView(full(reachCard(), 12f))
            return Page(null, c)
        }

        c.addView(Wordmark(context), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, if (compact) 56f else 84f)).also { it.topMargin = Ui.dp(context, if (compact) 0f else 12f) })
        // the emblem takes whatever height is left, so a short screen only makes it smaller
        val art = HomeVideoArt.create(context)
        art.minimumHeight = Ui.dp(context, 120f)
        c.addView(art, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        c.addView(full(reachCard(), 8f))
        c.addView(full(play, 12f))
        // a duel needs a wide screen, so it is only offered where it can be played
        if (host.duelAvailable) {
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(weighted(daily, 0f, 5f))
            row.addView(weighted(GlowButton(context, "Duel", GlowButton.Kind.SECONDARY, Icon.DUEL, "Two players").also { it.heightDp = 58f; it.setOnClickListener { host.duel() } }, 5f, 0f))
            c.addView(full(row, 10f))
        } else c.addView(full(daily, 10f))
        return Page(null, c)
    }

    /** What today's Daily Seed has waiting, in a few words. */
    private fun dailyStatus(v: DailyView): String = when (v.access) {
        DailyView.FREE -> "Today's run is waiting"
        DailyView.GRANTED -> "One extra attempt ready"
        else -> if (v.bestToday > 0) "Best today " + Ui.grouped(v.bestToday) else "Done for today"
    }

    /** How deep the pilot has been and how far the next sector is; opens the Sectors list. */
    private fun reachCard(): View {
        val best = store.best
        val cur = Tuning.tierOf(best)
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(context, 10f), Ui.dp(context, 8f), Ui.dp(context, 14f), Ui.dp(context, 8f))
            background = Ui.glass(context)
            isClickable = true
            isFocusable = true
            setOnClickListener { goto(Screen.SECTORS) }
        }
        Ui.pressable(row)
        row.addView(gauge(context, ArcGauge(context, sectorFrac(best)), Ui.text(context, (cur + 1).toString(), 16f, bold = true)))
        val words = column().apply { gravity = Gravity.START }
        words.addView(Ui.text(context, SectorNotes.WORLD_NAMES[book.worldOf(cur)], 16f, bold = true, gravity = Gravity.START))
        words.addView(full(Ui.text(context, toNextSector(best), 13f, Ui.DIM, gravity = Gravity.START), 3f))
        row.addView(words, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).also { it.leftMargin = Ui.dp(context, 10f) })
        if (best > 0) {
            val b = column().apply { gravity = Gravity.END }
            b.addView(Ui.label(context, "Best", Ui.GOLD))
            b.addView(Ui.num(context, Ui.grouped(best), 20f, Ui.TEXT, Gravity.END).also { it.setPadding(0, Ui.dp(context, 2f), 0, 0) })
            row.addView(b)
        }
        row.addView(IconView(context, Icon.BACK, Ui.FAINT).also { it.rotation = 180f }, LinearLayout.LayoutParams(Ui.dp(context, 20f), Ui.dp(context, 20f)).also { it.leftMargin = Ui.dp(context, 8f) })
        row.contentDescription = "Sectors. Sector " + (cur + 1) + ", " + toNextSector(best) + (if (best > 0) ", best score $best" else "")
        return row
    }

    /** How far [score] is from the start of its sector (0) to the start of the next one (1). */
    private fun sectorFrac(score: Int): Float {
        val from = Tuning.TIER_FROM
        val cur = Tuning.tierOf(score)
        return if (cur + 1 >= from.size) 1f else (score - from[cur]).toFloat() / (from[cur + 1] - from[cur]).coerceAtLeast(1)
    }

    private fun toNextSector(score: Int): String {
        val from = Tuning.TIER_FROM
        val cur = Tuning.tierOf(score)
        if (cur + 1 >= from.size) return "The final sector"
        val left = from[cur + 1] - score
        return left.toString() + (if (left == 1) " point to sector " else " points to sector ") + (cur + 2)
    }

    private fun wallet(): View = walletPill(context, host.shards, host.rubies).also { it.setOnClickListener { goto(Screen.SHOP) } }

    // ---- Sectors -------------------------------------------------------------------------------------------------------------

    /** One of the three medal counts at the top of the Sectors page: the medal's name over its count, both in the medal's colour. */
    private fun medalCard(label: String, n: Int, color: Int): LinearLayout = column().apply {
        val p = Ui.dp(context, 10f)
        setPadding(p, Ui.dp(context, 14f), p, Ui.dp(context, 14f))
        background = Ui.glass(context)
        addView(Ui.label(context, label, color))
        addView(Ui.num(context, n.toString(), 24f, Ui.TEXT).also { it.setPadding(0, Ui.dp(context, 4f), 0, 0) })
    }

    private fun buildSectors(): Page {
        val c = column()
        val m = medals()
        val streak = store.dailyStreakOn(dayNow())
        val best = store.best
        val cur = Tuning.tierOf(best)
        val from = Tuning.TIER_FROM
        // the world on show: the one you are in, unless you picked another
        var world = if (sectorWorld in 0 until book.worlds) sectorWorld else cur / Tuning.PER_WORLD
        world = world.coerceIn(0, book.worlds - 1)
        sectorWorld = world

        c.addView(full(Ui.text(context, "Your score sets your sector. Medals come from runs without a continue.", 14f, Ui.DIM, gravity = Gravity.START).also { it.setLineSpacing(0f, 1.15f) }))
        val chips = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        chips.addView(weighted(medalCard("Gold", m.count { it >= SectorBook.GOLD }, Ui.GOLD), 0f, 4f))
        chips.addView(weighted(medalCard("Silver", m.count { it == SectorBook.SILVER }, Ui.SILVER), 4f, 4f))
        chips.addView(weighted(medalCard("Bronze", m.count { it == SectorBook.BRONZE }, Ui.BRONZE), 4f, 0f))
        c.addView(full(chips, 12f))
        c.addView(full(SegBar(context, (1..book.worlds).map { it.toString() }, world, SegBar.Style.JOINED) { i -> sectorWorld = i; instant = true; goto(Screen.SECTORS) }, 12f))

        val open = book.isOpen(world, m, streak)
        val wTop = world * Tuning.PER_WORLD
        val wCard = card(16f).apply { gravity = Gravity.START }
        val titleRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        titleRow.addView(Ui.display(context, SectorNotes.WORLD_NAMES[world], 17f, if (open) Ui.TEXT else Ui.DIM).also { it.gravity = Gravity.START }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (!open) titleRow.addView(IconView(context, Icon.LOCK, Ui.DIM), LinearLayout.LayoutParams(Ui.dp(context, 18f), Ui.dp(context, 18f)))
        wCard.addView(titleRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val inWorld = cur / Tuning.PER_WORLD
        val node = if (best <= 0 || world > inWorld) -1 else if (world < inWorld) Tuning.PER_WORLD else cur % Tuning.PER_WORLD
        val nxt = if (cur + 1 < from.size) from[cur + 1] else -1
        val fr = if (node in 0 until Tuning.PER_WORLD && nxt >= 0) (best - from[cur]).toFloat() / (nxt - from[cur]).coerceAtLeast(1) else 0f
        wCard.addView(SectorTrack(context, node, fr, 24f), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = Ui.dp(context, 8f) })
        if (!open) {
            val (have, need) = book.gate(world, m, streak)
            wCard.addView(Ui.text(context, "To earn medals here: " + book.gateText(world), 13f, Ui.TEXT, gravity = Gravity.START).also { it.setPadding(0, Ui.dp(context, 10f), 0, 0); it.setLineSpacing(0f, 1.15f) })
            wCard.addView(full(Meter(context, have, need), 8f))
            wCard.addView(Ui.text(context, "$have / $need. You can still play these sectors; they just earn no medals until this is done.", 13f, Ui.DIM, gravity = Gravity.START).also { it.setPadding(0, Ui.dp(context, 6f), 0, 0); it.setLineSpacing(0f, 1.15f) })
        }
        c.addView(full(wCard, 12f))
        val list = glassColumn(context)
        for (k in wTop until minOf(from.size, wTop + Tuning.PER_WORLD)) {
            val state = when {
                !open -> SectorRow.LOCKED
                best > 0 && k == cur -> SectorRow.BEST
                best > 0 && k < cur -> SectorRow.REACHED
                else -> SectorRow.AHEAD
            }
            list.addView(full(SectorRow(context, (k + 1).toString(), SectorNotes.of(k), from[k], state, m[k]).also { it.last = k == minOf(from.size, wTop + Tuning.PER_WORLD) - 1 }))
        }
        c.addView(full(list, 12f))
        return Page("Sectors", c, right = Ui.num(context, (if (best > 0) cur + 1 else 0).toString() + " of " + from.size, 15f, Ui.DIM))
    }

    // ---- Guided first run ----------------------------------------------------------------------------------------------

    /**
     * The guided first run is the four-stage finger tutorial: a real run on the game surface, coached by [Host.startTutorial]. The layer
     * is out of the way while it plays (the game state is PLAYING), so the player's touches reach the game. Leaving it early, by Pause then
     * Menu, counts as skipping; [reward] is true on the automatic first run only and pays once, when the last stage is completed.
     */
    private fun showCoach(reward: Boolean, after: () -> Unit) {
        host.startTutorial {
            store.coachDone = true
            if (reward) host.coachFinished()
            after()
        }
    }

    // ---- How to play ---------------------------------------------------------------------------------------------------

    private fun buildHowTo(): Page {
        val c = column()
        val steps = arrayOf(
            Pair("Orbit", "You circle a planet. Its ring keeps shrinking, and if it reaches the core you are out."),
            Pair("Tap to leap", "Tap to fly off the ring in a straight line. Time it so you aim at the next planet."),
            Pair("Lock on, skip for more", "Reach a planet's ring to lock on and score 1. Skip one and score 3 and build a streak."),
            Pair("Sweet spot", "Release inside the gold arc for a speed boost and a one-hit shield."),
            Pair("Dangers and help", "Red asteroids end the run. Wells bend your path. Comets give you a ride. 5 skips in a row is Fever: double points."),
        )
        val list = glassColumn(context)
        for (i in steps.indices) {
            val row = ListRow(context).also { it.last = i == steps.size - 1 }
            row.addView(HowToArt(context, i))
            val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(Ui.dp(context, 16f), 0, 0, 0) }
            col.addView(Ui.text(context, steps[i].first, 17f, Ui.TEXT, bold = true, gravity = Gravity.START))
            col.addView(Ui.text(context, steps[i].second, 14f, Theme.alpha(Ui.TEXT, 0.84f), gravity = Gravity.START).also { it.setLineSpacing(0f, 1.2f); it.setPadding(0, Ui.dp(context, 5f), 0, 0) })
            row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            list.addView(full(row))
        }
        c.addView(full(list))
        val gotIt = GlowButton(context, "Got it", GlowButton.Kind.PRIMARY, Icon.CHECK).also { it.setOnClickListener { store.seenHowTo = true; back() } }
        return Page("How to play", c, bottom = gotIt)
    }

    // ---- Settings -------------------------------------------------------------------------------------------------------

    /** Where the law gives the player a choice about ads (Google's consent message), Settings must offer to change it. */
    private fun adPrivacyRow(): Array<ListRow> = if (!host.adPrivacyAvailable) emptyArray() else arrayOf(
        NavRow(context, "Ad privacy", "Change your choice about personalised ads", null) {
            host.openAdPrivacy { ok -> post { if (!ok) Toast.makeText(context, "The ad choices could not be opened right now.", Toast.LENGTH_SHORT).show() } }
        })

    private fun group(title: String, vararg rows: ListRow): View {
        val box = column()
        box.addView(full(Ui.text(context, title, 14f, Ui.DIM, bold = true, gravity = Gravity.START).also { it.setPadding(Ui.dp(context, 18f), 0, 0, Ui.dp(context, 8f)) }))
        val g = glassColumn(context)
        rows.forEachIndexed { i, r -> r.last = i == rows.size - 1; g.addView(full(r)) }
        box.addView(full(g))
        return box
    }

    private fun buildSettings(): Page {
        val c = column()
        accountRow()?.let { c.addView(full(it)); c.addView(Ui.gap(context, 20f)) }
        c.addView(group(
            "Gameplay",
            ToggleRow(context, "Haptics", "Vibrate on taps and buttons", store.haptics) { on ->
                store.haptics = on
                Ui.haptics = on
            },
            ToggleRow(context, "Sound effects", "Launch, lock and crash sounds", host.soundOn) { on -> host.soundOn = on },
            ToggleRow(context, "Music", "Calm in the menus, building as your score climbs", host.musicOn) { on -> host.musicOn = on },
            ToggleRow(context, "Left-handed", "Places the buttons and play area for your hand", store.leftHand) { on ->
                store.leftHand = on
                host.setHand(on)
            },
        ))
        c.addView(full(group(
            "Profile",
            NavRow(context, "Pilot name", "Shown on the leaderboards", host.playerName) { askName { goto(Screen.SETTINGS) } },
            NavRow(context, "Pilot card", if (host.founderSince() != null) "Founder since " + host.founderSince() else "Your record, Flight Log and Legacy crest", null, Ui.GOLD) { goto(Screen.PILOT) },
        ), 20f))
        c.addView(full(group(
            "Help",
            NavRow(context, "How to play", "The five rules, with pictures", null) { goto(Screen.HOWTO) },
            NavRow(context, "Replay the guided first run", "Four quick steps, no reward", null) { showCoach(false) { host.toMenu() } },
            NavRow(context, "Share ArcSkip", "Tell a friend; the first share each day gives 10 Star Shards", null, Ui.ACCENT, "+10") {
                val n = host.shareApp()
                if (n > 0) Toast.makeText(context, "+$n Star Shards", Toast.LENGTH_SHORT).show()
            },
            NavRow(context, "Send feedback", "Stars and a note, private to the developer", null) { askFeedback() },
            *adPrivacyRow(),
            NavRow(context, "Privacy policy", "What the game stores and shares; opens in your browser", null) { host.openPrivacyPolicy() },
            NavRow(context, "Rate on Google Play", "Opens the store page. Rating there is always your choice and earns nothing", null) { host.openPlayListing() },
        ), 20f))
        if (host.adPreviewAvailable) {
            c.addView(Ui.gap(context, 20f))
            c.addView(full(Ui.label(context, "Ad preview (test build)", Ui.AMBER, 10.5f).also { it.gravity = Gravity.START }))
            c.addView(full(Ui.text(context, "No ad network keys are set in this build, so these are clearly marked sample ads that show where and how real ones will appear.", Ui.LABEL, Ui.DIM, gravity = Gravity.START).also { it.setLineSpacing(0f, 1.15f) }, 6f))
            val r = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            r.addView(weighted(GlowButton(context, "Banner").also { it.setOnClickListener { host.previewAd(AdPreview.BANNER); goto(Screen.HOME) } }, 0f, 3f))
            r.addView(weighted(GlowButton(context, "Full").also { it.setOnClickListener { host.previewAd(AdPreview.INTERSTITIAL) } }, 3f, 3f))
            r.addView(weighted(GlowButton(context, "Reward").also { it.setOnClickListener { host.previewAd(AdPreview.REWARDED) } }, 3f, 0f))
            c.addView(full(r, 8f))
            c.addView(full(GlowButton(context, "+500 test shards", GlowButton.Kind.GHOST).also { it.setOnClickListener { host.testShards(); Toast.makeText(context, "500 test Star Shards added.", Toast.LENGTH_SHORT).show() } }, 8f))
        }
        c.addView(Ui.gap(context, 22f))
        c.addView(Ui.label(context, "Sim version " + Tuning.SIM_VERSION + "  ·  Offline ready", Ui.FAINT, Ui.MICRO))
        c.addView(full(Ui.label(context, "Arcskip: Space Arcade v" + BuildConfig.VERSION_NAME, Ui.FAINT, Ui.MICRO), 4f))
        return Page("Settings", c)
    }

    /** The private feedback dialog: five stars and a comment. Sent to the developer only; it earns nothing and does not decide where the player is sent to rate. */
    private fun askFeedback() {
        var stars = 0
        val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; val p = Ui.dp(context, 20f); setPadding(p, p, p, 0) }
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        val starViews = ArrayList<IconView>()
        fun paint() { starViews.forEachIndexed { i, t -> t.tint = if (i < stars) Ui.ACCENT else Ui.FAINT } }
        for (i in 1..5) {
            val t = IconView(context, Icon.STAR, Ui.FAINT)
            t.contentDescription = "$i stars"
            t.isClickable = true
            t.setOnClickListener { stars = i; paint() }
            starViews.add(t)
            row.addView(t, LinearLayout.LayoutParams(Ui.dp(context, 40f), Ui.dp(context, 40f)).also { it.leftMargin = Ui.dp(context, 4f); it.rightMargin = Ui.dp(context, 4f) })
        }
        box.addView(row)
        val note = EditText(context).apply {
            hint = "What do you like? What should be better?"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            filters = arrayOf(InputFilter.LengthFilter(600))
            minLines = 3
            gravity = Gravity.TOP or Gravity.START
        }
        box.addView(note, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = Ui.dp(context, 12f) })
        AlertDialog.Builder(context)
            .setTitle("Send feedback")
            .setMessage("This goes privately to the developer. It does not earn anything and is not a public review.")
            .setView(box)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Send") { _, _ ->
                if (stars == 0) { Toast.makeText(context, "Tap the stars first.", Toast.LENGTH_SHORT).show(); return@setPositiveButton }
                if (!host.feedbackAvailable) { Toast.makeText(context, "Feedback is not connected in this build.", Toast.LENGTH_SHORT).show(); return@setPositiveButton }
                host.sendFeedback(stars, note.text.toString()) { ok -> Toast.makeText(context, if (ok) "Thank you, it was sent." else "Could not send it. Try again later.", Toast.LENGTH_SHORT).show() }
            }
            .show()
    }

    /** The pilot-name sheet: a glass card over the page with the name in a field and Cancel / Save name. 3 to 16 letters, digits, spaces, _ or -. */
    private fun askName(done: () -> Unit) {
        closeModal()
        val layer = FrameLayout(context)
        layer.isClickable = true
        layer.setBackgroundColor(Theme.alpha(Theme.VOID_EDGE, 0.74f))
        layer.setOnClickListener { closeModal() }
        val sheet = column().apply {
            gravity = Gravity.START
            val p = Ui.dp(context, 20f)
            setPadding(p, p, p, p)
            background = Ui.glass(context, GlassDrawable.Border.ACTIVE, 0.96f)
            isClickable = true
        }
        sheet.addView(full(Ui.label(context, "Pilot name", Ui.ACCENT, 10.5f).also { it.gravity = Gravity.START }))
        sheet.addView(full(Ui.display(context, "Choose your callsign", 18f, Ui.TEXT, 0.02f, Gravity.START), 8f))
        sheet.addView(full(Ui.text(context, "Shown on the leaderboards. 3 to 16 letters or digits.", 13f, Ui.DIM, gravity = Gravity.START), 4f))
        val input = EditText(context).apply {
            setText(host.playerName)
            setSelection(text.length)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            filters = arrayOf(InputFilter.LengthFilter(16))
            setSingleLine(true)
            setTextColor(Ui.TEXT)
            typeface = Ui.NUMBERS
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(context, 14f), Ui.dp(context, 12f), Ui.dp(context, 14f), Ui.dp(context, 12f))
            background = GradientDrawable().apply {
                cornerRadius = Ui.dp(context, 12f).toFloat()
                setColor(Theme.alpha(Theme.VOID_EDGE, 0.8f))
                setStroke(maxOf(1, Ui.dp(context, 1.5f)), Ui.ACCENT)
            }
        }
        sheet.addView(full(input, 14f))
        val buttons = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        buttons.addView(weighted(GlowButton(context, "Cancel", GlowButton.Kind.SECONDARY).also { it.setOnClickListener { closeModal() } }, 0f, 4f))
        buttons.addView(weighted(GlowButton(context, "Save name", GlowButton.Kind.PRIMARY).also { b ->
            b.setOnClickListener {
                val n = input.text.toString().trim().replace(Regex("[^A-Za-z0-9 _-]"), "")
                if (n.length >= 3) {
                    host.playerName = n
                    closeModal()
                    done()
                } else {
                    Toast.makeText(context, "Use at least 3 letters or digits.", Toast.LENGTH_SHORT).show()
                }
            }
        }, 4f, 0f))
        sheet.addView(full(buttons, 16f))
        layer.addView(sheet, FrameLayout.LayoutParams(minOf(layerW() - Ui.dp(context, 48f), Ui.dp(context, 360f)), FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        addView(layer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        modal = layer
        input.requestFocus()
    }

    private fun closeModal() {
        val m = modal ?: return
        modal = null
        removeView(m)
    }

    // ---- Google Play Games -------------------------------------------------------------------------------------------------

    /** The account line of Ranks and Settings; null when this build has no Play Games. */
    private fun accountRow(): View? {
        if (!host.playGamesAvailable) return null
        val here = screen
        return AccountRow(context, host.googleProfile, host.playerName, googleBusy, googleFailed, { googleSignIn(here) }, { goto(Screen.PILOT) })
    }

    /** The foot of the pilot's own card: the way to sign in, or what a signed-in pilot can do with the account. */
    private fun googleActions(card: LinearLayout) {
        if (!host.playGamesAvailable) return
        val p = host.googleProfile
        if (p == null) {
            val said = if (googleFailed && !googleBusy) "Play Games did not finish the sign-in. Check your connection, then try again." else "Sign in to fly with your Play Games name and picture."
            card.addView(full(Ui.text(context, said, 14f, if (googleFailed && !googleBusy) Ui.AMBER else Ui.DIM, gravity = Gravity.START).also { it.setLineSpacing(0f, 1.2f) }, 18f))
            card.addView(full(playGamesButton(context, "Sign in with Play Games", googleBusy) { googleSignIn(Screen.PILOT) }, 12f))
            return
        }
        val asPilot = p.name.replace(Regex("[^A-Za-z0-9 _-]"), "").trim().take(16).trim()
        if (asPilot.length >= 3 && asPilot != host.playerName) card.addView(full(GlowButton(context, "Fly as $asPilot", GlowButton.Kind.SECONDARY).also { it.setOnClickListener { host.playerName = asPilot; goto(Screen.PILOT) } }, 18f))
        if (host.playGamesBoardAvailable) card.addView(full(GlowButton(context, "Play Games leaderboard", GlowButton.Kind.SECONDARY, Icon.TROPHY).also { it.setOnClickListener { host.openPlayGames() } }, 10f))
    }

    /**
     * Offers sign-in once, on Home, to a pilot who has flown at least one run and whom Google did not sign in by itself. Never before the first
     * run, never over a run or its result, and never twice.
     */
    private fun offerSignIn() {
        if (kind != MENU || screen != Screen.HOME || visibility != VISIBLE || modal != null || googleBusy) return
        if (!host.playGamesAvailable || !host.googleSignedOut || host.googleProfile != null || store.signInOffered || store.runs < 1) return
        store.signInOffered = true
        showSignInSheet()
    }

    /** The offer itself: a sheet from the bottom with the pilot's best run as it would look under their own name. */
    private fun showSignInSheet(failed: Boolean = false) {
        closeModal()
        val layer = FrameLayout(context)
        layer.isClickable = true
        layer.setBackgroundColor(Theme.alpha(Theme.VOID_EDGE, 0.74f))
        layer.setOnClickListener { if (!googleBusy) closeModal() }
        val low = layerH() < Ui.dp(context, 480f) // a phone on its side: everything closer, and the two buttons share a row
        val named = store.nameChosen // a pilot name the player typed stays; signing in then only adds the profile
        val sheet = column().apply {
            setPadding(Ui.dp(context, 24f), Ui.dp(context, if (low) 18f else 28f), Ui.dp(context, 24f), Ui.dp(context, if (low) 18f else 12f))
            background = Ui.swatch(context, Theme.SLATE, 28f)
            isClickable = true
        }
        // the line of the board this is about
        val line = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(context, 10f), Ui.dp(context, 10f), Ui.dp(context, 18f), Ui.dp(context, 10f))
            background = Ui.swatch(context, Theme.mix(Theme.SLATE, Ui.ACCENT, 0.22f), 32f)
        }
        line.addView(AvatarView(context, null, 44f))
        val who = column().apply { gravity = Gravity.START }
        who.addView(Ui.text(context, if (named) host.playerName else "Your name", 16f, Ui.ACCENT, bold = true, gravity = Gravity.START))
        who.addView(Ui.text(context, if (named) "Your best run" else "now " + host.playerName, 13f, Ui.DIM, gravity = Gravity.START).also { it.maxLines = 1; it.setPadding(0, Ui.dp(context, 3f), 0, 0) })
        line.addView(who, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).also { it.leftMargin = Ui.dp(context, 12f) })
        line.addView(Ui.num(context, Ui.grouped(store.best), 21f, Ui.TEXT))
        sheet.addView(full(line))
        sheet.addView(full(Ui.display(context, if (named) "Bring your profile" else "Put your name on it", 21f), if (low) 14f else 24f))
        val said = if (failed) "Play Games did not finish the sign-in. Check your connection, then try again." else if (named) "Sign in with Play Games to see your picture beside your runs. Your pilot name stays."
            else "Sign in with Play Games and your runs carry your own name on the leaderboard."
        sheet.addView(full(Ui.text(context, said, 15f, if (failed) Ui.AMBER else Ui.DIM).also { it.setLineSpacing(0f, 1.25f) }, if (low) 6f else 10f))
        val go = playGamesButton(context, if (failed) "Try again" else "Sign in with Play Games", false) {}
        go.setOnClickListener {
            if (googleBusy) return@setOnClickListener
            googleBusy = true
            go.label = "Opening…"
            go.dimmed = true
            host.googleSignIn { p ->
                post {
                    googleBusy = false
                    googleFailed = p == null
                    if (modal !== layer) googleChanged()
                    else if (p == null) showSignInSheet(failed = true)
                    else { closeModal(); googleChanged() }
                }
            }
        }
        val later = GlowButton(context, "Not now", GlowButton.Kind.GHOST).also { it.setOnClickListener { closeModal() } }
        if (low) {
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            row.addView(later, LinearLayout.LayoutParams(Ui.dp(context, 112f), ViewGroup.LayoutParams.WRAP_CONTENT))
            row.addView(weighted(go, 8f, 0f))
            sheet.addView(full(row, 14f))
        } else {
            sheet.addView(full(go, 24f))
            sheet.addView(full(later, 4f))
        }
        // where the window is shorter than the sheet (split screen), it scrolls
        val sv = ScrollView(context).apply { isVerticalScrollBarEnabled = false; overScrollMode = OVER_SCROLL_NEVER; addView(sheet, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)) }
        layer.addView(sv, FrameLayout.LayoutParams(columnWidth(), FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).also { it.topMargin = insetT + Ui.dp(context, 12f); it.bottomMargin = maxOf(insetB, bannerRoom()) + Ui.dp(context, 12f) }) // the banner lies over this layer: the sheet stays clear of it
        addView(layer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        modal = layer
        signInSheet = layer
        if (!failed) {
            layer.alpha = 0f
            sv.translationY = Ui.dp(context, 48f).toFloat()
            layer.animate().alpha(1f).setDuration(200).start()
            sv.animate().translationY(0f).setDuration(260).start()
        }
    }

    /** Opens Google's sign-in. When it did not finish, [onFail] is shown, where the card says so. */
    private fun googleSignIn(onFail: Screen) {
        if (googleBusy) return
        googleBusy = true
        googleFailed = false
        googleChanged()
        host.googleSignIn { p ->
            post {
                googleBusy = false
                googleFailed = p == null
                if (p == null && kind == MENU && screen == Screen.HOME && onFail != Screen.HOME) goto(onFail) else googleChanged()
            }
        }
    }

    /** The signed-in player changed (or their picture arrived): the page on show is drawn again when it shows them. Never disturbs a run or an open sheet. */
    fun googleChanged() {
        if (host.googleProfile != null) googleFailed = false
        if (kind == MENU && visibility == VISIBLE && modal == null && screen in GOOGLE_PAGES) { instant = true; goto(screen) }
    }

    /** Google's answer at launch: [host] now knows who is signed in, or that nobody is. */
    fun googleAnswered() {
        if (host.googleProfile != null && modal != null && modal === signInSheet) closeModal()
        googleChanged()
        offerSignIn()
    }

    // ---- Ranks ----------------------------------------------------------------------------------------------------------

    private fun buildRanks(): Page {
        val c = column()
        val scopes = BoardScope.values()
        if (host.googleProfile == null) accountRow()?.let { c.addView(full(it)); c.addView(Ui.gap(context, 12f)) }
        c.addView(full(buildLeagueCard()))
        c.addView(full(SegBar(context, scopes.map { it.title }, scopes.indexOf(boardScope), SegBar.Style.JOINED) { i -> boardScope = scopes[i]; goto(Screen.RANKS) }, 12f))
        if (boardAssisted) c.addView(full(Ui.text(context, "Runs with up to 3 continues. They never count on the main board.", 13f, Ui.DIM, gravity = Gravity.START), 12f))
        val list = glassColumn(context).also { it.setPadding(0, Ui.dp(context, 4f), 0, Ui.dp(context, 4f)) }
        c.addView(full(list, 12f))
        val mine = token
        list.addView(full(ShimmerRows(context)))
        host.loadBoard(boardScope, boardAssisted) { page ->
            post {
                if (mine != token || screen != Screen.RANKS) return@post
                list.removeAllViews()
                fillBoard(list, page)
            }
        }
        val pilot = glassColumn(context).also { it.addView(full(NavRow(context, "Your pilot name", "Tap to change it", host.playerName) { askName { goto(Screen.RANKS) } }.also { r -> r.last = true })) }
        c.addView(full(pilot, 12f))
        val boards = SegBar(context, listOf("Main board", "Assisted"), if (boardAssisted) 1 else 0, SegBar.Style.UNDERLINE) { i -> boardAssisted = i == 1; goto(Screen.RANKS) }
        return Page("Ranks", c, sub = boards)
    }

    private fun fillBoard(list: LinearLayout, page: BoardPage) {
        if (page.rows.isEmpty()) {
            list.addView(Ui.gap(context, 24f))
            list.addView(Ui.text(context, if (page.notConnected) "Leaderboard not connected" else if (page.error != null) "Could not load the board" else "No scores yet", 16f, Ui.TEXT, bold = true))
            list.addView(Ui.gap(context, 6f))
            list.addView(Ui.text(context, page.error ?: "Be the first on the board: finish a run.", Ui.LABEL, Ui.DIM).also { it.setLineSpacing(0f, 1.2f); it.setPadding(Ui.dp(context, 16f), 0, Ui.dp(context, 16f), 0) })
            list.addView(Ui.gap(context, 16f))
            if (page.saved.isNotEmpty()) savedRuns(list, page)
            if (page.error != null && !page.notConnected) list.addView(GlowButton(context, "Try again", GlowButton.Kind.SECONDARY, Icon.RESTART).also { it.setOnClickListener { goto(Screen.RANKS) } }, LinearLayout.LayoutParams(Ui.dp(context, 200f), ViewGroup.LayoutParams.WRAP_CONTENT))
            list.addView(Ui.gap(context, 16f))
            return
        }
        if (page.sample) {
            list.addView(Ui.label(context, "Sample data: no leaderboard server is connected in this build", Ui.AMBER, 9.5f).also { it.setPadding(0, Ui.dp(context, 8f), 0, Ui.dp(context, 6f)) })
        }
        var shownMe = false
        val me = page.me
        val tail = me != null && page.rows.none { it.me }
        // the first three stand on a podium when the board has them all; everyone else is a line
        val top = page.rows.take(3)
        val podium = top.size == 3 && top.withIndex().all { (i, r) -> r.rank == i + 1 }
        if (podium) {
            list.addView(full(podium(top)))
            if (top.any { it.me }) shownMe = true
        }
        for ((i, r) in page.rows.withIndex()) {
            if (podium && i < 3) continue
            list.addView(boardRow(r, i == page.rows.size - 1 && !tail), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { if (r.me) { it.leftMargin = Ui.dp(context, 6f); it.rightMargin = Ui.dp(context, 6f); it.topMargin = Ui.dp(context, 2f); it.bottomMargin = Ui.dp(context, 2f) } })
            if (r.me) shownMe = true
        }
        if (me != null && !shownMe) {
            list.addView(Ui.text(context, "· · ·", Ui.LABEL, Ui.FAINT).also { it.setPadding(0, Ui.dp(context, 2f), 0, Ui.dp(context, 2f)) })
            list.addView(boardRow(me, true), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.leftMargin = Ui.dp(context, 6f); it.rightMargin = Ui.dp(context, 6f); it.bottomMargin = Ui.dp(context, 2f) })
        }
        if (page.total > 0) list.addView(Ui.label(context, Ui.grouped(page.total) + " pilots", Ui.FAINT, Ui.MICRO).also { it.setPadding(0, Ui.dp(context, 8f), 0, Ui.dp(context, 6f)) })
        if (page.waiting > 0) list.addView(Ui.label(context, (if (page.waiting == 1) "1 score is" else page.waiting.toString() + " scores are") + " saved on this phone, waiting to be sent", Ui.AMBER, 9.5f).also { it.setPadding(0, Ui.dp(context, 2f), 0, Ui.dp(context, 6f)) })
    }

    /** Second, first, third: the medal and rank on a step whose height is the place, over it the name and the score. A Legacy pilot has a crown, an assisted run says so. */
    private fun podium(top: List<BoardRow>): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            setPadding(Ui.dp(context, 12f), Ui.dp(context, 14f), Ui.dp(context, 12f), Ui.dp(context, 10f))
        }
        for ((k, r) in listOf(top[1], top[0], top[2]).withIndex()) {
            val tint = when (r.rank) { 1 -> Ui.GOLD; 2 -> Ui.SILVER; else -> Ui.BRONZE }
            val legacy = r.founder || (r.me && host.founderSince() != null)
            val col = column()
            col.contentDescription = "Rank " + r.rank + ", " + r.name + (if (r.me) ", you" else "") + ", " + r.score + " points" + (if (legacy) ", Legacy pilot" else "") + (if (r.assisted) ", assisted" else "")
            if (legacy) col.addView(IconView(context, Icon.CROWN, Ui.GOLD), LinearLayout.LayoutParams(Ui.dp(context, 20f), Ui.dp(context, 20f)).also { it.bottomMargin = Ui.dp(context, 4f) })
            if (r.me && host.googleProfile != null) col.addView(AvatarView(context, host.googleProfile, 36f), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.bottomMargin = Ui.dp(context, 6f) })
            col.addView(full(Ui.text(context, if (r.me) "You" else r.name, 14f, if (r.me) Ui.ACCENT else if (legacy) Ui.GOLD else Ui.TEXT, bold = true).also { it.maxLines = 1; it.ellipsize = android.text.TextUtils.TruncateAt.END }))
            col.addView(full(Ui.label(context, "Sector " + (Tuning.tierOf(r.score) + 1)), 2f))
            val step = column().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, Ui.dp(context, 12f), 0, 0)
                background = Ui.swatch(context, Theme.mix(Theme.SLATE, tint, if (r.rank == 1) 0.34f else 0.20f), 16f)
            }
            step.addView(Ui.num(context, Ui.grouped(r.score), if (r.rank == 1) 21f else 18f, Ui.TEXT))
            step.addView(Ui.text(context, when (r.rank) { 1 -> "1st"; 2 -> "2nd"; else -> "3rd" }, 13f, tint, bold = true).also { it.setPadding(0, Ui.dp(context, 4f), 0, 0) })
            col.addView(step, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, when (r.rank) { 1 -> 104f; 2 -> 82f; else -> 66f })).also { it.topMargin = Ui.dp(context, 8f) })
            row.addView(weighted(col, if (k == 0) 0f else 4f, if (k == 2) 0f else 4f))
        }
        return row
    }

    /** What the pilot can still see with no connection: their own best runs, kept in the phone's score book. A run not sent yet says WAITING. */
    private fun savedRuns(list: LinearLayout, page: BoardPage) {
        list.addView(Ui.label(context, "Your best runs on this phone", Ui.DIM, 10f).also { it.setPadding(0, 0, 0, Ui.dp(context, 6f)) })
        val dates = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM)
        for (s in page.saved) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(Ui.dp(context, 14f), Ui.dp(context, 8f), Ui.dp(context, 14f), Ui.dp(context, 8f))
            }
            row.addView(Ui.num(context, Ui.grouped(s.score), 16f, Ui.TEXT, Gravity.START), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(Ui.text(context, dates.format(java.util.Date(s.playedUtc)), Ui.LABEL, Ui.DIM))
            if (s.waiting) row.addView(PillTag(context, "Waiting", Ui.AMBER, sizeSp = 9f).also { it.contentDescription = "Not sent yet" }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.leftMargin = Ui.dp(context, 10f) })
            list.addView(row)
        }
        list.addView(Ui.text(context, if (page.waiting > 0) "Waiting scores are sent as soon as you are online." else "Your scores are safe on this phone.", Ui.MICRO, Ui.FAINT).also { it.setPadding(0, Ui.dp(context, 6f), 0, Ui.dp(context, 10f)) })
    }

    private fun rankText(rank: Int): String = rank.toString()

    /**
     * A Legacy line: the server has checked the pilot's Founder's Pack (the pilot's own line is gold from their own device too). A 1 dp gold
     * border, a 3 dp gold bar on the left, a faint gold-to-void gradient, a crown, the rank and a LEGACY pill. Tapping it unfolds a strip under it
     * with what the board knows: Founder, the sector of the score, and for the pilot's own line the day they joined.
     */
    private fun legacyBoardRow(r: BoardRow): View {
        val wrap = column().apply { gravity = Gravity.START }
        val row = LegacyRow(context)
        row.contentDescription = "Legacy pilot " + r.name + ", rank " + r.rank + ", " + r.score + " points. Tap for details."
        row.addView(IconView(context, Icon.CROWN, Ui.GOLD), LinearLayout.LayoutParams(Ui.dp(context, 18f), Ui.dp(context, 18f)))
        row.addView(Ui.num(context, rankText(r.rank), 15f, Ui.GOLD, Gravity.START), LinearLayout.LayoutParams(Ui.dp(context, 28f), ViewGroup.LayoutParams.WRAP_CONTENT).also { it.leftMargin = Ui.dp(context, 8f) })
        row.addView(Ui.text(context, if (r.me) r.name + "  (you)" else r.name, 15.5f, Ui.TEXT, bold = true, gravity = Gravity.START).also { it.setPadding(0, 0, Ui.dp(context, 6f), 0); it.maxLines = 1; it.ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (r.assisted) row.addView(PillTag(context, "Assisted", Ui.AMBER, sizeSp = 8.5f).also { it.contentDescription = "This run used a continue" }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.rightMargin = Ui.dp(context, 6f) })
        row.addView(PillTag(context, "Legacy", Ui.GOLD, filled = true, sizeSp = 8.5f), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.rightMargin = Ui.dp(context, 8f) })
        row.addView(Ui.num(context, Ui.grouped(r.score), 15.5f, Ui.GOLD))
        val since = if (r.me) host.founderSince() else null
        val strip = Ui.label(context, (if (since != null) "Founder since $since" else "Verified Founder") + "  ·  Sector " + sectorName(r.score), Ui.GOLD, 9.5f).also {
            it.gravity = Gravity.START
            it.visibility = View.GONE
            it.setPadding(Ui.dp(context, 14f), Ui.dp(context, 8f), Ui.dp(context, 14f), Ui.dp(context, 4f))
        }
        row.setOnClickListener { strip.visibility = if (strip.visibility == View.VISIBLE) View.GONE else View.VISIBLE }
        wrap.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.leftMargin = Ui.dp(context, 6f); it.rightMargin = Ui.dp(context, 6f); it.topMargin = Ui.dp(context, 2f); it.bottomMargin = Ui.dp(context, 2f) })
        wrap.addView(strip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return wrap
    }

    /** One line of the board, 48 dp: the rank, the name, the sector the score reached and the score. The pilot's own line has a cyan ring. */
    private fun boardRow(r: BoardRow, last: Boolean): View {
        if (r.founder || (r.me && host.founderSince() != null)) return legacyBoardRow(r)
        val medal = when (r.rank) { 1 -> Ui.GOLD; 2 -> Ui.SILVER; 3 -> Ui.BRONZE; else -> 0 }
        val row = ListRow(context).apply {
            setPadding(Ui.dp(context, 14f), Ui.dp(context, 13f), Ui.dp(context, 14f), Ui.dp(context, 13f))
            this.last = last || r.me
            if (r.me) background = GradientDrawable().apply {
                cornerRadius = Ui.dp(context, 14f).toFloat()
                setColor(Theme.alpha(Ui.ACCENT, 0.22f))
            }
        }
        row.addView(Ui.num(context, rankText(r.rank), 15f, if (medal != 0) medal else Ui.DIM, Gravity.START), LinearLayout.LayoutParams(Ui.dp(context, 30f), ViewGroup.LayoutParams.WRAP_CONTENT))
        if (r.me && host.googleProfile != null) row.addView(AvatarView(context, host.googleProfile, 28f), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.rightMargin = Ui.dp(context, 10f) })
        row.addView(Ui.text(context, if (r.me) r.name + "  (you)" else r.name, 15.5f, if (r.me) Ui.ACCENT else Ui.TEXT, bold = true, gravity = Gravity.START).also { it.setPadding(0, 0, Ui.dp(context, 6f), 0); it.maxLines = 1; it.ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (r.assisted) row.addView(PillTag(context, "Assisted", Ui.AMBER, sizeSp = 8.5f).also { it.contentDescription = "This run used a continue" }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.rightMargin = Ui.dp(context, 8f) })
        row.addView(Ui.label(context, "Sector " + (Tuning.tierOf(r.score) + 1), Ui.FAINT), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.rightMargin = Ui.dp(context, 12f) })
        row.addView(Ui.num(context, Ui.grouped(r.score), 15.5f, if (medal != 0) medal else Ui.TEXT, Gravity.END))
        return row
    }

    // ---- Shop -----------------------------------------------------------------------------------------------------------

    private fun buildShop(): Page {
        val c = column()
        val s = host.shopState()
        val st = host.rubyState()
        val anchors = ArrayList<View>()
        if (s.testMode && !shopNoteHidden) {
            val note = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(Ui.dp(context, 14f), Ui.dp(context, 4f), Ui.dp(context, 4f), Ui.dp(context, 4f))
                background = GradientDrawable().apply {
                    cornerRadius = Ui.dp(context, 12f).toFloat()
                    setColor(Theme.alpha(Ui.AMBER, 0.14f))
                }
            }
            note.addView(Ui.text(context, "Test mode: purchases are simulated on this device.", 13f, Ui.AMBER, gravity = Gravity.START).also { it.setLineSpacing(0f, 1.2f) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            note.addView(FrameLayout(context).apply {
                isClickable = true
                contentDescription = "Dismiss"
                setOnClickListener { shopNoteHidden = true; note.visibility = View.GONE }
                addView(IconView(context, Icon.CLOSE, Ui.AMBER), FrameLayout.LayoutParams(Ui.dp(context, 18f), Ui.dp(context, 18f), Gravity.CENTER))
            }, LinearLayout.LayoutParams(Ui.dp(context, 48f), Ui.dp(context, 48f)))
            c.addView(full(note))
        }

        // 1. Pro: for the player who flies every day
        val pro = card(18f, GlassDrawable.Border.ACTIVE).apply { gravity = Gravity.START }
        val proHead = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.TOP }
        val proWords = column().apply { gravity = Gravity.START }
        proWords.addView(Ui.display(context, "ArcSkip Pro", 22f, Ui.TEXT, 0f, Gravity.START))
        proWords.addView(full(Ui.text(context, "For players who fly every day. One purchase, yours for good.", 14f, Ui.DIM, gravity = Gravity.START).also { it.setLineSpacing(0f, 1.15f) }, 4f))
        proHead.addView(proWords, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (s.removeAds) proHead.addView(PillTag(context, "Owned", Ui.ACCENT, filled = true), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.leftMargin = Ui.dp(context, 8f) })
        pro.addView(full(proHead))
        val perks = listOf(
            "No banners or full-screen ads",
            "+" + Economy.PRO_SHARD_BONUS_PCT + "% Star Shards every run",
            "Run Report after every run",
            "Flight Log: your lifetime stats",
        )
        for ((i, line) in perks.withIndex()) pro.addView(full(perkLine(Icon.CHECK, Ui.ACCENT, line), if (i == 0) 14f else 9f))
        if (s.removeAds) pro.addView(full(GlowButton(context, "Open Flight Log", GlowButton.Kind.SECONDARY).also { it.setOnClickListener { goto(Screen.PILOT) } }, 16f))
        else pro.addView(full(GlowButton(context, "Get Pro for " + s.removeAdsPrice, GlowButton.Kind.PRIMARY).also { it.setOnClickListener { buy(true) } }, 16f))
        anchors.add(pro)
        c.addView(full(pro, if (s.testMode && !shopNoteHidden) 12f else 0f))

        // 2. Founder: for the supporter who wants to be remembered
        val fnd = card(18f, GlassDrawable.Border.GOLD).apply { gravity = Gravity.START }
        val fHead = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val fWords = column().apply { gravity = Gravity.START }
        fWords.addView(PillTag(context, "Exclusive", Ui.GOLD, sizeSp = 9f))
        fWords.addView(full(Ui.display(context, "Founder's Pack", 20f, Ui.TEXT, 0f, Gravity.START), 8f))
        fWords.addView(full(Ui.text(context, "For the first supporters. Items you cannot buy any other way.", 14f, Ui.DIM, gravity = Gravity.START).also { it.setLineSpacing(0f, 1.15f) }, 4f))
        fHead.addView(fWords, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        fHead.addView(FounderCrownMini(context), LinearLayout.LayoutParams(Ui.dp(context, 52f), Ui.dp(context, 52f)).also { it.leftMargin = Ui.dp(context, 12f) })
        fnd.addView(full(fHead))
        val fperks = listOf(
            "Founder Crown orb, Flame trail and Dusk palette",
            "A verified gold row on the leaderboard",
            "The day you joined, kept on your Pilot card for good",
        )
        for ((i, line) in fperks.withIndex()) fnd.addView(full(perkLine(Icon.CROWN, Ui.GOLD, line), if (i == 0) 14f else 9f))
        if (s.founders) fnd.addView(full(GlowButton(context, "Open Pilot card", GlowButton.Kind.SECONDARY).also { it.setOnClickListener { goto(Screen.PILOT) } }, 16f))
        else fnd.addView(full(GlowButton(context, "Become a Founder for " + s.foundersPrice, GlowButton.Kind.PRESTIGE).also { it.setOnClickListener { buy(false) } }, 16f))
        anchors.add(fnd)
        c.addView(full(fnd, 14f))

        // 3. Rubies: for the collector and the comeback
        val rubyHead = column().apply { gravity = Gravity.START }
        rubyHead.addView(Ui.display(context, "Rubies", 20f).also { it.gravity = Gravity.START })
        rubyHead.addView(full(Ui.text(context, "Pay as you go: orbs, trails, glows, palettes and continues. They never change the physics.", 14f, Ui.DIM, gravity = Gravity.START).also { it.setLineSpacing(0f, 1.15f) }, 4f))
        anchors.add(rubyHead)
        c.addView(full(rubyHead, 24f))
        val packs = host.rubyPacks()
        for (group in packs.chunked(3)) {
            val r = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            for ((k, pk) in group.withIndex()) r.addView(weighted(packTile(pk, packs), if (k == 0) 0f else 4f, if (k == group.size - 1) 0f else 4f))
            c.addView(full(r, 10f))
        }
        c.addView(full(buildRubyCard(st), 12f))
        val free = card(16f).apply { gravity = Gravity.START }
        free.addView(full(Ui.text(context, "Earn Rubies for free", 16f, bold = true, gravity = Gravity.START)))
        val ways = listOf("Guided first run" to 5, "First gold medal in a world" to 5, "A finished world" to 10, "Every 7-day Daily streak" to 3)
        for ((what, n) in ways) free.addView(full(statLine(what, "+$n", RUBY_RED), 10f))
        c.addView(full(free, 12f))
        val links = glassColumn(context)
        links.addView(full(NavRow(context, "Premium orbs", "Fireball, Diamond, Neutron Star, Starship and more", "from 80") { lockerKind = "ORB"; lockerIdx = -1; goto(Screen.LOCKER) }))
        links.addView(full(NavRow(context, "Trails, glows and palettes", "A new ribbon behind the orb, a halo round it, a new sky", "from 120") { lockerKind = "TRAIL"; lockerIdx = -1; goto(Screen.LOCKER) }.also { it.last = true }))
        c.addView(full(links, 12f))
        c.addView(full(GlowButton(context, "Restore purchases", GlowButton.Kind.GHOST).also { it.setOnClickListener { host.restorePurchases { msg -> post { Toast.makeText(context, msg, Toast.LENGTH_SHORT).show(); goto(Screen.SHOP) } } } }, 8f))

        // the pledge: a line at the foot of the page that unfolds into the four promises
        val pledge = fairPlayPledge()
        pledge.visibility = if (pledgeOpen) View.VISIBLE else View.GONE
        val foot = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(Ui.dp(context, 14f), Ui.dp(context, 16f), Ui.dp(context, 14f), Ui.dp(context, 16f))
            background = Ui.glass(context)
            isClickable = true
            contentDescription = "Fair play pledge"
            setOnClickListener { pledgeOpen = !pledgeOpen; pledge.visibility = if (pledgeOpen) View.VISIBLE else View.GONE }
        }
        foot.addView(IconView(context, Icon.PRO, Ui.ACCENT), LinearLayout.LayoutParams(Ui.dp(context, 16f), Ui.dp(context, 16f)))
        foot.addView(Ui.text(context, "Fair play pledge: no pay-to-win", 14f, Ui.TEXT, bold = true).also { it.setPadding(Ui.dp(context, 8f), 0, 0, 0) })
        c.addView(full(foot, 16f))
        c.addView(full(pledge, 8f))

        val tabs = SegBar(context, listOf("Pro", "Founder", "Rubies"), 0, SegBar.Style.UNDERLINE) { i ->
            val target = anchors.getOrNull(i) ?: return@SegBar
            pageScroll?.smoothScrollTo(0, maxOf(0, target.top - Ui.dp(context, 10f)))
        }
        return Page("Shop", c, right = wallet(), sub = tabs)
    }

    /** A line of a perk list: a small icon, then the words. */
    private fun perkLine(icon: Icon, tint: Int, text: String): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(IconView(context, icon, tint), LinearLayout.LayoutParams(Ui.dp(context, 20f), Ui.dp(context, 20f)))
        addView(Ui.text(context, text, 15f, Ui.TEXT, gravity = Gravity.START).also { it.setLineSpacing(0f, 1.15f); it.setPadding(Ui.dp(context, 12f), 0, 0, 0) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    }

    /**
     * The Fair Play Pledge: what no purchase, Pro or Ruby ever does. Every line here is a rule the game enforces (the sim never reads the shop or the
     * screen; [Economy] only prices cosmetics and continues; the continue ladder is the one in [Economy.continueCost]), so the card promises nothing the code does not do.
     */
    private fun fairPlayPledge(): LinearLayout {
        val card = card(16f, GlassDrawable.Border.ACTIVE).apply { gravity = Gravity.START }
        val lines = listOf(
            "Nothing here changes the physics. Every pilot flies the same game, on any screen.",
            "Orbs, trails, glows and palettes only change how ArcSkip looks.",
            "A run can use at most 3 continues. Each costs more than the last (" + Economy.continueCost(0) + ", " + Economy.continueCost(1) + ", then " + Economy.continueCost(2) + " Rubies), and the Daily Seed has none.",
            "A run that used a continue goes to the assisted board and never counts on the main one.",
        )
        for ((i, t) in lines.withIndex()) {
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(IconView(context, Icon.CHECK, Ui.ACCENT), LinearLayout.LayoutParams(Ui.dp(context, 16f), Ui.dp(context, 16f)).also { it.topMargin = Ui.dp(context, 2f) })
            row.addView(Ui.text(context, t, 14f, Ui.TEXT, gravity = Gravity.START).also { it.setLineSpacing(0f, 1.2f); it.setPadding(Ui.dp(context, 10f), 0, 0, 0) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            card.addView(full(row, if (i == 0) 0f else 8f))
        }
        return card
    }

    /** One Ruby pack: the gem, how many, and the price to tap. The best value carries its tag. */
    private fun packTile(pk: RubyPack, all: List<RubyPack>): LinearLayout {
        val tile = column().apply {
            val p = Ui.dp(context, 8f)
            setPadding(p, Ui.dp(context, 12f), p, Ui.dp(context, 14f))
            background = Ui.glass(context)
            isClickable = true
            contentDescription = pk.rubies.toString() + " Rubies " + pk.price
            setOnClickListener { host.buyRubyPack(pk.productId) { msg -> post { Toast.makeText(context, msg, Toast.LENGTH_SHORT).show(); if (screen == Screen.SHOP) goto(Screen.SHOP) } } }
        }
        Ui.pressable(tile)
        val best = all.maxByOrNull { it.rubies }?.productId == pk.productId
        tile.addView(IconView(context, Icon.RUBY, RUBY_RED), LinearLayout.LayoutParams(Ui.dp(context, if (best) 36f else 30f), Ui.dp(context, 36f)).also { it.topMargin = Ui.dp(context, 4f) })
        tile.addView(Ui.num(context, pk.rubies.toString(), 23f, Ui.TEXT).also { it.setPadding(0, Ui.dp(context, 8f), 0, 0) })
        tile.addView(Ui.label(context, if (best) "Best value" else "Rubies", if (best) Theme.mix(RUBY_RED, Ui.TEXT, 0.4f) else Ui.DIM).also { it.setPadding(0, Ui.dp(context, 2f), 0, 0) })
        tile.addView(full(Ui.text(context, pk.price, 15f, Ui.TEXT, bold = true).also {
            it.background = Ui.swatch(context, Theme.SLATE_LIFT, 14f)
            it.setPadding(0, Ui.dp(context, 11f), 0, Ui.dp(context, 11f))
        }, 12f))
        return tile
    }

    /** The free route to Rubies: the one-way exchange of Star Shards (100 = 1 Ruby, two a day). Rubies never turn back into shards. */
    private fun buildRubyCard(st: RubyState): LinearLayout {
        val card = card(16f)
        card.addView(full(Ui.text(context, "Trade Star Shards for Rubies: " + st.shardsPerRuby + " shards for 1 Ruby, up to 2 a day. One way only.", 14f, Ui.DIM, gravity = Gravity.START).also { it.setLineSpacing(0f, 1.2f) }))
        val sub = if (st.exchangeLeft <= 0) "Done for today" else st.shardsPerRuby.toString() + " shards, " + st.exchangeLeft + " left today"
        card.addView(full(GlowButton(context, "Exchange for 1 Ruby", if (st.canExchange) GlowButton.Kind.ACCENT else GlowButton.Kind.SECONDARY, Icon.RUBY, sub).also {
            it.dimmed = !st.canExchange
            it.setOnClickListener { Toast.makeText(context, host.exchangeRubies(), Toast.LENGTH_SHORT).show(); goto(Screen.SHOP) }
        }, 12f))
        return card
    }

    /** A section title with a one-line reason (the Pilot card uses it for its Legacy and Flight Log blocks). */
    private fun sectionHead(title: String, why: String): LinearLayout = column().apply {
        setPadding(0, Ui.dp(context, 24f), 0, Ui.dp(context, 10f))
        addView(Ui.display(context, title, 18f, gravity = Gravity.START))
        addView(Ui.text(context, why, 14f, Ui.DIM, gravity = Gravity.START).also { it.setPadding(0, Ui.dp(context, 4f), 0, 0) })
    }

    private fun buy(removeAds: Boolean) {
        host.buy(removeAds) { msg -> post { Toast.makeText(context, msg, Toast.LENGTH_SHORT).show(); if (screen == Screen.SHOP) goto(Screen.SHOP) } }
    }

    // ---- Pro: Run Report, Flight Log ------------------------------------------------------------------------------------

    /** After a run: the full Pro report, or a single tappable line showing what Pro would add. */
    private fun buildRunReport(): LinearLayout {
        val card = card(14f, GlassDrawable.Border.ACTIVE).apply { gravity = Gravity.START }
        val pro = host.isPro()
        val rep = host.runReport()
        val head = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(Ui.text(context, "Run report", 16f, bold = true).also { it.gravity = Gravity.START }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        head.addView(PillTag(context, "Pro", Ui.ACCENT, sizeSp = 9f))
        card.addView(full(head))
        if (pro && rep != null) {
            card.addView(full(statLine("Sweet throws", rep.sweet.toString() + " of " + rep.releases + "  (" + rep.sweetPct + "%)", Ui.ACCENT), 10f))
            card.addView(full(statLine("Planets locked", rep.catches.toString(), Ui.TEXT), 4f))
            card.addView(full(statLine("Ended by", rep.cause, Ui.RED), 4f))
            card.addView(full(Ui.text(context, tipFor(rep), 13f, Ui.DIM, gravity = Gravity.START).also { it.setLineSpacing(0f, 1.2f) }, 10f))
        } else if (pro) {
            card.addView(full(Ui.text(context, "No report for a replayed run.", 13f, Ui.DIM, gravity = Gravity.START), 6f))
        } else {
            card.addView(full(Ui.text(context, "See how many throws were sweet, what ended the run, and a tip for the next one.", 13f, Ui.DIM, gravity = Gravity.START).also { it.setLineSpacing(0f, 1.2f) }, 8f))
            card.addView(full(Ui.text(context, "Unlock with Pro", 14f, Ui.ACCENT, bold = true).also { it.gravity = Gravity.START }, 10f))
            card.isClickable = true
            card.setOnClickListener { settleHeld(); host.leaveGameOver(false); openAfterMenu = Screen.SHOP; host.toMenu() }
        }
        return card
    }

    /** One plain-spoken tip from the numbers of the run, so the report is something to act on and not only to read. */
    private fun tipFor(r: RunReport): String = when {
        r.releases < 3 -> "Too short to read. Fly a little further and the tips begin."
        r.sweetPct < 40 -> "Aim for the bright arc on the ring. Throws inside it fly straight to the next planet."
        r.cause == "Black hole" -> "Black holes pull the orb in. Throw early and wide, away from the dark disc."
        r.cause == "Pirates" -> "Pirates fire along their line. Cross it quickly, or wait for the shot to pass."
        r.cause == "Asteroid belt" -> "Slip through a gap in the belt. Do not cut across a rock."
        r.cause == "Drifted away" -> "Late release. Let go a touch sooner so the orb reaches the next ring."
        r.sweetPct >= 80 -> "Clean flying. The next gain is in the combo, so keep the catches coming."
        else -> "A steady run. Hold for the arc a little longer before you release."
    }

    // ---- Pilot card: record, Flight Log, Legacy crest ---------------------------------------------------------------------

    private fun buildPilot(): Page {
        val c = column()
        val since = host.founderSince()
        val pro = host.isPro()
        val log = host.flightLog()

        // the card itself
        val card = card(18f, if (since != null) GlassDrawable.Border.GOLD else GlassDrawable.Border.ACTIVE).apply { gravity = Gravity.START }
        val head = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(AvatarView(context, host.googleProfile, 72f))
        val who = column().apply { gravity = Gravity.START }
        val tag = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        if (since != null) tag.addView(IconView(context, Icon.CROWN, Ui.GOLD), LinearLayout.LayoutParams(Ui.dp(context, 18f), Ui.dp(context, 18f)).also { it.rightMargin = Ui.dp(context, 8f) })
        tag.addView(Ui.text(context, if (since != null) "Legacy pilot" else "Pilot", 14f, if (since != null) Ui.GOLD else Ui.ACCENT, bold = true))
        who.addView(full(tag))
        who.addView(full(Ui.display(context, host.playerName.ifEmpty { "Pilot" }, 21f, Ui.TEXT, 0f, Gravity.START).also { it.maxLines = 1; it.ellipsize = android.text.TextUtils.TruncateAt.END }, 6f))
        if (host.googleProfile != null) who.addView(full(Ui.text(context, "Signed in with Play Games", 13f, Ui.DIM, gravity = Gravity.START), 6f))
        head.addView(who, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).also { it.leftMargin = Ui.dp(context, 16f) })
        card.addView(full(head))
        card.addView(full(statLine("Best score", Ui.grouped(store.best), Ui.GOLD), 18f))
        card.addView(full(statLine("Deepest sector", (log.bestSector + 1).toString(), Ui.TEXT), 6f))
        card.addView(full(statLine("Best combo", "x" + log.bestStreak, Ui.TEXT), 6f))
        if (since != null) card.addView(full(Ui.text(context, "Founder since " + since + ". Thank you for being here first.", 13f, Ui.GOLD, gravity = Gravity.START), 12f))
        googleActions(card)
        c.addView(full(card))

        // Legacy block: the certificate, or the way to get it
        if (since == null) {
            c.addView(sectionHead("Legacy crest", "Only the first supporters can wear it."))
            c.addView(full(glassColumn(context).also { it.addView(full(NavRow(context, "Founder's Pack", "Crown orb, Flame trail, Dusk palette and this crest", null, Ui.GOLD) { goto(Screen.SHOP) }.also { r -> r.last = true })) }))
        }

        // Flight Log block: the numbers, or the way to open them
        c.addView(sectionHead("Flight Log", if (pro) "Your lifetime throws and what ends your runs." else "A Pro feature: your lifetime accuracy and what ends your runs."))
        if (!pro) {
            c.addView(full(Ui.text(context, "Every run you fly adds to a log of how you throw. Pro opens it.", 13f, Ui.DIM, gravity = Gravity.START).also { it.setLineSpacing(0f, 1.2f) }))
            c.addView(full(glassColumn(context).also { it.addView(full(NavRow(context, "ArcSkip Pro", "No ads, +" + Economy.PRO_SHARD_BONUS_PCT + "% shards, Run Report, Flight Log", null, Ui.ACCENT) { goto(Screen.SHOP) }.also { r -> r.last = true })) }, 10f))
        } else {
            val box = card(14f, GlassDrawable.Border.ACTIVE)
            box.addView(full(statLine("Runs flown", log.runs.toString(), Ui.TEXT)))
            box.addView(full(statLine("Planets locked", log.catches.toString(), Ui.TEXT), 6f))
            box.addView(full(statLine("Sweet throws", log.sweetPct.toString() + "%", Ui.ACCENT), 6f))
            val top = log.topCause()
            box.addView(full(statLine("Most often ended by", top?.label ?: "-", Ui.RED), 6f))
            c.addView(full(box))
            if (log.runs > 0) {
                c.addView(full(Ui.text(context, "What ended your runs", 14f, Ui.DIM, bold = true).also { it.gravity = Gravity.START }, 16f))
                val most = log.lost.values.maxOrNull() ?: 1
                for (cause in app.arcskip.policy.DeathCause.values()) {
                    val n = log.lostTo(cause)
                    if (n <= 0) continue
                    c.addView(full(causeBar(cause.label, n, most), 8f))
                }
            }
        }
        return Page("Pilot card", c)
    }

    /** A label, a bar scaled to the most common cause, and the count. */
    private fun causeBar(label: String, n: Int, most: Int): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(Ui.text(context, label, 13f, Ui.TEXT, gravity = Gravity.START), LinearLayout.LayoutParams(Ui.dp(context, 120f), ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(Meter(context, n, maxOf(most, 1), tint = Theme.mix(Ui.RED, Ui.TEXT, 0.25f)), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(Ui.num(context, n.toString(), 13f, Ui.DIM).also { it.setPadding(Ui.dp(context, 10f), 0, 0, 0) })
    }

    // ---- League card (on the Ranks screen) ---------------------------------------------------------------------------

    /**
     * The weekly league: its tier, the pilot's rank in the pod and an orbit for where that sits between last and first. The orbit is the standing in the pod
     * ((total - rank) / (total - 1)), the one thing this build knows; promotion lines come with the server.
     */
    private fun buildLeagueCard(): LinearLayout {
        val card = card(14f)
        val body = column()
        body.addView(full(ShimmerRows(context, 1)))
        card.addView(full(body))
        fun words(title: String, line: String): LinearLayout = column().apply {
            gravity = Gravity.START
            addView(Ui.text(context, "Weekly league", 13f, Ui.DIM, gravity = Gravity.START))
            addView(full(Ui.text(context, title, 17f, bold = true, gravity = Gravity.START), 2f))
            addView(full(Ui.text(context, line, 13f, Ui.DIM, gravity = Gravity.START).also { it.setLineSpacing(0f, 1.15f) }, 3f))
        }
        fun fill(mark: View, text: View, tag: View? = null) {
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            row.addView(mark)
            row.addView(text, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).also { it.leftMargin = Ui.dp(context, 14f) })
            if (tag != null) row.addView(tag)
            body.addView(full(row))
        }
        val mine = token
        host.loadLeague { v ->
            post {
                if (mine != token || screen != Screen.RANKS) return@post
                body.removeAllViews()
                val r = v.rank
                val n = v.total
                when {
                    !v.connected -> fill(ArcGauge(context, 0f, icon = Icon.LOCK), words("Coming soon", "The league needs the game server, which this build is not connected to yet."))
                    v.signedOut -> fill(ArcGauge(context, 0f, icon = Icon.TROPHY), words("Sign in to join", "Sign in to Google Play Games to be placed in a league pod."))
                    v.error != null -> fill(ArcGauge(context, 0f, icon = Icon.INFO), words("Could not load the league", v.error))
                    r != null && n != null -> {
                        val frac = if (n <= 1) 1f else ((n - r).toFloat() / (n - 1).toFloat()).coerceIn(0f, 1f)
                        fill(gauge(context, ArcGauge(context, frac, sizeDp = 64f), Ui.num(context, r.toString(), 18f)), words(v.division + " tier", "Rank $r of $n this week"), if (v.sample) PillTag(context, "Test build", Ui.AMBER) else null)
                    }
                    else -> fill(ArcGauge(context, 0f, icon = Icon.TROPHY), words(v.division + " tier", "Play a run this week to be placed"), if (v.sample) PillTag(context, "Test build", Ui.AMBER) else null)
                }
            }
        }
        return card
    }

    // ---- Daily Seed ------------------------------------------------------------------------------------------------------

    private fun buildDaily(): Page {
        val c = column()
        val v = host.dailyView()
        c.addView(full(DailyConstellation(context), 4f))
        c.addView(full(Ui.display(context, "Same planets for everyone", 24f), 12f))
        c.addView(full(Ui.text(context, "One layout for " + v.dateLabel + ". A new one arrives at midnight UTC.", 15f, Ui.DIM).also { it.setLineSpacing(0f, 1.2f) }, 10f))
        val tiles = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        fun tile(k: String, n: String) = statChip(context, k, n, Ui.TEXT).also { it.background = Ui.glass(context) }
        tiles.addView(weighted(tile("Best today", if (v.bestToday > 0) Ui.grouped(v.bestToday) else "-"), 0f, 4f))
        tiles.addView(weighted(tile("Runs used", v.used.toString() + "/" + v.allowed), 4f, 4f))
        tiles.addView(weighted(tile("Extra left", v.adAttemptsLeft.coerceAtLeast(0).toString()), 4f, 0f))
        c.addView(full(tiles, 24f))
        c.addView(full(Ui.text(context, "Your first run is free; an extra one takes a short video. Practice earns nothing. Daily scores stay on this device for now.", 13f, Ui.DIM).also { it.setLineSpacing(0f, 1.25f) }, 16f))

        // the ways to fly, always in reach under the page
        val ways = column()
        when (v.access) {
            DailyView.FREE, DailyView.GRANTED -> ways.addView(full(GlowButton(context, if (v.access == DailyView.FREE) "Play today's seed" else "Play extra attempt", GlowButton.Kind.PRIMARY, Icon.PLAY).also { b ->
                b.setOnClickListener { host.playDaily(false) }
            }))
            DailyView.NEEDS_AD -> {
                if (v.adReady) {
                    ways.addView(full(GlowButton(context, "Extra attempt", GlowButton.Kind.ACCENT, Icon.AD, "Watch a short video").also { b ->
                        b.setOnClickListener { b.isEnabled = false; host.buyDailyAttempt { msg -> post { Toast.makeText(context, msg, Toast.LENGTH_SHORT).show(); if (screen == Screen.DAILY) goto(Screen.DAILY) } } }
                    }))
                } else ways.addView(full(Ui.text(context, "No video is ready right now. Try again in a moment, or practise.", 14f, Ui.TEXT)))
            }
            else -> ways.addView(full(Ui.text(context, "No attempts left today. Come back tomorrow, or practise.", 14f, Ui.TEXT)))
        }
        ways.addView(full(GlowButton(context, "Practice", GlowButton.Kind.SECONDARY).also { it.setOnClickListener { host.playDaily(true) } }, 10f))
        return Page("Daily seed", c, bottom = ways)
    }

    // ---- Missions ---------------------------------------------------------------------------------------------------------

    private fun buildMissions(): Page {
        val c = column()
        val missions = host.missions()
        val clock = Ui.text(context, "", 14f, Ui.DIM, gravity = Gravity.START)
        c.addView(full(clock))
        val mine = token
        fun tick() {
            val left = 86_400_000L - System.currentTimeMillis() % 86_400_000L
            clock.text = "Three new missions in " + String.format("%d:%02d:%02d", left / 3_600_000L, left / 60_000L % 60L, left / 1000L % 60L)
            postDelayed({ if (mine == token && screen == Screen.MISSIONS) tick() }, 1000L)
        }
        tick()

        for (m in missions) {
            val ready = m.done && !m.claimed
            val mc = card(14f, if (ready) GlassDrawable.Border.ACTIVE else GlassDrawable.Border.DEFAULT)
            val line = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            val frac = if (m.target > 0) minOf(m.progress, m.target).toFloat() / m.target else 0f
            line.addView(ArcGauge(context, if (m.done) 1f else frac, if (m.claimed) Ui.FAINT else Ui.ACCENT, icon = if (m.done) Icon.CHECK else Icon.TARGET))
            val words = column().apply { gravity = Gravity.START }
            words.addView(Ui.text(context, m.title, 16f, if (m.claimed) Ui.DIM else Ui.TEXT, bold = true, gravity = Gravity.START).also { it.setLineSpacing(0f, 1.1f) })
            val state = when {
                ready -> "Done. Claim your shards"
                m.claimed -> if (m.boosted) "Claimed twice over" else "Claimed"
                else -> minOf(m.progress, m.target).toString() + " of " + m.target
            }
            words.addView(full(Ui.text(context, state, 14f, if (ready) Ui.TEXT else Ui.DIM, gravity = Gravity.START), 3f))
            line.addView(words, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).also { it.leftMargin = Ui.dp(context, 12f) })
            if (!m.claimed) {
                line.addView(Ui.text(context, "+" + m.reward, 16f, Ui.TEXT, bold = true), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.leftMargin = Ui.dp(context, 8f) })
                line.addView(IconView(context, Icon.GEM, Ui.ACCENT), LinearLayout.LayoutParams(Ui.dp(context, 18f), Ui.dp(context, 18f)).also { it.leftMargin = Ui.dp(context, 5f) })
            }
            mc.addView(full(line))
            fun done(msg: String) { Toast.makeText(context, msg, Toast.LENGTH_SHORT).show(); if (screen == Screen.MISSIONS) goto(Screen.MISSIONS) }
            if (ready) {
                val btns = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                btns.addView(weighted(GlowButton(context, "Claim " + m.reward, GlowButton.Kind.PRIMARY).also { b ->
                    b.setOnClickListener { b.isEnabled = false; host.claimMission(m.index, false) { msg -> post { done(msg) } } }
                }, 0f, if (m.canBoost) 5f else 0f))
                if (m.canBoost) btns.addView(weighted(GlowButton(context, "Claim " + (m.reward * 2), GlowButton.Kind.ACCENT, Icon.AD, "With a short video").also { b ->
                    b.heightDp = 58f
                    b.setOnClickListener { b.isEnabled = false; host.claimMission(m.index, true) { msg -> post { done(msg) } } }
                }, 5f, 0f))
                mc.addView(full(btns, 14f))
            }
            c.addView(full(mc, 12f))
        }
        // the other thing to do today
        val daily = glassColumn(context)
        daily.addView(full(NavRow(context, "Daily seed", dailyStatus(host.dailyView()), null) { goto(Screen.DAILY) }.also { it.last = true }))
        c.addView(full(daily, 12f))
        c.addView(full(Ui.text(context, "Every run also earns 1 Star Shard per 10 points.", 13f, Ui.DIM), 16f))
        return Page("Missions", c, right = wallet())
    }

    // ---- Locker -------------------------------------------------------------------------------------------------------------

    /** A previous or next key of the Locker stage: a 48 dp disc with a chevron ([flip] points it right). */
    private fun arrowKey(flip: Boolean, desc: String, onTap: () -> Unit): View = RoundButton(context, Icon.BACK).apply {
        contentDescription = desc
        rotation = if (flip) 180f else 0f
        setOnClickListener { onTap() }
    }

    /**
     * The Locker is a live stage: the real cosmetic code on an orbit round a planet, so the orb, trail, glow or sky on show is exactly what flies.
     * Under it, the name and what you can do with it. All of that stays put while the grid of choices scrolls, so a tap on any of them is answered in
     * view. The four kinds are tabs under the header.
     */
    private fun buildLocker(): Page {
        val st = host.locker()
        val kinds = listOf("ORB", "TRAIL", "GLOW", "PALETTE")
        val items = st.items.filter { it.kind == lockerKind }
        val tabs = SegBar(context, listOf("Orbs", "Trails", "Glows", "Palettes"), kinds.indexOf(lockerKind), SegBar.Style.UNDERLINE) { i ->
            if (kinds[i] != lockerKind) { lockerKind = kinds[i]; lockerIdx = -1; instant = true; goto(Screen.LOCKER) }
        }
        val c = column()
        if (items.isEmpty()) {
            c.addView(full(Ui.text(context, "Nothing here yet.", 14f, Ui.DIM), 40f))
            return Page("Locker", c, right = wallet(), sub = tabs)
        }
        val idx = if (lockerIdx in items.indices) lockerIdx else {
            val buy = items.indexOfFirst { it.canBuy && !it.owned }
            if (buy >= 0) buy else items.indexOfFirst { it.equipped }.coerceAtLeast(0)
        }
        lockerIdx = idx
        val item = items[idx]
        fun flick(to: Int) { lockerIdx = (to + items.size) % items.size; instant = true; goto(Screen.LOCKER) }

        // the stage, with an arrow either side
        val stageH = maxOf(Ui.dp(context, 150f), (layerH() * (if (compact) 0.22f else 0.26f)).toInt())
        val stage = FrameLayout(context)
        val setStyle = if (item.loadout.isEmpty()) 0 else if (lockerKind == "ORB") item.style - 7 else if (lockerKind == "TRAIL" || lockerKind == "GLOW") item.style else 0
        stage.addView(LockerStage(context, lockerKind, item.style, item.argb, 0.5f, setStyle, if (lockerKind == "ORB" && item.loadout.isEmpty() && item.id != "orb.default") item.argb else 0), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, stageH))
        stage.addView(arrowKey(false, "Previous") { flick(idx - 1) }, FrameLayout.LayoutParams(Ui.dp(context, 48f), Ui.dp(context, 48f), Gravity.START or Gravity.CENTER_VERTICAL))
        stage.addView(arrowKey(true, "Next") { flick(idx + 1) }, FrameLayout.LayoutParams(Ui.dp(context, 48f), Ui.dp(context, 48f), Gravity.END or Gravity.CENTER_VERTICAL))
        val pinned = column()
        pinned.addView(full(stage))

        val sub = when {
            item.trialRunsLeft > 0 -> "Trial: " + item.trialRunsLeft + (if (item.trialRunsLeft == 1) " run left" else " runs left")
            item.owned && item.price == 0 && !item.founder && item.rubies == 0 -> "Included"
            item.owned && item.founder -> "Founder's Pack"
            item.owned -> "Unlocked"
            item.founder -> "Comes with the Founder's Pack"
            item.rubies > 0 -> item.rubies.toString() + " Rubies"
            else -> item.price.toString() + " Star Shards"
        }
        // the name on the left, the one thing to do with it on the right
        val usable = item.owned || item.trialRunsLeft > 0
        val main: GlowButton? = when {
            item.equipped -> null
            usable -> GlowButton(context, "Equip", GlowButton.Kind.PRIMARY).also { b -> b.setOnClickListener { host.lockerEquip(item.id); goto(Screen.LOCKER) } }
            item.pro -> GlowButton(context, "Get Pro", GlowButton.Kind.ACCENT, Icon.PRO).also { b -> b.setOnClickListener { goto(Screen.SHOP) } }
            item.founder -> GlowButton(context, "Founder", GlowButton.Kind.PRESTIGE, Icon.CROWN).also { b -> b.setOnClickListener { goto(Screen.SHOP) } }
            item.canBuy -> GlowButton(context, "Unlock", GlowButton.Kind.PRIMARY, Icon.GEM).also { b ->
                b.setOnClickListener { Toast.makeText(context, host.lockerBuy(item.id), Toast.LENGTH_SHORT).show(); instant = true; goto(Screen.LOCKER) }
            }
            item.rubies > 0 && item.canBuyRubies -> GlowButton(context, "Unlock", GlowButton.Kind.PRIMARY, Icon.RUBY).also { b ->
                b.setOnClickListener { Toast.makeText(context, host.lockerBuyRubies(item.id), Toast.LENGTH_SHORT).show(); instant = true; goto(Screen.LOCKER) }
            }
            item.rubies > 0 -> GlowButton(context, "Get Rubies", GlowButton.Kind.ACCENT, Icon.RUBY).also { b -> b.setOnClickListener { goto(Screen.SHOP) } }
            else -> null
        }
        val act = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val words = column().apply { gravity = Gravity.START }
        words.addView(full(Ui.display(context, item.name, 19f, gravity = Gravity.START).also { it.maxLines = 2; it.setLineSpacing(0f, 1.05f) }))
        words.addView(full(Ui.text(context, sub, 14f, if (item.founder) Ui.GOLD else if (item.trialRunsLeft > 0) Ui.ACCENT else Ui.DIM, gravity = Gravity.START), 4f))
        act.addView(words, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).also { it.rightMargin = Ui.dp(context, 12f) })
        if (main != null) act.addView(main, LinearLayout.LayoutParams(Ui.dp(context, 156f), ViewGroup.LayoutParams.WRAP_CONTENT))
        else act.addView(PillTag(context, if (item.equipped) "Equipped" else "Locked", if (item.equipped) Ui.ACCENT else Ui.DIM, filled = item.equipped, sizeSp = 14f))
        pinned.addView(act, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, 64f)).also { it.topMargin = Ui.dp(context, 4f) })

        // the second row: a trial of what is not owned yet, and the rest of the loadout. It keeps its height when empty, so the grid never jumps
        val more = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val extras = ArrayList<GlowButton>()
        if (!usable && item.canTrial && st.trialAdReady) extras.add(GlowButton(context, "Try for 3 runs", GlowButton.Kind.SECONDARY, Icon.AD).also { b ->
            b.setOnClickListener { host.lockerTrial(item.id) { msg -> post { Toast.makeText(context, msg, Toast.LENGTH_SHORT).show(); if (screen == Screen.LOCKER) goto(Screen.LOCKER) } } }
        })
        if (item.loadout.isNotEmpty()) {
            val setItems = st.items.filter { it.loadout == item.loadout }
            if (setItems.any { it.owned || it.trialRunsLeft > 0 } && setItems.any { !it.equipped && (it.owned || it.trialRunsLeft > 0) }) {
                extras.add(GlowButton(context, "Equip full set", GlowButton.Kind.SECONDARY).also { b -> b.setOnClickListener { host.lockerEquipSet(item.loadout); instant = true; goto(Screen.LOCKER) } })
            }
        }
        extras.forEachIndexed { k, b -> b.heightDp = 48f; more.addView(weighted(b, if (k == 0) 0f else 5f, if (k == extras.size - 1) 0f else 5f)) }
        pinned.addView(more, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, 48f)).also { it.topMargin = Ui.dp(context, 8f) })

        // the grid of choices, four to a row, more on a wide window
        val per = if (columnWidth() >= Ui.dp(context, 440f)) 5 else 4
        for ((n, rowItems) in items.withIndex().chunked(per).withIndex()) {
            val r = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            for ((k, iv) in rowItems.withIndex()) {
                val i = iv.index
                val li = iv.value
                val have = li.owned || li.trialRunsLeft > 0
                val thumbSet = if (li.loadout.isEmpty()) 0 else if (lockerKind == "ORB") li.style - 7 else if (lockerKind == "TRAIL" || lockerKind == "GLOW") li.style else 0
                val thumb = OrbThumb(context, li.argb, i == idx, !have, li.name, li.style, li.founder, lockerKind, thumbSet)
                thumb.setOnClickListener { _ -> flick(i) }
                r.addView(weighted(thumb, if (k == 0) 0f else 5f, if (k == per - 1) 0f else 5f))
            }
            for (pad in rowItems.size until per) r.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f).also { it.leftMargin = Ui.dp(context, 5f); it.rightMargin = Ui.dp(context, if (pad == per - 1) 0f else 5f) })
            c.addView(full(r, if (n == 0) 0f else 10f))
        }
        c.addView(full(Ui.text(context, "Cosmetics change how ArcSkip looks, never how it plays.", 13f, Ui.DIM), 18f))
        return Page("Locker", c, right = wallet(), sub = tabs, pinned = pinned)
    }

    // ---- Pause ----------------------------------------------------------------------------------------------------------

    private fun buildPause(score: Int, streak: Int): LinearLayout {
        val c = column()
        c.addView(Ui.display(context, "Paused", 20f, Ui.DIM))
        c.addView(scoreOrbit(score, Ui.num(context, Ui.grouped(score), 48f)), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = Ui.dp(context, 12f) })
        c.addView(Ui.text(context, toNextSector(score) + (if (streak > 1) "  ·  streak $streak" else ""), 15f, Ui.DIM))
        c.addView(full(GlowButton(context, "Resume", GlowButton.Kind.HERO, Icon.PLAY).also { it.setOnClickListener { host.resume() } }, 28f))
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(weighted(GlowButton(context, "Restart", GlowButton.Kind.SECONDARY, Icon.RESTART).also { it.setOnClickListener { host.restart() } }, 0f, 5f))
        row.addView(weighted(GlowButton(context, "Exit", GlowButton.Kind.SECONDARY, Icon.HOME).also { it.setOnClickListener { host.toMenu() } }, 5f, 0f))
        c.addView(full(row, 12f))
        val sound = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        sound.addView(musicButton(52f))
        sound.addView(muteButton(52f), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.leftMargin = Ui.dp(context, 14f) })
        c.addView(full(sound, 20f))
        return c
    }

    /** The big orbit of Pause and of a finished run: how far [score] got through its sector, with [number] and the sector in the middle. */
    private fun scoreOrbit(score: Int, number: TextView, tint: Int = Ui.ACCENT): View {
        val mid = column()
        mid.addView(number)
        mid.addView(Ui.text(context, "Sector " + (Tuning.tierOf(score) + 1), 15f, Ui.DIM, bold = true).also { it.setPadding(0, Ui.dp(context, 6f), 0, 0) })
        return gauge(context, ArcGauge(context, sectorFrac(score), tint, if (compact) 176f else 216f, open = true), mid)
    }

    // ---- Game over ------------------------------------------------------------------------------------------------------

    /** Counts a finished run in the on-device record: runs, best score and streak, the Daily streak and the sector medals. A practice Daily run counts for nothing. */
    private fun recordRun(score: Int, streak: Int, daily: Boolean, practice: Boolean, continues: Int) {
        val rewards = RunBook.record(store, score, streak, daily, practice, continues, book)
        if (rewards.isNotEmpty()) host.grantRubies(rewards)
    }

    /** The offer on the Game Over card is over without a revive (declined, failed, or the card was left): the held run is recorded as it ended. */
    private fun settleHeld() {
        val h = heldRun ?: return
        heldRun = null
        recordRun(h[0], h[1], h[2] == 1, h[3] == 1, h[4])
    }


    /** A caption over a value, centred: one cell of the strip under a finished run. */
    private fun stripCell(label: String, value: String, color: Int): LinearLayout = column().apply {
        addView(Ui.label(context, label, Ui.DIM))
        addView(Ui.num(context, value, 19f, color).also { it.setPadding(0, Ui.dp(context, 4f), 0, 0) })
    }

    /** A caption on the left and its value on the right: the lines of a card of facts. */
    private fun statLine(label: String, value: String, color: Int): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(Ui.text(context, label, 14f, Ui.DIM, gravity = Gravity.START), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(Ui.text(context, value, 15f, color, bold = true, gravity = Gravity.END))
    }


    private fun buildOver(score: Int, streak: Int, outcome: Int, score2: Int, duel: Boolean): Page {
        val c = column()
        val prevBest = store.best
        val offered = !duel && host.reviveAvailable(score, prevBest)
        val used = if (duel) 0 else host.continuesUsed()
        if (duel) {
            val card = card(20f)
            val (title, color) = when (outcome) {
                1 -> "Player 1 wins" to Ui.ACCENT
                2 -> "Player 2 wins" to Theme.HAZARD_INDIGO
                else -> "A draw" to Ui.TEXT
            }
            card.addView(Ui.text(context, "Duel", 14f, Ui.DIM))
            card.addView(Ui.gap(context, 6f))
            card.addView(Ui.display(context, title, 26f, color))
            card.addView(Ui.gap(context, 18f))
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            row.addView(weighted(scoreBlock("Player 1", score, Ui.ACCENT)))
            row.addView(View(context).apply { setBackgroundColor(Theme.HAIR_DEFAULT) }, LinearLayout.LayoutParams(maxOf(1, Ui.dp(context, 1f)), Ui.dp(context, 56f)))
            row.addView(weighted(scoreBlock("Player 2", score2, Theme.HAZARD_INDIGO)))
            card.addView(full(row))
            c.addView(full(card))
        } else {
            val daily = host.runIsDaily
            val practice = host.runIsPractice
            val newBest = !daily && score > prevBest
            // a run held open for a continue offer is recorded once the offer is settled; any other run is recorded now
            if (offered) heldRun = intArrayOf(score, streak, if (daily) 1 else 0, if (practice) 1 else 0, used)
            else { heldRun = null; recordRun(score, streak, daily, practice, used) }
            val sector = Tuning.tierOf(score)
            // the head: what ended or, on a record, how far it beat the old best; then the score on its orbit through the sector
            val record = newBest && score > 0
            val headline = when {
                record -> "New best" + (if (prevBest > 0) "  +" + Ui.grouped(score - prevBest) else "")
                daily -> if (practice) "Daily practice" else "Daily seed"
                else -> "Orbit lost"
            }
            c.addView(Ui.display(context, headline, 20f, if (record) Ui.GOLD else Ui.DIM))
            val big = Ui.num(context, "0", if (score >= 1000) 42f else 54f, Ui.TEXT)
            c.addView(scoreOrbit(score, big, if (record) Ui.GOLD else Ui.ACCENT), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = Ui.dp(context, 8f) })
            animateCount(big, score)
            c.addView(Ui.text(context, toNextSector(score), 15f, Ui.DIM))
            if (used > 0) c.addView(PillTag(context, if (used == 1) "Assisted, 1 continue" else "Assisted, $used continues", Ui.AMBER), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = Ui.dp(context, 10f) })
            // a chance to go on comes before the details, while the run is still warm
            if (offered) c.addView(full(continueCard(used), 16f))
            // the strip: streak, best, shards
            val shards = host.runShards(score)
            val strip = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, Ui.dp(context, 14f), 0, Ui.dp(context, 14f))
                background = Ui.glass(context)
            }
            fun cell(label: String, value: String, color: Int) = strip.addView(stripCell(label, value, color), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            cell("Best streak", maxOf(streak, 0).toString(), Ui.TEXT)
            cell("Best score", Ui.grouped(maxOf(prevBest, score)), Ui.GOLD)
            cell(if (host.isPro()) "Shards, +" + Economy.PRO_SHARD_BONUS_PCT + "%" else "Shards", if (shards > 0) "+$shards" else "0", Ui.ACCENT)
            c.addView(full(strip, 16f))
            if (!(daily && practice) && score > 0) {
                val medal = book.medalsFor(score, used == 0)[sector]
                val worldOpen = book.isOpen(book.worldOf(sector), medals(), store.dailyStreakOn(dayNow()))
                val shut = !worldOpen && !offered
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(Ui.dp(context, 18f), Ui.dp(context, 14f), Ui.dp(context, 18f), Ui.dp(context, 14f))
                    background = Ui.glass(context)
                }
                row.addView(MedalDot(context, if (shut) 0 else medal, 24f))
                val said = if (shut) "This world's medals are still locked" else if (medal == 0) "No medal in sector " + (sector + 1) + " this time" else Medal.name(medal).replaceFirstChar { it.uppercase() } + " medal, sector " + (sector + 1)
                row.addView(Ui.text(context, said, 15f, if (medal > 0 && !shut) Ui.TEXT else Ui.DIM, bold = medal > 0 && !shut, gravity = Gravity.START), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).also { it.leftMargin = Ui.dp(context, 12f) })
                c.addView(full(row, 10f))
            }
            c.addView(full(buildRunReport(), 10f))
            val ready = host.missions().count { it.done && !it.claimed }
            if (ready > 0) c.addView(full(Ui.text(context, if (ready == 1) "A mission reward is ready to claim" else "$ready mission rewards are ready to claim", 14f, Ui.ACCENT, bold = true), 12f))
        }
        // Play again and the ways out stay in reach of the thumb, however long the result is
        val bar = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        fun small(icon: Icon, what: String, tap: () -> Unit) = bar.addView(RoundButton(context, icon, 52f).also { it.contentDescription = what; it.setOnClickListener { tap() } }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.rightMargin = Ui.dp(context, 8f) })
        small(Icon.HOME, "Home") { settleHeld(); host.leaveGameOver(false); host.toMenu() }
        if (!duel) {
            // the narrowest phones keep the width for Play again; Ranks is one tab away from Home
            if (columnWidth() >= Ui.dp(context, 320f)) small(Icon.TROPHY, "Ranks") { settleHeld(); host.leaveGameOver(false); boardScope = BoardScope.ALL; boardAssisted = used > 0; openAfterMenu = Screen.RANKS; host.toMenu() }
            small(Icon.SHARE, "Share") { host.share(score) }
        }
        bar.addView(weighted(GlowButton(context, if (duel) "Rematch" else if (host.runIsDaily) "Back to Daily" else "Play again", GlowButton.Kind.PRIMARY, if (host.runIsDaily) Icon.CALENDAR else Icon.RESTART).also { it.setOnClickListener { settleHeld(); host.leaveGameOver(true); host.restart() } }, 2f, 0f))
        return Page(null, c, bottom = bar, centred = true)
    }

    /** The offer to carry on a run that just ended: a video, the last continue for Star Shards, or Rubies. */
    private fun continueCard(used: Int): LinearLayout {
        val videoOk = host.videoContinueOffered()
        val left = host.continuesLeft().coerceIn(0, 3)
        val which = (used + 1).coerceIn(1, 3).toString() + " of 3"
        val last = videoOk && left == 1 && host.canPayContinue()
        val revive = card(14f, GlassDrawable.Border.ACTIVE).apply { gravity = Gravity.START }
        revive.addView(Ui.text(context, "Continue this run?", 17f, bold = true).also { it.gravity = Gravity.START })
        revive.addView(full(Ui.text(context, "Continue " + which + ". It moves this run to the assisted board, and each one costs more.", 14f, Ui.DIM, gravity = Gravity.START).also { it.setLineSpacing(0f, 1.2f) }, 6f))
        val buttons = ArrayList<GlowButton>()
        fun offerFailed(video: GlowButton) {
            if (host.canPayContinueRubies()) { // the offer is still open for Rubies
                video.visibility = View.GONE
                buttons.forEach { it.isEnabled = true }
                Toast.makeText(context, "The video was not finished. You can still continue with Rubies.", Toast.LENGTH_SHORT).show()
                return
            }
            settleHeld()
            buttons.forEach { it.visibility = View.GONE }
            Toast.makeText(context, "The video was not finished, so the run ends here.", Toast.LENGTH_SHORT).show()
        }
        // every continue button waits RUBY_TAP_GUARD_MS (a sweep fills it) after the card appears, so a late tap from play can never spend anything
        if (videoOk) {
            val cont = GlowButton(context, "Continue", GlowButton.Kind.ACCENT, Icon.AD, "Watch a short video")
            buttons.add(cont)
            cont.setOnClickListener {
                buttons.forEach { it.isEnabled = false }
                host.watchAdToContinue { ok ->
                    post {
                        if (ok) heldRun = null // the run goes on; its card is built again if it ends again
                        else offerFailed(cont)
                    }
                }
            }
            revive.addView(full(cont, 12f))
        }
        if (last) {
            val pay = GlowButton(context, "Continue for " + host.continueShardCost + " shards", GlowButton.Kind.SECONDARY, Icon.GEM, "The last one")
            buttons.add(pay)
            pay.setOnClickListener {
                buttons.forEach { it.isEnabled = false }
                if (host.payToContinue()) heldRun = null
                else {
                    buttons.forEach { it.isEnabled = true }
                    Toast.makeText(context, "Not enough Star Shards for that.", Toast.LENGTH_SHORT).show()
                }
            }
            revive.addView(full(pay, 6f))
        }
        if (host.canPayContinueRubies()) {
            val ruby = GlowButton(context, "Continue for " + host.continueRubyCost + " Rubies", if (videoOk) GlowButton.Kind.SECONDARY else GlowButton.Kind.ACCENT, Icon.RUBY, "You have " + host.rubies)
            buttons.add(ruby)
            ruby.setOnClickListener {
                buttons.forEach { it.isEnabled = false }
                if (host.payToContinueRubies()) heldRun = null
                else {
                    buttons.forEach { it.isEnabled = true }
                    Toast.makeText(context, "Not enough Rubies for that.", Toast.LENGTH_SHORT).show()
                }
            }
            revive.addView(full(ruby, if (videoOk) 6f else 12f))
        }
        buttons.forEach { it.armGuard(RUBY_TAP_GUARD_MS) }
        return revive
    }

    private fun scoreBlock(label: String, score: Int, color: Int): LinearLayout = column().also {
        it.addView(Ui.label(context, label, color, 14f))
        it.addView(Ui.num(context, Ui.grouped(score), 34f, Ui.TEXT).also { t -> t.setPadding(0, Ui.dp(context, 6f), 0, 0) })
    }

    private fun animateCount(view: TextView, to: Int) {
        if (to <= 0) { view.text = "0"; return }
        counter = ValueAnimator.ofInt(0, to).apply {
            duration = minOf(900L, 250L + to * 8L)
            addUpdateListener { view.text = Ui.grouped(it.animatedValue as Int) }
            start()
        }
    }

    companion object {
        /** The tabs of the bottom bar, in order. Everything else is a page opened from one of them. */
        private val TABS = listOf(Screen.MISSIONS, Screen.LOCKER, Screen.HOME, Screen.RANKS, Screen.SHOP)
        private val GOOGLE_PAGES = listOf(Screen.HOME, Screen.RANKS, Screen.SETTINGS, Screen.PILOT) // the pages that show who is signed in
        const val MENU = UiState.MENU
        const val PLAYING = UiState.PLAYING
        const val PAUSED = UiState.PAUSED
        const val OVER = UiState.OVER
    }
}
