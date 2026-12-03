plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

// Android glue for the adaptive layer: Jetpack WindowManager, insets and input. Like adaptive/layout it must never
// see the simulation: it depends on :adaptive:layout and the Android libraries, nothing else.
// tools/check-adaptive-deps.sh enforces that.
android {
    namespace = "app.arcskip.adaptive.posture"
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
    implementation(libs.androidx.window)
    implementation(libs.androidx.window.java)
    implementation(libs.androidx.core.ktx)
}
