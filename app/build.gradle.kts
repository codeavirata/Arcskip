plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "app.arcskip"
    compileSdk = 36
    defaultConfig {
        applicationId = "app.arcskip"
        minSdk = 26
        targetSdk = 36
        // Secrets and ids come from ~/.gradle/gradle.properties or -P flags; an empty value switches that feature off. See README.
        fun prop(k: String) = (providers.gradleProperty(k).orNull ?: "").replace("\"", "")
        // CI sets arcskip.versionCode (Google Play needs a higher number on every upload) and, for tags, arcskip.versionName.
        versionCode = prop("arcskip.versionCode").toIntOrNull() ?: 4
        versionName = prop("arcskip.versionName").ifEmpty { "0.4.0" }
        buildConfigField("String", "BASE_URL", "\"${prop("arcskip.baseUrl")}\"")
        buildConfigField("String", "LEADERBOARD_URL", "\"${prop("arcskip.leaderboardUrl")}\"")
        // SHA-256 public-key pins of the leaderboard/wallet server's certificate chain ("sha256/BASE64", comma separated). Empty = system trust only.
        buildConfigField("String", "LEADERBOARD_PINS", "\"${prop("arcskip.leaderboardPins")}\"")
        buildConfigField("String", "MAX_SDK_KEY", "\"${prop("arcskip.maxSdkKey")}\"")
        buildConfigField("String", "MAX_REWARDED_UNIT", "\"${prop("arcskip.maxRewardedUnit")}\"")
        buildConfigField("String", "MAX_INTERSTITIAL_UNIT", "\"${prop("arcskip.maxInterstitialUnit")}\"")
        buildConfigField("String", "MAX_BANNER_UNIT", "\"${prop("arcskip.maxBannerUnit")}\"")
        buildConfigField("String", "PGS_BOARD_ALL_TIME", "\"${prop("arcskip.pgsBoardAllTime")}\"")
        buildConfigField("String", "PGS_BOARD_DAILY", "\"${prop("arcskip.pgsBoardDaily")}\"")
        buildConfigField("String", "PGS_SERVER_CLIENT_ID", "\"${prop("arcskip.pgsServerClientId")}\"")
        buildConfigField("long", "INTEGRITY_CLOUD_PROJECT", "${prop("arcskip.integrityCloudProject").ifEmpty { "0" }}L")
        buildConfigField("String", "PGS_APP_ID", "\"${prop("arcskip.pgsAppId")}\"")
        manifestPlaceholders["pgsAppId"] = prop("arcskip.pgsAppId")
        manifestPlaceholders["admobAppId"] = prop("arcskip.admobAppId")
    }
    // The release keystore is never in the repository. CI writes it to a temporary file and passes its path and passwords through
    // ~/.gradle/gradle.properties. With no keystore the release build stays unsigned, so a missing secret cannot ship a debug-signed bundle.
    val keystorePath = providers.gradleProperty("arcskip.keystoreFile").orNull.orEmpty()
    signingConfigs {
        if (keystorePath.isNotEmpty()) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = providers.gradleProperty("arcskip.keystorePassword").orNull
                keyAlias = providers.gradleProperty("arcskip.keyAlias").orNull
                keyPassword = providers.gradleProperty("arcskip.keyPassword").orNull
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            if (keystorePath.isNotEmpty()) signingConfig = signingConfigs.getByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { buildConfig = true }
}

dependencies {
    implementation(project(":engine:render"))
    implementation(project(":adaptive:posture"))
    implementation(project(":monetization:android"))
    implementation(project(":integrity:android"))
    implementation(project(":boards:android"))
    implementation(libs.androidx.core.ktx)
    // The Play Games v2 and AppLovin SDKs are implementation details of their adapter modules; the app only calls PlayGamesSdk.initialize.
    implementation(libs.play.games)
}
