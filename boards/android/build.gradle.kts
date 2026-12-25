plugins {
    alias(libs.plugins.android.library)
}

// Play Games Services v2 behind PgsPort and AuthCodeSource.
android {
    namespace = "app.arcskip.boards.android"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    api(project(":boards:core"))
    implementation(libs.play.games)
    implementation(libs.play.services.tasks)
}
