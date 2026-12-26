package app.arcskip

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import app.arcskip.monetization.AdProvider
import app.arcskip.monetization.BannerSlot
import app.arcskip.monetization.InterstitialEvents
import app.arcskip.monetization.RewardedEvents
import app.arcskip.monetization.RewardedPlacement
import app.arcskip.ui.GlowButton
import app.arcskip.ui.Ui

/**
 * Stand-in ads for debug builds. They run through exactly the same coordinator, policies and events as the
 * real AdMob ads, so the whole flow can be seen and tested: a banner on the menu screens, a full-screen ad when you leave Game Over
 * (after a few runs), and a rewarded video that brings the orb back. Every one is labelled TEST AD. Release builds never use this.
 */
class PreviewAdProvider(private val rootView: () -> FrameLayout?) : AdProvider {
    private val main = Handler(Looper.getMainLooper())
    private var overlay: View? = null
    private var banner: View? = null
    private var bannerWanted = false

    override fun isRewardedReady(p: RewardedPlacement): Boolean = rootView() != null && overlay == null
    override fun isInterstitialReady(): Boolean = rootView() != null && overlay == null

    override fun showRewarded(p: RewardedPlacement, customData: String, events: RewardedEvents): Boolean {
        val root = rootView() ?: return false
        if (overlay != null) return false
        val v = AdOverlay(root, rewarded = true, seconds = 5, onEarned = { events.onEarned() }, onClosed = { overlay = null; events.onClosed() })
        overlay = v.view
        v.start()
        return true
    }

    override fun showInterstitial(events: InterstitialEvents): Boolean {
        val root = rootView() ?: return false
        if (overlay != null) return false
        val v = AdOverlay(root, rewarded = false, seconds = 3, onEarned = {}, onClosed = { overlay = null; events.onClosed() })
        overlay = v.view
        v.start()
        events.onDisplayed()
        return true
    }

    override fun setBannerVisible(visible: Boolean) {
        bannerWanted = visible
        main.post { applyBanner() }
    }

    /** Re-attach the banner after the Activity's view tree was rebuilt, or take it away. */
    fun refresh() = main.post { applyBanner() }

    private fun applyBanner() {
        val root = rootView()
        if (root == null || !bannerWanted) {
            banner?.let { (it.parent as? ViewGroup)?.removeView(it) }
            banner = null
            return
        }
        if (banner?.parent === root) return
        val ctx = root.context
        val bar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(Color.rgb(30, 36, 80), Color.rgb(46, 30, 90))).apply {
                setStroke(Ui.dp(ctx, 1f), Color.argb(90, 160, 170, 255))
            }
            isClickable = true
        }
        bar.addView(Ui.text(ctx, "AD", 10f, Ui.NAVY, bold = true, spacing = 0.1f).also {
            it.setPadding(Ui.dp(ctx, 5f), Ui.dp(ctx, 2f), Ui.dp(ctx, 5f), Ui.dp(ctx, 2f))
            it.background = GradientDrawable().apply { cornerRadius = Ui.dp(ctx, 4f).toFloat(); setColor(Ui.GOLD) }
        })
        bar.addView(Ui.text(ctx, "TEST BANNER  ·  your ad would be here", 12f, Ui.TEXT, gravity = Gravity.CENTER).also { it.setPadding(Ui.dp(ctx, 10f), 0, 0, 0) })
        root.addView(bar, FrameLayout.LayoutParams(Ui.dp(ctx, BannerSlot.WIDTH_DP.toFloat()), Ui.dp(ctx, BannerSlot.HEIGHT_DP.toFloat()), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
            .also { it.bottomMargin = Ui.dp(ctx, BannerSlot.EDGE_DP.toFloat()) })
        banner = bar
    }

    /** A full-screen sample ad with a countdown. Rewarded: finishing it earns the reward; closing early does not. */
    private inner class AdOverlay(
        private val root: FrameLayout,
        private val rewarded: Boolean,
        private val seconds: Int,
        private val onEarned: () -> Unit,
        private val onClosed: () -> Unit,
    ) {
        val view: FrameLayout = FrameLayout(root.context)
        private val ctx = root.context
        private val status: TextView = Ui.text(ctx, "", 14f, Ui.TEXT, bold = true)
        private val bar = View(ctx)
        private val close: GlowButton = GlowButton(ctx, if (rewarded) "Close (no reward)" else "Close", GlowButton.Kind.SECONDARY)
        private var left = seconds * 10
        private var done = false

        init {
            view.isClickable = true
            view.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Color.rgb(16, 22, 60), Color.rgb(60, 26, 100)))
            val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
            fun LinearLayout.put(v: View) = addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.gravity = Gravity.CENTER_HORIZONTAL })
            col.put(Ui.text(ctx, "TEST AD", 12f, Ui.NAVY, bold = true, spacing = 0.2f).also {
                it.setPadding(Ui.dp(ctx, 12f), Ui.dp(ctx, 5f), Ui.dp(ctx, 12f), Ui.dp(ctx, 5f))
                it.background = GradientDrawable().apply { cornerRadius = Ui.dp(ctx, 12f).toFloat(); setColor(Ui.GOLD) }
            })
            col.addView(Ui.gap(ctx, 20f))
            col.put(Ui.text(ctx, if (rewarded) "A short video would play here" else "A full-screen ad would show here", 22f, Ui.TEXT, bold = true))
            col.addView(Ui.gap(ctx, 8f))
            col.put(Ui.text(ctx, if (rewarded) "Watch to the end to earn your reward." else "Real ads come from your ad network once its keys are added.", 13f, Ui.DIM).also { it.setPadding(Ui.dp(ctx, 32f), 0, Ui.dp(ctx, 32f), 0) })
            col.addView(Ui.gap(ctx, 28f))
            col.put(status)
            col.addView(Ui.gap(ctx, 12f))
            bar.background = GradientDrawable().apply { cornerRadius = Ui.dp(ctx, 3f).toFloat(); setColor(Ui.CYAN) }
            col.addView(bar, LinearLayout.LayoutParams(Ui.dp(ctx, 220f), Ui.dp(ctx, 6f)).also { it.gravity = Gravity.CENTER_HORIZONTAL })
            view.addView(col, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
            close.alpha = 0f
            close.visibility = View.INVISIBLE
            close.setOnClickListener { finish() }
            view.addView(close, FrameLayout.LayoutParams(Ui.dp(ctx, 220f), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).also { it.bottomMargin = Ui.dp(ctx, 48f) })
            root.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }

        private val tick = object : Runnable {
            override fun run() {
                if (done) return
                left--
                render()
                if (left <= 0) {
                    if (rewarded) onEarned()
                    close.label = "Continue"
                    status.text = if (rewarded) "Reward earned" else "Ad finished"
                    showClose()
                } else {
                    main.postDelayed(this, 100)
                }
            }
        }

        fun start() {
            render()
            main.postDelayed(tick, 100)
            // an interstitial can be skipped after a moment; a rewarded one can be abandoned, which forfeits the reward
            main.postDelayed({ if (!done) showClose() }, if (rewarded) 1500L else 1200L)
        }

        private fun showClose() {
            if (close.visibility == View.VISIBLE) return
            close.visibility = View.VISIBLE
            close.animate().alpha(1f).setDuration(200).start()
        }

        private fun render() {
            val total = seconds * 10f
            bar.pivotX = 0f
            bar.scaleX = ((total - left) / total).coerceIn(0.02f, 1f)
            if (left > 0) status.text = if (rewarded) "Reward in " + (left + 9) / 10 + "s" else "Ad ends in " + (left + 9) / 10 + "s"
        }

        private fun finish() {
            if (done) return
            done = true
            root.removeView(view)
            onClosed()
        }
    }
}
