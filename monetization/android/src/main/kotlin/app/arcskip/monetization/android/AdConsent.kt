package app.arcskip.monetization.android

import android.app.Activity
import android.content.Context
import android.util.Log
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import app.arcskip.monetization.AnalyticsConsent

/**
 * The player's choice about ads, through Google's User Messaging Platform. Where the law asks for it (Europe, the UK and others) Google shows the
 * consent message set up in AdMob, Privacy & messaging; elsewhere nothing is shown. No ad is requested until [canRequestAds]. Main thread only.
 */
class AdConsent(private val context: Context) {
    private val info: ConsentInformation = UserMessagingPlatform.getConsentInformation(context)

    /** True when ads may be requested: consent is given, or not needed here. Remembered from the last launch, so ads can start before the check ends. */
    val canRequestAds: Boolean get() = info.canRequestAds()

    /** True when usage analytics may run: no consent is needed here, or the player's stored answer (the IAB strings Google's message writes) covers it. */
    val analyticsAllowed: Boolean
        get() {
            val answers = context.getSharedPreferences(context.packageName + "_preferences", Context.MODE_PRIVATE)
            return AnalyticsConsent.allowed(
                notRequired = info.consentStatus == ConsentInformation.ConsentStatus.NOT_REQUIRED,
                obtained = info.consentStatus == ConsentInformation.ConsentStatus.OBTAINED,
                purposeConsents = answers.getString("IABTCF_PurposeConsents", null),
            )
        }

    /** True when the app must offer a way to change the choice later (a row in Settings). */
    val hasPrivacyOptions: Boolean
        get() = info.privacyOptionsRequirementStatus == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED

    /** Asks Google whether a message is due and shows it if so. [done] runs either way; look at [canRequestAds] then. */
    fun gather(activity: Activity, done: () -> Unit) {
        info.requestConsentInfoUpdate(
            activity,
            ConsentRequestParameters.Builder().build(),
            {
                if (activity.isFinishing || activity.isDestroyed) { done(); return@requestConsentInfoUpdate }
                UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { error ->
                    if (error != null) Log.w(TAG, "consent message: ${error.message}")
                    done()
                }
            },
            { error ->
                Log.w(TAG, "consent check: ${error.message}")
                done()
            },
        )
    }

    /** Opens the message again so the player can change the choice. */
    fun showPrivacyOptions(activity: Activity, done: (Boolean) -> Unit) {
        UserMessagingPlatform.showPrivacyOptionsForm(activity) { error -> done(error == null) }
    }

    private companion object { const val TAG = "ArcSkipAds" }
}
