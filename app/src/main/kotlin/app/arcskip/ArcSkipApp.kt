package app.arcskip

import android.app.Application
import com.google.android.gms.games.PlayGamesSdk

class ArcSkipApp : Application() {
    lateinit var services: Services
        private set

    override fun onCreate() {
        super.onCreate()
        // Play Games v2 needs this once, before any client is created. It reads the APP_ID manifest value, so a build made without
        // arcskip.pgsAppId (a local or CI test build) skips it rather than start a game whose SDK cannot configure itself.
        if (BuildConfig.PGS_APP_ID.isNotEmpty()) PlayGamesSdk.initialize(this)
        services = Services(this)
    }
}
