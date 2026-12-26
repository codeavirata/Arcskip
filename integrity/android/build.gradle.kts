plugins {
    alias(libs.plugins.android.library)
}

// Play Integrity standard API behind IntegrityPort.
android {
    namespace = "app.arcskip.integrity.android"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    api(project(":integrity:core"))
    implementation(libs.play.integrity)
    implementation(libs.play.services.tasks)
}
