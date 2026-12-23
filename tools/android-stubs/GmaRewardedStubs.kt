package com.google.android.libraries.ads.mobile.sdk.rewarded
import android.app.Activity
import com.google.android.libraries.ads.mobile.sdk.common.AdEventCallback
import com.google.android.libraries.ads.mobile.sdk.common.AdLoadCallback
import com.google.android.libraries.ads.mobile.sdk.common.AdRequest
class RewardItem { val amount: Int = 0; val type: String = "" }
fun interface OnUserEarnedRewardListener { fun onUserEarnedReward(reward: RewardItem) }
interface RewardedAdEventCallback : AdEventCallback
interface RewardedAd {
    var adEventCallback: RewardedAdEventCallback?
    fun show(activity: Activity, onUserEarnedRewardListener: OnUserEarnedRewardListener)
    companion object { @JvmStatic fun load(adRequest: AdRequest, adLoadCallback: AdLoadCallback<RewardedAd>) {} }
}
