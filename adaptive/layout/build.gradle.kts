plugins {
    alias(libs.plugins.kotlin.jvm)
}

// Pure JVM, and on purpose it depends on nothing: not sim-core, not replay, not the engine. The fairness lock
// (design doc 5.1) is structural: geometry cannot leak into physics because this module cannot even see the sim.
// tools/check-adaptive-deps.sh fails the build if that ever changes.
java { toolchain { languageVersion.set(JavaLanguageVersion.of(17)) } }

dependencies {
    testImplementation(project(":tools:testkit"))
}

tasks.test { enabled = false }

val selfTest by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "LayoutPlanner, ViewTransform, HingeGuard fuzz, ResumeGate, TapRouter and KeyMap tests"
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("app.arcskip.adaptive.LayoutTestsKt")
}

tasks.check { dependsOn(selfTest) }
