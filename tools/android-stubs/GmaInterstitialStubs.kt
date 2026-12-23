package com.google.android.libraries.ads.mobile.sdk.interstitial
import android.app.Activity
import com.google.android.libraries.ads.mobile.sdk.common.AdEventCallback
import com.google.android.libraries.ads.mobile.sdk.common.AdLoadCallback
import com.google.android.libraries.ads.mobile.sdk.common.AdRequest
interface InterstitialAdEventCallback : AdEventCallback
interface InterstitialAd {
    var adEventCallback: InterstitialAdEventCallback?
    fun show(activity: Activity)
    companion object { @JvmStatic fun load(adRequest: AdRequest, adLoadCallback: AdLoadCallback<InterstitialAd>) {} }
}
