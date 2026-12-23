plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

// Google AdMob (the Next-Gen Mobile Ads SDK), its consent SDK and Play Billing behind the AdProvider and BillingPort interfaces.
// Never depends on the sim: tools/check-walls.sh enforces it. Coordinates and versions: see gradle/libs.versions.toml (several are UNVERIFIED).
android {
    namespace = "app.arcskip.monetization.android"
    compileSdk = 36
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    api(project(":monetization:core"))
    implementation(libs.google.ads)
    implementation(libs.google.ump)
    implementation(libs.play.billing)
}
