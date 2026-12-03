#!/usr/bin/env bash
# Copies the emulator screenshots (shrunk to JPEG) and the log into the `ci-screenshots` branch, so they can be read
# without downloading a workflow artifact. Usage: tools/publish-shots.sh <shots-dir> <label>
# Needs GH_TOKEN, GITHUB_REPOSITORY and GITHUB_RUN_ID; the job must have `contents: write`.
set -euo pipefail
src="$1"; label="$2"
[ -d "$src" ] || { echo "no $src"; exit 0; }
work="$(mktemp -d)"
url="https://x-access-token:${GH_TOKEN}@github.com/${GITHUB_REPOSITORY}.git"
if git ls-remote --exit-code --heads "$url" ci-screenshots > /dev/null 2>&1; then
  git clone --quiet --depth 1 --branch ci-screenshots "$url" "$work"
else
  git init --quiet "$work"; git -C "$work" checkout --quiet -b ci-screenshots; git -C "$work" remote add origin "$url"
fi
dest="$work/run-${GITHUB_RUN_ID}/${label}"
mkdir -p "$dest"
for f in "$src"/*.png; do
  [ -e "$f" ] || continue
  b="$(basename "${f%.png}")"
  if command -v convert > /dev/null 2>&1; then convert "$f" -resize '900x900>' -quality 82 "$dest/$b.jpg"
  elif command -v magick > /dev/null 2>&1; then magick "$f" -resize '900x900>' -quality 82 "$dest/$b.jpg"
  else cp "$f" "$dest/$b.png"; fi
done
cp "$src"/verdict.txt "$src"/info.txt "$src"/steps.txt "$dest/" 2>/dev/null || true
[ -f "$src/crash.txt" ] && cp "$src/crash.txt" "$dest/"
[ -f "$src/logcat.txt" ] && grep -E "ArcSkip|Arcskip|AndroidRuntime|System.err|DEBUG|OpenGL|Choreographer|skipped" "$src/logcat.txt" | head -300 > "$dest/logcat-filtered.txt" || true
git -C "$work" add -A
git -C "$work" -c user.name="ci" -c user.email="ci@users.noreply.github.com" commit --quiet -m "Screenshots for run ${GITHUB_RUN_ID} (${label})"
for i in 1 2 3 4 5 6; do
  git -C "$work" push --quiet origin ci-screenshots && exit 0
  git -C "$work" pull --quiet --rebase origin ci-screenshots || true
  sleep $((i * 3))
done
echo "could not push screenshots"; exit 0
