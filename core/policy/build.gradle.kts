plugins {
    alias(libs.plugins.kotlin.jvm)
}

// Pure JVM, no dependencies: the ad, revive, mission and daily-attempt rules. It cannot see the sim, and the sim cannot see it.
// tools/check-walls.sh fails the build if that ever changes.
java { toolchain { languageVersion.set(JavaLanguageVersion.of(17)) } }

dependencies {
    testImplementation(project(":tools:testkit"))
}

tasks.test { enabled = false }

val selfTest by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "Policy engine tests (no JUnit)."
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("app.arcskip.policy.PolicyTestsKt")
}
tasks.check { dependsOn(selfTest) }
