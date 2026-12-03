plugins {
    alias(libs.plugins.kotlin.jvm)
}

// Leaderboards, rival ghosts, weekly league and the Play Games audit over a Redis-shaped port. Knows only the wire format.
java { toolchain { languageVersion.set(JavaLanguageVersion.of(17)) } }

dependencies {
    api(project(":core:wire"))
    testImplementation(project(":tools:testkit"))
}

tasks.test { enabled = false }

val selfTest by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "Boards backend tests (no JUnit)."
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("app.arcskip.backend.boards.BoardsBackendTestsKt")
}
tasks.check { dependsOn(selfTest) }
