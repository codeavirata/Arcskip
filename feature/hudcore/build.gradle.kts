plugins {
    alias(libs.plugins.kotlin.jvm)
}

// Pure JVM: what the HUD shows, derived from SimSnapshot. The Android drawing code lives in feature/hud.
java { toolchain { languageVersion.set(JavaLanguageVersion.of(17)) } }

dependencies {
    api(project(":core:sim-core"))
    testImplementation(project(":tools:testkit"))
}

tasks.test { enabled = false }

val selfTest by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "HudMath, MultiplierHistory and the placeholder data source"
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("app.arcskip.hud.HudTestsKt")
}

val tutorialTest by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "FlightPreview and TutorialCoach against a real Sim"
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("app.arcskip.hud.TutorialTestsKt")
}

tasks.check { dependsOn(selfTest, tutorialTest) }
