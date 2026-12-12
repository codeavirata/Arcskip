#!/usr/bin/env bash
# Type-checks app/src/main/kotlin/app/arcskip/ui against the stubs in tools/android-stubs (dev-only, offline).
# Run engine/render/preview/build-classes.sh first (it produces /tmp/aout). A green run proves the screens are well-formed Kotlin and consistent
# with the stubs, not that every call matches the real Android SDK. Build with Gradle for that.
cd /home/claude/arcskip-repo
L=/opt/gradle/lib
STD="$(ls $L/kotlin-stdlib-2*.jar | grep -v -E 'jdk|common' | head -1)"
CP="$(ls $L/kotlin-compiler-embeddable-*.jar "$STD" $L/kotlin-script-runtime-*.jar $L/kotlin-reflect-*.jar $L/kotlin-daemon-embeddable-*.jar $L/trove4j-*.jar $L/annotations-*.jar $L/kotlinx-coroutines-core-jvm-*.jar 2>/dev/null | tr '\n' ':')"
OUT=/tmp/aout
ALL="$OUT/sim:$OUT/replay:$OUT/loop:$OUT/layout:$OUT/hudcore:$OUT/duel:$OUT/host:$OUT/policy:$OUT/mon:$OUT/wire:$OUT/integ:$OUT/boards:$OUT/android"
rm -rf $OUT/appui; mkdir -p $OUT/appui
java -cp "$CP" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -nowarn -cp "$STD:$ALL" -d $OUT/appui $(find tools/android-stubs/java -name '*.java' | LC_ALL=C sort) $(find app/src/main/kotlin/app/arcskip/ui -name '*.kt' | LC_ALL=C sort) 2>&1 | grep -v -E '^Picked up|^warning:'
echo "ui rc=${PIPESTATUS[0]}"
