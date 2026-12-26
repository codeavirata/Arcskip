package app.arcskip

import android.app.Application
import app.arcskip.design.Theme
import com.google.android.gms.games.PlayGamesSdk

class ArcSkipApp : Application() {
    lateinit var services: Services
        private set
    lateinit var telemetry: Telemetry
        private set

    override fun onCreate() {
        super.onCreate()
        telemetry = Telemetry(this)
        telemetry.startCrashReports()
        // the faces, before any renderer or screen is built; a font that will not load leaves the system faces in place
        try {
            Theme.installFonts(resources.getFont(R.font.unbounded_semibold), resources.getFont(R.font.figtree_medium), resources.getFont(R.font.figtree_bold))
        } catch (e: android.content.res.Resources.NotFoundException) {
            android.util.Log.w("ArcSkip", "fonts not loaded", e)
        }
        // Play Games v2 needs this once, before any client is created. It reads the APP_ID manifest value, so a build made without
        // arcskip.pgsAppId (a local or CI test build) skips it rather than start a game whose SDK cannot configure itself.
        if (BuildConfig.PGS_APP_ID.isNotEmpty()) PlayGamesSdk.initialize(this)
        services = Services(this, telemetry)
    }
}
