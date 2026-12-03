plugins {
    alias(libs.plugins.kotlin.jvm)
}

// Pure JVM: ad coordinator, reward session, billing reconciliation and purchase coordinator. Sees the policy engines only; never the sim.
// The Android adapters (AppLovin MAX, Play Billing) are :monetization:android.
java { toolchain { languageVersion.set(JavaLanguageVersion.of(17)) } }

dependencies {
    api(project(":core:policy"))
    testImplementation(project(":tools:testkit"))
}

tasks.test { enabled = false }

val selfTest by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "Monetization tests (no JUnit)."
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("app.arcskip.monetization.MonetizationTestsKt")
}
tasks.check { dependsOn(selfTest) }
