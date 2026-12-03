plugins {
    alias(libs.plugins.kotlin.jvm)
}

// Pure JVM: everything the game thread decides each frame (commands, plan swaps, pause and countdown, run lifecycle,
// Solo/Split-Orbit switching) with no Android in sight, so it is tested on a desktop. The Android view only draws it.
java { toolchain { languageVersion.set(JavaLanguageVersion.of(17)) } }

dependencies {
    api(project(":core:sim-core"))
    api(project(":core:replay"))
    api(project(":engine:loop"))
    api(project(":adaptive:layout"))
    api(project(":feature:splitorbit"))
    testImplementation(project(":tools:testkit"))
    testImplementation(project(":tools:golden"))
}

tasks.test { enabled = false }

val selfTest by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "GameHost: pause and countdown on fold, host loss, mode switching, run lifecycle, input, zero allocation"
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("app.arcskip.engine.host.HostTestsKt")
}

tasks.check { dependsOn(selfTest) }
