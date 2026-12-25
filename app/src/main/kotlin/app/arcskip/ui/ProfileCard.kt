package app.arcskip.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import app.arcskip.design.Theme

/** The signed-in Google Play Games player. [avatar] is null while the picture loads, or when the player has none. */
class GoogleProfile(val name: String, val avatar: Drawable?)

/** The player's round picture in a blue orbit ring: the Google picture, else the first letter of the name, else a pilot outline when nobody is signed in. */
class AvatarView(ctx: Context, private val profile: GoogleProfile?, private val sizeDp: Float) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Ui.SEMI }
    private val clip = Path()

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val s = (sizeDp * d).toInt()
        setMeasuredDimension(s, s)
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val ring = maxOf(1.5f, sizeDp / 24f) * d
        val r = minOf(width, height) / 2f - ring
        fill.color = Theme.SLATE_LIFT
        c.drawCircle(cx, cy, r, fill)
        val pic = profile?.avatar
        when {
            pic != null -> {
                clip.reset()
                clip.addCircle(cx, cy, r, Path.Direction.CW)
                c.save()
                c.clipPath(clip)
                pic.setBounds((cx - r).toInt(), (cy - r).toInt(), (cx + r + 0.5f).toInt(), (cy + r + 0.5f).toInt())
                pic.draw(c)
                c.restore()
            }
            profile != null -> {
                txt.color = Ui.TEXT
                txt.textSize = r * 0.95f
                c.drawText(profile.name.trim().take(1).uppercase(), cx, cy + r * 0.34f, txt)
            }
            else -> IconView.drawAt(c, Icon.PILOT, cx, cy, r * 1.15f, d, Ui.DIM, line)
        }
        line.style = Paint.Style.STROKE
        line.strokeWidth = ring
        line.color = if (profile != null) Ui.ACCENT else Theme.mix(Theme.SLATE_LIFT, Ui.DIM, 0.4f)
        c.drawCircle(cx, cy, r, line)
    }
}

/** The player plate at the top of Home: picture, pilot name and what they can spend. The whole plate opens the Pilot card, where signing in is. */
fun pilotPlate(ctx: Context, name: String, p: GoogleProfile?, shards: Long, rubies: Long): LinearLayout = LinearLayout(ctx).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
    minimumHeight = Ui.dp(ctx, 56f)
    setPadding(Ui.dp(ctx, 6f), Ui.dp(ctx, 6f), Ui.dp(ctx, 18f), Ui.dp(ctx, 6f))
    background = Ui.swatch(ctx, Theme.SLATE, 28f)
    addView(AvatarView(ctx, p, 44f))
    val words = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    words.addView(Ui.text(ctx, name, 15f, Ui.TEXT, bold = true, gravity = Gravity.START).also { it.maxLines = 1; it.ellipsize = android.text.TextUtils.TruncateAt.END })
    val purse = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, Ui.dp(ctx, 4f), 0, 0) }
    fun count(icon: Icon, tint: Int, n: Long, left: Float) {
        purse.addView(IconView(ctx, icon, tint), LinearLayout.LayoutParams(Ui.dp(ctx, 15f), Ui.dp(ctx, 15f)).also { it.leftMargin = Ui.dp(ctx, left) })
        purse.addView(Ui.num(ctx, Ui.grouped(n.toInt()), 13f, Ui.TEXT).also { it.maxLines = 1; it.setPadding(Ui.dp(ctx, 4f), 0, 0, 0) })
    }
    count(Icon.GEM, Ui.ACCENT, shards, 0f)
    count(Icon.RUBY, RUBY_RED, rubies, 10f)
    words.addView(purse)
    addView(words, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.leftMargin = Ui.dp(ctx, 10f) })
    contentDescription = "Pilot card, $name, $shards Star Shards, $rubies Rubies"
    isClickable = true
    isFocusable = true
    Ui.pressable(this)
}

/** The white key that signs in to Play Games, with Google's game controller on it. White, so it never competes with the orange action of a page. */
fun playGamesButton(ctx: Context, label: String, busy: Boolean, onTap: () -> Unit): GlowButton = GlowButton(ctx, if (busy) "Opening…" else label, GlowButton.Kind.PLATFORM).also {
    it.badge = try { ctx.getDrawable(app.arcskip.R.drawable.play_games_controller) } catch (t: Throwable) { null }
    it.dimmed = busy
    it.setOnClickListener { if (!busy) onTap() }
}

/** One line about the Play Games account: signed out, what that means and a small key to change it (Ranks, Settings); signed in, who it is (Settings). */
class AccountRow(ctx: Context, p: GoogleProfile?, pilotName: String, busy: Boolean, failed: Boolean, signIn: () -> Unit, open: () -> Unit) : LinearLayout(ctx) {
    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = Ui.glass(ctx)
        minimumHeight = Ui.dp(ctx, 72f)
        setPadding(Ui.dp(ctx, 14f), Ui.dp(ctx, 12f), Ui.dp(ctx, 14f), Ui.dp(ctx, 12f))
        addView(AvatarView(ctx, p, 44f))
        val words = LinearLayout(ctx).apply { orientation = VERTICAL }
        words.addView(Ui.text(ctx, p?.name ?: "Not signed in", 16f, bold = true, gravity = Gravity.START).also { it.maxLines = 1; it.ellipsize = android.text.TextUtils.TruncateAt.END })
        val wrong = p == null && failed && !busy
        val hint = if (p != null) "Signed in with Play Games" else if (wrong) "That did not finish. Try again." else "You fly as $pilotName"
        words.addView(Ui.text(ctx, hint, 13f, if (wrong) Ui.AMBER else Ui.DIM, gravity = Gravity.START).also { it.setLineSpacing(0f, 1.15f); it.setPadding(0, Ui.dp(ctx, 4f), 0, 0) })
        addView(words, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).also { it.leftMargin = Ui.dp(ctx, 12f); it.rightMargin = Ui.dp(ctx, 10f) })
        if (p == null) addView(playGamesButton(ctx, "Sign in", busy, signIn).also { it.heightDp = 48f }, LayoutParams(Ui.dp(ctx, 116f), ViewGroup.LayoutParams.WRAP_CONTENT))
        else {
            addView(IconView(ctx, Icon.BACK, Ui.FAINT).also { it.rotation = 180f }, LayoutParams(Ui.dp(ctx, 20f), Ui.dp(ctx, 20f)))
            contentDescription = "Signed in with Play Games as ${p.name}. Open the Pilot card"
            isClickable = true
            isFocusable = true
            Ui.pressable(this)
            setOnClickListener { open() }
        }
    }
}
