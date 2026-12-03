plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

// Play Integrity standard API behind IntegrityPort.
android {
    namespace = "app.arcskip.integrity.android"
    compileSdk = 35
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    api(project(":integrity:core"))
    implementation(libs.play.integrity)
    implementation(libs.play.services.tasks)
}
