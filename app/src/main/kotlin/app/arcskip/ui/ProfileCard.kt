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

/** The small pill on Home that says who is playing: picture and name, or the way to sign in. */
fun profilePill(ctx: Context, p: GoogleProfile?, busy: Boolean): LinearLayout = LinearLayout(ctx).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
    minimumHeight = Ui.dp(ctx, 48f)
    setPadding(Ui.dp(ctx, 6f), 0, Ui.dp(ctx, 18f), 0)
    background = Ui.swatch(ctx, Theme.SLATE, 24f)
    addView(AvatarView(ctx, p, 36f))
    val words = p?.name?.let { if (it.length > 18) it.take(17).trim() + "…" else it } ?: if (busy) "Opening Google…" else "Sign in with Google"
    addView(Ui.text(ctx, words, 15f, Ui.TEXT, bold = true, gravity = Gravity.START).also {
        it.maxLines = 1
        it.ellipsize = android.text.TextUtils.TruncateAt.END
        it.setPadding(Ui.dp(ctx, 10f), 0, 0, 0)
    })
    contentDescription = if (p != null) "Signed in as ${p.name}. Open the Pilot card" else words
    isClickable = true
    isFocusable = true
    Ui.pressable(this)
}

/** The Google Play Games card of Ranks, Settings and the Pilot card: who is signed in, or what signing in gives and the button for it. */
class ProfileCard(
    ctx: Context,
    p: GoogleProfile?,
    busy: Boolean,
    failed: Boolean,
    /** Opens Google's own board; null when this build has none. */
    openBoard: (() -> Unit)?,
    /** Takes the Google name as the pilot name; null when it already is. */
    useName: (() -> Unit)?,
    signIn: () -> Unit,
) : LinearLayout(ctx) {
    init {
        orientation = VERTICAL
        background = Ui.glass(ctx)
        val pad = Ui.dp(ctx, 16f)
        setPadding(pad, pad, pad, pad)
        val row = LinearLayout(ctx).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(AvatarView(ctx, p, 56f))
        val words = LinearLayout(ctx).apply { orientation = VERTICAL }
        fun line(v: View, top: Float) = words.addView(v, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = Ui.dp(ctx, top) })
        line(Ui.text(ctx, "Google Play Games", 13f, Ui.DIM, gravity = Gravity.START), 0f)
        line(Ui.text(ctx, p?.name ?: "Fly under your own name", 17f, bold = true, gravity = Gravity.START).also { it.maxLines = 1; it.ellipsize = android.text.TextUtils.TruncateAt.END }, 3f)
        if (p == null) line(Ui.text(ctx, "Sign in to show your Google name and picture.", 13f, Ui.DIM, gravity = Gravity.START).also { it.setLineSpacing(0f, 1.15f) }, 4f)
        else line(Ui.text(ctx, "Signed in", 13f, Ui.ACCENT, bold = true, gravity = Gravity.START), 4f)
        row.addView(words, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).also { it.leftMargin = Ui.dp(ctx, 14f) })
        if (p != null) row.addView(IconView(ctx, Icon.CHECK, Ui.ACCENT), LayoutParams(Ui.dp(ctx, 24f), Ui.dp(ctx, 24f)).also { it.leftMargin = Ui.dp(ctx, 8f) })
        addView(row)
        fun below(v: View, top: Float) = addView(v, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = Ui.dp(ctx, top) })
        if (p == null) {
            if (failed && !busy) below(Ui.text(ctx, "Google did not finish the sign-in. Check your connection, then try again.", 13f, Ui.AMBER, gravity = Gravity.START).also { it.setLineSpacing(0f, 1.2f) }, 14f)
            val label = if (busy) "Opening Google…" else if (failed) "Try again" else "Sign in with Google"
            below(GlowButton(ctx, label, GlowButton.Kind.PRIMARY).also { it.dimmed = busy; it.setOnClickListener { if (!busy) signIn() } }, 14f)
        } else {
            if (openBoard != null) below(GlowButton(ctx, "Google leaderboard", GlowButton.Kind.SECONDARY, Icon.TROPHY).also { it.setOnClickListener { openBoard() } }, 14f)
            if (useName != null) below(GlowButton(ctx, "Use as my pilot name", GlowButton.Kind.SECONDARY).also { it.setOnClickListener { useName() } }, if (openBoard != null) 10f else 14f)
        }
    }
}
