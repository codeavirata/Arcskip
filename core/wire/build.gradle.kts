plugins {
    alias(libs.plugins.kotlin.jvm)
}

// Pure JVM, no dependencies: what the phone and the servers both parse (JSON, receipt tags, request hash, run ids, manifests).
java { toolchain { languageVersion.set(JavaLanguageVersion.of(17)) } }

dependencies {
    testImplementation(project(":tools:testkit"))
}

tasks.test { enabled = false }

val selfTest by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "Wire format tests (no JUnit)."
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("app.arcskip.wire.WireTestsKt")
}
tasks.check { dependsOn(selfTest) }
