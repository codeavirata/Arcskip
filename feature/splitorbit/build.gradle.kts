plugins {
    alias(libs.plugins.kotlin.jvm)
}

// Pure JVM: two Sims in lockstep and the winner rules. No Android, so every rule is tested on a desktop.
java { toolchain { languageVersion.set(JavaLanguageVersion.of(17)) } }

dependencies {
    api(project(":core:sim-core"))
    api(project(":engine:loop"))
    testImplementation(project(":core:replay"))
    testImplementation(project(":tools:golden"))
    testImplementation(project(":tools:testkit"))
}

tasks.test { enabled = false }

val selfTest by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "Split-Orbit: lockstep, independence, replay equivalence, winner rules, zero allocation"
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("app.arcskip.duel.DuelTestsKt")
}

tasks.check { dependsOn(selfTest) }
