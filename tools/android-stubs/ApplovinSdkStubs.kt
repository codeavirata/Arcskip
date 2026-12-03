package com.applovin.sdk
import android.content.Context
// AppLovin MAX. Verified from support.applovin.com: AppLovinSdk.getInstance(ctx).settings.userIdentifier (Kotlin property).
// NOT verified here (recalled from SDK 13 integration docs): AppLovinSdkInitializationConfiguration.builder(key, ctx).setMediationProvider(..).build()
// and AppLovinSdk.initialize(config, listener).
class AppLovinSdkSettings { var userIdentifier: String? = null }
class AppLovinSdkConfiguration
object AppLovinMediationProvider { const val MAX = "max" }
class AppLovinSdkInitializationConfiguration private constructor() {
    class Builder { fun setMediationProvider(p: String): Builder = this; fun build(): AppLovinSdkInitializationConfiguration = AppLovinSdkInitializationConfiguration() }
    companion object { @JvmStatic fun builder(sdkKey: String, context: Context): Builder = Builder() }
}
class AppLovinSdk private constructor() {
    val settings: AppLovinSdkSettings = AppLovinSdkSettings()
    fun interface SdkInitializationListener { fun onSdkInitialized(config: AppLovinSdkConfiguration) }
    fun initialize(config: AppLovinSdkInitializationConfiguration, listener: SdkInitializationListener?) {}
    companion object { @JvmStatic fun getInstance(context: Context): AppLovinSdk = AppLovinSdk() }
}
class AppLovinSdkUtils { class Size { val width: Int = 0; val height: Int = 0 } }
