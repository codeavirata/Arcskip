plugins {
    alias(libs.plugins.kotlin.jvm)
}

java { toolchain { languageVersion.set(JavaLanguageVersion.of(17)) } }

dependencies {
    api(project(":core:sim-core"))
    api(project(":core:replay"))
    implementation(project(":engine:loop"))
    testImplementation(project(":tools:testkit"))
}

tasks.test { enabled = false }

val goldenFile = layout.projectDirectory.file("vectors.golden").asFile.absolutePath

val integrationTest by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "Bot coverage, replay codec and verifier, engine loop end-to-end, zero-allocation"
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("app.arcskip.tools.IntegrationTestsKt")
    args(goldenFile)
}

val verifyGolden by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "Re-run every golden vector; run the same on ARM64 devices and x86_64 emulators"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("app.arcskip.tools.GoldenTool")
    args("verify", goldenFile)
}

val generateGolden by tasks.registering(JavaExec::class) {
    group = "maintenance"
    description = "Regenerate vectors.golden (only together with a SIM_VERSION bump)"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("app.arcskip.tools.GoldenTool")
    args("generate", goldenFile)
}

tasks.check { dependsOn(integrationTest, verifyGolden) }
