#!/usr/bin/env bash
# Fast compile + run of the hudcore tests (HUD math and the tutorial) against a real Sim. No Android needed. ~40 s.
cd "$(dirname "$0")/../../.."
L=/opt/gradle/lib
STD="$(ls $L/kotlin-stdlib-2*.jar | grep -v -E 'jdk|common' | head -1)"
CP="$(ls $L/kotlin-compiler-embeddable-*.jar "$STD" $L/kotlin-script-runtime-*.jar $L/kotlin-reflect-*.jar $L/kotlin-daemon-embeddable-*.jar $L/trove4j-*.jar $L/annotations-*.jar $L/kotlinx-coroutines-core-jvm-*.jar 2>/dev/null | tr '\n' ':')"
OUT=/tmp/ttout; rm -rf $OUT; mkdir -p $OUT
kc() { out=$1; extra=$2; shift 2; java -cp "$CP" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -nowarn -cp "$STD:$extra" -d $out "$@" 2>&1 | grep -v -E '^Picked up|^warning:'; return ${PIPESTATUS[0]}; }
src() { find "$@" -name '*.kt' | LC_ALL=C sort; }
kc $OUT/sim "" $(src core/sim-core/src/main) || exit 1
kc $OUT/testkit "" $(src tools/testkit/src/main) || exit 1
kc $OUT/hudcore "$OUT/sim" $(src feature/hudcore/src/main) || exit 1
kc $OUT/hudtest "$OUT/sim:$OUT/testkit:$OUT/hudcore" $(src feature/hudcore/src/test) || exit 1
CPR="$OUT/hudtest:$OUT/hudcore:$OUT/sim:$OUT/testkit:$STD"
java -cp "$CPR" app.arcskip.hud.HudTestsKt 2>&1 | grep -v '^  ok' | tail -20
java -cp "$CPR" app.arcskip.hud.TutorialTestsKt 2>&1 | grep -v '^  ok' | tail -40
