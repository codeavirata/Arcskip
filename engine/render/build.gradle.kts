plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "app.arcskip.engine.render"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    api(project(":core:sim-core"))
    api(project(":core:replay"))
    api(project(":engine:loop"))
    api(project(":engine:host"))
    api(project(":adaptive:layout"))
    api(project(":feature:hud"))
    api(project(":feature:splitorbit"))
    implementation(project(":adaptive:posture"))
}
