plugins {
    alias(libs.plugins.kotlin.jvm)
}

// Pure JVM: upload outbox and worker, HTTP transport, sign-in session manager, run recorder. Sees the wire format and the integrity client only; never the sim.
// The Play Games adapter is :boards:android.
java { toolchain { languageVersion.set(JavaLanguageVersion.of(17)) } }

dependencies {
    api(project(":core:wire"))
    api(project(":integrity:core"))
    testImplementation(project(":tools:testkit"))
}

tasks.test { enabled = false }

val selfTest by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "Outbox, worker, transport and session tests (no JUnit)."
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("app.arcskip.boards.BoardsTestsKt")
}
tasks.check { dependsOn(selfTest) }
