plugins {
    alias(libs.plugins.kotlin.jvm)
}

// FixedStepRunner and TapLatch have no Android imports on purpose, so they are testable on a plain JVM.
java { toolchain { languageVersion.set(JavaLanguageVersion.of(17)) } }

dependencies {
    api(project(":core:sim-core"))
    testImplementation(project(":tools:testkit"))
}

tasks.test { enabled = false }

val selfTest by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "FixedStepRunner and TapLatch tests"
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("app.arcskip.engine.loop.LoopTestsKt")
}

tasks.check { dependsOn(selfTest) }
