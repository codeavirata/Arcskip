cd /home/claude/arcskip-repo
MAIN="${1:-Preview}"; shift 2>/dev/null
L=/opt/gradle/lib; STD="$(ls $L/kotlin-stdlib-2*.jar | grep -v -E 'jdk|common' | head -1)"; CP="$(ls $L/kotlin-compiler-embeddable-*.jar "$STD" $L/kotlin-script-runtime-*.jar $L/kotlin-reflect-*.jar $L/kotlin-daemon-embeddable-*.jar $L/trove4j-*.jar $L/annotations-*.jar $L/kotlinx-coroutines-core-jvm-*.jar 2>/dev/null | tr '\n' ':')"
src() { find "$@" -name '*.kt' | LC_ALL=C sort; }
DEPS="/tmp/aout/sim:/tmp/aout/loop:/tmp/aout/layout:/tmp/aout/duel:/tmp/aout/hudcore:/tmp/aout/host:/tmp/aout/replay"
rm -rf /tmp/shim/aout /tmp/shim/out; mkdir -p /tmp/shim/aout /tmp/shim/out
STUBS="$(find tools/android-stubs/java -name '*.java' | LC_ALL=C sort) $(src tools/android-stubs | grep -v "GraphicsStubs.kt\|DrawableStubs2.kt")"
java -cp "$CP" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -nowarn -cp "$STD:$DEPS:/tmp/aout/host:/tmp/aout/duel:/tmp/aout/hudcore:/tmp/aout/policy:/tmp/aout/mon:/tmp/aout/wire:/tmp/aout/integ:/tmp/aout/boards:/tmp/aout/replay" -d /tmp/shim/aout $STUBS engine/render/preview/Graphics.kt engine/render/preview/Drawable.kt $(src adaptive/posture/src monetization/android/src integrity/android/src boards/android/src engine/render/src/main feature/hud/src/main) 2>&1 | grep -v "^Picked up\|^warning:"
java -cp "$CP" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -nowarn -cp "$STD:$DEPS:/tmp/shim/aout" -d /tmp/shim/out engine/render/preview/$MAIN.kt 2>&1 | grep -v "^Picked up\|^warning:"
java -Djava.awt.headless=true -cp "$STD:$DEPS:/tmp/shim/aout:/tmp/shim/out" ${MAIN}Kt "$@" 2>&1 | grep -v "^Picked up\|^_JAVA\|^Picked"
