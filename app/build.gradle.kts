plugins {
    alias(libs.plugins.android.application)
}

// Firebase reads its project from app/google-services.json (Firebase console, Project settings, Your apps). Without that file the game still
// builds, with crash reports and analytics off. The Crashlytics plugin also uploads the R8 mapping, so crash reports show real names.
if (file("google-services.json").exists()) {
    apply(plugin = "com.google.gms.google-services")
    apply(plugin = "com.google.firebase.crashlytics")
}

android {
    namespace = "app.arcskip"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "app.arcskip"
        minSdk = 26
        targetSdk = 37
        // Secrets and ids come from ~/.gradle/gradle.properties or -P flags; an empty value switches that feature off. See README.
        fun prop(k: String) = (providers.gradleProperty(k).orNull ?: "").replace("\"", "")
        // CI sets arcskip.versionCode (Google Play needs a higher number on every upload) and, for tags, arcskip.versionName.
        versionCode = prop("arcskip.versionCode").toIntOrNull() ?: 4
        versionName = prop("arcskip.versionName").ifEmpty { "0.4.0" }
        buildConfigField("String", "BASE_URL", "\"${prop("arcskip.baseUrl")}\"")
        buildConfigField("String", "LEADERBOARD_URL", "\"${prop("arcskip.leaderboardUrl")}\"")
        // SHA-256 public-key pins of the leaderboard/wallet server's certificate chain ("sha256/BASE64", comma separated). Empty = system trust only.
        buildConfigField("String", "LEADERBOARD_PINS", "\"${prop("arcskip.leaderboardPins")}\"")
        // ArcSkip's own AdMob ids. They are not secret (every installed copy carries them); a property can replace one without a code change.
        // Debug builds never use them, see buildTypes.
        val admobAppId = prop("arcskip.admobAppId").ifEmpty { "ca-app-pub-2119750772553263~5300087115" }
        buildConfigField("String", "ADMOB_APP_ID", "\"$admobAppId\"")
        buildConfigField("String", "ADMOB_REWARDED_UNIT", "\"${prop("arcskip.admobRewardedUnit").ifEmpty { "ca-app-pub-2119750772553263/8957783602" }}\"")
        buildConfigField("String", "ADMOB_INTERSTITIAL_UNIT", "\"${prop("arcskip.admobInterstitialUnit").ifEmpty { "ca-app-pub-2119750772553263/3705456924" }}\"")
        buildConfigField("String", "ADMOB_BANNER_UNIT", "\"${prop("arcskip.admobBannerUnit").ifEmpty { "ca-app-pub-2119750772553263/9794875054" }}\"")
        buildConfigField("boolean", "SAMPLE_ADS", "false")
        buildConfigField("String", "PGS_BOARD_ALL_TIME", "\"${prop("arcskip.pgsBoardAllTime")}\"")
        buildConfigField("String", "PGS_BOARD_DAILY", "\"${prop("arcskip.pgsBoardDaily")}\"")
        buildConfigField("String", "PGS_SERVER_CLIENT_ID", "\"${prop("arcskip.pgsServerClientId")}\"")
        buildConfigField("long", "INTEGRITY_CLOUD_PROJECT", "${prop("arcskip.integrityCloudProject").ifEmpty { "0" }}L")
        buildConfigField("String", "PGS_APP_ID", "\"${prop("arcskip.pgsAppId")}\"")
        resValue("string", "game_services_project_id", prop("arcskip.pgsAppId"))
        manifestPlaceholders["admobAppId"] = admobAppId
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
        // Loading real ads while testing can get an AdMob account suspended, so a debug build only ever knows Google's public sample ids. It shows
        // the labelled stand-ins (PreviewAds.kt); with -Parcskip.sampleAds=true it loads Google's sample ads through the real SDK.
        debug {
            manifestPlaceholders["admobAppId"] = "ca-app-pub-3940256099942544~3347511713"
            buildConfigField("String", "ADMOB_APP_ID", "\"ca-app-pub-3940256099942544~3347511713\"")
            buildConfigField("String", "ADMOB_REWARDED_UNIT", "\"ca-app-pub-3940256099942544/5224354917\"")
            buildConfigField("String", "ADMOB_INTERSTITIAL_UNIT", "\"ca-app-pub-3940256099942544/1033173712\"")
            buildConfigField("String", "ADMOB_BANNER_UNIT", "\"ca-app-pub-3940256099942544/9214589741\"")
            buildConfigField("boolean", "SAMPLE_ADS", (providers.gradleProperty("arcskip.sampleAds").orNull == "true").toString())
        }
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
    buildFeatures {
        buildConfig = true
        resValues = true
    }
}

dependencies {
    implementation(project(":engine:render"))
    implementation(project(":adaptive:posture"))
    implementation(project(":monetization:android"))
    implementation(project(":integrity:android"))
    implementation(project(":boards:android"))
    implementation(libs.androidx.core.ktx)
    // The Play Games v2 and ads SDKs are implementation details of their adapter modules; the app only calls PlayGamesSdk.initialize.
    implementation(libs.play.games)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.analytics)
    implementation(libs.firebase.crashlytics)
}
