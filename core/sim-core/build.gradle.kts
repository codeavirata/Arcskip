plugins {
    alias(libs.plugins.kotlin.jvm)
}

// Depends on nothing, not even other project modules: it must compile unchanged for the phone and the server.
java { toolchain { languageVersion.set(JavaLanguageVersion.of(17)) } }

dependencies {
    testImplementation(project(":tools:testkit"))
}

// The tests are plain main() programs (no JUnit needed anywhere in the build).
tasks.test { enabled = false }

val selfTest by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "sim-core unit tests"
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("app.arcskip.sim.SimUnitTestsKt")
}

val forbiddenApi by tasks.registering(Exec::class) {
    group = "verification"
    description = "Fails on floating point, kotlin.math, wall-clock reads, hash iteration, shuffle in sim-core main"
    workingDir = rootProject.projectDir
    commandLine("bash", "tools/check-forbidden-api.sh")
}

val versionGate by tasks.registering(Exec::class) {
    group = "verification"
    description = "Fails when sim-core sources change without a SIM_VERSION bump"
    workingDir = rootProject.projectDir
    commandLine("bash", "tools/version-gate.sh")
}

tasks.check { dependsOn(selfTest, forbiddenApi, versionGate) }
