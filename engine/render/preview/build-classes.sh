#!/usr/bin/env bash
cd /home/claude/arcskip-repo
L=/opt/gradle/lib
STD="$(ls $L/kotlin-stdlib-2*.jar | grep -v -E 'jdk|common' | head -1)"
CP="$(ls $L/kotlin-compiler-embeddable-*.jar "$STD" $L/kotlin-script-runtime-*.jar $L/kotlin-reflect-*.jar $L/kotlin-daemon-embeddable-*.jar $L/trove4j-*.jar $L/annotations-*.jar $L/kotlinx-coroutines-core-jvm-*.jar 2>/dev/null | tr '\n' ':')"
OUT=/tmp/aout; rm -rf $OUT; mkdir -p $OUT
kc() { out=$1; extra=$2; shift 2; java -cp "$CP" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -nowarn -cp "$STD:$extra" -d $out "$@" 2>&1 | grep -v -E '^Picked up|^warning:'; return ${PIPESTATUS[0]}; }
src() { find "$@" -name '*.kt' | LC_ALL=C sort; }
kc $OUT/sim "" $(src core/sim-core/src/main)
kc $OUT/replay $OUT/sim $(src core/replay/src/main)
kc $OUT/loop $OUT/sim $(src engine/loop/src/main)
kc $OUT/layout "" $(src adaptive/layout/src/main)
kc $OUT/hudcore $OUT/sim $(src feature/hudcore/src/main)
kc $OUT/duel $OUT/sim:$OUT/loop $(src feature/splitorbit/src/main)
kc $OUT/host $OUT/sim:$OUT/replay:$OUT/loop:$OUT/layout:$OUT/duel $(src engine/host/src/main)
kc $OUT/policy "" $(src core/policy/src/main)
kc $OUT/wire "" $(src core/wire/src/main)
kc $OUT/integ "" $(src integrity/core/src/main)
kc $OUT/mon $OUT/policy $(src monetization/core/src/main)
kc $OUT/boards $OUT/wire:$OUT/integ $(src boards/core/src/main)
echo "== android"
# the Java stubs (View, ViewGroup, the widgets) are only read for symbols: kotlinc resolves against them, nothing is compiled from them
JSTUBS="$(find tools/android-stubs/java -name '*.java' | LC_ALL=C sort)"
kc $OUT/android "$OUT/sim:$OUT/replay:$OUT/loop:$OUT/layout:$OUT/hudcore:$OUT/duel:$OUT/host:$OUT/policy:$OUT/mon:$OUT/wire:$OUT/integ:$OUT/boards" $JSTUBS $(src tools/android-stubs) $(src adaptive/posture/src monetization/android/src integrity/android/src boards/android/src engine/render/src/main feature/hud/src/main)
echo "rc=$?"
