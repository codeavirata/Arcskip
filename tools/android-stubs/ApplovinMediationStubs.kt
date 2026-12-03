package com.applovin.mediation
import android.content.Context
// Verified from support.applovin.com (rewarded, interstitial and banner pages): the six MaxAdListener callbacks, onUserRewarded(MaxAd, MaxReward),
// MaxAdViewAdListener's onAdExpanded/onAdCollapsed, MaxAdFormat.BANNER.getAdaptiveSize(context).
class MaxAd
class MaxError { val code: Int = 0; val message: String = "" }
class MaxReward { val label: String = ""; val amount: Int = 0 }
interface MaxAdListener {
    fun onAdLoaded(ad: MaxAd)
    fun onAdLoadFailed(adUnitId: String, error: MaxError)
    fun onAdDisplayed(ad: MaxAd)
    fun onAdDisplayFailed(ad: MaxAd, error: MaxError)
    fun onAdClicked(ad: MaxAd)
    fun onAdHidden(ad: MaxAd)
}
interface MaxRewardedAdListener : MaxAdListener { fun onUserRewarded(ad: MaxAd, reward: MaxReward) }
interface MaxAdViewAdListener : MaxAdListener { fun onAdExpanded(ad: MaxAd); fun onAdCollapsed(ad: MaxAd) }
class MaxAdFormat private constructor() {
    fun getAdaptiveSize(context: Context): com.applovin.sdk.AppLovinSdkUtils.Size = com.applovin.sdk.AppLovinSdkUtils.Size()
    companion object { @JvmField val BANNER: MaxAdFormat = MaxAdFormat() }
}
