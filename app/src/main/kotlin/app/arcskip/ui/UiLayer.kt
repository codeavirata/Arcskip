package app.arcskip.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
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
 * Every screen that is not the game itself: the main menu (with How to play and Settings), the pause card and the game-over card.
 * Plain Android views over the game surface, so text, buttons and scrolling behave like the rest of the phone. It never touches the
 * sim: it is told what state the game is in ([onGameState], on the UI thread) and calls back through [Host].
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
        fun leaderboard()
        fun setHand(left: Boolean)
        val duelAvailable: Boolean
        val leaderboardAvailable: Boolean
    }

    private enum class Menu { MAIN, HOWTO, SETTINGS }

    private val scroll = ScrollView(ctx)
    private val holder = FrameLayout(ctx)
    private val scrim = View(ctx)
    private var kind = PLAYING
    private var menu = Menu.MAIN
    private var panelWidth = 0
    private var logoMaxH = 0
    private var logo: ImageView? = null
    private var counter: ValueAnimator? = null

    init {
        addView(scrim, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        scroll.isFillViewport = true
        scroll.isVerticalScrollBarEnabled = false
        scroll.overScrollMode = OVER_SCROLL_NEVER
        scroll.addView(holder, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        visibility = GONE
        isClickable = true // while a card is up, touches must not reach the game underneath
        scrim.isClickable = true
        setOnApplyWindowInsetsListener { _, insets -> applyInsets(insets); insets }
    }

    @Suppress("DEPRECATION")
    private fun applyInsets(i: WindowInsets) {
        val l = maxOf(i.systemWindowInsetLeft, Ui.dp(context, 16f))
        val t = maxOf(i.systemWindowInsetTop, Ui.dp(context, 24f))
        val r = maxOf(i.systemWindowInsetRight, Ui.dp(context, 16f))
        val b = maxOf(i.systemWindowInsetBottom, Ui.dp(context, 20f))
        scroll.setPadding(l, t, r, b)
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        panelWidth = minOf(w - Ui.dp(context, 40f), Ui.dp(context, 380f))
        logoMaxH = (h * 0.24f).toInt()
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
        when (state) {
            PLAYING -> visibility = GONE
            MENU -> {
                menu = Menu.MAIN
                dimBackground(false)
                show(buildMain())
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
        scrim.setBackgroundColor(if (on) Color.argb(185, 4, 6, 20) else Color.TRANSPARENT)
    }

    /** Back gesture. True when the layer used it. */
    fun handleBack(): Boolean {
        if (visibility != VISIBLE) return false
        return when (kind) {
            MENU -> if (menu != Menu.MAIN) { menu = Menu.MAIN; show(buildMain()); true } else false
            PAUSED -> { host.resume(); true }
            OVER -> { host.toMenu(); true }
            else -> false
        }
    }

    private fun show(panel: LinearLayout) {
        holder.removeAllViews()
        panel.alpha = 0f
        panel.translationY = Ui.dp(context, 14f).toFloat()
        holder.addView(panel, LayoutParams(if (panelWidth > 0) panelWidth else Ui.dp(context, 340f), LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        visibility = VISIBLE
        panel.animate().alpha(1f).translationY(0f).setDuration(220).start()
    }

    // ---- panels ----------------------------------------------------------------------------------------------------------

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

    private fun buildMain(): LinearLayout {
        if (menu == Menu.HOWTO) return buildHowTo()
        if (menu == Menu.SETTINGS) return buildSettings()
        val c = column()
        val img = ImageView(context).apply {
            setImageResource(R.drawable.logo)
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            maxHeight = if (logoMaxH > 0) logoMaxH else Ui.dp(context, 170f)
            contentDescription = "ArcSkip"
        }
        logo = img
        c.addView(img, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        c.addView(Ui.text(context, "LEAP  ·  ORBIT  ·  SURVIVE", 12f, Ui.DIM, spacing = 0.28f))
        c.addView(Ui.gap(context, 22f))

        val best = store.best
        if (best > 0) {
            c.addView(Ui.text(context, "BEST", 11f, Ui.DIM, spacing = 0.3f))
            c.addView(Ui.text(context, Ui.grouped(best), 30f, Ui.GOLD, bold = true))
            c.addView(Ui.gap(context, 14f))
        }

        c.addView(full(GlowButton(context, "PLAY", GlowButton.Kind.PRIMARY).also { it.setOnClickListener { host.play() } }))
        c.addView(full(GlowButton(context, "2-PLAYER DUEL").also { b ->
            b.dimmed = !host.duelAvailable
            b.setOnClickListener {
                if (host.duelAvailable) host.duel()
                else Toast.makeText(context, "Duels need a wide screen: unfold your phone or use a tablet.", Toast.LENGTH_LONG).show()
            }
        }, 10f))
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        if (host.leaderboardAvailable) {
            row.addView(GlowButton(context, "RANKS").also { it.setOnClickListener { host.leaderboard() } }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).also { it.rightMargin = Ui.dp(context, 5f) })
        }
        row.addView(GlowButton(context, "SETTINGS").also { it.setOnClickListener { menu = Menu.SETTINGS; show(buildSettings()) } }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        c.addView(full(row, 10f))
        c.addView(full(GlowButton(context, "HOW TO PLAY", GlowButton.Kind.GHOST).also { it.setOnClickListener { menu = Menu.HOWTO; show(buildHowTo()) } }, 4f))
        c.addView(Ui.gap(context, 6f))
        c.addView(Ui.text(context, "v" + BuildConfig.VERSION_NAME, 10f, Color.argb(110, 200, 208, 240)))
        return c
    }

    private fun buildHowTo(): LinearLayout {
        val c = column()
        c.addView(Ui.text(context, "HOW TO PLAY", 22f, Ui.TEXT, bold = true, spacing = 0.12f))
        c.addView(Ui.gap(context, 18f))
        val steps = arrayOf(
            "You circle a planet. Its ring keeps shrinking, and if it reaches the core you are out.",
            "TAP to launch in a straight line, off the ring. Time your tap to aim at the next planet.",
            "Reach a planet's ring to lock on and score. Skip a planet to score +3 and build a streak.",
            "Release inside the gold arc (the Sweet Spot) for a speed boost and a shield.",
            "A streak of 5 starts FEVER: every point counts double. Red asteroids kill, wells bend your path, comets give you a ride.",
        )
        val colors = intArrayOf(Ui.CYAN, Ui.VIOLET, Ui.PINK, Ui.GOLD, Ui.CYAN)
        for (i in steps.indices) {
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.TOP }
            val n = Ui.text(context, (i + 1).toString(), 15f, colors[i], bold = true)
            row.addView(n, LinearLayout.LayoutParams(Ui.dp(context, 28f), ViewGroup.LayoutParams.WRAP_CONTENT))
            val t = Ui.text(context, steps[i], 14f, Ui.TEXT, gravity = Gravity.START)
            t.setLineSpacing(0f, 1.15f)
            row.addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            c.addView(full(row, if (i == 0) 0f else 14f))
        }
        c.addView(Ui.gap(context, 24f))
        c.addView(full(GlowButton(context, "GOT IT", GlowButton.Kind.PRIMARY).also { it.setOnClickListener { store.seenHowTo = true; menu = Menu.MAIN; show(buildMain()) } }))
        return c
    }

    private fun buildSettings(): LinearLayout {
        val c = column()
        c.addView(Ui.text(context, "SETTINGS", 22f, Ui.TEXT, bold = true, spacing = 0.12f))
        c.addView(Ui.gap(context, 18f))
        c.addView(full(ToggleRow(context, "Haptics", "Vibrate on taps and buttons", store.haptics) { on ->
            store.haptics = on
            Ui.haptics = on
        }))
        c.addView(full(ToggleRow(context, "Left-handed", "Places the buttons and play area for your hand", store.leftHand) { on ->
            store.leftHand = on
            host.setHand(on)
        }, 10f))
        c.addView(Ui.gap(context, 24f))
        c.addView(full(GlowButton(context, "BACK", GlowButton.Kind.PRIMARY).also { it.setOnClickListener { menu = Menu.MAIN; show(buildMain()) } }))
        return c
    }

    private fun buildPause(score: Int): LinearLayout {
        val c = column()
        c.addView(Ui.text(context, "PAUSED", 30f, Ui.TEXT, bold = true, spacing = 0.18f))
        c.addView(Ui.gap(context, 6f))
        c.addView(Ui.text(context, "SCORE  " + Ui.grouped(score), 14f, Ui.CYAN, spacing = 0.12f))
        c.addView(Ui.gap(context, 26f))
        c.addView(full(GlowButton(context, "RESUME", GlowButton.Kind.PRIMARY).also { it.setOnClickListener { host.resume() } }))
        c.addView(full(GlowButton(context, "RESTART").also { it.setOnClickListener { host.restart() } }, 10f))
        c.addView(full(GlowButton(context, "MAIN MENU").also { it.setOnClickListener { host.toMenu() } }, 10f))
        return c
    }

    private fun buildOver(score: Int, streak: Int, outcome: Int, score2: Int, duel: Boolean): LinearLayout {
        val c = column()
        if (duel) {
            val (title, color) = when (outcome) {
                1 -> "P1 WINS" to Ui.CYAN
                2 -> "P2 WINS" to Ui.PINK
                else -> "DRAW" to Ui.TEXT
            }
            c.addView(Ui.text(context, title, 34f, color, bold = true, spacing = 0.14f))
            c.addView(Ui.gap(context, 20f))
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(scoreBlock("P1", score, Ui.CYAN), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(scoreBlock("P2", score2, Ui.PINK), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            c.addView(full(row))
        } else {
            val newBest = score > store.best
            val prevBest = store.best
            if (newBest) store.best = score
            if (streak > store.bestStreak) store.bestStreak = streak
            store.runs = store.runs + 1
            c.addView(Ui.text(context, "GAME OVER", 26f, Ui.TEXT, bold = true, spacing = 0.18f))
            c.addView(Ui.gap(context, 18f))
            c.addView(Ui.text(context, "SCORE", 11f, Ui.DIM, spacing = 0.3f))
            val big = Ui.text(context, "0", 64f, Ui.TEXT, bold = true)
            c.addView(big)
            animateCount(big, score)
            c.addView(Ui.gap(context, 8f))
            if (newBest && score > 0) {
                c.addView(Ui.text(context, "NEW BEST", 14f, Ui.GOLD, bold = true, spacing = 0.3f))
            } else {
                c.addView(Ui.text(context, "BEST  " + Ui.grouped(prevBest), 13f, Ui.DIM, spacing = 0.15f))
            }
            if (streak > 1) {
                c.addView(Ui.gap(context, 6f))
                c.addView(Ui.text(context, "BEST STREAK  x$streak", 13f, Ui.CYAN, spacing = 0.15f))
            }
        }
        c.addView(Ui.gap(context, 28f))
        c.addView(full(GlowButton(context, if (duel) "REMATCH" else "PLAY AGAIN", GlowButton.Kind.PRIMARY).also { it.setOnClickListener { host.restart() } }))
        c.addView(full(GlowButton(context, "MAIN MENU").also { it.setOnClickListener { host.toMenu() } }, 10f))
        return c
    }

    private fun scoreBlock(label: String, score: Int, color: Int): LinearLayout = column().also {
        it.addView(Ui.text(context, label, 12f, color, bold = true, spacing = 0.3f))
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

/** A settings line: a title, a one-line explanation and a pill switch. */
private class ToggleRow(ctx: Context, title: String, hint: String, initial: Boolean, private val onChange: (Boolean) -> Unit) : LinearLayout(ctx) {
    private val pill = Pill(ctx, initial)

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val d = ctx.resources.displayMetrics.density
        setPadding((16 * d).toInt(), (12 * d).toInt(), (16 * d).toInt(), (12 * d).toInt())
        background = android.graphics.drawable.GradientDrawable().apply {
            setColor(Color.argb(36, 160, 180, 255))
            cornerRadius = 16 * d
            setStroke((1.2f * d).toInt(), Color.argb(90, 140, 170, 255))
        }
        val col = LinearLayout(ctx).apply { orientation = VERTICAL }
        col.addView(Ui.text(ctx, title, 16f, Ui.TEXT, bold = true, gravity = Gravity.START))
        col.addView(Ui.text(ctx, hint, 12f, Ui.DIM, gravity = Gravity.START).also { it.setPadding(0, (3 * d).toInt(), 0, 0) })
        addView(col, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(pill, LayoutParams((52 * d).toInt(), (30 * d).toInt()))
        isClickable = true
        setOnClickListener {
            pill.on = !pill.on
            onChange(pill.on)
            if (Ui.haptics || pill.on) performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
        }
    }

    private class Pill(ctx: Context, initial: Boolean) : View(ctx) {
        var on = initial
            set(v) { field = v; invalidate() }
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val r = RectF()

        override fun onDraw(c: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            r.set(0f, 0f, w, h)
            p.style = Paint.Style.FILL
            p.color = if (on) Ui.CYAN else Color.argb(90, 150, 160, 200)
            c.drawRoundRect(r, h / 2, h / 2, p)
            p.color = if (on) Ui.NAVY else Color.WHITE
            val rad = h / 2 - 4f * resources.displayMetrics.density
            val cx = if (on) w - h / 2 else h / 2
            c.drawCircle(cx, h / 2, rad, p)
        }
    }
}
