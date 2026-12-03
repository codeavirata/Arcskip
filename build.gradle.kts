plugins {
    // Every plugin any module uses is declared here once. Without the two Android lines, each Android module loads its own copy of the
    // Android Gradle plugin in its own class loader and the Kotlin plugin cannot see it ("Could not generate a decorated class for
    // type KotlinAndroidTarget ... BaseVariant", found on the first GitHub Actions run).
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.android) apply false
}

// The fairness lock, enforced structurally (design doc 5.1): geometry never reaches the sim and the sim never sees geometry.
val adaptiveWallSelfTest = tasks.register<Exec>("adaptiveWallSelfTest") {
    group = "verification"
    description = "Proves the adaptive-wall scanner catches each kind of violation"
    workingDir = rootDir
    commandLine("bash", "tools/check-adaptive-deps.sh", "--selftest")
}
val adaptiveWall = tasks.register<Exec>("adaptiveWall") {
    group = "verification"
    description = "adaptive/** must not use the sim, replay or engine; the sim side must not use adaptive/**"
    workingDir = rootDir
    commandLine("bash", "tools/check-adaptive-deps.sh")
    mustRunAfter(adaptiveWallSelfTest)
}

// The Phase 4 walls: money, integrity and boards code never sees the sim, and the sim never sees them (tools/check-walls.sh).
val wallsSelfTest = tasks.register<Exec>("wallsSelfTest") {
    group = "verification"
    description = "Proves the Phase 4 wall scanner catches each kind of violation"
    workingDir = rootDir
    commandLine("bash", "tools/check-walls.sh", "--selftest")
}
val walls = tasks.register<Exec>("walls") {
    group = "verification"
    description = "monetization/integrity/boards/backend module boundaries"
    workingDir = rootDir
    commandLine("bash", "tools/check-walls.sh")
    mustRunAfter(wallsSelfTest)
}

// One-shot CI entry point for everything that does not need an Android SDK.
tasks.register("verifySim") {
    group = "verification"
    description = "Forbidden-API scan, walls, version gate, every JVM suite (sim, layout, HUD, Split-Orbit, host, policy, wire, integrity, monetization, boards, validator, boards backend, server), golden vectors."
    dependsOn(
        ":core:sim-core:forbiddenApi",
        ":core:sim-core:versionGate",
        ":core:sim-core:selfTest",
        ":engine:loop:selfTest",
        ":adaptive:layout:selfTest",
        ":feature:hudcore:selfTest",
        ":feature:splitorbit:selfTest",
        ":engine:host:selfTest",
        ":core:policy:selfTest",
        ":core:wire:selfTest",
        ":integrity:core:selfTest",
        ":monetization:core:selfTest",
        ":boards:core:selfTest",
        ":backend:validator:selfTest",
        ":backend:boards:selfTest",
        ":backend:server:selfTest",
        adaptiveWallSelfTest,
        adaptiveWall,
        wallsSelfTest,
        walls,
        ":tools:golden:integrationTest",
        ":tools:golden:verifyGolden",
    )
}
