package com.google.android.libraries.ads.mobile.sdk.initialization
class InitializationStatus
fun interface OnAdapterInitializationCompleteListener { fun onAdapterInitializationComplete(status: InitializationStatus) }
class InitializationConfig private constructor() { class Builder(applicationId: String) { fun build(): InitializationConfig = InitializationConfig() } }
