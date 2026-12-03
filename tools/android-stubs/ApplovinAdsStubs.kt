package com.applovin.mediation.ads
import android.app.Activity
import android.content.Context
import com.applovin.mediation.MaxAdListener
import com.applovin.mediation.MaxAdViewAdListener
import com.applovin.mediation.MaxRewardedAdListener
// Verified: MaxRewardedAd.getInstance(adUnitId, activity), setListener, loadAd, isReady, showAd(placement) (placement docs, S2S page);
// MaxInterstitialAd(adUnitId, context), MaxAdView(adUnitId, context), setExtraParameter("adaptive_banner", "true"), destroy().
// NOT documented for Android rewarded ads: custom data on showAd. The game does not use it (the server credits today's seed).
class MaxRewardedAd private constructor() {
    val isReady: Boolean = false
    fun setListener(l: MaxRewardedAdListener?) {}
    fun loadAd() {}
    fun showAd() {}
    fun showAd(placement: String?) {}
    fun destroy() {}
    companion object { @JvmStatic fun getInstance(adUnitId: String, activity: Activity): MaxRewardedAd = MaxRewardedAd() }
}
class MaxInterstitialAd(adUnitId: String, context: Context) {
    val isReady: Boolean = false
    fun setListener(l: MaxAdListener?) {}
    fun loadAd() {}
    fun showAd() {}
    fun showAd(placement: String?) {}
    fun destroy() {}
}
class MaxAdView(adUnitId: String, context: Context) : android.widget.FrameLayout(context) {
    fun setListener(l: MaxAdViewAdListener?) {}
    fun setExtraParameter(key: String, value: String?) {}
    fun setPlacement(p: String?) {}
    fun loadAd() {}
    fun startAutoRefresh() {}
    fun stopAutoRefresh() {}
    fun destroy() {}
}
