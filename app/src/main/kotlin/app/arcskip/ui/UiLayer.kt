package app.arcskip.ui

import android.animation.ValueAnimator
import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.util.TypedValue
import android.view.WindowInsets
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import app.arcskip.BuildConfig
import app.arcskip.engine.render.UiState
import app.arcskip.policy.Economy
import app.arcskip.policy.RubyRewards
import app.arcskip.policy.SectorBook
import app.arcskip.sim.Tuning

/**
 * Every screen that is not the game itself: Home, Ranks, Shop, Settings, How to play, and the Pause and Game Over cards. Plain Android
 * views over the game surface, so text, buttons and scrolling behave like the rest of the phone. It never touches the sim: it is told what
 * state the game is in ([onGameState], on the UI thread) and calls back through [Host].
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
        val playGamesAvailable: Boolean
        fun openPlayGames()
        /** The guided first run was played through to its last step (not skipped): the place for its one-time reward. */
        fun coachFinished()
        /** The signed-in Google Play Games name, or null when nobody is signed in. Answers on the main thread. */
        fun googleName(done: (String?) -> Unit)

        // Shop and ads
        fun shopState(): ShopState
        fun buy(removeAds: Boolean, done: (String) -> Unit)
        fun restorePurchases(done: (String) -> Unit)
        val adPreviewAvailable: Boolean
        fun previewAd(kind: AdPreview)
        /** True when a banner ad takes the bottom of the menu screens, so the content leaves room for it. */
        val bannerSpace: Boolean
        /** How tall that room is, in dp: the banner's height plus a little air (64 for a phone's 50 dp banner). */
        val bannerSpaceDp: Float get() = 64f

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
    private var openAfterMenu: Screen? = null // a screen to land on when the game reports the menu (set by Game Over's Ranks button)
    private var instant = false // the next screen swap skips the fade (flicking through the orbs)
    private var lockerKind = "ORB"
    private var lockerIdx = -1 // the orb on show in the Orbs screen; -1 picks the first one you can unlock, else the one you wear
    private val book = SectorBook(Tuning.TIER_FROM)
    private var sectorWorld = -1 // the world on show in the Sectors screen; -1 picks the one you are in
    private var heldRun: IntArray? = null // a run whose Game Over card offers a continue: score, streak, daily, practice, continues used. Recorded when the offer is settled
    private var token = 0 // bumped on every screen change so a late network answer cannot draw onto the wrong screen

    init {
        addView(scrim, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        scroll.isFillViewport = true
        scroll.isVerticalScrollBarEnabled = false
        scroll.overScrollMode = OVER_SCROLL_NEVER
        // WRAP_CONTENT (stretched to the window by isFillViewport when the card is shorter): a tall card then scrolls instead of spilling off both edges
        scroll.addView(holder, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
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
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        panelWidth = minOf(w - Ui.dp(context, 40f), Ui.dp(context, 400f))
        val hDp = h / resources.displayMetrics.density
        val wasCompact = compact
        compact = hDp < 700f
        if (compact != wasCompact && visibility == VISIBLE && kind == MENU && screen == Screen.HOME) goto(Screen.HOME)
        for (i in 0 until holder.childCount) {
            val c = holder.getChildAt(i)
            (c.layoutParams as LayoutParams).width = panelWidth
            c.requestLayout()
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
        when (state) {
            PLAYING -> visibility = GONE
            MENU -> {
                settleHeld()
                dimBackground(false)
                val target = openAfterMenu ?: Screen.HOME
                openAfterMenu = null
                goto(target)
            }
            PAUSED -> {
                dimBackground(true)
                show(buildPause(score))
            }
            OVER -> {
                if (was == OVER) return
                dimBackground(true)
                show(buildOver(score, streak, outcome, score2, duel))
            }
        }
    }

    private fun dimBackground(on: Boolean) {
        scrim.setBackgroundColor(if (on) Color.argb(if (kind == OVER) 232 else 200, 0, 0, 0) else Color.TRANSPARENT)
    }

    /** The next time the game reports the menu, land on the Daily Seed screen (a Daily run's Retry and Restart go there). */
    fun openDailyAfterMenu() { openAfterMenu = Screen.DAILY }

    /** Back gesture. True when the layer used it. */
    fun handleBack(): Boolean {
        if (visibility != VISIBLE) return false
        return when (kind) {
            MENU -> if (coachView != null) { hideCoach(); true } else if (screen != Screen.HOME) { goto(Screen.HOME); true } else false
            PAUSED -> { host.resume(); true }
            OVER -> { settleHeld(); host.leaveGameOver(false); host.toMenu(); true }
            else -> false
        }
    }

    private fun goto(s: Screen) {
        screen = s
        token++
        show(
            when (s) {
                Screen.HOME -> buildHome()
                Screen.HOWTO -> buildHowTo()
                Screen.SETTINGS -> buildSettings()
                Screen.RANKS -> buildRanks()
                Screen.SHOP -> buildShop()
                Screen.DAILY -> buildDaily()
                Screen.MISSIONS -> buildMissions()
                Screen.LOCKER -> buildLocker()
                Screen.SECTORS -> buildSectors()
                Screen.PILOT -> buildPilot()
            },
        )
    }

    private fun show(panel: LinearLayout) {
        holder.removeAllViews()
        val still = instant
        instant = false
        if (!still) {
            panel.alpha = 0f
            panel.translationY = Ui.dp(context, 14f).toFloat()
        }
        // Home fills the window (its picture takes the slack), so it can never be taller than the screen; the other cards wrap and scroll
        val home = kind == MENU && screen == Screen.HOME
        holder.addView(panel, LayoutParams(if (panelWidth > 0) panelWidth else Ui.dp(context, 340f), if (home) LayoutParams.MATCH_PARENT else LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL or (if (kind == MENU && screen != Screen.HOME) Gravity.TOP else Gravity.CENTER_VERTICAL)))
        visibility = VISIBLE
        if (!still) panel.animate().alpha(1f).translationY(0f).setDuration(220).start()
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

    private fun card(padDp: Float = 16f): LinearLayout = column().apply {
        val p = Ui.dp(context, padDp)
        setPadding(p, p, p, p)
        background = Ui.glass(context, 24f)
    }

    private fun bannerPad(c: LinearLayout) {
        if (host.bannerSpace) c.addView(Ui.gap(context, host.bannerSpaceDp))
    }

    private fun page(title: String): LinearLayout {
        val c = column()
        c.addView(full(titleBar(context, title) { goto(Screen.HOME) }))
        c.addView(Ui.gap(context, 16f))
        return c
    }

    private fun labelled(button: View, caption: String): LinearLayout = column().also {
        it.addView(button)
        it.addView(Ui.label(context, caption, Ui.DIM, Ui.MICRO).also { t -> t.setPadding(0, Ui.dp(context, 2f), 0, 0) })
    }

    private fun shardChip(n: Long): LinearLayout = currencyChip(Icon.GEM, Ui.GOLD, n, "Star Shards", 22f, 20f)

    /** A currency count with its own icon and colour: Star Shards are the gold outline gem, Rubies the solid red stone. */
    private fun currencyChip(icon: Icon, color: Int, n: Long, what: String, textSp: Float, iconDp: Float): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(Ui.dp(context, 10f), Ui.dp(context, 6f), Ui.dp(context, 12f), Ui.dp(context, 6f))
        background = Ui.glass(context, 3f)
        contentDescription = "$what $n"
        addView(IconView(context, icon, color), LinearLayout.LayoutParams(Ui.dp(context, iconDp), Ui.dp(context, iconDp)))
        addView(Ui.display(context, Ui.grouped(n.toInt()), textSp, color).also { it.setPadding(Ui.dp(context, 6f), 0, 0, 0) })
    }

    /** The small sound controls shared by the menu bars: music on/off, and mute everything. Rebuilds the screen so the icons change. */
    private fun soundButtons(row: LinearLayout, sizeDp: Float) {
        row.addView(RoundButton(context, if (host.musicOn && !host.muteAll) Icon.MUSIC else Icon.MUSIC_OFF, sizeDp).also {
            it.contentDescription = if (host.musicOn) "Music on, tap to turn off" else "Music off, tap to turn on"
            it.setOnClickListener { host.musicOn = !host.musicOn; instant = true; goto(screen) }
        })
        row.addView(RoundButton(context, if (host.muteAll) Icon.SPEAKER_OFF else Icon.SPEAKER, sizeDp).also {
            it.contentDescription = if (host.muteAll) "All sound muted, tap to unmute" else "Sound on, tap to mute everything"
            it.setOnClickListener { host.muteAll = !host.muteAll; instant = true; goto(screen) }
        })
    }

    private fun sectorName(score: Int): String = String.format("%02d", Tuning.tierOf(score) + 1)

    private val worldNames = arrayOf("Outer Reach", "Drift Belt", "Rotor Fields", "Twin Storm", "Event Horizon")

    /** What a sector adds, in a few words. The first world keeps its own list; later worlds open with their new hazard and then vary. */
    private fun sectorNote(i: Int): String {
        val first = arrayOf("Calm start", "Hazards and reverse spin", "Drifting planets", "Pulsing planets", "Tighter rings, faster orbit", "Double hazards", "More doubles", "Crowded sky", "Razor gaps", "Gate: silver here opens World 2")
        if (i < first.size) return first[i]
        if (i == Tuning.TIERS - 1) return "Endless"
        val w = i / 10
        val k = i % 10
        val opener = arrayOf("", "Everything faster and tighter", "Three-armed rotors", "Twin comets", "Triple hazards")
        val cycle = arrayOf(
            arrayOf(),
            arrayOf("Longer jumps", "Tighter rings", "Hazard clusters", "More reverse spin"),
            arrayOf("Rotors and hazards", "Faster rotors", "Narrow rotor gaps", "Dense rotors"),
            arrayOf("Comets in pairs", "Crossing comets", "Comets and rotors", "Crowded lanes"),
            arrayOf("Triple hazards", "Storm lanes", "Narrow storm", "Razor storm"),
        )
        return if (k == 0) opener[w] else cycle[w][(k - 1) % 4]
    }

    private fun medals(): IntArray = book.decode(store.sectorMedals)

    private fun dayNow(): Long = System.currentTimeMillis() / 86_400_000L

    // ---- Home ----------------------------------------------------------------------------------------------------------------

    private fun buildHome(): LinearLayout {
        val c = column()
        // top bar: the Star Shards on the left, help and settings on the right
        val top = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(currencyChip(Icon.GEM, Ui.GOLD, host.shards, "Star Shards", 18f, 16f).also { it.setOnClickListener { goto(Screen.SHOP) } })
        top.addView(currencyChip(Icon.RUBY, Ui.RED, host.rubies, "Rubies", 18f, 16f).also { it.setOnClickListener { goto(Screen.SHOP) } }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.leftMargin = Ui.dp(context, 6f) })
        top.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        soundButtons(top, 38f)
        top.addView(RoundButton(context, Icon.HELP, 38f).also { it.setOnClickListener { goto(Screen.HOWTO) } })
        top.addView(RoundButton(context, Icon.GEAR, 38f).also { it.setOnClickListener { goto(Screen.SETTINGS) } })
        c.addView(full(top))

        c.addView(Wordmark(context), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, if (compact) 54f else 78f)).also { it.topMargin = Ui.dp(context, 6f) })
        if (!compact) {
            c.addView(Ui.text(context, "アーク・スキップ", 12f, Ui.TEXT, bold = true, spacing = 0.5f))
            c.addView(Ui.gap(context, 8f))
            c.addView(Ui.label(context, "One tap  ·  Infinite orbit", Ui.DIM, Ui.LABEL))
        }
        // the picture takes whatever height is left, so a short screen only makes it smaller
        val art = HomeArt(context)
        art.minimumHeight = Ui.dp(context, 96f)
        c.addView(art, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // how deep you have been: opens the sector list
        val best = store.best
        val reach = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, Ui.dp(context, 10f), 0)
            background = Ui.glass(context, 3f)
            isClickable = true
            contentDescription = "SECTORS"
            setOnClickListener { goto(Screen.SECTORS) }
        }
        reach.addView(View(context).apply { setBackgroundColor(Ui.GOLD) }, LinearLayout.LayoutParams(Ui.dp(context, 6f), Ui.dp(context, if (compact) 40f else 48f)))
        val reachText = column().apply { gravity = Gravity.START }
        if (!compact) reachText.addView(Ui.label(context, "Deepest reach", Ui.FAINT, Ui.MICRO).also { it.gravity = Gravity.START })
        reachText.addView(Ui.display(context, if (best > 0) "SECTOR " + sectorName(best) + "  ·  BEST " + Ui.grouped(best) else "SECTOR 01  ·  NO RUNS YET", if (compact) 18f else 22f, Ui.TEXT, 0.04f, Gravity.START))
        reach.addView(reachText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).also { it.leftMargin = Ui.dp(context, 12f) })
        reach.addView(IconView(context, Icon.BACK, Ui.DIM).also { it.rotation = 180f }, LinearLayout.LayoutParams(Ui.dp(context, 22f), Ui.dp(context, 22f)))
        c.addView(full(reach, 8f))

        c.addView(Ui.gap(context, 10f))
        c.addView(full(GlowButton(context, "PLAY", GlowButton.Kind.PRIMARY, Icon.PLAY, if (compact) null else "Tap to orbit").also {
            if (compact) it.heightDp = 64f
            it.setOnClickListener { if (store.coachDone) host.play() else showCoach(true) { host.play() } }
        }))
        val rowA = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        rowA.addView(weighted(GlowButton(context, "DAILY", GlowButton.Kind.SECONDARY, Icon.CALENDAR).also { if (compact) it.heightDp = 48f; it.setOnClickListener { goto(Screen.DAILY) } }, 0f, 2f))
        rowA.addView(weighted(GlowButton(context, "DUEL", GlowButton.Kind.SECONDARY, Icon.DUEL).also { b ->
            if (compact) b.heightDp = 48f
            b.dimmed = !host.duelAvailable
            b.setOnClickListener {
                if (host.duelAvailable) host.duel()
                else Toast.makeText(context, "Duels need a wide screen: unfold your phone or use a tablet.", Toast.LENGTH_LONG).show()
            }
        }, 2f, 0f))
        c.addView(full(rowA, 4f))
        val ready = host.missions().count { it.done && !it.claimed }
        val dock = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        dock.addView(weighted(Tile(context, Icon.TARGET, "MISSIONS", Ui.GOLD, if (compact) 52f else 58f, badge = ready).also { it.setOnClickListener { goto(Screen.MISSIONS) } }, 0f, 3f))
        dock.addView(weighted(Tile(context, Icon.GEM, "LOCKER", Ui.TEXT, if (compact) 52f else 58f, label = "ORBS").also { it.setOnClickListener { goto(Screen.LOCKER) } }, 3f, 3f))
        dock.addView(weighted(Tile(context, Icon.TROPHY, "RANKS", Ui.TEXT, if (compact) 52f else 58f).also { it.setOnClickListener { goto(Screen.RANKS) } }, 3f, 3f))
        dock.addView(weighted(Tile(context, Icon.BAG, "SHOP", Ui.TEXT, if (compact) 52f else 58f).also { it.setOnClickListener { goto(Screen.SHOP) } }, 3f, 0f))
        c.addView(full(dock, 8f))
        if (!compact) {
            c.addView(Ui.gap(context, 10f))
            c.addView(Ui.text(context, "v" + BuildConfig.VERSION_NAME, Ui.MICRO, Ui.FAINT))
        }
        bannerPad(c)
        return c
    }

    // ---- Sectors -------------------------------------------------------------------------------------------------------------

    private fun buildSectors(): LinearLayout {
        val c = page("Sectors")
        val m = medals()
        val streak = store.dailyStreakOn(dayNow())
        val best = store.best
        val cur = Tuning.tierOf(best)
        val from = Tuning.TIER_FROM
        // the world on show: the one you are in, unless you picked another
        var world = if (sectorWorld in 0 until book.worlds) sectorWorld else cur / Tuning.PER_WORLD
        world = world.coerceIn(0, book.worlds - 1)
        sectorWorld = world

        val head = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(Ui.text(context, "Your score sets your sector. Medals come from runs without a continue.", 12.5f, Ui.DIM, gravity = Gravity.START).also { it.setLineSpacing(0f, 1.15f) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        head.addView(Ui.display(context, (if (best > 0) cur + 1 else 0).toString() + " / " + from.size, 24f, Ui.GOLD).also { it.setPadding(Ui.dp(context, 12f), 0, 0, 0) })
        c.addView(full(head))
        // medal counts
        val chips = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        chips.addView(weighted(statChip(context, "Gold", m.count { it >= SectorBook.GOLD }.toString(), Ui.GOLD), 0f, 4f))
        chips.addView(weighted(statChip(context, "Silver", m.count { it == SectorBook.SILVER }.toString(), Ui.SILVER), 4f, 4f))
        chips.addView(weighted(statChip(context, "Bronze", m.count { it == SectorBook.BRONZE }.toString(), Ui.BRONZE), 4f, 0f))
        c.addView(full(chips, 12f))
        // the worlds
        val tabs = (1..book.worlds).map { it.toString() }
        c.addView(full(Segmented(context, tabs, world) { i -> sectorWorld = i; instant = true; goto(Screen.SECTORS) }, 12f))
        val open = book.isOpen(world, m, streak)
        val wTop = world * Tuning.PER_WORLD
        val wCard = column().apply {
            gravity = Gravity.START
            val p = Ui.dp(context, 14f)
            setPadding(p, Ui.dp(context, 10f), p, Ui.dp(context, 10f))
            background = Ui.glass(context, 3f)
        }
        val titleRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        titleRow.addView(Ui.display(context, "WORLD " + (world + 1) + "  ·  " + worldNames[world].uppercase(), 18f, if (open) Ui.TEXT else Ui.DIM, 0.06f, Gravity.START), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (!open) titleRow.addView(IconView(context, Icon.LOCK, Ui.DIM), LinearLayout.LayoutParams(Ui.dp(context, 20f), Ui.dp(context, 20f)))
        wCard.addView(titleRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val inWorld = cur / Tuning.PER_WORLD
        val node = if (best <= 0 || world > inWorld) -1 else if (world < inWorld) Tuning.PER_WORLD else cur % Tuning.PER_WORLD
        val nxt = if (cur + 1 < from.size) from[cur + 1] else -1
        val fr = if (node in 0 until Tuning.PER_WORLD && nxt >= 0) (best - from[cur]).toFloat() / (nxt - from[cur]).coerceAtLeast(1) else 0f
        wCard.addView(SectorTrack(context, node, fr, 24f), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = Ui.dp(context, 6f) })
        if (!open) {
            val (have, need) = book.gate(world, m, streak)
            wCard.addView(Ui.text(context, "To earn medals here: " + book.gateText(world), 12.5f, Ui.TEXT, gravity = Gravity.START).also { it.setPadding(0, Ui.dp(context, 8f), 0, 0); it.setLineSpacing(0f, 1.15f) })
            wCard.addView(full(progressBar(have, need, Ui.GOLD), 8f))
            wCard.addView(Ui.text(context, "$have / $need. You can still play these sectors; they just earn no medals until this is done.", 11.5f, Ui.DIM, gravity = Gravity.START).also { it.setPadding(0, Ui.dp(context, 6f), 0, 0); it.setLineSpacing(0f, 1.15f) })
        }
        c.addView(full(wCard, 10f))
        for (k in wTop until minOf(from.size, wTop + Tuning.PER_WORLD)) {
            val state = when {
                !open -> SectorRow.LOCKED
                best > 0 && k == cur -> SectorRow.BEST
                best > 0 && k < cur -> SectorRow.REACHED
                else -> SectorRow.AHEAD
            }
            c.addView(full(SectorRow(context, String.format("%02d", k + 1), sectorNote(k), from[k], state, m[k]), 6f))
        }
        bannerPad(c)
        return c
    }

    // ---- Guided first run ----------------------------------------------------------------------------------------------

    private var coachView: View? = null

    /**
     * The guided first run: four short cards over the menu (tap, land, skip, dodge), then [after] starts the run. It is an overlay only:
     * the sim, the replay and the scores are untouched. Skippable at any step; [reward] is true on the automatic first run only.
     */
    private fun showCoach(reward: Boolean, after: () -> Unit) {
        hideCoach()
        val steps = arrayOf(
            Triple("TAP TO RELEASE", "You circle a planet. Tap to fly off in a straight line, aimed at the next planet.", 1),
            Triple("LAND ON THE NEXT PLANET", "Reach its ring to lock on and score. Its ring shrinks, so do not wait too long.", 0),
            Triple("SKIP A PLANET FOR MORE", "Fly past one planet to the one after it: you score 3 and start a streak.", 2),
            Triple("DODGE THE RED", "Red asteroids end the run. Release when the path is clear.", 4),
        )
        val root = FrameLayout(context)
        root.setBackgroundColor(Color.argb(210, 0, 0, 0))
        root.isClickable = true
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            val p = Ui.dp(context, 18f)
            setPadding(p, p, p, p)
            background = Ui.glass(context, 20f)
        }
        root.addView(card, FrameLayout.LayoutParams(minOf(panelWidth.takeIf { it > 0 } ?: Ui.dp(context, 340f), Ui.dp(context, 380f)), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        var i = 0
        fun draw() {
            card.removeAllViews()
            val (title, body, scene) = steps[i]
            card.addView(Ui.text(context, "STEP ${i + 1} OF ${steps.size}", Ui.MICRO, Ui.GOLD, bold = true, spacing = 0.16f))
            card.addView(Ui.gap(context, 10f))
            card.addView(HowToArt(context, scene))
            card.addView(Ui.gap(context, 10f))
            card.addView(Ui.text(context, title, Ui.LABEL, Ui.TEXT, bold = true, spacing = 0.12f))
            card.addView(Ui.gap(context, 6f))
            card.addView(Ui.text(context, body, 14f, Ui.TEXT).also { it.setLineSpacing(0f, 1.18f) })
            card.addView(Ui.gap(context, 16f))
            val last = i == steps.size - 1
            card.addView(GlowButton(context, if (last) "START" else "NEXT", GlowButton.Kind.PRIMARY, if (last) Icon.PLAY else null).also {
                it.setOnClickListener {
                    if (!last) { i++; draw() } else {
                        hideCoach(); store.coachDone = true
                        if (reward) host.coachFinished()
                        after()
                    }
                }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            card.addView(Ui.gap(context, 8f))
            card.addView(GlowButton(context, "SKIP", GlowButton.Kind.GHOST).also {
                it.setOnClickListener { hideCoach(); store.coachDone = true; after() }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        draw()
        coachView = root
        addView(root, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    private fun hideCoach() { coachView?.let { removeView(it) }; coachView = null }

    // ---- How to play ---------------------------------------------------------------------------------------------------

    private fun buildHowTo(): LinearLayout {
        val c = page("How to play")
        val steps = arrayOf(
            Triple("ORBIT", "You circle a planet. Its ring keeps shrinking, and if it reaches the core you are out.", Ui.CYAN),
            Triple("TAP TO LEAP", "Tap to fly off the ring in a straight line. Time it so you aim at the next planet.", Ui.VIOLET),
            Triple("LOCK ON, SKIP FOR MORE", "Reach a planet's ring to lock on and score 1. Skip one and score 3 and build a streak.", Ui.PINK),
            Triple("SWEET SPOT", "Release inside the gold arc for a speed boost and a one-hit shield.", Ui.GOLD),
            Triple("DANGERS AND HELP", "Red asteroids end the run. Wells bend your path. Comets give you a ride. 5 skips in a row is FEVER: double points.", Ui.CYAN),
        )
        for (i in steps.indices) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                val p = Ui.dp(context, 12f)
                setPadding(p, p, p + Ui.dp(context, 4f), p)
                background = Ui.glass(context, 20f)
            }
            row.addView(HowToArt(context, i))
            val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(Ui.dp(context, 14f), 0, 0, 0) }
            col.addView(Ui.text(context, steps[i].first, Ui.LABEL, steps[i].third, bold = true, spacing = 0.16f, gravity = Gravity.START))
            col.addView(Ui.text(context, steps[i].second, 13.5f, Ui.TEXT, gravity = Gravity.START).also { it.setLineSpacing(0f, 1.18f); it.setPadding(0, Ui.dp(context, 4f), 0, 0) })
            row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            c.addView(full(row, if (i == 0) 0f else 10f))
        }
        c.addView(Ui.gap(context, 18f))
        c.addView(full(GlowButton(context, "GOT IT", GlowButton.Kind.PRIMARY, Icon.CHECK).also { it.setOnClickListener { store.seenHowTo = true; goto(Screen.HOME) } }))
        bannerPad(c)
        return c
    }

    // ---- Settings -------------------------------------------------------------------------------------------------------

    private fun buildSettings(): LinearLayout {
        val c = page("Settings")
        c.addView(full(Ui.label(context, "Gameplay").also { it.gravity = Gravity.START }))
        c.addView(full(ToggleRow(context, "Haptics", "Vibrate on taps and buttons", store.haptics) { on ->
            store.haptics = on
            Ui.haptics = on
        }, 8f))
        c.addView(full(ToggleRow(context, "Sound effects", "Launch, lock and crash sounds", host.soundOn) { on -> host.soundOn = on }, 8f))
        c.addView(full(ToggleRow(context, "Music", "Calm in the menus, building as your score climbs", host.musicOn) { on -> host.musicOn = on }, 8f))
        c.addView(full(ToggleRow(context, "Left-handed", "Places the buttons and play area for your hand", store.leftHand) { on ->
            store.leftHand = on
            host.setHand(on)
        }, 8f))
        c.addView(Ui.gap(context, 18f))
        c.addView(full(Ui.label(context, "Profile").also { it.gravity = Gravity.START }))
        c.addView(full(NavRow(context, "Pilot name", "Shown on the leaderboards", host.playerName) { askName { goto(Screen.SETTINGS) } }, 8f))
        c.addView(Ui.gap(context, 18f))
        c.addView(full(Ui.label(context, "Help").also { it.gravity = Gravity.START }))
        c.addView(full(NavRow(context, "Replay the guided first run", "Four quick steps, no reward", null) { showCoach(false) { goto(Screen.HOME) } }, 8f))
        c.addView(full(NavRow(context, "Share ArcSkip", "Tell a friend; the first share each day gives 10 Star Shards", null) {
            val n = host.shareApp()
            if (n > 0) Toast.makeText(context, "+$n Star Shards", Toast.LENGTH_SHORT).show()
        }, 8f))
        c.addView(full(NavRow(context, "Send feedback", "Stars and a note, private to the developer", null) { askFeedback() }, 8f))
        c.addView(full(NavRow(context, "Rate on Google Play", "Opens the store page. Rating there is always your choice and earns nothing", null) { host.openPlayListing() }, 8f))
        c.addView(Ui.gap(context, 18f))
        c.addView(full(Ui.label(context, "Support").also { it.gravity = Gravity.START }))
        c.addView(full(NavRow(context, "ArcSkip Pro", if (host.shopState().removeAds) "Thank you. Ads are off and your Flight Log is open" else "No ads, +" + Economy.PRO_SHARD_BONUS_PCT + "% shards, Run Report and Flight Log", null, Ui.CYAN) { goto(Screen.SHOP) }, 8f))
        c.addView(full(NavRow(context, "Pilot card", if (host.founderSince() != null) "Founder since " + host.founderSince() else "Your record, Flight Log and Founder crest", null, Ui.GOLD) { goto(Screen.PILOT) }, 8f))
        if (host.adPreviewAvailable) {
            c.addView(Ui.gap(context, 18f))
            c.addView(full(Ui.label(context, "Ad preview (test build)", Ui.GOLD).also { it.gravity = Gravity.START }))
            c.addView(full(Ui.text(context, "No ad network keys are set in this build, so these are clearly marked sample ads that show where and how real ones will appear.", Ui.LABEL, Ui.DIM, gravity = Gravity.START).also { it.setLineSpacing(0f, 1.15f) }, 6f))
            val r = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            r.addView(weighted(GlowButton(context, "BANNER").also { it.setOnClickListener { host.previewAd(AdPreview.BANNER); goto(Screen.HOME) } }, 0f, 3f))
            r.addView(weighted(GlowButton(context, "FULL").also { it.setOnClickListener { host.previewAd(AdPreview.INTERSTITIAL) } }, 3f, 3f))
            r.addView(weighted(GlowButton(context, "REWARD").also { it.setOnClickListener { host.previewAd(AdPreview.REWARDED) } }, 3f, 0f))
            c.addView(full(r, 8f))
            c.addView(full(GlowButton(context, "+500 TEST SHARDS", GlowButton.Kind.GHOST).also { it.setOnClickListener { host.testShards(); Toast.makeText(context, "500 test Star Shards added.", Toast.LENGTH_SHORT).show() } }, 8f))
        }
        c.addView(Ui.gap(context, 18f))
        c.addView(Ui.text(context, "ArcSkip v" + BuildConfig.VERSION_NAME, Ui.MICRO, Ui.FAINT))
        bannerPad(c)
        return c
    }

    /** A small dialog to change the pilot name: 3 to 16 letters, digits, spaces, dashes or underscores. */
    /** The private feedback dialog: five stars and a comment. Sent to the developer only; it earns nothing and does not decide where the player is sent to rate. */
    private fun askFeedback() {
        var stars = 0
        val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; val p = Ui.dp(context, 20f); setPadding(p, p, p, 0) }
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        val starViews = ArrayList<TextView>()
        fun paint() { starViews.forEachIndexed { i, t -> t.text = if (i < stars) "\u2605" else "\u2606"; t.setTextColor(if (i < stars) Ui.GOLD else Ui.DIM) } }
        for (i in 1..5) {
            val t = Ui.text(context, "\u2606", 34f, Ui.DIM)
            t.contentDescription = "$i stars"
            t.setPadding(Ui.dp(context, 6f), 0, Ui.dp(context, 6f), 0)
            t.setOnClickListener { stars = i; paint() }
            starViews.add(t)
            row.addView(t)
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

    private fun askName(done: () -> Unit) {
        val input = EditText(context).apply {
            setText(host.playerName)
            setSelection(text.length)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            filters = arrayOf(InputFilter.LengthFilter(16))
            setSingleLine(true)
        }
        AlertDialog.Builder(context)
            .setTitle("Pilot name")
            .setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                val n = input.text.toString().trim().replace(Regex("[^A-Za-z0-9 _-]"), "")
                if (n.length >= 3) {
                    host.playerName = n
                    done()
                } else {
                    Toast.makeText(context, "Use at least 3 letters or digits.", Toast.LENGTH_SHORT).show()
                }
            }
            .show()
    }

    // ---- Ranks ----------------------------------------------------------------------------------------------------------

    private fun buildRanks(): LinearLayout {
        val c = page("Ranks")
        c.addView(full(buildLeagueCard()))
        c.addView(Ui.gap(context, 14f))
        val scopes = BoardScope.values()
        c.addView(full(Segmented(context, listOf("MAIN BOARD", "ASSISTED"), if (boardAssisted) 1 else 0) { i -> boardAssisted = i == 1; goto(Screen.RANKS) }))
        c.addView(Ui.gap(context, 8f))
        c.addView(full(Segmented(context, scopes.map { it.title }, scopes.indexOf(boardScope)) { i -> boardScope = scopes[i]; goto(Screen.RANKS) }))
        c.addView(Ui.gap(context, 6f))
        c.addView(full(Ui.text(context, if (boardAssisted) "Runs that used a continue. They never count on the main board." else "Runs played without a continue.", Ui.MICRO, Ui.DIM, gravity = Gravity.START)))
        c.addView(Ui.gap(context, 10f))
        val list = card(8f)
        c.addView(full(list))
        val mine = token
        list.addView(Spinner(context), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = Ui.dp(context, 36f); it.bottomMargin = Ui.dp(context, 36f) })
        host.loadBoard(boardScope, boardAssisted) { page ->
            post {
                if (mine != token || screen != Screen.RANKS) return@post
                list.removeAllViews()
                fillBoard(list, page)
            }
        }
        c.addView(Ui.gap(context, 12f))
        if (host.playGamesAvailable) {
            val who = Ui.text(context, "", Ui.LABEL, Ui.DIM)
            who.visibility = View.GONE
            c.addView(full(who))
            host.googleName { g ->
                if (mine != token || screen != Screen.RANKS || g == null) return@googleName
                who.text = "Signed in as $g"
                who.visibility = View.VISIBLE
            }
            c.addView(Ui.gap(context, 6f))
        }
        c.addView(full(NavRow(context, "Your pilot name", "Tap to change it", host.playerName) { askName { goto(Screen.RANKS) } }))
        if (host.playGamesAvailable) c.addView(full(GlowButton(context, "GOOGLE PLAY GAMES", GlowButton.Kind.GHOST).also { it.setOnClickListener { host.openPlayGames() } }, 6f))
        bannerPad(c)
        return c
    }

    private fun fillBoard(list: LinearLayout, page: BoardPage) {
        if (page.rows.isEmpty()) {
            list.addView(Ui.gap(context, 24f))
            list.addView(Ui.text(context, if (page.notConnected) "Leaderboard not connected" else if (page.error != null) "Could not load the board" else "No scores yet", 16f, Ui.TEXT, bold = true))
            list.addView(Ui.gap(context, 6f))
            list.addView(Ui.text(context, page.error ?: "Be the first on the board: finish a run.", Ui.LABEL, Ui.DIM).also { it.setLineSpacing(0f, 1.2f); it.setPadding(Ui.dp(context, 16f), 0, Ui.dp(context, 16f), 0) })
            list.addView(Ui.gap(context, 16f))
            if (page.saved.isNotEmpty()) savedRuns(list, page)
            if (page.error != null && !page.notConnected) list.addView(GlowButton(context, "TRY AGAIN", GlowButton.Kind.SECONDARY, Icon.RESTART).also { it.setOnClickListener { goto(Screen.RANKS) } }, LinearLayout.LayoutParams(Ui.dp(context, 200f), ViewGroup.LayoutParams.WRAP_CONTENT))
            list.addView(Ui.gap(context, 16f))
            return
        }
        if (page.sample) {
            list.addView(Ui.text(context, "SAMPLE DATA: no leaderboard server is connected in this build", Ui.MICRO, Ui.GOLD, bold = true, spacing = 0.08f).also { it.setPadding(0, Ui.dp(context, 6f), 0, Ui.dp(context, 8f)) })
        }
        var shownMe = false
        for (r in page.rows) {
            list.addView(boardRow(r))
            if (r.me) shownMe = true
        }
        val me = page.me
        if (me != null && !shownMe) {
            list.addView(Ui.text(context, "· · ·", Ui.LABEL, Ui.FAINT).also { it.setPadding(0, Ui.dp(context, 4f), 0, Ui.dp(context, 4f)) })
            list.addView(boardRow(me))
        }
        if (page.total > 0) list.addView(Ui.text(context, Ui.grouped(page.total) + " pilots", Ui.MICRO, Ui.FAINT).also { it.setPadding(0, Ui.dp(context, 8f), 0, Ui.dp(context, 4f)) })
        if (page.waiting > 0) list.addView(Ui.text(context, (if (page.waiting == 1) "1 score is" else page.waiting.toString() + " scores are") + " saved on this phone and waiting to be sent", Ui.MICRO, Ui.GOLD).also { it.setPadding(0, Ui.dp(context, 2f), 0, Ui.dp(context, 4f)) })
    }

    /** What the pilot can still see with no connection: their own best runs, kept in the phone's score book. A run not sent yet says WAITING. */
    private fun savedRuns(list: LinearLayout, page: BoardPage) {
        list.addView(Ui.text(context, "YOUR BEST RUNS ON THIS PHONE", Ui.MICRO, Ui.DIM, bold = true, spacing = 0.12f).also { it.setPadding(0, 0, 0, Ui.dp(context, 6f)) })
        val dates = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM)
        for (s in page.saved) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(Ui.dp(context, 14f), Ui.dp(context, 8f), Ui.dp(context, 14f), Ui.dp(context, 8f))
            }
            row.addView(Ui.text(context, Ui.grouped(s.score), 16f, Ui.TEXT, bold = true, gravity = Gravity.START), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(Ui.text(context, dates.format(java.util.Date(s.playedUtc)), Ui.LABEL, Ui.DIM))
            if (s.waiting) row.addView(Ui.text(context, "WAITING", Ui.MICRO, Ui.GOLD, bold = true, spacing = 0.1f).also { it.setPadding(Ui.dp(context, 10f), 0, 0, 0); it.contentDescription = "Not sent yet" })
            list.addView(row)
        }
        list.addView(Ui.text(context, if (page.waiting > 0) "Waiting scores are sent as soon as you are online." else "Your scores are safe on this phone.", Ui.MICRO, Ui.FAINT).also { it.setPadding(0, Ui.dp(context, 6f), 0, Ui.dp(context, 10f)) })
    }

    /** A Founder's line: gold, glowing, with a crown on the rank. Shown to every pilot when the server has checked the purchase; the pilot's own line is gold from their own device. */
    private fun founderBoardRow(r: BoardRow): View {
        val medal = when (r.rank) { 1 -> Ui.GOLD; 2 -> Ui.SILVER; 3 -> Ui.BRONZE; else -> 0 }
        val row = FounderRow(context, r.rank in 1..3)
        row.addView(CrownBadge(context, r.rank, medal))
        row.addView(Ui.text(context, if (r.me) r.name + "  (you)" else r.name, Ui.BODY, Ui.GOLD, bold = true, gravity = Gravity.START).also { it.setPadding(Ui.dp(context, 12f), 0, 0, 0); it.maxLines = 1; it.ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (r.assisted) row.addView(Ui.text(context, "ASSISTED", Ui.MICRO, Ui.PINK, bold = true, spacing = 0.1f).also { it.setPadding(0, 0, Ui.dp(context, 8f), 0); it.contentDescription = "This run used a continue" })
        row.addView(Ui.text(context, Ui.grouped(r.score), 16f, Ui.GOLD, bold = true))
        return row
    }

    private fun boardRow(r: BoardRow): View {
        if (r.founder || (r.me && host.founderSince() != null)) return founderBoardRow(r)
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(context, 8f), Ui.dp(context, 7f), Ui.dp(context, 14f), Ui.dp(context, 7f))
            if (r.me) background = Ui.glass(context, 16f, accent = Color.argb(180, 111, 231, 255), fillTop = Color.argb(60, 111, 231, 255), fillBottom = Color.argb(24, 111, 231, 255))
        }
        val medal = when (r.rank) { 1 -> Ui.GOLD; 2 -> Ui.SILVER; 3 -> Ui.BRONZE; else -> 0 }
        val badge = TextView(context).apply {
            text = r.rank.toString()
            gravity = Gravity.CENTER
            setTextColor(if (medal != 0) Ui.NAVY else Ui.DIM)
            textSize = 13f
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
            includeFontPadding = false
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL
                setColor(if (medal != 0) medal else Color.argb(36, 160, 180, 255))
            }
        }
        row.addView(badge, LinearLayout.LayoutParams(Ui.dp(context, 32f), Ui.dp(context, 32f)))
        row.addView(Ui.text(context, if (r.me) r.name + "  (you)" else r.name, Ui.BODY, if (r.me) Ui.CYAN else Ui.TEXT, bold = r.me, gravity = Gravity.START).also { it.setPadding(Ui.dp(context, 12f), 0, 0, 0); it.maxLines = 1; it.ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (r.assisted) row.addView(Ui.text(context, "ASSISTED", Ui.MICRO, Ui.PINK, bold = true, spacing = 0.1f).also { it.setPadding(0, 0, Ui.dp(context, 8f), 0); it.contentDescription = "This run used a continue" })
        row.addView(Ui.text(context, Ui.grouped(r.score), 16f, if (medal != 0) medal else Ui.TEXT, bold = true))
        return row
    }

    // ---- Shop -----------------------------------------------------------------------------------------------------------

    private fun buildShop(): LinearLayout {
        val c = page("Shop")
        val s = host.shopState()
        val st = host.rubyState()
        if (s.testMode) {
            c.addView(full(Ui.text(context, "TEST MODE: purchases are simulated on this device. Real purchases need the products set up in the Play Console.", Ui.MICRO, Ui.GOLD, bold = true, spacing = 0.04f).also { it.setLineSpacing(0f, 1.2f) }))
            c.addView(Ui.gap(context, 12f))
        }
        // 1. what you have
        val have = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        have.addView(currencyChip(Icon.GEM, Ui.GOLD, st.shards, "Star Shards", 20f, 18f))
        have.addView(currencyChip(Icon.RUBY, Ui.RED, st.rubies, "Rubies", 20f, 18f), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.leftMargin = Ui.dp(context, 8f) })
        c.addView(full(have))

        // 2. three different things, said in three words each
        val pitch = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        pitch.addView(weighted(pitchChip("PRO", "Play better", Ui.CYAN), 0f, 3f))
        pitch.addView(weighted(pitchChip("FOUNDER", "Be remembered", Ui.GOLD), 3f, 3f))
        pitch.addView(weighted(pitchChip("RUBIES", "Make it yours", Ui.RED), 3f, 0f))
        c.addView(full(pitch, 14f))

        // 3. Pro: for the player who plays every day
        c.addView(sectionHead("ArcSkip Pro", "For players who fly every day. One purchase, yours for good."))
        c.addView(full(perkCard(
            "PRO", Ui.CYAN, Icon.AD,
            listOf(
                "No banners and no full-screen ads. A video to continue stays your choice.",
                "+" + Economy.PRO_SHARD_BONUS_PCT + "% Star Shards from every run you finish.",
                "Run Report after every run: your sweet throws, planets locked and what ended it.",
                "Flight Log: your lifetime accuracy, best combo and what ends your runs most.",
            ),
            s.removeAds, s.removeAdsPrice, "OPEN FLIGHT LOG", { goto(Screen.PILOT) }, { buy(true) },
        )))

        // 4. Founder: for the supporter who wants to stand out
        c.addView(sectionHead("Founder's Pack", "For the first supporters. Items you cannot buy any other way."))
        c.addView(full(Poster(context, "FOUNDER'S", "PACK", "Crown, flame and dusk", "EXCLUSIVE")))
        c.addView(full(perkCard(
            "FOUNDER", Ui.GOLD, Icon.HEART,
            listOf(
                "Founder Crown: a golden orb with a halo and a crown. Not for sale with Rubies.",
                "Founder Flame trail and Founder Dusk palette.",
                "A glowing gold line with a crown on the leaderboard, seen by every pilot, and a crest on your Pilot card.",
                "The day you joined, kept on your Pilot card for good.",
            ),
            s.founders, s.foundersPrice, "OPEN PILOT CARD", { goto(Screen.PILOT) }, { buy(false) },
        ), 10f))

        // 5. Rubies: for the collector and the comeback
        c.addView(sectionHead("Rubies", "Pay as you go: orbs, trails, palettes and continues. They never change the physics."))
        val packs = host.rubyPacks()
        for (pair in packs.chunked(2)) {
            val r = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            for ((k, pk) in pair.withIndex()) {
                r.addView(weighted(packTile(pk, packs), if (k == 0) 0f else 4f, if (k == pair.size - 1) 0f else 4f))
            }
            c.addView(full(r, 8f))
        }
        c.addView(full(buildRubyCard(st), 12f))
        c.addView(full(Ui.text(context, "Free Rubies: guided first run 5  ·  first gold medal in a world 5  ·  a finished world 10  ·  every 7-day Daily streak 3", 12.5f, Ui.DIM, gravity = Gravity.START).also { it.setLineSpacing(0f, 1.2f) }, 8f))
        c.addView(full(NavRow(context, "Premium orbs", "Fireball, Diamond, Neutron Star, Starship and more", "from 80") { lockerKind = "ORB"; lockerIdx = -1; goto(Screen.LOCKER) }, 12f))
        c.addView(full(NavRow(context, "Trails and palettes", "A new glow behind the orb, a new sky", "from 120") { lockerKind = "TRAIL"; lockerIdx = -1; goto(Screen.LOCKER) }, 8f))
        c.addView(full(Ui.text(context, "A continue costs " + Economy.CONTINUE_RUBIES + " Rubies, and every one you take in the same run costs more than the last. Runs that use one go to the assisted board.", 12.5f, Ui.DIM, gravity = Gravity.START).also { it.setLineSpacing(0f, 1.2f) }, 8f))

        c.addView(full(GlowButton(context, "RESTORE PURCHASES", GlowButton.Kind.GHOST).also { it.setOnClickListener { host.restorePurchases { msg -> post { Toast.makeText(context, msg, Toast.LENGTH_SHORT).show(); goto(Screen.SHOP) } } } }, 18f))
        bannerPad(c)
        return c
    }

    /** One third of the strip at the top of the Shop: a name and what it is for, in the colour of its card below. */
    private fun pitchChip(name: String, line: String, accent: Int): LinearLayout = column().apply {
        val p = Ui.dp(context, 8f)
        setPadding(p, p, p, p)
        background = Ui.glass(context, 3f, accent = (accent and 0x00FFFFFF) or (0xA0 shl 24))
        addView(Ui.text(context, name, Ui.MICRO, accent, bold = true, spacing = 0.14f))
        addView(Ui.text(context, line, 12.5f, Ui.TEXT, bold = true))
    }

    /** A one-time offer: what it is, the list of things it gives, and either its price or "OWNED" with a way to open what it unlocked. */
    private fun perkCard(title: String, accent: Int, icon: Icon, perks: List<String>, owned: Boolean, price: String, openLabel: String, onOpen: () -> Unit, onBuy: () -> Unit): LinearLayout {
        val card = column().apply {
            val p = Ui.dp(context, 16f)
            setPadding(p, p, p, p)
            background = Ui.glass(context, 3f, accent = (accent and 0x00FFFFFF) or (0xB0 shl 24))
        }
        val head = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(IconView(context, icon, accent), LinearLayout.LayoutParams(Ui.dp(context, 26f), Ui.dp(context, 26f)))
        head.addView(Ui.display(context, title, 26f, Ui.TEXT, 0.06f, Gravity.START).also { it.setPadding(Ui.dp(context, 10f), 0, 0, 0) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (owned) head.addView(Ui.text(context, "OWNED", Ui.LABEL, Ui.GREEN, bold = true, spacing = 0.2f))
        card.addView(full(head))
        for ((i, line) in perks.withIndex()) {
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(IconView(context, Icon.CHECK, accent), LinearLayout.LayoutParams(Ui.dp(context, 18f), Ui.dp(context, 18f)).also { it.topMargin = Ui.dp(context, 2f) })
            row.addView(Ui.text(context, line, 13.5f, Ui.TEXT, gravity = Gravity.START).also { it.setLineSpacing(0f, 1.2f); it.setPadding(Ui.dp(context, 10f), 0, 0, 0) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            card.addView(full(row, if (i == 0) 12f else 8f))
        }
        if (owned) card.addView(full(GlowButton(context, openLabel, GlowButton.Kind.SECONDARY, null).also { it.setOnClickListener { onOpen() } }, 14f))
        else card.addView(full(GlowButton(context, price, GlowButton.Kind.GOLD, null).also { it.setOnClickListener { onBuy() } }, 14f))
        return card
    }

    /** A section title with a one-line reason, so each part of the shop says what it is for. */
    private fun sectionHead(title: String, why: String): LinearLayout = column().apply {
        setPadding(0, Ui.dp(context, 22f), 0, Ui.dp(context, 8f))
        addView(Ui.display(context, title.uppercase(), 22f, Ui.TEXT, 0.06f, Gravity.START))
        addView(Ui.text(context, why, 12.5f, Ui.DIM, gravity = Gravity.START))
    }

    /** One Ruby pack: how many, what that is worth in continues, the value tag, and the price to tap. */
    private fun packTile(pk: RubyPack, all: List<RubyPack>): LinearLayout {
        val card = column().apply {
            val p = Ui.dp(context, 12f)
            setPadding(p, p, p, p)
            background = Ui.glass(context, 3f, accent = (Ui.RED and 0x00FFFFFF) or (0x90 shl 24))
            isClickable = true
            contentDescription = pk.rubies.toString() + " Rubies " + pk.price
        }
        val best = all.maxByOrNull { it.rubies }?.productId == pk.productId
        val popular = all.getOrNull(1)?.productId == pk.productId
        val tag = if (best) "BEST VALUE" else if (popular) "POPULAR" else " "
        card.addView(Ui.text(context, tag, Ui.MICRO, if (best) Ui.GOLD else Ui.PINK, bold = true, spacing = 0.14f, gravity = Gravity.START))
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(IconView(context, Icon.RUBY, Ui.RED), LinearLayout.LayoutParams(Ui.dp(context, 22f), Ui.dp(context, 22f)))
        row.addView(Ui.display(context, pk.rubies.toString(), 34f, Ui.TEXT, 0.02f, Gravity.START).also { it.setPadding(Ui.dp(context, 6f), 0, 0, 0) })
        card.addView(row)
        card.addView(Ui.text(context, "about " + Economy.continuesFor(pk.rubies.toLong()) + " continues in a run", 12f, Ui.DIM, gravity = Gravity.START))
        card.addView(Ui.gap(context, 8f))
        card.addView(full(GlowButton(context, pk.price, GlowButton.Kind.GOLD, null).also { b ->
            b.heightDp = 46f
            b.setOnClickListener { host.buyRubyPack(pk.productId) { msg -> post { Toast.makeText(context, msg, Toast.LENGTH_SHORT).show(); if (screen == Screen.SHOP) goto(Screen.SHOP) } } }
        }))
        return card
    }

    /** The free route to Rubies: the one-way exchange of Star Shards (100 = 1 Ruby, two a day). Rubies never turn back into shards. */
    private fun buildRubyCard(st: RubyState): LinearLayout {
        val card = column().apply {
            val p = Ui.dp(context, 14f)
            setPadding(p, p, p, p)
            background = Ui.glass(context, 3f)
        }
        card.addView(full(Ui.text(context, "Trade Star Shards for Rubies: " + st.shardsPerRuby + " shards for 1 Ruby, up to 2 a day. One way only.", 13.5f, Ui.DIM, gravity = Gravity.START).also { it.setLineSpacing(0f, 1.2f) }))
        val sub = if (st.exchangeLeft <= 0) "Done for today" else st.shardsPerRuby.toString() + " shards  ·  " + st.exchangeLeft + " left today"
        card.addView(full(GlowButton(context, "EXCHANGE FOR 1 RUBY", if (st.canExchange) GlowButton.Kind.GOLD else GlowButton.Kind.GHOST, Icon.RUBY, sub).also {
            it.setOnClickListener { Toast.makeText(context, host.exchangeRubies(), Toast.LENGTH_SHORT).show(); goto(Screen.SHOP) }
        }, 10f))
        return card
    }

    private fun buy(removeAds: Boolean) {
        host.buy(removeAds) { msg -> post { Toast.makeText(context, msg, Toast.LENGTH_SHORT).show(); if (screen == Screen.SHOP) goto(Screen.SHOP) } }
    }

    // ---- Pro: Run Report, Flight Log ------------------------------------------------------------------------------------

    /** After a run: the full Pro report, or a single tappable line showing what Pro would add. */
    private fun buildRunReport(): LinearLayout {
        val card = column().apply {
            val p = Ui.dp(context, 14f)
            setPadding(p, p, p, p)
            background = Ui.glass(context, 3f, accent = (Ui.CYAN and 0x00FFFFFF) or (0xA0 shl 24))
        }
        val pro = host.isPro()
        val rep = host.runReport()
        val head = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(Ui.display(context, "RUN REPORT", 18f, Ui.TEXT, 0.06f, Gravity.START), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        head.addView(Ui.text(context, "PRO", Ui.MICRO, Ui.CYAN, bold = true, spacing = 0.2f))
        card.addView(full(head))
        if (pro && rep != null) {
            card.addView(full(statLine("Sweet throws", rep.sweet.toString() + " of " + rep.releases + "  (" + rep.sweetPct + "%)", Ui.CYAN), 8f))
            card.addView(full(statLine("Planets locked", rep.catches.toString(), Ui.TEXT), 2f))
            card.addView(full(statLine("Ended by", rep.cause, Ui.PINK), 2f))
            card.addView(full(Ui.text(context, tipFor(rep), 12.5f, Ui.DIM, gravity = Gravity.START).also { it.setLineSpacing(0f, 1.2f) }, 8f))
        } else if (pro) {
            card.addView(full(Ui.text(context, "No report for a replayed run.", 12.5f, Ui.DIM, gravity = Gravity.START), 6f))
        } else {
            card.addView(full(Ui.text(context, "See how many throws were sweet, what ended the run, and a tip for the next one.", 13f, Ui.DIM, gravity = Gravity.START).also { it.setLineSpacing(0f, 1.2f) }, 6f))
            card.addView(full(Ui.text(context, "UNLOCK WITH PRO", Ui.LABEL, Ui.CYAN, bold = true, spacing = 0.14f, gravity = Gravity.START), 8f))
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

    // ---- Pilot card: record, Flight Log, Founder crest --------------------------------------------------------------------

    private fun buildPilot(): LinearLayout {
        val c = page("Pilot card")
        val since = host.founderSince()
        val pro = host.isPro()
        val log = host.flightLog()

        // the card itself
        val card = column().apply {
            val p = Ui.dp(context, 18f)
            setPadding(p, p, p, p)
            background = Ui.glass(context, 3f, accent = ((if (since != null) Ui.GOLD else Ui.CYAN) and 0x00FFFFFF) or (0xC0 shl 24))
        }
        card.addView(Ui.text(context, if (since != null) "FOUNDER" else "PILOT", Ui.MICRO, if (since != null) Ui.GOLD else Ui.CYAN, bold = true, spacing = 0.3f, gravity = Gravity.START))
        card.addView(Ui.display(context, host.playerName.ifEmpty { "Pilot" }.uppercase(), 34f, Ui.TEXT, 0.04f, Gravity.START).also { it.maxLines = 1 })
        card.addView(full(statLine("Best score", Ui.grouped(store.best), Ui.GOLD), 10f))
        card.addView(full(statLine("Deepest sector", String.format("%02d", log.bestSector + 1), Ui.TEXT), 2f))
        card.addView(full(statLine("Best combo", "x" + log.bestStreak, Ui.TEXT), 2f))
        if (since != null) card.addView(full(Ui.text(context, "Founder since " + since + ". Thank you for being here first.", 13f, Ui.GOLD, gravity = Gravity.START), 10f))
        c.addView(full(card))

        // Founder block: the certificate, or the way to get it
        if (since == null) {
            c.addView(sectionHead("Founder crest", "Only the first supporters can wear it."))
            c.addView(full(NavRow(context, "Founder's Pack", "Crown orb, Flame trail, Dusk palette and this crest", null, Ui.GOLD) { goto(Screen.SHOP) }))
        }

        // Flight Log block: the numbers, or the way to open them
        c.addView(sectionHead("Flight Log", if (pro) "Your lifetime throws and what ends your runs." else "A Pro feature: your lifetime accuracy and what ends your runs."))
        if (!pro) {
            c.addView(full(Ui.text(context, "Every run you fly adds to a log of how you throw. Pro opens it.", 13.5f, Ui.DIM, gravity = Gravity.START).also { it.setLineSpacing(0f, 1.2f) }))
            c.addView(full(NavRow(context, "ArcSkip Pro", "No ads, +" + Economy.PRO_SHARD_BONUS_PCT + "% shards, Run Report, Flight Log", null, Ui.CYAN) { goto(Screen.SHOP) }, 10f))
        } else {
            val box = column().apply {
                val p = Ui.dp(context, 14f)
                setPadding(p, p, p, p)
                background = Ui.glass(context, 3f, accent = (Ui.CYAN and 0x00FFFFFF) or (0xA0 shl 24))
            }
            box.addView(full(statLine("Runs flown", log.runs.toString(), Ui.TEXT)))
            box.addView(full(statLine("Planets locked", log.catches.toString(), Ui.TEXT), 2f))
            box.addView(full(statLine("Sweet throws", log.sweetPct.toString() + "%", Ui.CYAN), 2f))
            val top = log.topCause()
            box.addView(full(statLine("Most often ended by", top?.label ?: "-", Ui.PINK), 2f))
            c.addView(full(box))
            if (log.runs > 0) {
                c.addView(full(Ui.label(context, "What ended your runs", Ui.DIM, Ui.LABEL).also { it.gravity = Gravity.START }, 14f))
                val most = log.lost.values.maxOrNull() ?: 1
                for (cause in app.arcskip.policy.DeathCause.values()) {
                    val n = log.lostTo(cause)
                    if (n <= 0) continue
                    c.addView(full(causeBar(cause.label, n, most), 6f))
                }
            }
        }
        bannerPad(c)
        return c
    }

    /** A label, a bar scaled to the most common cause, and the count. */
    private fun causeBar(label: String, n: Int, most: Int): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(Ui.text(context, label, 13f, Ui.TEXT, gravity = Gravity.START), LinearLayout.LayoutParams(Ui.dp(context, 120f), ViewGroup.LayoutParams.WRAP_CONTENT))
        val track = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val w = (n * 100f / maxOf(most, 1)).coerceIn(4f, 100f)
        track.addView(View(context).apply { setBackgroundColor(Ui.PINK) }, LinearLayout.LayoutParams(0, Ui.dp(context, 8f), w))
        track.addView(View(context), LinearLayout.LayoutParams(0, Ui.dp(context, 8f), 100f - w))
        addView(track, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(Ui.text(context, n.toString(), 13f, Ui.DIM, bold = true).also { it.setPadding(Ui.dp(context, 10f), 0, 0, 0) })
    }

    // ---- League card (on the Ranks screen) ---------------------------------------------------------------------------

    private fun buildLeagueCard(): LinearLayout {
        val card = card(16f)
        card.addView(Ui.label(context, "Weekly league", Ui.DIM, Ui.LABEL))
        val body = column()
        body.addView(Spinner(context), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = Ui.dp(context, 14f); it.bottomMargin = Ui.dp(context, 14f) })
        card.addView(full(body))
        val mine = token
        host.loadLeague { v ->
            post {
                if (mine != token || screen != Screen.RANKS) return@post
                body.removeAllViews()
                body.addView(Ui.gap(context, 6f))
                when {
                    !v.connected -> {
                        body.addView(Ui.text(context, "Not connected", 16f, Ui.TEXT, bold = true))
                        body.addView(full(Ui.text(context, "The weekly league needs the ArcSkip game server, which this build is not connected to yet.", 12.5f, Ui.DIM).also { it.setLineSpacing(0f, 1.2f) }, 4f))
                    }
                    v.signedOut -> {
                        body.addView(Ui.text(context, "Sign in to join", 16f, Ui.TEXT, bold = true))
                        body.addView(full(Ui.text(context, "Sign in to Google Play Games to be placed in a league pod.", 12.5f, Ui.DIM).also { it.setLineSpacing(0f, 1.2f) }, 4f))
                    }
                    v.error != null -> body.addView(Ui.text(context, "Could not load the league (" + v.error + ")", 13f, Ui.DIM))
                    else -> {
                        body.addView(Ui.text(context, v.division, 24f, Ui.GOLD, bold = true))
                        body.addView(Ui.text(context, if (v.rank != null && v.total != null) "Rank " + v.rank + " of " + v.total + " this week" else "Play a run this week to be placed", 13.5f, Ui.TEXT))
                        if (v.sample) body.addView(Ui.text(context, "SAMPLE NUMBERS (test build)", Ui.MICRO, Ui.GOLD, bold = true, spacing = 0.12f).also { it.setPadding(0, Ui.dp(context, 4f), 0, 0) })
                    }
                }
            }
        }
        return card
    }

    // ---- Daily Seed ------------------------------------------------------------------------------------------------------

    private fun buildDaily(): LinearLayout {
        val c = page("Daily Seed")
        val v = host.dailyView()
        val card = card(18f)
        card.addView(Ui.label(context, "Today  ·  " + v.dateLabel, Ui.GREEN, Ui.LABEL))
        card.addView(Ui.gap(context, 6f))
        card.addView(Ui.text(context, "Same planets for everyone", 20f, Ui.TEXT, bold = true))
        card.addView(full(Ui.text(context, "One layout, all day. Your first run is free; watch a video for each extra attempt. The layout resets at midnight UTC.", 13f, Ui.DIM).also { it.setLineSpacing(0f, 1.2f) }, 6f))
        card.addView(Ui.gap(context, 14f))
        val chips = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        chips.addView(weighted(statChip(context, "Attempts", v.used.toString() + "/" + v.allowed, Ui.CYAN), 0f, 4f))
        chips.addView(weighted(statChip(context, "Best today", if (v.bestToday > 0) Ui.grouped(v.bestToday) else "-", Ui.GOLD), 4f, 4f))
        chips.addView(weighted(statChip(context, "Extra left", v.adAttemptsLeft.coerceAtLeast(0).toString(), Ui.VIOLET), 4f, 0f))
        card.addView(full(chips))
        c.addView(full(card))
        c.addView(Ui.gap(context, 16f))
        when (v.access) {
            DailyView.FREE, DailyView.GRANTED -> c.addView(full(GlowButton(context, if (v.access == DailyView.FREE) "PLAY DAILY" else "PLAY EXTRA ATTEMPT", GlowButton.Kind.PRIMARY, Icon.PLAY).also { b ->
                b.setOnClickListener { host.playDaily(false) }
            }))
            DailyView.NEEDS_AD -> {
                if (v.adReady) {
                    c.addView(full(GlowButton(context, "EXTRA ATTEMPT", GlowButton.Kind.GOLD, Icon.AD, "Watch a short video for one more run").also { b ->
                        b.setOnClickListener { b.isEnabled = false; host.buyDailyAttempt { msg -> post { Toast.makeText(context, msg, Toast.LENGTH_SHORT).show(); if (screen == Screen.DAILY) goto(Screen.DAILY) } } }
                    }))
                } else c.addView(full(Ui.text(context, "No video is ready right now. Try again in a moment, or practise.", 13f, Ui.DIM)))
            }
            else -> c.addView(full(Ui.text(context, "No attempts left today. Come back tomorrow, or practise below.", 13f, Ui.DIM)))
        }
        c.addView(full(GlowButton(context, "PRACTISE (NO REWARDS)", GlowButton.Kind.GHOST).also { it.setOnClickListener { host.playDaily(true) } }, 8f))
        c.addView(full(Ui.text(context, "Daily scores stay on this device for now. An online Daily board needs the game server.", Ui.MICRO, Ui.FAINT).also { it.setLineSpacing(0f, 1.2f) }, 14f))
        bannerPad(c)
        return c
    }

    // ---- Missions ---------------------------------------------------------------------------------------------------------

    private fun buildMissions(): LinearLayout {
        val c = page("Missions")
        val head = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        head.addView(weighted(statChip(context, "Star Shards", Ui.grouped(host.shards.toInt()), Ui.CYAN)))
        c.addView(full(head))
        c.addView(Ui.gap(context, 6f))
        c.addView(full(Ui.text(context, "Three new missions every day (UTC). Every run also earns one shard per 10 points.", 12f, Ui.DIM).also { it.setLineSpacing(0f, 1.2f) }, 4f))
        for (m in host.missions()) {
            val card = card(16f)
            card.addView(full(Ui.text(context, m.title, 16f, Ui.TEXT, bold = true, gravity = Gravity.START)))
            card.addView(full(progressBar(m.progress, m.target, if (m.done) Ui.GREEN else Ui.CYAN), 10f))
            val line = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            line.addView(Ui.text(context, minOf(m.progress, m.target).toString() + " / " + m.target, 12f, Ui.DIM, gravity = Gravity.START), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            line.addView(Ui.text(context, "+" + m.reward + " shards", 12f, Ui.GOLD, bold = true))
            card.addView(full(line, 6f))
            when {
                m.claimed -> card.addView(full(Ui.text(context, if (m.boosted) "CLAIMED (DOUBLED)" else "CLAIMED", Ui.LABEL, Ui.GREEN, bold = true, spacing = 0.2f), 10f))
                m.done -> {
                    val btns = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                    btns.addView(weighted(GlowButton(context, "CLAIM", GlowButton.Kind.PRIMARY).also { b ->
                        b.setOnClickListener { b.isEnabled = false; host.claimMission(m.index, false) { msg -> post { Toast.makeText(context, msg, Toast.LENGTH_SHORT).show(); if (screen == Screen.MISSIONS) goto(Screen.MISSIONS) } } }
                    }, 0f, if (m.canBoost) 4f else 0f))
                    if (m.canBoost) btns.addView(weighted(GlowButton(context, "CLAIM 2x", GlowButton.Kind.GOLD, Icon.AD).also { b ->
                        b.setOnClickListener { b.isEnabled = false; host.claimMission(m.index, true) { msg -> post { Toast.makeText(context, msg, Toast.LENGTH_SHORT).show(); if (screen == Screen.MISSIONS) goto(Screen.MISSIONS) } } }
                    }, 4f, 0f))
                    card.addView(full(btns, 10f))
                }
            }
            c.addView(full(card, 12f))
        }
        bannerPad(c)
        return c
    }

    private fun progressBar(value: Int, target: Int, color: Int): View {
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = Ui.dp(context, 4f).toFloat(); setColor(Color.argb(50, 160, 180, 255)) }
        }
        val f = value.coerceIn(0, maxOf(target, 1)).toFloat() / maxOf(target, 1)
        val fill = View(context).apply { background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = Ui.dp(context, 4f).toFloat(); setColor(color) } }
        val h = Ui.dp(context, 8f)
        if (f > 0f) bar.addView(fill, LinearLayout.LayoutParams(0, h, f))
        if (f < 1f) bar.addView(View(context), LinearLayout.LayoutParams(0, h, 1f - f))
        return bar
    }

    // ---- Locker -------------------------------------------------------------------------------------------------------------

    private fun buildLocker(): LinearLayout {
        val c = page("Orbs")
        val st = host.locker()
        val kinds = listOf("ORB", "TRAIL", "GLOW", "PALETTE")
        c.addView(full(Segmented(context, listOf("ORBS", "TRAILS", "GLOWS", "PALETTES"), kinds.indexOf(lockerKind)) { i -> lockerKind = kinds[i]; lockerIdx = -1; goto(Screen.LOCKER) }))
        val items = st.items.filter { it.kind == lockerKind }
        if (items.isEmpty()) {
            c.addView(full(Ui.text(context, "Nothing here yet.", 14f, Ui.DIM), 24f))
            bannerPad(c)
            return c
        }
        val idx = if (lockerIdx in items.indices) lockerIdx else {
            val buy = items.indexOfFirst { it.canBuy && !it.owned }
            if (buy >= 0) buy else items.indexOfFirst { it.equipped }.coerceAtLeast(0)
        }
        lockerIdx = idx
        val item = items[idx]
        fun flick(to: Int) { lockerIdx = (to + items.size) % items.size; instant = true; goto(Screen.LOCKER) }

        // the stage: the orb under a spotlight, arrows either side, the name below
        val stage = FrameLayout(context)
        stage.addView(OrbPreview(context, item.argb, item.style).also { it.minimumHeight = Ui.dp(context, 190f) }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, 190f)))
        stage.addView(RoundButton(context, Icon.BACK, 52f).also { b -> b.contentDescription = "Previous"; b.setOnClickListener { flick(idx - 1) } }, FrameLayout.LayoutParams(Ui.dp(context, 52f), Ui.dp(context, 52f), Gravity.START or Gravity.CENTER_VERTICAL))
        stage.addView(RoundButton(context, Icon.BACK, 52f).also { b -> b.contentDescription = "Next"; b.rotation = 180f; b.setOnClickListener { flick(idx + 1) } }, FrameLayout.LayoutParams(Ui.dp(context, 52f), Ui.dp(context, 52f), Gravity.END or Gravity.CENTER_VERTICAL))
        c.addView(full(stage, 8f))
        c.addView(full(Ui.display(context, item.name.uppercase(), 46f, Ui.TEXT, 0.02f)))
        val tier = when {
            item.pro -> "PRO"
            item.founder && item.loadout.isNotEmpty() -> "LEGACY"
            item.rubies > 0 -> item.rubies.toString() + " RUBIES"
            else -> ""
        }
        val sub = when {
            item.trialRunsLeft > 0 -> "Trial: " + item.trialRunsLeft + (if (item.trialRunsLeft == 1) " run left" else " runs left")
            item.owned && item.price == 0 && !item.founder && item.rubies == 0 -> "Included"
            item.owned && item.founder -> "Founder's Pack"
            item.owned -> "Unlocked"
            item.founder -> "Comes with the Founder's Pack"
            item.rubies > 0 -> item.rubies.toString() + " Rubies"
            else -> item.price.toString() + " Star Shards"
        }
        c.addView(full(Ui.label(context, if (tier.isNotEmpty()) tier + "  ·  " + sub else sub, if (item.trialRunsLeft > 0 || item.founder) Ui.GOLD else Ui.DIM, Ui.LABEL), 2f))

        // the row of choices
        val strip = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        for ((i, li) in items.withIndex()) {
            val have = li.owned || li.trialRunsLeft > 0
            val t = OrbThumb(context, li.argb, i == idx, !have, li.name, li.style)
            t.setOnClickListener { _ -> lockerIdx = i; instant = true; goto(Screen.LOCKER) }
            strip.addView(t, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { lp -> lp.rightMargin = Ui.dp(context, 6f) })
        }
        val scrollRow = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; overScrollMode = OVER_SCROLL_NEVER; addView(strip) }
        // keep the chosen orb in the middle of the row, so the one on show is always the one you can see selected
        scrollRow.post {
            val sel = strip.getChildAt(idx) ?: return@post
            scrollRow.scrollTo((sel.left + sel.width / 2 - scrollRow.width / 2).coerceAtLeast(0), 0)
        }
        c.addView(full(scrollRow, 14f))

        // what you can do with the one on show
        val usable = item.owned || item.trialRunsLeft > 0
        c.addView(Ui.gap(context, 14f))
        when {
            item.equipped -> c.addView(full(Ui.display(context, "EQUIPPED", 26f, Ui.GREEN, 0.2f)))
            usable -> c.addView(full(GlowButton(context, "EQUIP", GlowButton.Kind.PRIMARY).also { b -> b.setOnClickListener { host.lockerEquip(item.id); goto(Screen.LOCKER) } }))
            item.pro -> c.addView(full(GlowButton(context, "UNLOCK WITH PRO", GlowButton.Kind.PRIMARY, Icon.GEM).also { b -> b.setOnClickListener { goto(Screen.SHOP) } }))
            item.founder -> c.addView(full(GlowButton(context, "FOUNDER'S PACK", GlowButton.Kind.GOLD, Icon.HEART).also { b -> b.setOnClickListener { goto(Screen.SHOP) } }))
            item.canBuy -> c.addView(full(GlowButton(context, "UNLOCK", GlowButton.Kind.PRIMARY, Icon.GEM, item.price.toString() + " shards").also { b ->
                b.setOnClickListener { Toast.makeText(context, host.lockerBuy(item.id), Toast.LENGTH_SHORT).show(); instant = true; goto(Screen.LOCKER) }
            }))
            item.rubies > 0 && item.canBuyRubies -> c.addView(full(GlowButton(context, "UNLOCK · " + item.rubies + " RUBIES", GlowButton.Kind.GOLD, Icon.RUBY).also { b ->
                b.setOnClickListener { Toast.makeText(context, host.lockerBuyRubies(item.id), Toast.LENGTH_SHORT).show(); instant = true; goto(Screen.LOCKER) }
            }))
            item.rubies > 0 -> c.addView(full(GlowButton(context, "GET RUBIES", GlowButton.Kind.GOLD, Icon.RUBY, "You have " + st.rubies).also { b -> b.setOnClickListener { goto(Screen.SHOP) } }))
            item.canTrial && st.trialAdReady -> c.addView(full(GlowButton(context, "3-RUN FREE TRIAL", GlowButton.Kind.GOLD, Icon.AD).also { b ->
                b.setOnClickListener { host.lockerTrial(item.id) { msg -> post { Toast.makeText(context, msg, Toast.LENGTH_SHORT).show(); if (screen == Screen.LOCKER) goto(Screen.LOCKER) } } }
            }))
            else -> c.addView(full(Ui.display(context, "LOCKED", 24f, Ui.FAINT, 0.2f)))
        }
        if (!usable && item.loadout.isNotEmpty() && item.canTrial && st.trialAdReady) {
            c.addView(Ui.gap(context, 8f))
            c.addView(full(GlowButton(context, "3-RUN FREE TRIAL", GlowButton.Kind.GOLD, Icon.AD).also { b ->
                b.setOnClickListener { host.lockerTrial(item.id) { msg -> post { Toast.makeText(context, msg, Toast.LENGTH_SHORT).show(); if (screen == Screen.LOCKER) goto(Screen.LOCKER) } } }
            }))
        }
        if (item.loadout.isNotEmpty()) {
            val setItems = st.items.filter { it.loadout == item.loadout }
            if (setItems.any { it.owned || it.trialRunsLeft > 0 } && setItems.any { !it.equipped && (it.owned || it.trialRunsLeft > 0) }) {
                c.addView(Ui.gap(context, 8f))
                c.addView(full(GlowButton(context, "EQUIP FULL SET", GlowButton.Kind.GOLD).also { b -> b.setOnClickListener { host.lockerEquipSet(item.loadout); instant = true; goto(Screen.LOCKER) } }))
            }
        }
        c.addView(Ui.gap(context, 10f))
        val foot = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        foot.addView(currencyChip(Icon.GEM, Ui.GOLD, st.shards, "Star Shards", 20f, 18f).also { it.setOnClickListener { goto(Screen.SHOP) } })
        foot.addView(currencyChip(Icon.RUBY, Ui.RED, st.rubies, "Rubies", 20f, 18f).also { it.setOnClickListener { goto(Screen.SHOP) } }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.leftMargin = Ui.dp(context, 8f) })
        c.addView(full(foot))
        c.addView(Ui.gap(context, 8f))
        c.addView(full(Ui.text(context, "Orbs change how ArcSkip looks, never how it plays.", 12f, Ui.DIM)))
        bannerPad(c)
        return c
    }

    /** A small tappable label for row actions. */
    private fun pill(label: String, color: Int, onClick: () -> Unit): TextView {
        val t = Ui.text(context, label, Ui.LABEL, Ui.NAVY, bold = true, spacing = 0.14f)
        t.setPadding(Ui.dp(context, 12f), Ui.dp(context, 8f), Ui.dp(context, 12f), Ui.dp(context, 8f))
        t.background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = Ui.dp(context, 2f).toFloat(); setColor(color) }
        t.isClickable = true
        t.contentDescription = label
        t.setOnClickListener {
            if (Ui.haptics) t.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
            onClick()
        }
        return t
    }

    // ---- Pause ----------------------------------------------------------------------------------------------------------

    private fun buildPause(score: Int): LinearLayout {
        val c = column()
        val card = card(20f)
        card.addView(Ui.label(context, "Paused", Ui.DIM, Ui.LABEL))
        card.addView(Ui.gap(context, 8f))
        card.addView(Ui.display(context, Ui.grouped(score), 80f, Ui.TEXT))
        card.addView(Ui.label(context, "Score", Ui.FAINT, Ui.MICRO))
        c.addView(full(card))
        c.addView(Ui.gap(context, 28f))
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(weighted(labelled(RoundButton(context, Icon.HOME, 56f).also { it.setOnClickListener { host.toMenu() } }, "Menu")))
        row.addView(weighted(labelled(RoundButton(context, Icon.PLAY, 84f, primary = true).also { it.setOnClickListener { host.resume() } }, "Resume")))
        row.addView(weighted(labelled(RoundButton(context, Icon.RESTART, 56f).also { it.setOnClickListener { host.restart() } }, "Restart")))
        c.addView(full(row))
        return c
    }

    // ---- Game over ------------------------------------------------------------------------------------------------------

    private fun statLine(label: String, value: String, color: Int): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(Ui.display(context, label.uppercase(), 18f, Color.rgb(220, 220, 220), 0.04f, Gravity.START), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(Ui.display(context, value, 28f, color, 0.02f, Gravity.END))
    }

    /** Counts a finished run in the on-device record: runs, best score and streak, the Daily streak and the sector medals. A practice Daily run counts for nothing. */
    private fun recordRun(score: Int, streak: Int, daily: Boolean, practice: Boolean, continues: Int) {
        if (streak > store.bestStreak) store.bestStreak = streak
        store.runs = store.runs + 1
        if (!daily && score > store.best) store.best = score
        if (daily && practice) return
        if (daily) store.noteDailyRun(dayNow())
        val before = medals()
        val after = book.apply(before, score, continues == 0, store.dailyStreakOn(dayNow()))
        store.sectorMedals = book.encode(after)
        val rewards = ArrayList(RubyRewards.forMedals(book, before, after))
        if (daily) RubyRewards.forDailyStreak(store.dailyStreakOn(dayNow()))?.let { rewards.add(it) }
        if (rewards.isNotEmpty()) host.grantRubies(rewards)
    }

    /** The offer on the Game Over card is over without a revive (declined, failed, or the card was left): the held run is recorded as it ended. */
    private fun settleHeld() {
        val h = heldRun ?: return
        heldRun = null
        recordRun(h[0], h[1], h[2] == 1, h[3] == 1, h[4])
    }

    private fun buildOver(score: Int, streak: Int, outcome: Int, score2: Int, duel: Boolean): LinearLayout {
        val c = column()
        val prevBest = store.best
        val offered = !duel && host.reviveAvailable(score, prevBest)
        val used = if (duel) 0 else host.continuesUsed()
        if (duel) {
            val card = card(20f)
            val (title, color) = when (outcome) {
                1 -> "P1 WINS" to Ui.CYAN
                2 -> "P2 WINS" to Ui.PINK
                else -> "DRAW" to Ui.TEXT
            }
            card.addView(Ui.display(context, title, 44f, color, 0.14f))
            card.addView(Ui.gap(context, 18f))
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(weighted(scoreBlock("P1", score, Ui.CYAN)))
            row.addView(weighted(scoreBlock("P2", score2, Ui.PINK)))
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
            // heading: a short dash, the title, a hairline
            val titleColor = Ui.GOLD
            val head = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            head.addView(View(context).apply { setBackgroundColor(titleColor) }, LinearLayout.LayoutParams(Ui.dp(context, 34f), Ui.dp(context, 3f)))
            head.addView(Ui.display(context, if (daily) "DAILY SEED" else "ORBIT LOST", 22f, Ui.TEXT, 0.3f).also { it.setPadding(Ui.dp(context, 12f), 0, Ui.dp(context, 12f), 0) })
            head.addView(View(context).apply { setBackgroundColor(Ui.EDGE) }, LinearLayout.LayoutParams(0, Ui.dp(context, 1f), 1f))
            c.addView(full(head))
            // the sector badge and the score
            val top = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            top.addView(HexBadge(context, "Sector", String.format("%02d", sector + 1), Ui.GOLD, 64f, 72f))
            val col = column().apply { gravity = Gravity.START }
            col.addView(Ui.label(context, "Score", Ui.FAINT, Ui.MICRO).also { it.gravity = Gravity.START })
            val big = Ui.display(context, "0", 96f, if (newBest && score > 0) Ui.GOLD else Ui.TEXT, 0f, Gravity.START or Gravity.CENTER_VERTICAL)
            big.maxLines = 1
            big.setAutoSizeTextTypeUniformWithConfiguration(36, 96, 2, TypedValue.COMPLEX_UNIT_SP)
            col.addView(big, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, 104f)))
            if (newBest && score > 0) col.addView(SlantTag(context, "NEW RECORD", Ui.RED, Ui.TEXT, Color.rgb(125, 29, 15), 14f))
            if (used > 0) col.addView(SlantTag(context, if (used == 1) "ASSISTED  ·  1 CONTINUE" else "ASSISTED  ·  $used CONTINUES", Ui.PLATE, Ui.TEXT, 0, 11f), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = Ui.dp(context, 6f) })
            top.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).also { it.leftMargin = Ui.dp(context, 16f) })
            c.addView(full(top, 16f))
            animateCount(big, score)
            // the numbers
            val stats = column().apply {
                val p = Ui.dp(context, 16f)
                setPadding(p, Ui.dp(context, 12f), p, Ui.dp(context, 12f))
                background = Ui.glass(context, 3f, accent = Color.argb(200, 255, 208, 0))
            }
            stats.addView(full(statLine("Deepest sector", String.format("%02d", sector + 1), Ui.GOLD)))
            stats.addView(full(statLine("Best combo", "x" + maxOf(streak, 0), Ui.TEXT), 2f))
            stats.addView(full(statLine("Best score", Ui.grouped(maxOf(prevBest, score)), Ui.TEXT), 2f))
            if (!(daily && practice) && score > 0) {
                val medal = book.medalsFor(score, used == 0)[sector]
                val worldOpen = book.isOpen(book.worldOf(sector), medals(), store.dailyStreakOn(dayNow()))
                stats.addView(full(statLine("Medal", if (!worldOpen && !offered) "WORLD LOCKED" else Medal.name(medal).uppercase(), if (!worldOpen && !offered) Ui.DIM else Medal.color(medal)), 2f))
            }
            c.addView(full(stats, 16f))
            c.addView(full(buildRunReport(), 10f))
            val shards = host.runShards(score)
            val ready = host.missions().count { it.done && !it.claimed }
            if (shards > 0) {
                val line = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(Ui.dp(context, 14f), Ui.dp(context, 10f), Ui.dp(context, 14f), Ui.dp(context, 10f)); background = Ui.glass(context, 3f) }
                line.addView(IconView(context, Icon.GEM, Ui.GOLD), LinearLayout.LayoutParams(Ui.dp(context, 28f), Ui.dp(context, 28f)))
                line.addView(Ui.display(context, "+" + shards + " SHARDS", 28f, Ui.GOLD, 0.02f, Gravity.START).also { it.setPadding(Ui.dp(context, 12f), 0, 0, 0) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                c.addView(full(line, 10f))
            }
            if (ready > 0) c.addView(full(Ui.display(context, if (ready == 1) "A MISSION REWARD IS READY" else "$ready MISSION REWARDS ARE READY", 18f, Ui.GREEN, 0.06f), 10f))
        }
        c.addView(Ui.gap(context, 16f))
        if (offered) {
            val videoOk = host.videoContinueOffered()
            val left = host.continuesLeft().coerceIn(0, 3)
            val last = videoOk && left == 1 && host.canPayContinue()
            val buttons = ArrayList<GlowButton>()
            fun offerFailed() {
                settleHeld()
                buttons.forEach { it.visibility = View.GONE }
                Toast.makeText(context, "The video was not finished, so the run ends here.", Toast.LENGTH_SHORT).show()
            }
            if (videoOk) {
                val cont = GlowButton(context, "CONTINUE", GlowButton.Kind.GOLD, Icon.AD, "Watch a short video  ·  " + left + " left")
                buttons.add(cont)
                cont.setOnClickListener {
                    buttons.forEach { it.isEnabled = false }
                    host.watchAdToContinue { ok ->
                        post {
                            if (ok) heldRun = null // the run goes on; its card is built again if it ends again
                            else offerFailed()
                        }
                    }
                }
                c.addView(full(cont))
            }
            if (last) {
                val pay = GlowButton(context, "CONTINUE", GlowButton.Kind.SECONDARY, Icon.GEM, host.continueShardCost.toString() + " shards  ·  last one")
                buttons.add(pay)
                pay.setOnClickListener {
                    buttons.forEach { it.isEnabled = false }
                    if (host.payToContinue()) heldRun = null
                    else {
                        buttons.forEach { it.isEnabled = true }
                        Toast.makeText(context, "Not enough Star Shards for that.", Toast.LENGTH_SHORT).show()
                    }
                }
                c.addView(full(pay, 6f))
            }
            if (host.canPayContinueRubies()) {
                val ruby = GlowButton(context, "CONTINUE", if (videoOk) GlowButton.Kind.SECONDARY else GlowButton.Kind.GOLD, Icon.RUBY, host.continueRubyCost.toString() + " rubies  ·  you have " + host.rubies)
                buttons.add(ruby)
                ruby.setOnClickListener {
                    buttons.forEach { it.isEnabled = false }
                    if (host.payToContinueRubies()) heldRun = null
                    else {
                        buttons.forEach { it.isEnabled = true }
                        Toast.makeText(context, "Not enough Rubies for that.", Toast.LENGTH_SHORT).show()
                    }
                }
                c.addView(full(ruby, 6f))
            }
            c.addView(Ui.gap(context, 6f))
        }
        c.addView(full(GlowButton(context, if (duel) "REMATCH" else if (host.runIsDaily) "BACK TO DAILY" else "PLAY AGAIN", GlowButton.Kind.PRIMARY, if (host.runIsDaily) Icon.CALENDAR else Icon.RESTART).also { it.setOnClickListener { settleHeld(); host.leaveGameOver(true); host.restart() } }))
        c.addView(Ui.gap(context, 12f))
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        row.addView(RoundButton(context, Icon.HOME, 52f).also { it.setOnClickListener { settleHeld(); host.leaveGameOver(false); host.toMenu() } })
        if (!duel) {
            row.addView(RoundButton(context, Icon.TROPHY, 52f).also { it.setOnClickListener { settleHeld(); host.leaveGameOver(false); boardScope = BoardScope.ALL; boardAssisted = used > 0; openAfterMenu = Screen.RANKS; host.toMenu() } })
            row.addView(RoundButton(context, Icon.SHARE, 52f).also { it.setOnClickListener { host.share(score) } })
        }
        c.addView(full(row))
        return c
    }

    private fun scoreBlock(label: String, score: Int, color: Int): LinearLayout = column().also {
        it.addView(Ui.text(context, label, Ui.LABEL, color, bold = true, spacing = 0.3f))
        it.addView(Ui.display(context, Ui.grouped(score), 56f, Ui.TEXT))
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
        const val MENU = UiState.MENU
        const val PLAYING = UiState.PLAYING
        const val PAUSED = UiState.PAUSED
        const val OVER = UiState.OVER
    }
}
