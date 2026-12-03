plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

// Play Games Services v2 behind PgsPort and AuthCodeSource.
android {
    namespace = "app.arcskip.boards.android"
    compileSdk = 35
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    api(project(":boards:core"))
    implementation(libs.play.games)
    implementation(libs.play.services.tasks)
}
