pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "arcskip"

// Pure-JVM modules always build: the same sources run on the phone and on the replay validator.
include(
    ":core:sim-core",
    ":core:replay",
    ":engine:loop",
    ":engine:host",
    ":adaptive:layout",
    ":feature:hudcore",
    ":feature:splitorbit",
    ":tools:testkit",
    ":tools:golden",
    // Phase 4: policy and client-side logic, and the three server modules. None of them can see the sim except :backend:validator.
    ":core:policy",
    ":core:wire",
    ":monetization:core",
    ":integrity:core",
    ":boards:core",
    ":backend:validator",
    ":backend:boards",
    ":backend:server",
)

// Android modules need the Android SDK; skip them on JVM-only CI machines and on the validator server.
val hasAndroidSdk = System.getenv("ANDROID_HOME") != null ||
    System.getenv("ANDROID_SDK_ROOT") != null ||
    file("local.properties").exists()
if (hasAndroidSdk) {
    include(":adaptive:posture", ":feature:hud", ":engine:render", ":monetization:android", ":integrity:android", ":boards:android", ":app")
} else {
    logger.lifecycle("Android SDK not found: skipping :adaptive:posture, :feature:hud, :engine:render, :monetization:android, :integrity:android, :boards:android and :app")
}
