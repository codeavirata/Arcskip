plugins {
    alias(libs.plugins.kotlin.jvm)
}

java { toolchain { languageVersion.set(JavaLanguageVersion.of(17)) } }

// The anti-cheat validator. It is the only server module that depends on sim-core: it re-runs replays.
// Everything it shares with the phone and with the boards backend comes through :core:wire, which has no dependencies.
dependencies {
    api(project(":core:sim-core"))
    api(project(":core:replay"))
    api(project(":core:wire"))
    testImplementation(project(":tools:testkit"))
    testImplementation(project(":tools:golden"))
}

tasks.test { enabled = false }

val selfTest by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "Runs the validator suite (no JUnit)."
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("app.arcskip.backend.ValidatorTestsKt")
}
tasks.check { dependsOn(selfTest) }
