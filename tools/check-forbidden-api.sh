#!/usr/bin/env bash
# CI guardrail: core/sim-core main sources must stay deterministic.
# Fails on floating point, kotlin.math / java.lang.Math, wall-clock reads, java.util.Random, hash collections
# (iteration order), shuffle, and any use of System.*. Comments are stripped before scanning.
#
#   tools/check-forbidden-api.sh              scan core/sim-core/src/main
#   tools/check-forbidden-api.sh --selftest   prove the scanner catches each banned construct
set -u
cd "$(dirname "$0")/.." || exit 2
SRC_DIR="${SIMCORE_SRC:-core/sim-core/src/main}"

PATTERNS=(
  '\bFloat\b|\bDouble\b|float literal or type|'
  'kotlin\.math|kotlin.math|'
  'java\.lang\.Math|\bMath\.|java.lang.Math|'
  'System\.|System.*|'
  'java\.util\.Random|\bRandom\b|java.util.Random|'
  'HashMap|HashSet|hashMapOf|hashSetOf|mutableMapOf|mutableSetOf|\bmapOf\(|\bsetOf\(|hash collection|'
  'shuffle|shuffle|'
  '\.toFloat\(|\.toDouble\(|\.toBigDecimal|float conversion|'
  '\b[0-9]+\.[0-9]+([eE][+-]?[0-9]+)?[fF]?\b|floating point literal|'
  '\b[0-9]+[fF]\b|float suffix|'
  '\blazy\b|\bThread\b|\bsynchronized\b|lazy/threads (state must be explicit)|'
)

strip_comments() {
  # remove /* ... */ (multi-line) and // ... comments; keeps line numbers
  awk '
    BEGIN { inblock = 0 }
    {
      line = $0; out = ""
      while (length(line) > 0) {
        if (inblock) {
          i = index(line, "*/")
          if (i == 0) { line = ""; } else { line = substr(line, i + 2); inblock = 0 }
        } else {
          a = index(line, "/*"); b = index(line, "//")
          if (a == 0 && b == 0) { out = out line; line = "" }
          else if (b != 0 && (a == 0 || b < a)) { out = out substr(line, 1, b - 1); line = "" }
          else { out = out substr(line, 1, a - 1); line = substr(line, a + 2); inblock = 1 }
        }
      }
      print out
    }' "$1"
}

scan() {
  local dir="$1" bad=0 f p re label n
  while IFS= read -r f; do
    stripped="$(strip_comments "$f")"
    for p in "${PATTERNS[@]}"; do
      re="${p%%|*}"; rest="${p#*|}"
      # patterns hold: regex|label| ; regex itself may contain '|', so split from the right instead
      label="${p%|}"; label="${label##*|}"
      re="${p%|"$label"|}"
      hits="$(printf '%s\n' "$stripped" | grep -nE -- "$re" || true)"
      if [ -n "$hits" ]; then
        while IFS= read -r h; do echo "FORBIDDEN ($label) $f:$h"; bad=$((bad + 1)); done <<< "$hits"
      fi
    done
  done < <(find "$dir" -name '*.kt' | LC_ALL=C sort)
  return $bad
}

if [ "${1:-}" = "--selftest" ]; then
  tmp="$(mktemp -d)"; trap 'rm -rf "$tmp"' EXIT
  fail=0
  check() { # name, code line
    printf 'package t\nclass T { %s }\n' "$2" > "$tmp/T.kt"
    if scan "$tmp" > /dev/null; then echo "selftest MISSED: $1"; fail=1; else echo "selftest caught: $1"; fi
  }
  check "Float type"      'val a: Float = 1'
  check "Double type"     'val a: Double = 1'
  check "float literal"   'val a = 1.5'
  check "float suffix"    'val a = 2f'
  check "kotlin.math"     'val a = kotlin.math.abs(1)'
  check "Math."           'val a = Math.abs(1)'
  check "System clock"    'val a = System.nanoTime()'
  check "java Random"     'val a = java.util.Random()'
  check "HashMap"         'val a = HashMap<Int, Int>()'
  check "mutableMapOf"    'val a = mutableMapOf<Int, Int>()'
  check "shuffle"         'fun f(l: MutableList<Int>) { l.shuffle() }'
  check "toDouble"        'val a = 1.toDouble()'
  check "lazy"            'val a by lazy { 1 }'
  printf 'package t\n/* Float and 1.5 and System.nanoTime in a comment */\n// kotlin.math Double\nclass T { val a = 1 }\n' > "$tmp/T.kt"
  if scan "$tmp" > /dev/null; then echo "selftest ok: comments are ignored"; else echo "selftest FALSE POSITIVE on comments"; fail=1; fi
  exit $fail
fi

scan "$SRC_DIR"
rc=$?
if [ "$rc" -eq 0 ]; then echo "forbidden-API scan: clean ($(find "$SRC_DIR" -name '*.kt' | wc -l | tr -d ' ') files)"; exit 0; fi
echo "forbidden-API scan: $rc violation(s)"; exit 1
