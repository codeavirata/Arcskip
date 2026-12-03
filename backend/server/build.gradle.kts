plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}

java { toolchain { languageVersion.set(JavaLanguageVersion.of(17)) } }

// Wires the validator, the boards and the HTTP surface. JDK only: com.sun.net.httpserver, java.net.http, java.security.
dependencies {
    api(project(":backend:validator"))
    api(project(":backend:boards"))
    testImplementation(project(":tools:testkit"))
    testImplementation(project(":tools:golden"))
    // contract tests run the real phone-side code against this server
    testImplementation(project(":boards:core"))
    testImplementation(project(":integrity:core"))
    testImplementation(project(":monetization:core"))
}

application { mainClass.set("app.arcskip.backend.server.MainKt") }

tasks.test { enabled = false }

val selfTest by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "Runs the server suite: HTTP round trips and the phone-to-server contract (no JUnit)."
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("app.arcskip.backend.server.ServerTestsKt")
}
tasks.check { dependsOn(selfTest) }
