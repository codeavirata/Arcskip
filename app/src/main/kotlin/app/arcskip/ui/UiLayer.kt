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
    }

    private enum class Screen { HOME, HOWTO, SETTINGS, RANKS, SHOP }

    private val scroll = ScrollView(ctx)
    private val holder = FrameLayout(ctx)
    private val scrim = View(ctx)
    private var kind = PLAYING
    private var screen = Screen.HOME
    private var boardScope = BoardScope.ALL
    private var panelWidth = 0
    private var logoMaxH = 0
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
        logoMaxH = (h * 0.22f).toInt()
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
        c.addView(Ui.label(context, "Leap  ·  Orbit  ·  Survive", Ui.DIM, Ui.LABEL))
        c.addView(Ui.gap(context, 28f))

        c.addView(full(GlowButton(context, "PLAY", GlowButton.Kind.PRIMARY, Icon.PLAY).also { it.setOnClickListener { host.play() } }))
        c.addView(Ui.gap(context, 6f))
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(weighted(Tile(context, Icon.TROPHY, "RANKS", Ui.GOLD).also { it.setOnClickListener { goto(Screen.RANKS) } }, 0f, 4f))
        row.addView(weighted(Tile(context, Icon.DUEL, "DUEL", Ui.PINK).also { t ->
            t.dimmed = !host.duelAvailable
            t.setOnClickListener {
                if (host.duelAvailable) host.duel()
                else Toast.makeText(context, "Duels need a wide screen: unfold your phone or use a tablet.", Toast.LENGTH_LONG).show()
            }
        }, 4f, 4f))
        row.addView(weighted(Tile(context, Icon.BAG, "SHOP", Ui.CYAN).also { it.setOnClickListener { goto(Screen.SHOP) } }, 4f, 0f))
        c.addView(full(row))
        c.addView(Ui.gap(context, 14f))
        c.addView(Ui.text(context, "v" + BuildConfig.VERSION_NAME, Ui.MICRO, Ui.FAINT))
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
            val newBest = score > prevBest
            if (newBest) store.best = score
            if (streak > store.bestStreak) store.bestStreak = streak
            store.runs = store.runs + 1
            if (newBest && score > 0) {
                val pill = Ui.text(context, "NEW BEST", Ui.LABEL, Ui.NAVY, bold = true, spacing = 0.24f)
                pill.setPadding(Ui.dp(context, 14f), Ui.dp(context, 6f), Ui.dp(context, 14f), Ui.dp(context, 6f))
                pill.background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = Ui.dp(context, 20f).toFloat(); setColor(Ui.GOLD) }
                card.addView(pill, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            } else {
                card.addView(Ui.label(context, "Game over", Ui.DIM, Ui.LABEL))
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
        c.addView(full(GlowButton(context, if (duel) "REMATCH" else "PLAY AGAIN", GlowButton.Kind.PRIMARY, Icon.RESTART).also { it.setOnClickListener { host.leaveGameOver(true); host.restart() } }))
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
