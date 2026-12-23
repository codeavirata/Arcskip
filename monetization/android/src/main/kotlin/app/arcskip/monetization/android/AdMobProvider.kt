package app.arcskip.monetization.android

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import app.arcskip.monetization.AdProvider
import app.arcskip.monetization.InterstitialEvents
import app.arcskip.monetization.RewardedEvents
import app.arcskip.monetization.RewardedPlacement
import com.google.android.libraries.ads.mobile.sdk.MobileAds
import com.google.android.libraries.ads.mobile.sdk.banner.AdSize
import com.google.android.libraries.ads.mobile.sdk.banner.AdView
import com.google.android.libraries.ads.mobile.sdk.banner.BannerAd
import com.google.android.libraries.ads.mobile.sdk.banner.BannerAdRequest
import com.google.android.libraries.ads.mobile.sdk.common.AdLoadCallback
import com.google.android.libraries.ads.mobile.sdk.common.AdRequest
import com.google.android.libraries.ads.mobile.sdk.common.FullScreenContentError
import com.google.android.libraries.ads.mobile.sdk.common.LoadAdError
import com.google.android.libraries.ads.mobile.sdk.initialization.InitializationConfig
import com.google.android.libraries.ads.mobile.sdk.interstitial.InterstitialAd
import com.google.android.libraries.ads.mobile.sdk.interstitial.InterstitialAdEventCallback
import com.google.android.libraries.ads.mobile.sdk.rewarded.OnUserEarnedRewardListener
import com.google.android.libraries.ads.mobile.sdk.rewarded.RewardedAd
import com.google.android.libraries.ads.mobile.sdk.rewarded.RewardedAdEventCallback

/** The three AdMob ad unit ids. Empty means "no such ad": that format simply never shows. */
class AdMobUnits(val rewarded: String, val interstitial: String, val banner: String)

/**
 * [AdProvider] over Google AdMob (the Next-Gen Google Mobile Ads SDK). One rewarded and one full-screen ad are kept loaded, and one banner is
 * made while a screen wants it. Everything here runs on the main thread: the SDK answers on its own threads, so every callback is posted over.
 *
 * Nothing is requested before [onSdkReady], which the app calls once the player's consent is settled ([AdConsent]) and [initialize] is done.
 */
class AdMobProvider(
    private val units: AdMobUnits,
    /** Where a banner goes (the bottom of this layout), or null when no screen that allows one is up. */
    private val bannerHost: () -> FrameLayout?,
    private val handler: Handler = Handler(Looper.getMainLooper()),
) : AdProvider {
    private var activity: Activity? = null
    private var sdkReady = false

    /** A loaded full-screen ad and when it arrived: Google stops counting one that waited longer than an hour. */
    private class Loaded<T>(val ad: T) {
        private val since = SystemClock.elapsedRealtime()
        val fresh: Boolean get() = SystemClock.elapsedRealtime() - since < MAX_AGE_MS
    }

    private var rewarded: Loaded<RewardedAd>? = null
    private var rewardedLoading = false
    private var rewardedAttempt = 0
    private val reloadRewarded = Runnable { loadRewarded() }

    private var interstitial: Loaded<InterstitialAd>? = null
    private var interstitialLoading = false
    private var interstitialAttempt = 0
    private val reloadInterstitial = Runnable { loadInterstitial() }

    private var banner: AdView? = null
    private var bannerWanted = false
    private var bannerAttempt = 0
    private val reloadBanner = Runnable { banner?.let { loadBanner(it) } }

    /** Call from Activity.onCreate. Starts loading as soon as the SDK is ready. */
    fun attach(a: Activity) {
        detach()
        activity = a
        if (sdkReady) loadAll()
    }

    /** The SDK is initialised and may ask for ads: the first ones load now. */
    fun onSdkReady() {
        sdkReady = true
        if (activity != null) loadAll()
    }

    private fun loadAll() {
        loadRewarded()
        loadInterstitial()
        if (bannerWanted) setBannerVisible(true)
    }

    /** Call from Activity.onDestroy. Loaded full-screen ads do not belong to the Activity and stay for the next one. */
    fun detach() {
        handler.removeCallbacks(reloadRewarded)
        handler.removeCallbacks(reloadInterstitial)
        handler.removeCallbacks(reloadBanner)
        removeBanner()
        banner?.destroy()
        banner = null
        activity = null
    }

    // ---- rewarded --------------------------------------------------------------------------------------------

    private fun loadRewarded() {
        if (!sdkReady || rewardedLoading || rewarded != null || units.rewarded.isEmpty()) return
        rewardedLoading = true
        RewardedAd.load(
            AdRequest.Builder(units.rewarded).build(),
            object : AdLoadCallback<RewardedAd> {
                override fun onAdLoaded(ad: RewardedAd) {
                    handler.post { rewardedLoading = false; rewardedAttempt = 0; rewarded = Loaded(ad) }
                }

                override fun onAdFailedToLoad(adError: LoadAdError) {
                    Log.w(TAG, "rewarded ad did not load: $adError")
                    handler.post {
                        rewardedLoading = false
                        handler.removeCallbacks(reloadRewarded)
                        handler.postDelayed(reloadRewarded, backoffMs(++rewardedAttempt))
                    }
                }
            },
        )
    }

    override fun isRewardedReady(p: RewardedPlacement): Boolean {
        val r = rewarded ?: return false
        if (r.fresh) return true
        rewarded = null
        loadRewarded()
        return false
    }

    override fun showRewarded(p: RewardedPlacement, customData: String, events: RewardedEvents): Boolean {
        val a = activity ?: return false
        if (!isRewardedReady(p)) return false
        val ad = rewarded?.ad ?: return false
        rewarded = null // an ad can be shown once
        ad.adEventCallback = object : RewardedAdEventCallback {
            override fun onAdDismissedFullScreenContent() { handler.post { events.onClosed(); loadRewarded() } }
            override fun onAdFailedToShowFullScreenContent(fullScreenContentError: FullScreenContentError) {
                handler.post { events.onFailed("display failed $fullScreenContentError"); loadRewarded() }
            }
        }
        ad.show(a, OnUserEarnedRewardListener { handler.post { events.onEarned() } })
        return true
    }

    // ---- full screen -----------------------------------------------------------------------------------------

    private fun loadInterstitial() {
        if (!sdkReady || interstitialLoading || interstitial != null || units.interstitial.isEmpty()) return
        interstitialLoading = true
        InterstitialAd.load(
            AdRequest.Builder(units.interstitial).build(),
            object : AdLoadCallback<InterstitialAd> {
                override fun onAdLoaded(ad: InterstitialAd) {
                    handler.post { interstitialLoading = false; interstitialAttempt = 0; interstitial = Loaded(ad) }
                }

                override fun onAdFailedToLoad(adError: LoadAdError) {
                    Log.w(TAG, "full-screen ad did not load: $adError")
                    handler.post {
                        interstitialLoading = false
                        handler.removeCallbacks(reloadInterstitial)
                        handler.postDelayed(reloadInterstitial, backoffMs(++interstitialAttempt))
                    }
                }
            },
        )
    }

    override fun isInterstitialReady(): Boolean {
        val i = interstitial ?: return false
        if (i.fresh) return true
        interstitial = null
        loadInterstitial()
        return false
    }

    override fun showInterstitial(events: InterstitialEvents): Boolean {
        val a = activity ?: return false
        if (!isInterstitialReady()) return false
        val ad = interstitial?.ad ?: return false
        interstitial = null
        ad.adEventCallback = object : InterstitialAdEventCallback {
            override fun onAdShowedFullScreenContent() { handler.post { events.onDisplayed() } }
            override fun onAdDismissedFullScreenContent() { handler.post { events.onClosed(); loadInterstitial() } }
            override fun onAdFailedToShowFullScreenContent(fullScreenContentError: FullScreenContentError) {
                handler.post { events.onFailed("display failed $fullScreenContentError"); loadInterstitial() }
            }
        }
        ad.show(a)
        return true
    }

    // ---- banner ----------------------------------------------------------------------------------------------

    private fun bannerSize(a: Activity): AdSize = AdSize.getLargeAnchoredAdaptiveBannerAdSize(a, a.resources.configuration.screenWidthDp)

    /** The height in dp that the banner takes at the bottom of the menu screens. */
    fun bannerHeightDp(): Int {
        val a = activity ?: return 50
        return try { bannerSize(a).height.coerceAtLeast(50) } catch (e: Exception) { 50 }
    }

    override fun setBannerVisible(visible: Boolean) {
        bannerWanted = visible
        if (!visible) return removeBanner()
        val a = activity ?: return
        if (units.banner.isEmpty() || !sdkReady) return // it is wanted already: loadAll() puts it up once the SDK is ready
        val host = bannerHost() ?: return
        val view = banner ?: AdView(a).also { banner = it; loadBanner(it) }
        if (view.parent == null) {
            val heightPx = (bannerHeightDp() * a.resources.displayMetrics.density + 0.5f).toInt()
            host.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, heightPx, Gravity.BOTTOM))
        }
    }

    /** The SDK refreshes a loaded banner itself, and only while it is on screen; a first load that failed is tried again here. */
    private fun loadBanner(view: AdView) {
        val a = activity ?: return
        view.loadAd(
            BannerAdRequest.Builder(units.banner, bannerSize(a)).build(),
            object : AdLoadCallback<BannerAd> {
                override fun onAdLoaded(ad: BannerAd) { handler.post { bannerAttempt = 0 } }

                override fun onAdFailedToLoad(adError: LoadAdError) {
                    Log.w(TAG, "banner did not load: $adError")
                    handler.post {
                        handler.removeCallbacks(reloadBanner)
                        if (banner === view) handler.postDelayed(reloadBanner, maxOf(30_000L, backoffMs(++bannerAttempt)))
                    }
                }
            },
        )
    }

    private fun removeBanner() { banner?.let { (it.parent as? ViewGroup)?.removeView(it) } }

    private fun backoffMs(attempt: Int): Long = 1000L shl minOf(6, attempt)

    companion object {
        private const val TAG = "ArcSkipAds"
        private const val MAX_AGE_MS = 55L * 60_000

        /** Starts the SDK once, off the main thread as Google asks. [onReady] runs on the main thread. */
        fun initialize(context: Context, appId: String, onReady: () -> Unit) {
            if (appId.isEmpty()) return
            val main = Handler(Looper.getMainLooper())
            Thread({
                try {
                    MobileAds.initialize(context, InitializationConfig.Builder(appId).build()) { main.post { onReady() } }
                } catch (e: Exception) {
                    Log.w(TAG, "the ads SDK did not start", e)
                }
            }, "arcskip-ads").start()
        }
    }
}
