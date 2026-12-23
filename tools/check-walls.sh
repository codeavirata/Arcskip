#!/usr/bin/env bash
# CI guardrail for the Phase 4 module walls (design doc section 3 and 6):
#   - money, integrity and board code never sees the sim, and the sim never sees them, so a purchase or an ad can never reach
#     the physics and the physics can never read an entitlement;
#   - the pure modules (policy, wire, *:core, backend/*) never import Android or an ad / billing / Play SDK;
#   - each module sees only the modules listed for it below, in Kotlin imports and in Gradle dependencies.
# Test sources are not scanned (a server test may drive the real phone code); Gradle `testImplementation` lines are skipped.
#
#   tools/check-walls.sh              scan the repository
#   tools/check-walls.sh --selftest   prove the scanner catches each kind of violation
set -u
cd "$(dirname "$0")/.." || exit 2

# module | package roots it may name (first segment after app.arcskip.) | Gradle projects it may use | pure (no Android/SDK)?
RULES='core/policy|policy||pure
core/wire|wire||pure
integrity/core|integrity||pure
monetization/core|monetization policy|:core:policy|pure
boards/core|boards wire integrity|:core:wire :integrity:core|pure
monetization/android|monetization policy|:core:policy :monetization:core|android
integrity/android|integrity|:integrity:core|android
boards/android|boards wire integrity|:boards:core :core:wire :integrity:core|android
backend/validator|backend sim replay wire|:core:sim-core :core:replay :core:wire|pure
backend/boards|backend wire|:core:wire|pure
backend/server|backend wire|:backend:validator :backend:boards :core:wire|pure'

# the other direction: these never name a Phase 4 package or project
SIM_SIDE='core/sim-core core/replay engine feature adaptive'
P4_PKGS='policy|wire|monetization|integrity|boards|backend'

code_lines() { grep -nE -v '^[[:space:]]*(//|/\*|\*)' "$1" || true; }

scan() {
  local root="$1" bad=0 f hits line mod pk pj kind segs allowed_pk allowed_pj
  while IFS='|' read -r mod pk pj kind; do
    [ -d "$root/$mod/src/main" ] || continue
    while IFS= read -r f; do
      # every app.arcskip.<segment> reference
      while IFS= read -r line; do
        segs="$(printf '%s\n' "$line" | grep -oE 'app\.arcskip\.[a-z]+' | sed 's/app\.arcskip\.//' | sort -u)"
        for s in $segs; do
          case " $pk " in *" $s "*) ;; *) echo "WALL IMPORT       $f:${line%%:*}: $mod may not use app.arcskip.$s"; bad=$((bad + 1));; esac
        done
      done < <(code_lines "$f" | grep -E 'app\.arcskip\.[a-z]+' || true)
      if [ "$kind" = "pure" ]; then
        hits="$(code_lines "$f" | grep -E '^[0-9]+:[[:space:]]*import[[:space:]]+(android|androidx|dalvik|com\.google\.android|com\.android\.billingclient)\.' || true)"
        [ -n "$hits" ] && { while IFS= read -r h; do echo "NOT PURE          $f:$h"; bad=$((bad + 1)); done <<< "$hits"; }
      fi
    done < <(find "$root/$mod/src/main" -name '*.kt' | LC_ALL=C sort)
    if [ -f "$root/$mod/build.gradle.kts" ]; then
      while IFS= read -r line; do
        line="$(printf '%s' "$line" | sed -E 's/testImplementation\(project\("[^"]*"\)\)//g')"
        for p in $(printf '%s\n' "$line" | grep -oE 'project\("[^"]+"\)' | sed 's/project("//; s/")//'); do
          case " $pj " in *" $p "*) ;; *) echo "WALL DEPENDENCY   $root/$mod/build.gradle.kts: $mod may not depend on $p"; bad=$((bad + 1));; esac
        done
      done < <(grep -E 'project\("' "$root/$mod/build.gradle.kts" || true)
    fi
  done <<< "$RULES"

  local d dirs=()
  for d in $SIM_SIDE; do [ -d "$root/$d" ] && dirs+=("$root/$d"); done
  if [ ${#dirs[@]} -gt 0 ]; then
    while IFS= read -r f; do
      hits="$(code_lines "$f" | grep -E "app\.arcskip\.($P4_PKGS)\b" || true)"
      [ -n "$hits" ] && { while IFS= read -r h; do echo "SIM SEES PHASE 4  $f:$h"; bad=$((bad + 1)); done <<< "$hits"; }
    done < <(find "${dirs[@]}" -name '*.kt' -not -path '*/build/*' | LC_ALL=C sort)
    while IFS= read -r f; do
      hits="$(sed -E 's/testImplementation\(project\("[^"]*"\)\)//g' "$f" | grep -nE 'project\(":(core:policy|core:wire|monetization|integrity|boards|backend)' || true)"
      [ -n "$hits" ] && { while IFS= read -r h; do echo "SIM DEPENDS P4    $f:$h"; bad=$((bad + 1)); done <<< "$hits"; }
    done < <(find "${dirs[@]}" -name 'build.gradle.kts' -not -path '*/build/*' | LC_ALL=C sort)
  fi
  return $bad
}

selftest() {
  local t ok=0 total=0
  t="$(mktemp -d)"; trap 'rm -rf "$t"' RETURN
  mk() { mkdir -p "$t/$(dirname "$1")"; printf '%s\n' "$2" > "$t/$1"; }
  expect() { total=$((total + 1)); local out; out="$(scan "$t" 2>&1)"; if printf '%s' "$out" | grep -q -- "$2"; then echo "  caught  $1"; ok=$((ok + 1)); else echo "  MISSED  $1"; fi; }
  mk core/policy/src/main/P.kt 'package app.arcskip.policy
// import app.arcskip.sim.Sim  (a comment is fine)
class P'
  mk core/policy/build.gradle.kts 'dependencies { testImplementation(project(":tools:testkit")) }'
  mk monetization/core/src/main/M.kt 'package app.arcskip.monetization
import app.arcskip.policy.AdGate
class M'
  mk monetization/core/build.gradle.kts 'dependencies { api(project(":core:policy")) }'
  mk monetization/android/src/main/A.kt 'package app.arcskip.monetization.android
import android.app.Activity
import com.google.android.libraries.ads.mobile.sdk.MobileAds
import app.arcskip.monetization.AdProvider
class A'
  mk backend/server/src/main/S.kt 'package app.arcskip.backend.server
import app.arcskip.backend.ValidationService
class S'
  mk backend/server/build.gradle.kts 'dependencies { api(project(":backend:validator"))
 testImplementation(project(":monetization:core")) }'
  mk core/sim-core/src/main/Sim.kt 'package app.arcskip.sim
class Sim'
  mk core/sim-core/build.gradle.kts 'dependencies { }'
  total=$((total + 1)); if scan "$t" >/dev/null 2>&1; then echo "  clean   a compliant tree passes (android adapters may use their SDKs; server tests may use client modules)"; ok=$((ok + 1)); else echo "  FALSE ALARM on a compliant tree"; scan "$t"; fi

  mk monetization/core/src/main/B.kt 'package app.arcskip.monetization
import app.arcskip.sim.Sim'
  expect "monetization imports the sim" "WALL IMPORT"; rm "$t/monetization/core/src/main/B.kt"
  mk integrity/core/src/main/C.kt 'package app.arcskip.integrity
val x = app.arcskip.replay.ReplayCodec'
  expect "integrity uses the replay by qualified name" "WALL IMPORT"; rm "$t/integrity/core/src/main/C.kt"
  mk monetization/core/src/main/D.kt 'package app.arcskip.monetization
import app.arcskip.boards.OutboxWorker'
  expect "monetization imports boards (sideways)" "WALL IMPORT"; rm "$t/monetization/core/src/main/D.kt"
  mk monetization/core/src/main/E.kt 'package app.arcskip.monetization
import com.google.android.libraries.ads.mobile.sdk.MobileAds'
  expect "a pure module imports an ad SDK" "NOT PURE"; rm "$t/monetization/core/src/main/E.kt"
  mk core/policy/src/main/F.kt 'package app.arcskip.policy
import android.util.Log'
  expect "policy imports android" "NOT PURE"; rm "$t/core/policy/src/main/F.kt"
  mk backend/server/src/main/G.kt 'package app.arcskip.backend.server
import app.arcskip.monetization.RewardCustomData'
  expect "the server main code imports a client module" "WALL IMPORT"; rm "$t/backend/server/src/main/G.kt"
  mk backend/validator/src/main/V.kt 'package app.arcskip.backend
import app.arcskip.policy.AdGate'
  expect "the validator imports policy" "WALL IMPORT"; rm "$t/backend/validator/src/main/V.kt"
  mk monetization/core/build.gradle.kts 'dependencies { api(project(":core:sim-core")) }'
  expect "monetization depends on sim-core" "WALL DEPENDENCY"
  mk monetization/core/build.gradle.kts 'dependencies { api(project(":core:policy")) }'
  mk backend/server/build.gradle.kts 'dependencies { api(project(":boards:core")) }'
  expect "the server depends on a client module" "WALL DEPENDENCY"
  mk backend/server/build.gradle.kts 'dependencies { api(project(":backend:validator")) }'
  mk core/sim-core/src/main/X.kt 'package app.arcskip.sim
import app.arcskip.monetization.Products'
  expect "the sim imports monetization" "SIM SEES PHASE 4"; rm "$t/core/sim-core/src/main/X.kt"
  mk engine/render/src/main/R.kt 'package app.arcskip.engine.render
val u = app.arcskip.boards.OutboxWorker'
  expect "the renderer names the outbox" "SIM SEES PHASE 4"; rm "$t/engine/render/src/main/R.kt"
  mk engine/host/build.gradle.kts 'dependencies { api(project(":monetization:core")) }'
  expect "the host depends on monetization" "SIM DEPENDS P4"
  echo "$ok of $total checks behaved"
  [ "$ok" -eq "$total" ]
}

if [ "${1:-}" = "--selftest" ]; then selftest; exit $?; fi
scan "."; n=$?
if [ "$n" -eq 0 ]; then echo "phase 4 walls: clean (money, integrity, boards and backend code never see the sim, and the sim never sees them)"; exit 0; fi
echo "phase 4 walls: $n violation(s)"; exit 1
