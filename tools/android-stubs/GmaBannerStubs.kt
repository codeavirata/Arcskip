package com.google.android.libraries.ads.mobile.sdk.banner
import android.content.Context
import com.google.android.libraries.ads.mobile.sdk.common.AdLoadCallback
class AdSize(val width: Int, val height: Int) { companion object { @JvmField val BANNER: AdSize = AdSize(320, 50) } }
interface BannerAd
class BannerAdRequest private constructor() { class Builder(adUnitId: String, adSize: AdSize) { fun build(): BannerAdRequest = BannerAdRequest() } }
class AdView(context: Context) : android.widget.FrameLayout(context) {
    fun loadAd(adRequest: BannerAdRequest, adLoadCallback: AdLoadCallback<BannerAd>) {}
    fun destroy() {}
}
