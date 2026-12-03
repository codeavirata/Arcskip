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
import android.view.WindowInsets
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import app.arcskip.BuildConfig
import app.arcskip.R
import app.arcskip.engine.render.UiState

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
        fun loadBoard(scope: BoardScope, done: (BoardPage) -> Unit)
        val playGamesAvailable: Boolean
        fun openPlayGames()

        // Shop and ads
        fun shopState(): ShopState
        fun buy(removeAds: Boolean, done: (String) -> Unit)
        fun restorePurchases(done: (String) -> Unit)
        val adPreviewAvailable: Boolean
        fun previewAd(kind: AdPreview)
        /** True when a banner ad takes the bottom of the menu screens, so the content leaves room for it. */
        val bannerSpace: Boolean

        /** A solo run just ended: true when the Continue (watch an ad, keep playing) button should be offered. [previousBest] is the best before this run. */
        fun reviveAvailable(score: Int, previousBest: Int): Boolean
        fun watchAdToContinue(done: (Boolean) -> Unit)
        /** The player leaves the game-over card for a new run ([retry]) or the menu: the place for an interstitial. */
        fun leaveGameOver(retry: Boolean)
        fun share(score: Int)

        // Sound
        var soundOn: Boolean
        var musicOn: Boolean

        // Daily Seed
        /** True while the run on screen (or just finished) is a Daily Seed run. */
        val runIsDaily: Boolean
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
        fun lockerTrial(id: String, done: (String) -> Unit)

        // Weekly league
        fun loadLeague(done: (LeagueView) -> Unit)

        /** Test builds only: adds Star Shards so the Locker can be reviewed. */
        fun testShards()
    }

    private enum class Screen { HOME, HOWTO, SETTINGS, RANKS, SHOP, DAILY, MISSIONS, LOCKER }

    private val scroll = ScrollView(ctx)
    private val holder = FrameLayout(ctx)
    private val scrim = View(ctx)
    private var kind = PLAYING
    private var screen = Screen.HOME
    private var boardScope = BoardScope.ALL
    private var panelWidth = 0
    private var logoMaxH = 0
    private var compact = false // a short window (small phone, landscape, split screen): smaller logo and tiles so the Home screen fits without scrolling
    private var logo: ImageView? = null
    private var counter: ValueAnimator? = null
    private var openAfterMenu: Screen? = null // a screen to land on when the game reports the menu (set by Game Over's Ranks button)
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
        logoMaxH = (h * (if (compact) 0.13f else 0.2f)).toInt()
        if (compact != wasCompact && visibility == VISIBLE && kind == MENU && screen == Screen.HOME) goto(Screen.HOME)
        for (i in 0 until holder.childCount) {
            val c = holder.getChildAt(i)
            (c.layoutParams as LayoutParams).width = panelWidth
            c.requestLayout()
        }
        logo?.maxHeight = logoMaxH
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
        scrim.setBackgroundColor(if (on) Color.argb(if (kind == OVER) 226 else 190, 4, 6, 20) else Color.TRANSPARENT)
    }

    /** The next time the game reports the menu, land on the Daily Seed screen (a Daily run's Retry and Restart go there). */
    fun openDailyAfterMenu() { openAfterMenu = Screen.DAILY }

    /** Back gesture. True when the layer used it. */
    fun handleBack(): Boolean {
        if (visibility != VISIBLE) return false
        return when (kind) {
            MENU -> if (screen != Screen.HOME) { goto(Screen.HOME); true } else false
            PAUSED -> { host.resume(); true }
            OVER -> { host.leaveGameOver(false); host.toMenu(); true }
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
            },
        )
    }

    private fun show(panel: LinearLayout) {
        holder.removeAllViews()
        panel.alpha = 0f
        panel.translationY = Ui.dp(context, 14f).toFloat()
        holder.addView(panel, LayoutParams(if (panelWidth > 0) panelWidth else Ui.dp(context, 340f), LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL or (if (kind == MENU && screen != Screen.HOME) Gravity.TOP else Gravity.CENTER_VERTICAL)))
        visibility = VISIBLE
        panel.animate().alpha(1f).translationY(0f).setDuration(220).start()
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
        if (host.bannerSpace) c.addView(Ui.gap(context, 64f))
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

    // ---- Home ----------------------------------------------------------------------------------------------------------------

    private fun buildHome(): LinearLayout {
        val c = column()
        val tileH = if (compact) 74f else 92f
        // top bar: the best score on the left, help and settings on the right
        val top = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val best = store.best
        if (best > 0) {
            val chip = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(Ui.dp(context, 10f), Ui.dp(context, 7f), Ui.dp(context, 14f), Ui.dp(context, 7f))
                background = Ui.glass(context, 20f, accent = Color.argb(110, 255, 210, 60))
            }
            chip.addView(IconView(context, Icon.STAR, Ui.GOLD), LinearLayout.LayoutParams(Ui.dp(context, 18f), Ui.dp(context, 18f)))
            chip.addView(Ui.text(context, Ui.grouped(best), 15f, Ui.GOLD, bold = true).also { it.setPadding(Ui.dp(context, 6f), 0, 0, 0) })
            top.addView(chip)
        }
        top.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        top.addView(RoundButton(context, Icon.HELP, 44f).also { it.setOnClickListener { goto(Screen.HOWTO) } })
        top.addView(RoundButton(context, Icon.GEAR, 44f).also { it.setOnClickListener { goto(Screen.SETTINGS) } })
        c.addView(full(top))

        val img = ImageView(context).apply {
            setImageResource(R.drawable.logo)
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            maxHeight = if (logoMaxH > 0) logoMaxH else Ui.dp(context, 150f)
            contentDescription = "ArcSkip"
        }
        logo = img
        c.addView(img, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = Ui.dp(context, 12f) })
        if (!compact) c.addView(Ui.label(context, "Leap  ·  Orbit  ·  Survive", Ui.DIM, Ui.LABEL))
        c.addView(Ui.gap(context, if (compact) 12f else 28f))

        c.addView(full(GlowButton(context, "PLAY", GlowButton.Kind.PRIMARY, Icon.PLAY).also { it.setOnClickListener { host.play() } }))
        c.addView(Ui.gap(context, 6f))
        val rowA = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        rowA.addView(weighted(Tile(context, Icon.CALENDAR, "DAILY", Ui.GREEN, tileH).also { it.setOnClickListener { goto(Screen.DAILY) } }, 0f, 4f))
        rowA.addView(weighted(Tile(context, Icon.TARGET, "MISSIONS", Ui.VIOLET, tileH).also { it.setOnClickListener { goto(Screen.MISSIONS) } }, 4f, 4f))
        rowA.addView(weighted(Tile(context, Icon.GEM, "LOCKER", Ui.PINK, tileH).also { it.setOnClickListener { goto(Screen.LOCKER) } }, 4f, 0f))
        c.addView(full(rowA))
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(weighted(Tile(context, Icon.TROPHY, "RANKS", Ui.GOLD, tileH).also { it.setOnClickListener { goto(Screen.RANKS) } }, 0f, 4f))
        row.addView(weighted(Tile(context, Icon.DUEL, "DUEL", Ui.PINK, tileH).also { t ->
            t.dimmed = !host.duelAvailable
            t.setOnClickListener {
                if (host.duelAvailable) host.duel()
                else Toast.makeText(context, "Duels need a wide screen: unfold your phone or use a tablet.", Toast.LENGTH_LONG).show()
            }
        }, 4f, 4f))
        row.addView(weighted(Tile(context, Icon.BAG, "SHOP", Ui.CYAN, tileH).also { it.setOnClickListener { goto(Screen.SHOP) } }, 4f, 0f))
        c.addView(full(row))
        if (!compact) {
            c.addView(Ui.gap(context, 14f))
            c.addView(Ui.text(context, "v" + BuildConfig.VERSION_NAME, Ui.MICRO, Ui.FAINT))
        }
        bannerPad(c)
        return c
    }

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
        c.addView(full(Ui.label(context, "Support").also { it.gravity = Gravity.START }))
        c.addView(full(NavRow(context, "Remove ads", if (host.shopState().removeAds) "Thank you, ads are off" else "One purchase, no banners or full-screen ads", null, Ui.GOLD) { goto(Screen.SHOP) }, 8f))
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
        c.addView(full(Segmented(context, scopes.map { it.title }, scopes.indexOf(boardScope)) { i -> boardScope = scopes[i]; goto(Screen.RANKS) }))
        c.addView(Ui.gap(context, 14f))
        val list = card(8f)
        c.addView(full(list))
        val mine = token
        list.addView(Spinner(context), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = Ui.dp(context, 36f); it.bottomMargin = Ui.dp(context, 36f) })
        host.loadBoard(boardScope) { page ->
            post {
                if (mine != token || screen != Screen.RANKS) return@post
                list.removeAllViews()
                fillBoard(list, page)
            }
        }
        c.addView(Ui.gap(context, 12f))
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
    }

    private fun boardRow(r: BoardRow): View {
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
        row.addView(Ui.text(context, Ui.grouped(r.score), 16f, if (medal != 0) medal else Ui.TEXT, bold = true))
        return row
    }

    // ---- Shop -----------------------------------------------------------------------------------------------------------

    private fun buildShop(): LinearLayout {
        val c = page("Shop")
        val s = host.shopState()
        if (s.testMode) {
            c.addView(full(Ui.text(context, "TEST MODE: purchases are simulated on this device. Real purchases need the products set up in the Play Console.", Ui.MICRO, Ui.GOLD, bold = true, spacing = 0.04f).also { it.setLineSpacing(0f, 1.2f) }))
            c.addView(Ui.gap(context, 12f))
        }
        c.addView(full(productCard("REMOVE ADS", "No banners and no full-screen ads between runs. Watching an ad to continue a run stays your choice.", s.removeAds, s.removeAdsPrice, Ui.GOLD, Icon.AD) { buy(true) }))
        c.addView(full(productCard("FOUNDER'S PACK", "A founder orb, trail and palette, and our thanks for backing ArcSkip early.", s.founders, s.foundersPrice, Ui.PINK, Icon.HEART) { buy(false) }, 12f))
        c.addView(full(GlowButton(context, "RESTORE PURCHASES", GlowButton.Kind.GHOST).also { it.setOnClickListener { host.restorePurchases { msg -> post { Toast.makeText(context, msg, Toast.LENGTH_SHORT).show(); goto(Screen.SHOP) } } } }, 6f))
        bannerPad(c)
        return c
    }

    private fun productCard(title: String, body: String, owned: Boolean, price: String, accent: Int, icon: Icon, onBuy: () -> Unit): LinearLayout {
        val card = column().apply {
            val p = Ui.dp(context, 16f)
            setPadding(p, p, p, p)
            background = Ui.glass(context, 24f, accent = (accent and 0x00FFFFFF) or (0x90 shl 24))
        }
        val head = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(IconView(context, icon, accent), LinearLayout.LayoutParams(Ui.dp(context, 26f), Ui.dp(context, 26f)))
        head.addView(Ui.text(context, title, 17f, Ui.TEXT, bold = true, spacing = 0.12f, gravity = Gravity.START).also { it.setPadding(Ui.dp(context, 10f), 0, 0, 0) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (owned) head.addView(Ui.text(context, "OWNED", Ui.LABEL, Ui.GREEN, bold = true, spacing = 0.2f))
        card.addView(full(head))
        card.addView(full(Ui.text(context, body, 13.5f, Ui.DIM, gravity = Gravity.START).also { it.setLineSpacing(0f, 1.2f) }, 10f))
        if (!owned) card.addView(full(GlowButton(context, price, GlowButton.Kind.PRIMARY, null).also { it.setOnClickListener { onBuy() } }, 10f))
        return card
    }

    private fun buy(removeAds: Boolean) {
        host.buy(removeAds) { msg -> post { Toast.makeText(context, msg, Toast.LENGTH_SHORT).show(); if (screen == Screen.SHOP) goto(Screen.SHOP) } }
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
        val c = page("Locker")
        val st = host.locker()
        val head = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        head.addView(weighted(statChip(context, "Star Shards", Ui.grouped(st.shards.toInt()), Ui.CYAN)))
        c.addView(full(head))
        c.addView(Ui.gap(context, 4f))
        c.addView(full(Ui.text(context, "Skins change how the game looks, never how it plays. Earn shards from runs and missions.", 12f, Ui.DIM).also { it.setLineSpacing(0f, 1.2f) }, 4f))
        for ((kind, title) in listOf("ORB" to "Orbs", "TRAIL" to "Trails", "PALETTE" to "Space palettes")) {
            c.addView(Ui.gap(context, 16f))
            c.addView(full(Ui.label(context, title, Ui.DIM, Ui.LABEL).also { it.gravity = Gravity.START }))
            for (item in st.items.filter { i -> i.kind == kind }) c.addView(full(lockerRow(item, st.trialAdReady), 8f))
        }
        bannerPad(c)
        return c
    }

    private fun lockerRow(item: LockerItem, trialAdReady: Boolean): LinearLayout {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val p = Ui.dp(context, 12f)
            setPadding(p, p, p, p)
            background = Ui.glass(context, 18f, accent = if (item.equipped) Color.argb(160, 110, 240, 170) else Color.argb(70, 150, 175, 255))
        }
        val sw = View(context).apply { background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(item.argb) } }
        row.addView(sw, LinearLayout.LayoutParams(Ui.dp(context, 28f), Ui.dp(context, 28f)))
        val col = column().apply { gravity = Gravity.START }
        col.addView(Ui.text(context, item.name, 15f, Ui.TEXT, bold = true, gravity = Gravity.START))
        val sub = when {
            item.trialRunsLeft > 0 -> "Trial: " + item.trialRunsLeft + (if (item.trialRunsLeft == 1) " run left" else " runs left")
            item.owned && item.price == 0 && !item.founder -> "Included"
            item.owned && item.founder -> "Founder's Pack"
            item.owned -> "Unlocked"
            item.founder -> "Comes with the Founder's Pack"
            else -> item.price.toString() + " Star Shards"
        }
        col.addView(Ui.text(context, sub, 11.5f, if (item.trialRunsLeft > 0) Ui.GOLD else Ui.DIM, gravity = Gravity.START))
        val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).also { l -> l.leftMargin = Ui.dp(context, 12f) }
        row.addView(col, lp)
        val usable = item.owned || item.trialRunsLeft > 0
        when {
            item.equipped -> row.addView(Ui.text(context, "EQUIPPED", Ui.MICRO, Ui.GREEN, bold = true, spacing = 0.16f))
            usable -> row.addView(pill("EQUIP", Ui.CYAN) { host.lockerEquip(item.id); goto(Screen.LOCKER) })
            item.founder -> row.addView(pill("SHOP", Ui.PINK) { goto(Screen.SHOP) })
            item.canBuy -> row.addView(pill("UNLOCK", Ui.GOLD) { Toast.makeText(context, host.lockerBuy(item.id), Toast.LENGTH_SHORT).show(); goto(Screen.LOCKER) })
            item.canTrial && trialAdReady -> row.addView(pill("TRY 3 RUNS", Ui.VIOLET) {
                host.lockerTrial(item.id) { msg -> post { Toast.makeText(context, msg, Toast.LENGTH_SHORT).show(); if (screen == Screen.LOCKER) goto(Screen.LOCKER) } }
            })
            else -> row.addView(Ui.text(context, "LOCKED", Ui.MICRO, Ui.FAINT, bold = true, spacing = 0.16f))
        }
        return row
    }

    /** A small tappable label for row actions. */
    private fun pill(label: String, color: Int, onClick: () -> Unit): TextView {
        val t = Ui.text(context, label, Ui.LABEL, Ui.NAVY, bold = true, spacing = 0.14f)
        t.setPadding(Ui.dp(context, 12f), Ui.dp(context, 8f), Ui.dp(context, 12f), Ui.dp(context, 8f))
        t.background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = Ui.dp(context, 16f).toFloat(); setColor(color) }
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
        card.addView(Ui.text(context, Ui.grouped(score), 48f, Ui.TEXT, bold = true))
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

    private fun buildOver(score: Int, streak: Int, outcome: Int, score2: Int, duel: Boolean): LinearLayout {
        val c = column()
        val prevBest = store.best
        val offered = !duel && host.reviveAvailable(score, prevBest)
        val card = card(20f)
        if (duel) {
            val (title, color) = when (outcome) {
                1 -> "P1 WINS" to Ui.CYAN
                2 -> "P2 WINS" to Ui.PINK
                else -> "DRAW" to Ui.TEXT
            }
            card.addView(Ui.text(context, title, 32f, color, bold = true, spacing = 0.14f))
            card.addView(Ui.gap(context, 18f))
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(weighted(scoreBlock("P1", score, Ui.CYAN)))
            row.addView(weighted(scoreBlock("P2", score2, Ui.PINK)))
            card.addView(full(row))
        } else {
            val daily = host.runIsDaily
            val newBest = !daily && score > prevBest
            if (newBest) store.best = score
            if (streak > store.bestStreak) store.bestStreak = streak
            store.runs = store.runs + 1
            if (newBest && score > 0) {
                val pill = Ui.text(context, "NEW BEST", Ui.LABEL, Ui.NAVY, bold = true, spacing = 0.24f)
                pill.setPadding(Ui.dp(context, 14f), Ui.dp(context, 6f), Ui.dp(context, 14f), Ui.dp(context, 6f))
                pill.background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = Ui.dp(context, 20f).toFloat(); setColor(Ui.GOLD) }
                card.addView(pill, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            } else {
                card.addView(Ui.label(context, if (daily) "Daily Seed" else "Game over", if (daily) Ui.GREEN else Ui.DIM, Ui.LABEL))
            }
            card.addView(Ui.gap(context, 10f))
            val big = Ui.text(context, "0", 68f, if (newBest && score > 0) Ui.GOLD else Ui.TEXT, bold = true)
            card.addView(big)
            animateCount(big, score)
            card.addView(Ui.label(context, "Score", Ui.FAINT, Ui.MICRO))
            card.addView(Ui.gap(context, 16f))
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(weighted(statChip(context, "Best", Ui.grouped(maxOf(prevBest, score)), Ui.GOLD), 0f, 4f))
            row.addView(weighted(statChip(context, "Streak", "x" + maxOf(streak, 0), Ui.CYAN), 4f, 4f))
            row.addView(weighted(statChip(context, "Runs", Ui.grouped(store.runs), Ui.VIOLET), 4f, 0f))
            card.addView(full(row))
            val shards = host.runShards(score)
            val ready = host.missions().count { it.done && !it.claimed }
            if (shards > 0 || ready > 0) {
                card.addView(Ui.gap(context, 12f))
                if (shards > 0) card.addView(Ui.text(context, "+" + shards + " Star Shards", 14f, Ui.CYAN, bold = true))
                if (ready > 0) card.addView(Ui.text(context, if (ready == 1) "A mission reward is ready" else "$ready mission rewards are ready", 13f, Ui.GOLD, bold = true))
            }
        }
        c.addView(full(card))
        c.addView(Ui.gap(context, 16f))
        if (offered) {
            lateinit var cont: GlowButton
            cont = GlowButton(context, "CONTINUE", GlowButton.Kind.GOLD, Icon.AD, "Watch a short video and keep your run")
            cont.setOnClickListener {
                cont.isEnabled = false
                host.watchAdToContinue { ok ->
                    post {
                        if (!ok) {
                            // the one offer is used up: the run ends as it was, so the button goes away
                            cont.visibility = View.GONE
                            Toast.makeText(context, "The video was not finished, so the run ends here.", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
            c.addView(full(cont))
            c.addView(Ui.gap(context, 6f))
        }
        c.addView(full(GlowButton(context, if (duel) "REMATCH" else if (host.runIsDaily) "BACK TO DAILY" else "PLAY AGAIN", GlowButton.Kind.PRIMARY, if (host.runIsDaily) Icon.CALENDAR else Icon.RESTART).also { it.setOnClickListener { host.leaveGameOver(true); host.restart() } }))
        c.addView(Ui.gap(context, 14f))
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        row.addView(RoundButton(context, Icon.HOME, 52f).also { it.setOnClickListener { host.leaveGameOver(false); host.toMenu() } })
        if (!duel) {
            row.addView(RoundButton(context, Icon.TROPHY, 52f).also { it.setOnClickListener { host.leaveGameOver(false); boardScope = BoardScope.ALL; openAfterMenu = Screen.RANKS; host.toMenu() } })
            row.addView(RoundButton(context, Icon.SHARE, 52f).also { it.setOnClickListener { host.share(score) } })
        }
        c.addView(full(row))
        return c
    }

    private fun scoreBlock(label: String, score: Int, color: Int): LinearLayout = column().also {
        it.addView(Ui.text(context, label, Ui.LABEL, color, bold = true, spacing = 0.3f))
        it.addView(Ui.text(context, Ui.grouped(score), 38f, Ui.TEXT, bold = true))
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
