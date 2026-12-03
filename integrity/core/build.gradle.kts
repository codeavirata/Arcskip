plugins {
    alias(libs.plugins.kotlin.jvm)
}

// Pure JVM, no dependencies: the Play Integrity client lifecycle behind a blocking port. The Android adapter is :integrity:android.
java { toolchain { languageVersion.set(JavaLanguageVersion.of(17)) } }

dependencies {
    testImplementation(project(":tools:testkit"))
}

tasks.test { enabled = false }

val selfTest by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "Integrity client tests (no JUnit)."
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("app.arcskip.integrity.IntegrityTestsKt")
}
tasks.check { dependsOn(selfTest) }
