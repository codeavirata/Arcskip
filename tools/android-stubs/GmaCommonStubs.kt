package com.google.android.libraries.ads.mobile.sdk.common
// The Next-Gen Google Mobile Ads SDK (ads-mobile-sdk 1.7.0), shapes from developers.google.com/admob/android/next-gen.
// Package names of the common classes are as the Google samples import them; the real compile is GitHub Actions.
class AdRequest private constructor() { class Builder(adUnitId: String) { fun build(): AdRequest = AdRequest() } }
class LoadAdError { val message: String = "" }
class FullScreenContentError { val message: String = "" }
interface AdLoadCallback<T> {
    fun onAdLoaded(ad: T) {}
    fun onAdFailedToLoad(adError: LoadAdError) {}
}
interface AdEventCallback {
    fun onAdShowedFullScreenContent() {}
    fun onAdDismissedFullScreenContent() {}
    fun onAdFailedToShowFullScreenContent(fullScreenContentError: FullScreenContentError) {}
    fun onAdImpression() {}
    fun onAdClicked() {}
}
