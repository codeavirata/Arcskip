package app.arcskip

import android.app.Application
import android.os.Bundle
import com.google.firebase.FirebaseApp
import com.google.firebase.analytics.FirebaseAnalytics
import com.google.firebase.crashlytics.FirebaseCrashlytics

/**
 * Firebase crash reports and analytics. Both are off in the manifest and switched on here, in release builds only, so tests and emulators never
 * reach the real numbers. A build made without app/google-services.json has no Firebase app, and every call here does nothing.
 */
class Telemetry(private val app: Application) {
    private val on = !BuildConfig.DEBUG && FirebaseApp.getApps(app).isNotEmpty()
    private val analytics: FirebaseAnalytics? by lazy { if (on) FirebaseAnalytics.getInstance(app) else null }

    /** First thing at launch, so that a crash while the rest starts is reported. */
    fun startCrashReports() {
        if (on) FirebaseCrashlytics.getInstance().isCrashlyticsCollectionEnabled = true
    }

    /** Called whenever the player's consent is known or has changed. Firebase remembers the value for the next launch. */
    fun allowAnalytics(allowed: Boolean) {
        analytics?.setAnalyticsCollectionEnabled(allowed)
    }

    /** A finished run. Any thread. */
    fun runFinished(mode: String, score: Int, ticks: Int) {
        val a = analytics ?: return
        a.logEvent(FirebaseAnalytics.Event.POST_SCORE, Bundle().apply {
            putLong(FirebaseAnalytics.Param.SCORE, score.toLong())
            putString("mode", mode)
            putLong("ticks", ticks.toLong())
        })
    }

    fun tutorialFinished() {
        analytics?.logEvent(FirebaseAnalytics.Event.TUTORIAL_COMPLETE, null)
    }
}
