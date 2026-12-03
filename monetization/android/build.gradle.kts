plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

// AppLovin MAX (AdMob is one of its networks, switched on in the MAX dashboard) and Play Billing behind the AdProvider and BillingPort interfaces.
// Never depends on the sim: tools/check-walls.sh enforces it. Coordinates and versions: see gradle/libs.versions.toml (several are UNVERIFIED).
android {
    namespace = "app.arcskip.monetization.android"
    compileSdk = 35
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    api(project(":monetization:core"))
    implementation(libs.applovin.max)
    implementation(libs.play.billing)
}
