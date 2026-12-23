package com.google.android.ump
import android.app.Activity
import android.content.Context
// Google's User Messaging Platform (user-messaging-platform 4.0.0), shapes from developers.google.com/admob/android/privacy.
class FormError { val errorCode: Int = 0; val message: String = "" }
class ConsentRequestParameters private constructor() { class Builder { fun build(): ConsentRequestParameters = ConsentRequestParameters() } }
interface ConsentInformation {
    fun interface OnConsentInfoUpdateSuccessListener { fun onConsentInfoUpdateSuccess() }
    fun interface OnConsentInfoUpdateFailureListener { fun onConsentInfoUpdateFailure(error: FormError) }
    enum class PrivacyOptionsRequirementStatus { UNKNOWN, NOT_REQUIRED, REQUIRED }
    val privacyOptionsRequirementStatus: PrivacyOptionsRequirementStatus
    fun canRequestAds(): Boolean
    fun requestConsentInfoUpdate(activity: Activity, params: ConsentRequestParameters, ok: OnConsentInfoUpdateSuccessListener, failed: OnConsentInfoUpdateFailureListener)
}
object UserMessagingPlatform {
    @JvmStatic fun getConsentInformation(context: Context): ConsentInformation = throw UnsupportedOperationException()
    @JvmStatic fun loadAndShowConsentFormIfRequired(activity: Activity, done: OnConsentFormDismissedListener) {}
    @JvmStatic fun showPrivacyOptionsForm(activity: Activity, done: OnConsentFormDismissedListener) {}
}
fun interface OnConsentFormDismissedListener { fun onConsentFormDismissed(error: FormError?) }
