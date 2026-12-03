#!/usr/bin/env bash
# CI guardrail for the fairness lock (design doc 5.1): the screen must never reach the physics, and the physics
# must never learn about the screen. Checked in both directions, on sources and on Gradle dependencies.
#
#   1. adaptive/**       no import or use of app.arcskip.{sim,replay,engine,duel,hud,tools}, no project(":core|engine|
#                        feature|tools|app") dependency (":tools:testkit" is allowed for tests only);
#   2. adaptive/layout   pure JVM: no android / androidx imports at all;
#   3. the sim side      core/**, engine/loop, feature/hudcore, feature/splitorbit, tools/** must not use
#                        app.arcskip.adaptive or depend on a ":adaptive:" project.
#
#   tools/check-adaptive-deps.sh              scan the repository
#   tools/check-adaptive-deps.sh --selftest   prove the scanner catches each kind of violation
set -u
cd "$(dirname "$0")/.." || exit 2

# kotlin files of a directory, comments skipped (whole-line comments and KDoc lines)
code_lines() { grep -nE -v '^[[:space:]]*(//|/\*|\*)' "$1" || true; }

scan() {
  local root="$1" bad=0 f hits
  local sim_pkgs='app\.arcskip\.(sim|replay|engine|duel|hud|tools)\b'

  if [ -d "$root/adaptive" ]; then
    while IFS= read -r f; do
      hits="$(code_lines "$f" | grep -E "$sim_pkgs" || true)"
      [ -n "$hits" ] && { while IFS= read -r h; do echo "ADAPTIVE SEES SIM  $f:$h"; bad=$((bad + 1)); done <<< "$hits"; }
    done < <(find "$root/adaptive" -name '*.kt' -not -path '*/build/*' | LC_ALL=C sort)

    while IFS= read -r f; do
      hits="$(code_lines "$f" | grep -E '^[0-9]+:[[:space:]]*import[[:space:]]+(android|androidx|dalvik)\.' || true)"
      [ -n "$hits" ] && { while IFS= read -r h; do echo "LAYOUT NOT PURE    $f:$h"; bad=$((bad + 1)); done <<< "$hits"; }
    done < <(find "$root/adaptive/layout" -name '*.kt' -not -path '*/build/*' 2>/dev/null | LC_ALL=C sort)

    while IFS= read -r f; do
      hits="$(grep -nE 'project\(":(core|engine|feature|tools|app)' "$f" | grep -v -E 'testImplementation\(project\(":tools:testkit"\)\)' || true)"
      [ -n "$hits" ] && { while IFS= read -r h; do echo "ADAPTIVE DEPENDS   $f:$h"; bad=$((bad + 1)); done <<< "$hits"; }
    done < <(find "$root/adaptive" -name 'build.gradle.kts' -not -path '*/build/*' | LC_ALL=C sort)
  fi

  local dirs=() d
  for d in core engine/loop feature/hudcore feature/splitorbit tools; do [ -d "$root/$d" ] && dirs+=("$root/$d"); done
  if [ ${#dirs[@]} -gt 0 ]; then
    while IFS= read -r f; do
      hits="$(code_lines "$f" | grep -E 'app\.arcskip\.adaptive\b' || true)"
      [ -n "$hits" ] && { while IFS= read -r h; do echo "SIM SEES ADAPTIVE  $f:$h"; bad=$((bad + 1)); done <<< "$hits"; }
    done < <(find "${dirs[@]}" -name '*.kt' -not -path '*/build/*' -not -path '*/android-stubs/*' | LC_ALL=C sort)
    while IFS= read -r f; do
      hits="$(grep -nE 'project\(":adaptive' "$f" || true)"
      [ -n "$hits" ] && { while IFS= read -r h; do echo "SIM DEPENDS ADAPT  $f:$h"; bad=$((bad + 1)); done <<< "$hits"; }
    done < <(find "${dirs[@]}" -name 'build.gradle.kts' -not -path '*/build/*' | LC_ALL=C sort)
  fi
  return $bad
}

selftest() {
  local t ok=0 total=0
  t="$(mktemp -d)"; trap 'rm -rf "$t"' RETURN
  mk() { mkdir -p "$t/$(dirname "$1")"; printf '%s\n' "$2" > "$t/$1"; }
  expect() { # name expected-substring
    total=$((total + 1))
    local out; out="$(scan "$t" 2>&1)"
    if printf '%s' "$out" | grep -q -- "$2"; then echo "  caught  $1"; ok=$((ok + 1)); else echo "  MISSED  $1"; fi
  }
  mk adaptive/layout/src/A.kt 'package app.arcskip.adaptive
// import app.arcskip.sim.Sim  (a comment is fine)
class A'
  mk adaptive/layout/build.gradle.kts 'dependencies { testImplementation(project(":tools:testkit")) }'
  mk core/sim-core/src/S.kt 'package app.arcskip.sim
class S'
  mk core/sim-core/build.gradle.kts 'dependencies { }'
  total=$((total + 1)); if scan "$t" >/dev/null 2>&1; then echo "  clean   a compliant tree passes"; ok=$((ok + 1)); else echo "  FALSE ALARM on a compliant tree"; fi

  mk adaptive/layout/src/B.kt 'package app.arcskip.adaptive
import app.arcskip.sim.Sim'
  expect "adaptive imports the sim" "ADAPTIVE SEES SIM"; rm "$t/adaptive/layout/src/B.kt"
  mk adaptive/layout/src/C.kt 'package app.arcskip.adaptive
val x = app.arcskip.replay.Seeds.freeId(1L)'
  expect "adaptive uses the replay by qualified name" "ADAPTIVE SEES SIM"; rm "$t/adaptive/layout/src/C.kt"
  mk adaptive/layout/src/D.kt 'package app.arcskip.adaptive
import android.graphics.Rect'
  expect "layout imports android" "LAYOUT NOT PURE"; rm "$t/adaptive/layout/src/D.kt"
  mk adaptive/posture/src/E.kt 'package app.arcskip.adaptive.posture
import android.view.View
class E'
  total=$((total + 1)); if ! scan "$t" 2>&1 | grep -q "posture/src/E.kt"; then echo "  clean   posture may import android"; ok=$((ok + 1)); else echo "  FALSE ALARM: posture importing android"; fi
  rm "$t/adaptive/posture/src/E.kt"
  mk adaptive/posture/build.gradle.kts 'dependencies { api(project(":engine:loop")) }'
  expect "adaptive depends on engine" "ADAPTIVE DEPENDS"; rm "$t/adaptive/posture/build.gradle.kts"
  mk adaptive/layout/build.gradle.kts 'dependencies { implementation(project(":core:sim-core")) }'
  expect "layout depends on sim-core" "ADAPTIVE DEPENDS"
  mk adaptive/layout/build.gradle.kts 'dependencies { testImplementation(project(":tools:testkit")) }'
  mk core/sim-core/src/F.kt 'package app.arcskip.sim
import app.arcskip.adaptive.Logical'
  expect "sim imports adaptive" "SIM SEES ADAPTIVE"; rm "$t/core/sim-core/src/F.kt"
  mk feature/splitorbit/build.gradle.kts 'dependencies { api(project(":adaptive:layout")) }'
  expect "duel module depends on adaptive" "SIM DEPENDS ADAPT"
  echo "$ok of $total checks behaved"
  [ "$ok" -eq "$total" ]
}

if [ "${1:-}" = "--selftest" ]; then selftest; exit $?; fi
scan "."; n=$?
if [ "$n" -eq 0 ]; then echo "adaptive wall: clean (adaptive/** never sees the sim, the sim never sees adaptive)"; exit 0; fi
echo "adaptive wall: $n violation(s)"; exit 1
