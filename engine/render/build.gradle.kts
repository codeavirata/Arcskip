plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "app.arcskip.engine.render"
    compileSdk = 35
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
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
