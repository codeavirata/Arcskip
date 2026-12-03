#!/usr/bin/env bash
# CI version gate: any change to the simulation sources (including Tuning and the committed tables) must come
# with a new Tuning.SIM_VERSION and a refreshed lock file, otherwise old replays would silently stop verifying.
#
#   tools/version-gate.sh            verify
#   tools/version-gate.sh --update   rewrite tools/golden/sim_version.lock (after bumping SIM_VERSION and
#                                    regenerating the golden vectors)
set -eu
cd "$(dirname "$0")/.."
SRC_DIR="${SIMCORE_SRC:-core/sim-core/src/main}"
LOCK="${SIM_LOCK:-tools/golden/sim_version.lock}"
TUNING="$SRC_DIR/kotlin/app/arcskip/sim/Tuning.kt"

version="$(grep -E 'const val SIM_VERSION' "$TUNING" | sed -E 's/.*"([^"]+)".*/\1/')"
hash="$(find "$SRC_DIR" -name '*.kt' | LC_ALL=C sort | while read -r f; do printf '%s\n' "$f"; cat "$f"; done | sha256sum | cut -d' ' -f1)"

if [ "${1:-}" = "--update" ]; then
  echo "$version $hash" > "$LOCK"; echo "lock updated: $version $hash"; exit 0
fi
[ -f "$LOCK" ] || { echo "missing $LOCK (run tools/version-gate.sh --update)"; exit 1; }
read -r lv lh < "$LOCK"
if [ "$lv" = "$version" ] && [ "$lh" = "$hash" ]; then echo "version gate: ok (sim $version)"; exit 0; fi
if [ "$lv" = "$version" ]; then
  echo "version gate: sim-core sources changed but SIM_VERSION is still '$version'. Bump SIM_VERSION, regenerate tools/golden/vectors.golden, then run tools/version-gate.sh --update."; exit 1
fi
echo "version gate: SIM_VERSION is '$version' but the lock says '$lv'. Regenerate the golden vectors and run tools/version-gate.sh --update."; exit 1
