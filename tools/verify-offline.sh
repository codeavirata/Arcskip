#!/usr/bin/env bash
# Builds and tests everything that does not need the Android SDK, using only the Kotlin compiler jars that ship
# inside a Gradle distribution (no network, no plugin downloads). Use it on a machine where the Gradle build is
# not available, or as an independent cross-check of the Gradle build.
#
#   tools/verify-offline.sh [--android-typecheck]
#
# Finds the Kotlin compiler in $GRADLE_HOME/lib (or next to the `gradle` on PATH).
set -u
cd "$(dirname "$0")/.."
ROOT="$(pwd)"

if [ -n "${GRADLE_HOME:-}" ]; then L="$GRADLE_HOME/lib"
elif command -v gradle >/dev/null 2>&1; then L="$(dirname "$(readlink -f "$(command -v gradle)")")/../lib"
else L=/opt/gradle/lib; fi
STD="$(ls "$L"/kotlin-stdlib-2*.jar 2>/dev/null | grep -v -E 'jdk|common' | head -1)"
[ -n "$STD" ] || { echo "kotlin-stdlib not found under $L (set GRADLE_HOME)"; exit 2; }
CP="$(ls "$L"/kotlin-compiler-embeddable-*.jar "$STD" "$L"/kotlin-script-runtime-*.jar "$L"/kotlin-reflect-*.jar \
  "$L"/kotlin-daemon-embeddable-*.jar "$L"/trove4j-*.jar "$L"/annotations-*.jar "$L"/kotlinx-coroutines-core-jvm-*.jar 2>/dev/null | tr '\n' ':')"
OUT="${OUT:-$(mktemp -d)}"
trap '[ -z "${KEEP_OUT:-}" ] && rm -rf "$OUT"' EXIT

kc() { # outdir extra-classpath sources...
  local out="$1" extra="$2"; shift 2
  mkdir -p "$out"
  java -cp "$CP" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -nowarn -cp "$STD:$extra" -d "$out" "$@" 2>&1 | grep -v -E '^Picked up|^warning:' 
  return "${PIPESTATUS[0]}"
}
src() { find "$@" -name '*.kt' | LC_ALL=C sort; }
fail=0
step() { printf '\n== %s\n' "$1"; }
run() { java -cp "$1" "$2" "${@:3}" 2>&1 | grep -v '^Picked up'; return "${PIPESTATUS[0]}"; }

step "compile"
kc "$OUT/sim"     ""                         $(src core/sim-core/src/main) || fail=1
kc "$OUT/replay"  "$OUT/sim"                 $(src core/replay/src/main) || fail=1
kc "$OUT/loop"    "$OUT/sim"                 $(src engine/loop/src/main) || fail=1
kc "$OUT/testkit" ""                         $(src tools/testkit/src/main) || fail=1
kc "$OUT/golden"  "$OUT/sim:$OUT/replay"     $(src tools/golden/src/main) || fail=1
kc "$OUT/simtest" "$OUT/sim:$OUT/testkit"    $(src core/sim-core/src/test) || fail=1
kc "$OUT/looptest" "$OUT/sim:$OUT/testkit:$OUT/loop" $(src engine/loop/src/test) || fail=1
kc "$OUT/inttest" "$OUT/sim:$OUT/replay:$OUT/loop:$OUT/testkit:$OUT/golden" $(src tools/golden/src/test) || fail=1
# adaptive/layout is compiled with an EMPTY classpath on purpose: it cannot see the sim, so geometry cannot leak into physics.
kc "$OUT/layout"  ""                         $(src adaptive/layout/src/main) || fail=1
kc "$OUT/hudcore" "$OUT/sim"                 $(src feature/hudcore/src/main) || fail=1
kc "$OUT/duel"    "$OUT/sim:$OUT/loop"       $(src feature/splitorbit/src/main) || fail=1
kc "$OUT/host"    "$OUT/sim:$OUT/replay:$OUT/loop:$OUT/layout:$OUT/duel" $(src engine/host/src/main) || fail=1
kc "$OUT/hosttest" "$OUT/sim:$OUT/replay:$OUT/loop:$OUT/layout:$OUT/duel:$OUT/host:$OUT/testkit:$OUT/golden" $(src engine/host/src/test) || fail=1
kc "$OUT/layouttest" "$OUT/layout:$OUT/testkit" $(src adaptive/layout/src/test) || fail=1
kc "$OUT/hudtest" "$OUT/sim:$OUT/testkit:$OUT/hudcore" $(src feature/hudcore/src/test) || fail=1
kc "$OUT/dueltest" "$OUT/sim:$OUT/replay:$OUT/loop:$OUT/testkit:$OUT/golden:$OUT/duel" $(src feature/splitorbit/src/test) || fail=1
# Phase 4. The pure client modules see nothing but their own dependencies; the server sees the validator and the boards backend.
kc "$OUT/policy"  ""                         $(src core/policy/src/main) || fail=1
kc "$OUT/wire"    ""                         $(src core/wire/src/main) || fail=1
kc "$OUT/integ"   ""                         $(src integrity/core/src/main) || fail=1
kc "$OUT/mon"     "$OUT/policy"              $(src monetization/core/src/main) || fail=1
kc "$OUT/boards"  "$OUT/wire:$OUT/integ"     $(src boards/core/src/main) || fail=1
kc "$OUT/validator" "$OUT/sim:$OUT/replay:$OUT/wire" $(src backend/validator/src/main) || fail=1
kc "$OUT/bboards" "$OUT/wire"                $(src backend/boards/src/main) || fail=1
kc "$OUT/server"  "$OUT/validator:$OUT/bboards:$OUT/wire:$OUT/sim:$OUT/replay" $(src backend/server/src/main) || fail=1
kc "$OUT/policytest"    "$OUT/policy:$OUT/testkit"                $(src core/policy/src/test) || fail=1
kc "$OUT/wiretest"      "$OUT/wire:$OUT/testkit"                  $(src core/wire/src/test) || fail=1
kc "$OUT/integtest"     "$OUT/integ:$OUT/testkit"                 $(src integrity/core/src/test) || fail=1
kc "$OUT/montest"       "$OUT/mon:$OUT/policy:$OUT/testkit"       $(src monetization/core/src/test) || fail=1
kc "$OUT/boardstest"    "$OUT/boards:$OUT/wire:$OUT/integ:$OUT/testkit" $(src boards/core/src/test) || fail=1
kc "$OUT/validatortest" "$OUT/validator:$OUT/sim:$OUT/replay:$OUT/wire:$OUT/testkit:$OUT/golden" $(src backend/validator/src/test) || fail=1
kc "$OUT/bboardstest"   "$OUT/bboards:$OUT/wire:$OUT/testkit"     $(src backend/boards/src/test) || fail=1
SRVCP="$OUT/server:$OUT/validator:$OUT/bboards:$OUT/wire:$OUT/sim:$OUT/replay:$OUT/boards:$OUT/integ:$OUT/mon:$OUT/policy:$OUT/testkit:$OUT/golden"
kc "$OUT/servertest"    "$SRVCP"                                   $(src backend/server/src/test) || fail=1
[ $fail -eq 0 ] && echo "compiled 32 source sets"

if [ "${1:-}" = "--android-typecheck" ]; then
  step "android adapters, renderer and HUD type-check (against hand-written stubs; the screens in app/ are compiled for real only by the Gradle build)"
  kc "$OUT/android" "$OUT/sim:$OUT/replay:$OUT/loop:$OUT/layout:$OUT/hudcore:$OUT/duel:$OUT/host:$OUT/policy:$OUT/mon:$OUT/wire:$OUT/integ:$OUT/boards" $(find tools/android-stubs/java -name '*.java' | LC_ALL=C sort) $(src tools/android-stubs) \
    $(src adaptive/posture/src monetization/android/src integrity/android/src boards/android/src engine/render/src/main feature/hud/src/main) || fail=1
  [ $fail -eq 0 ] && echo "ok"
  step "app screens (app/.../ui) type-check against the same stubs (the rest of app/ is compiled for real only by the Gradle build)"
  kc "$OUT/appui" "$OUT/sim:$OUT/replay:$OUT/loop:$OUT/layout:$OUT/hudcore:$OUT/duel:$OUT/host:$OUT/policy:$OUT/mon:$OUT/wire:$OUT/integ:$OUT/boards:$OUT/android" $(find tools/android-stubs/java -name '*.java' | LC_ALL=C sort) $(src app/src/main/kotlin/app/arcskip/ui) || fail=1
  [ $fail -eq 0 ] && echo "ok"
fi

if [ $fail -ne 0 ]; then echo; echo "COMPILE FAILED"; exit 1; fi
RT="$STD"

step "forbidden-API scanner self-test"; tools/check-forbidden-api.sh --selftest > /tmp/fa_self.$$ 2>&1 || { cat /tmp/fa_self.$$; fail=1; }; grep -c caught /tmp/fa_self.$$ | sed 's/$/ banned constructs detected/'; rm -f /tmp/fa_self.$$
step "forbidden-API scan of sim-core"; tools/check-forbidden-api.sh || fail=1
step "version gate"; tools/version-gate.sh || fail=1
step "sim-core unit tests"; run "$OUT/simtest:$OUT/testkit:$OUT/sim:$RT" app.arcskip.sim.SimUnitTestsKt | grep -v '^  ok' ; [ "${PIPESTATUS[0]}" -eq 0 ] || fail=1
step "engine loop tests"; run "$OUT/looptest:$OUT/loop:$OUT/testkit:$OUT/sim:$RT" app.arcskip.engine.loop.LoopTestsKt | grep -v '^  ok'; [ "${PIPESTATUS[0]}" -eq 0 ] || fail=1
step "integration tests"; run "$OUT/inttest:$OUT/golden:$OUT/replay:$OUT/loop:$OUT/testkit:$OUT/sim:$RT" app.arcskip.tools.IntegrationTestsKt tools/golden/vectors.golden | grep -v '^  ok'; [ "${PIPESTATUS[0]}" -eq 0 ] || fail=1
step "adaptive layout tests"; run "$OUT/layouttest:$OUT/layout:$OUT/testkit:$RT" app.arcskip.adaptive.LayoutTestsKt | grep -v '^  ok'; [ "${PIPESTATUS[0]}" -eq 0 ] || fail=1
step "hud math tests"; run "$OUT/hudtest:$OUT/hudcore:$OUT/sim:$OUT/testkit:$RT" app.arcskip.hud.HudTestsKt | grep -v '^  ok'; [ "${PIPESTATUS[0]}" -eq 0 ] || fail=1
step "tutorial tests"; run "$OUT/hudtest:$OUT/hudcore:$OUT/sim:$OUT/testkit:$RT" app.arcskip.hud.TutorialTestsKt | grep -v '^  ok'; [ "${PIPESTATUS[0]}" -eq 0 ] || fail=1
step "split-orbit tests"; run "$OUT/dueltest:$OUT/duel:$OUT/golden:$OUT/replay:$OUT/loop:$OUT/testkit:$OUT/sim:$RT" app.arcskip.duel.DuelTestsKt | grep -v '^  ok'; [ "${PIPESTATUS[0]}" -eq 0 ] || fail=1
step "audio synth check"; kc "$OUT/audio" "" engine/render/src/main/kotlin/app/arcskip/engine/render/AudioSynth.kt tools/audiocheck/AudioCheck.kt && java -cp "$OUT/audio:$RT" app.arcskip.tools.AudioCheckKt 2>&1 | grep -v -E "^Picked up|^(menu|play|sfx|over|music|all)"; [ "${PIPESTATUS[0]}" -eq 0 ] || fail=1
step "game host tests"; run "$OUT/hosttest:$OUT/host:$OUT/duel:$OUT/layout:$OUT/golden:$OUT/replay:$OUT/loop:$OUT/testkit:$OUT/sim:$RT" app.arcskip.engine.host.HostTestsKt | grep -v '^  ok'; [ "${PIPESTATUS[0]}" -eq 0 ] || fail=1
step "policy tests"; run "$OUT/policytest:$OUT/policy:$OUT/testkit:$RT" app.arcskip.policy.PolicyTestsKt | grep -v '^  ok'; [ "${PIPESTATUS[0]}" -eq 0 ] || fail=1
step "wire format tests"; run "$OUT/wiretest:$OUT/wire:$OUT/testkit:$RT" app.arcskip.wire.WireTestsKt | grep -v '^  ok'; [ "${PIPESTATUS[0]}" -eq 0 ] || fail=1
step "integrity client tests"; run "$OUT/integtest:$OUT/integ:$OUT/testkit:$RT" app.arcskip.integrity.IntegrityTestsKt | grep -v '^  ok'; [ "${PIPESTATUS[0]}" -eq 0 ] || fail=1
step "monetization tests"; run "$OUT/montest:$OUT/mon:$OUT/policy:$OUT/testkit:$RT" app.arcskip.monetization.MonetizationTestsKt | grep -v '^  ok'; [ "${PIPESTATUS[0]}" -eq 0 ] || fail=1
step "boards client tests"; run "$OUT/boardstest:$OUT/boards:$OUT/wire:$OUT/integ:$OUT/testkit:$RT" app.arcskip.boards.BoardsTestsKt | grep -v '^  ok'; [ "${PIPESTATUS[0]}" -eq 0 ] || fail=1
step "replay validator tests"; run "$OUT/validatortest:$OUT/validator:$OUT/golden:$OUT/replay:$OUT/sim:$OUT/wire:$OUT/testkit:$RT" app.arcskip.backend.ValidatorTestsKt | grep -v '^  ok'; [ "${PIPESTATUS[0]}" -eq 0 ] || fail=1
step "boards backend tests"; run "$OUT/bboardstest:$OUT/bboards:$OUT/wire:$OUT/testkit:$RT" app.arcskip.backend.boards.BoardsBackendTestsKt | grep -v '^  ok'; [ "${PIPESTATUS[0]}" -eq 0 ] || fail=1
step "server tests (real HTTP, real phone code)"; run "$OUT/servertest:$SRVCP:$RT" app.arcskip.backend.server.ServerTestsKt | grep -v '^  ok'; [ "${PIPESTATUS[0]}" -eq 0 ] || fail=1
step "phase 4 wall self-test"; tools/check-walls.sh --selftest > /tmp/pw_self.$$ 2>&1 || { cat /tmp/pw_self.$$; fail=1; }; tail -1 /tmp/pw_self.$$; rm -f /tmp/pw_self.$$
step "phase 4 walls (money, integrity, boards and backend never see the sim)"; tools/check-walls.sh || fail=1
step "adaptive wall self-test"; tools/check-adaptive-deps.sh --selftest > /tmp/aw_self.$$ 2>&1 || { cat /tmp/aw_self.$$; fail=1; }; tail -1 /tmp/aw_self.$$; rm -f /tmp/aw_self.$$
step "adaptive wall (adaptive never sees the sim, the sim never sees adaptive)"; tools/check-adaptive-deps.sh || fail=1
step "golden vectors (fresh JVM)"; run "$OUT/golden:$OUT/replay:$OUT/sim:$RT" app.arcskip.tools.GoldenTool verify tools/golden/vectors.golden; [ "${PIPESTATUS[0]}" -eq 0 ] || fail=1

echo
if [ $fail -eq 0 ]; then echo "ALL CHECKS PASSED"; else echo "SOME CHECKS FAILED"; fi
exit $fail
