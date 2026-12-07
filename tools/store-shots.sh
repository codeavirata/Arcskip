#!/usr/bin/env bash
# Store-listing screenshots. Runs inside an Android emulator (started by reactivecircus/android-emulator-runner):
# installs the debug APK, sets the screen to 1080x1920 (Google Play wants no side more than twice the other) and walks the
# game's screens, saving many frames so the best ones can be picked by eye.
# Usage: tools/store-shots.sh <apk> <out-dir>
#
# Why this is separate from emulator-smoke.sh: on a slow CI emulator the system launcher can raise "Pixel Launcher isn't
# responding". That dialog hides the game from uiautomator (every label is then "NOT FOUND") and swallows taps, so the smoke
# run only ever saw the home screen. Here system error dialogs are switched off first.
set -uo pipefail
apk="$1"; out="$2"
mkdir -p "$out"
pkg=app.arcskip
steps="$out/steps.txt"; : > "$steps"
note() { echo "$*" >> "$steps"; }

adb shell settings put global hide_error_dialogs 1 > /dev/null 2>&1 || true
adb shell settings put global window_animation_scale 0 > /dev/null 2>&1 || true
adb shell settings put global transition_animation_scale 0 > /dev/null 2>&1 || true
adb shell settings put secure immersive_mode_confirmations confirmed > /dev/null 2>&1 || true
adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS > /dev/null 2>&1 || true
adb shell wm size 1080x1920 > /dev/null 2>&1 || true
adb shell wm density 420 > /dev/null 2>&1 || true
sleep 3

adb install -r "$apk" > "$out/install.txt" 2>&1 || { cat "$out/install.txt"; echo "INSTALL FAILED" > "$out/verdict.txt"; exit 1; }
adb logcat -c
size=$(adb shell wm size | tail -1 | sed 's/.*: //' | tr -d '\r')
w=${size%x*}; h=${size#*x}
echo "screen ${w}x${h}" > "$out/info.txt"
adb shell getprop ro.product.model >> "$out/info.txt"

n=0
shot() { adb exec-out screencap -p > "$out/$1.png"; }
back() { adb shell input keyevent KEYCODE_BACK; sleep 1.5; }
tapf() { adb shell input tap "$(( w * $1 / 100 ))" "$(( h * $2 / 100 ))"; }
swipe_up() { adb shell input swipe $((w/2)) $((h*72/100)) $((w/2)) $((h*28/100)) 350; sleep 1; }

dump() { adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb pull /sdcard/ui.xml "$out/ui.xml" > /dev/null 2>&1; }
# the labels on screen, so a wrong name can be fixed from the log without another guess
descs() {
  dump
  python3 - "$out/ui.xml" <<'PY' >> "$steps"
import re, sys
xml = open(sys.argv[1], encoding="utf-8", errors="replace").read()
seen = []
for m in re.finditer(r'content-desc="([^"]+)"', xml):
    d = m.group(1)[:50]
    if d not in seen: seen.append(d)
print("   labels: " + " | ".join(seen[:45]))
PY
}
# centre of the first view whose description matches the regex $1
find_re() {
  dump
  python3 - "$out/ui.xml" "$1" <<'PY'
import re, sys
xml = open(sys.argv[1], encoding="utf-8", errors="replace").read()
pat = re.compile(sys.argv[2])
for m in re.finditer(r'<node [^>]*?content-desc="([^"]*)"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', xml):
    if pat.search(m.group(1)):
        x1, y1, x2, y2 = map(int, m.groups()[1:])
        print((x1 + x2) // 2, (y1 + y2) // 2)
        sys.exit(0)
sys.exit(1)
PY
}
tapre() {
  local xy
  if xy=$(find_re "$1"); then adb shell input tap $xy; note "tap /$1/ at $xy"; return 0; fi
  note "NOT FOUND /$1/"; return 1
}

adb shell am start -W -n "$pkg/.MainActivity" > "$out/start.txt" 2>&1
sleep 14
for i in 1 2 3; do shot "s01-home-$i"; sleep 2; done
note "== home"; descs

if [ "${PLAY_ONLY:-0}" != 1 ]; then
# test shards (test builds only) so there is something to unlock in the Locker; the button is far down the settings list
tapre '^Gear$'; sleep 1.5; shot s02-settings
found=0
for k in 1 2 3 4 5 6; do
  swipe_up
  if xy=$(find_re 'TEST SHARDS'); then found=1; shot "s02b-settings-test-$k"; note "test-shards button at $xy after $k swipes"; break; fi
done
descs
if [ "$found" = 1 ]; then for i in 1 2 3 4 5 6; do adb shell input tap $xy; sleep 0.7; done; fi
back

# sectors: the five worlds and 50 sectors (opened from the deepest-reach panel)
tapre 'DEEPEST|SECTOR|NO RUNS'; sleep 2.5; shot s03-sectors; note "== sectors"; descs
swipe_up; shot s03b-sectors-more
swipe_up; shot s03c-sectors-more
back

tapre '^(ORBS|LOCKER)$'; sleep 2.5; shot s04-orbs; note "== orbs"; descs
tapre '^UNLOCK'; sleep 1.5; shot s04b-orbs-unlocked
swipe_up; shot s04c-orbs-more
swipe_up; shot s04d-orbs-more
back

tapre '^MISSIONS$'; sleep 2.5; shot s05-missions; note "== missions"; descs
swipe_up; shot s05b-missions-more
back

tapre '^RANKS$'; sleep 5; shot s06-ranks; note "== ranks"; descs
swipe_up; shot s06b-ranks-more
back

tapre '^SHOP$'; sleep 2.5; shot s07-shop; note "== shop"; descs
for i in 1 2 3 4; do swipe_up; shot "s07-shop-$i"; done
back

tapre '^DAILY$'; sleep 2.5; shot s08-daily; note "== daily"; descs
back

fi

# back on the home screen for certain (one BACK too many leaves the app and the launcher is all that is left)
adb shell am start -n "$pkg/.MainActivity" > /dev/null 2>&1; sleep 4
shot s09-home-again; note "== home again"; descs

# play: the camera follows the orb from planet to planet; many frames at many moments
tapre '^PLAY$'; sleep 2.5; shot s10-first-screen; note "== after first PLAY"; descs
# the first run is a guided tutorial (NEXT / START / SKIP): get through it, then play a normal run
for k in 1 2 3 4 5 6 7 8; do
  if tapre '^SKIP$' || tapre '^START$' || tapre '^NEXT$' || tapre '^GOT IT$'; then sleep 1.5; shot "s10-tutorial-$k"; else break; fi
done
sleep 1; descs
# still on the home screen (the tutorial only closed)? press PLAY again for a normal run
if find_re '^PLAY$' > /dev/null; then tapre '^PLAY$'; sleep 2.2; fi
for k in 1 2 3 4; do
  if tapre '^SKIP$' || tapre '^START$' || tapre '^NEXT$'; then sleep 1.5; else break; fi
done
shot s10-countdown
sleep 2.5; shot s10b-play-start
# several runs, each ended by itself; after every few taps look for the Run Report and keep it (the best score is picked afterwards)
for r in 1 2 3 4 5 6; do
  got=0
  for t in $(seq 1 30); do
    tapf 50 60
    case $((t % 3)) in 0) sleep 0.45;; 1) sleep 0.8;; 2) sleep 0.6;; esac
    if [ $((t % 3)) = 0 ]; then shot "r$r-play-$t"; fi
    if [ $((t % 4)) = 0 ] && find_re 'PLAY AGAIN' > /dev/null; then
      sleep 1.5; shot "r$r-report-a"; sleep 2; shot "r$r-report-b"; got=1; break
    fi
  done
  note "== run $r report=$got"; descs
  if [ "$got" = 1 ]; then tapre '^PLAY AGAIN$'; sleep 2.5; else sleep 3; if find_re 'PLAY AGAIN' > /dev/null; then tapre '^PLAY AGAIN$'; sleep 2.5; fi; fi
done

adb logcat -d > "$out/logcat.txt" 2>&1
if grep -q "FATAL EXCEPTION" "$out/logcat.txt"; then
  echo "CRASH" > "$out/verdict.txt"
  grep -A 25 "FATAL EXCEPTION" "$out/logcat.txt" | head -60 > "$out/crash.txt"
elif ! adb shell pidof "$pkg" > /dev/null 2>&1; then
  echo "NOT RUNNING" > "$out/verdict.txt"
else
  echo "RUNNING" > "$out/verdict.txt"
fi
cat "$out/verdict.txt"
