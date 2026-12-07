package app.arcskip.monetization.android

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import app.arcskip.monetization.AdProvider
import app.arcskip.monetization.InterstitialEvents
import app.arcskip.monetization.RewardedEvents
import app.arcskip.monetization.RewardedPlacement
import com.applovin.mediation.MaxAd
import com.applovin.mediation.MaxAdFormat
import com.applovin.mediation.MaxAdListener
import com.applovin.mediation.MaxAdViewAdListener
import com.applovin.mediation.MaxError
import com.applovin.mediation.MaxReward
import com.applovin.mediation.MaxRewardedAdListener
import com.applovin.mediation.ads.MaxAdView
import com.applovin.mediation.ads.MaxInterstitialAd
import com.applovin.mediation.ads.MaxRewardedAd
import com.applovin.sdk.AppLovinMediationProvider
import com.applovin.sdk.AppLovinSdk
import com.applovin.sdk.AppLovinSdkInitializationConfiguration

/** The three MAX ad unit ids. Empty means "no such ad": that format simply never shows. */
class MaxAdUnits(val rewarded: String, val interstitial: String, val banner: String)

/**
 * [AdProvider] over AppLovin MAX. AdMob is one of MAX's networks and is switched on in the MAX dashboard, not here, so this
 * file has no AdMob code. Everything runs on the main thread (MAX delivers its callbacks there).
 *
 * Verified against the AppLovin documentation: the rewarded, interstitial and banner shapes, placement on showAd, the user id
 * setting, the adaptive-banner extra parameter. NOT documented for Android rewarded ads: custom data on showAd, so none is sent;
 * the server credits a callback without custom data to the day's Daily seed (RewardCallbacks). Not run against the real SDK.
 */
class MaxAdProvider(
    private val units: MaxAdUnits,
    /** Where a banner goes (the bottom of this layout), or null when no screen that allows one is up. */
    private val bannerHost: () -> FrameLayout?,
    private val handler: Handler = Handler(Looper.getMainLooper()),
) : AdProvider {
    private var activity: Activity? = null
    private var rewarded: MaxRewardedAd? = null
    private var interstitial: MaxInterstitialAd? = null
    private var banner: MaxAdView? = null
    private var rewardedEvents: RewardedEvents? = null
    private var interstitialEvents: InterstitialEvents? = null
    private var rewardedAttempt = 0
    private var interstitialAttempt = 0
    private var bannerWanted = false
    private val reloadRewarded = Runnable { rewarded?.loadAd() }
    private val reloadInterstitial = Runnable { interstitial?.loadAd() }

    /** True once the SDK finished initialising. Ads loaded earlier fail at once and only come back after the retry delay (up to a minute), so none are created before. */
    @Volatile private var sdkReady = false

    /** Call from Activity.onCreate (or onStart). Creates the ad objects for this Activity and starts loading, as soon as the SDK is ready. */
    fun attach(a: Activity) {
        detach()
        activity = a
        if (sdkReady) createAds(a)
    }

    /** The SDK's initialisation callback (main thread): the first ads load now, for the Activity that is already up. */
    fun onSdkReady() {
        sdkReady = true
        activity?.let { createAds(it) }
    }

    private fun createAds(a: Activity) {
        if (rewarded == null && units.rewarded.isNotEmpty()) rewarded = MaxRewardedAd.getInstance(units.rewarded, a).also { it.setListener(rewardedListener); it.loadAd() }
        if (interstitial == null && units.interstitial.isNotEmpty()) interstitial = MaxInterstitialAd(units.interstitial, a).also { it.setListener(interstitialListener); it.loadAd() }
        if (bannerWanted) setBannerVisible(true)
    }

    /** The height in dp that the banner takes at the bottom of the menu screens: the adaptive banner's own height, or a phone's 50 before it is known. */
    fun bannerHeightDp(): Int {
        val a = activity ?: return 50
        return try { MaxAdFormat.BANNER.getAdaptiveSize(a).height } catch (e: Exception) { 50 }
    }

    /** Call from Activity.onDestroy. */
    fun detach() {
        handler.removeCallbacks(reloadRewarded)
        handler.removeCallbacks(reloadInterstitial)
        setBannerVisibleInternal(false)
        banner?.destroy(); banner = null
        rewarded?.destroy(); rewarded = null
        interstitial?.destroy(); interstitial = null
        rewardedEvents = null; interstitialEvents = null
        activity = null
    }

    override fun isRewardedReady(p: RewardedPlacement): Boolean = rewarded?.isReady == true

    override fun showRewarded(p: RewardedPlacement, customData: String, events: RewardedEvents): Boolean {
        val ad = rewarded ?: return false
        if (!ad.isReady) return false
        rewardedEvents = events
        ad.showAd(p.wire) // the placement becomes {PLACEMENT} in the server callback
        return true
    }

    override fun isInterstitialReady(): Boolean = interstitial?.isReady == true

    override fun showInterstitial(events: InterstitialEvents): Boolean {
        val ad = interstitial ?: return false
        if (!ad.isReady) return false
        interstitialEvents = events
        ad.showAd("game_over")
        return true
    }

    override fun setBannerVisible(visible: Boolean) {
        bannerWanted = visible
        setBannerVisibleInternal(visible)
    }

    private fun setBannerVisibleInternal(visible: Boolean) {
        val b = banner
        if (!visible) {
            if (b != null) {
                b.stopAutoRefresh()
                (b.parent as? ViewGroup)?.removeView(b)
            }
            return
        }
        val a = activity ?: return
        if (units.banner.isEmpty() || !sdkReady) return // the banner is wanted already; createAds() puts it up once the SDK is ready
        val host = bannerHost() ?: return
        val view = b ?: MaxAdView(units.banner, a).also {
            it.setExtraParameter("adaptive_banner", "true") // must be set before the first load
            it.setPlacement("menu")
            it.setListener(bannerListener)
            it.loadAd()
            banner = it
        }
        if (view.parent == null) {
            val heightDp = MaxAdFormat.BANNER.getAdaptiveSize(a).height
            val heightPx = (heightDp * a.resources.displayMetrics.density + 0.5f).toInt()
            host.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, heightPx, Gravity.BOTTOM))
        }
        view.startAutoRefresh()
    }

    private fun backoffMs(attempt: Int): Long = 1000L shl minOf(6, attempt)

    private val rewardedListener = object : MaxRewardedAdListener {
        override fun onAdLoaded(ad: MaxAd) { rewardedAttempt = 0 }
        override fun onAdLoadFailed(adUnitId: String, error: MaxError) {
            rewardedAttempt++
            handler.postDelayed(reloadRewarded, backoffMs(rewardedAttempt))
        }
        override fun onAdDisplayed(ad: MaxAd) {}
        override fun onAdDisplayFailed(ad: MaxAd, error: MaxError) {
            val e = rewardedEvents
            rewarded?.loadAd()
            e?.onFailed("display failed ${error.code}")
        }
        override fun onAdClicked(ad: MaxAd) {}
        override fun onAdHidden(ad: MaxAd) {
            rewardedEvents?.onClosed() // the session ignores events after it resolved, so a stale reference is harmless
            rewarded?.loadAd()
        }
        override fun onUserRewarded(ad: MaxAd, reward: MaxReward) { rewardedEvents?.onEarned() }
    }

    private val interstitialListener = object : MaxAdListener {
        override fun onAdLoaded(ad: MaxAd) { interstitialAttempt = 0 }
        override fun onAdLoadFailed(adUnitId: String, error: MaxError) {
            interstitialAttempt++
            handler.postDelayed(reloadInterstitial, backoffMs(interstitialAttempt))
        }
        override fun onAdDisplayed(ad: MaxAd) { interstitialEvents?.onDisplayed() }
        override fun onAdDisplayFailed(ad: MaxAd, error: MaxError) {
            val e = interstitialEvents
            interstitial?.loadAd()
            e?.onFailed("display failed ${error.code}")
        }
        override fun onAdClicked(ad: MaxAd) {}
        override fun onAdHidden(ad: MaxAd) {
            interstitialEvents?.onClosed()
            interstitial?.loadAd()
        }
    }

    // MAX refreshes and retries banners itself; the listener only has to exist for the six interstitial-shaped callbacks.
    private val bannerListener = object : MaxAdViewAdListener {
        override fun onAdLoaded(ad: MaxAd) {}
        override fun onAdLoadFailed(adUnitId: String, error: MaxError) { Log.w(TAG, "banner load failed ${error.code}") }
        override fun onAdDisplayed(ad: MaxAd) {}
        override fun onAdDisplayFailed(ad: MaxAd, error: MaxError) {}
        override fun onAdClicked(ad: MaxAd) {}
        override fun onAdHidden(ad: MaxAd) {}
        override fun onAdExpanded(ad: MaxAd) {}
        override fun onAdCollapsed(ad: MaxAd) {}
    }

    companion object {
        private const val TAG = "ArcSkipAds"

        /**
         * Initialises MAX once, with the player's id as the user id (the server callback's {USER_ID}). [sdkKey] empty means ads
         * are off. Initialisation shape recalled from the SDK 13 documentation, not verified here.
         */
        fun initialize(context: Context, sdkKey: String, playerId: String?, onReady: () -> Unit) {
            if (sdkKey.isEmpty()) return
            val sdk = AppLovinSdk.getInstance(context)
            if (playerId != null) sdk.settings.userIdentifier = playerId
            val cfg = AppLovinSdkInitializationConfiguration.builder(sdkKey, context).setMediationProvider(AppLovinMediationProvider.MAX).build()
            sdk.initialize(cfg) { onReady() }
        }

        /** Set again whenever the signed-in player changes. */
        fun setPlayer(context: Context, playerId: String?) {
            AppLovinSdk.getInstance(context).settings.userIdentifier = playerId
        }
    }
}
