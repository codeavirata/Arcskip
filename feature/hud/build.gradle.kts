plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

// Canvas drawing of the HUD: score, buttons, docked panels, tabletop telemetry deck and launch pad, overlays.
// What the numbers mean lives in :feature:hudcore (pure JVM, tested); where things go comes from :adaptive:layout.
android {
    namespace = "app.arcskip.hud"
    compileSdk = 35
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    api(project(":adaptive:layout"))
    api(project(":feature:hudcore"))
    api(project(":core:sim-core"))
}
