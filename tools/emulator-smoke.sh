#!/usr/bin/env bash
# Runs inside an Android emulator (started by reactivecircus/android-emulator-runner): installs the debug APK, launches it,
# takes screenshots at a few moments and dumps the log. Usage: tools/emulator-smoke.sh <apk> <out-dir>
# It never fails the job on a crash by itself; it writes a verdict file and the caller decides.
set -uo pipefail
apk="$1"; out="$2"
mkdir -p "$out"
pkg=app.arcskip

adb install -r "$apk" > "$out/install.txt" 2>&1 || { cat "$out/install.txt"; echo "INSTALL FAILED" > "$out/verdict.txt"; exit 1; }
adb logcat -c
size=$(adb shell wm size | tail -1 | sed 's/.*: //' | tr -d '\r')
w=${size%x*}; h=${size#*x}
echo "screen ${w}x${h}" > "$out/info.txt"
adb shell getprop ro.product.model >> "$out/info.txt"

shot() { adb exec-out screencap -p > "$out/$1.png"; }
back() { adb shell input keyevent KEYCODE_BACK; sleep 1.2; }

# The screens are drawn views that carry a content description (their label), so they can be found by name instead of by guessing pixels.
# Prints "x y" for the centre of the first view whose description is $1, or $1 and a detail after a comma.
find_view() {
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
  adb pull /sdcard/ui.xml "$out/ui.xml" > /dev/null 2>&1
  python3 - "$out/ui.xml" "$1" <<'PY'
import re, sys
xml = open(sys.argv[1], encoding="utf-8", errors="replace").read()
for m in re.finditer(r'<node [^>]*?content-desc="([^"]*)"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', xml):
    if m.group(1) == sys.argv[2] or m.group(1).startswith(sys.argv[2] + ", "):
        x1, y1, x2, y2 = map(int, m.groups()[1:])
        print((x1 + x2) // 2, (y1 + y2) // 2)
        sys.exit(0)
sys.exit(1)
PY
}
tapd() {
  local xy
  if xy=$(find_view "$1"); then adb shell input tap $xy; echo "tap '$1' at $xy" >> "$out/steps.txt"; return 0; fi
  echo "NOT FOUND '$1'" >> "$out/steps.txt"; return 1
}
tapf() { adb shell input tap "$(( w * $1 / 100 ))" "$(( h * $2 / 100 ))"; }

# the system's "Viewing full screen" tip would cover the game and dim it; mark it as already seen
adb shell settings put secure immersive_mode_confirmations confirmed > /dev/null 2>&1 || true
adb shell am start -W -n "$pkg/.MainActivity" > "$out/start.txt" 2>&1
sleep 6;  shot 01-home
adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb pull /sdcard/ui.xml "$out/ui-home.xml" > /dev/null 2>&1

tapd "Settings" ; sleep 1.5; shot 03-settings
adb shell input swipe $((w/2)) $((h*75/100)) $((w/2)) $((h*20/100)) 300; sleep 1; shot 03b-settings-more
# sample ads (test builds only): the rewarded and the full-screen one
tapd "Reward" ; sleep 2; shot 03c-ad-rewarded
sleep 6; shot 03d-ad-rewarded-done
tapd "Continue" || tapd "Close (no reward)" || true; sleep 1
tapd "Full" ; sleep 2; shot 03e-ad-fullscreen
sleep 4; tapd "Close" || tapd "Continue" || true; sleep 1
tapd "+500 test shards" ; sleep 1
back
tapd "Ranks" ; sleep 4; shot 04-ranks
back
tapd "Shop" ; sleep 2; shot 05-shop
back
shot 06-home-again
# the progression screens: Daily Seed, Missions, Locker (with test shards, so there is something to unlock)
tapd "Daily seed" ; sleep 2; shot 06a-daily
back
tapd "Missions" ; sleep 2; shot 06b-missions
back
tapd "Locker" ; sleep 2; shot 06c-locker
tapd "Unlock" ; sleep 1.5; shot 06d-locker-unlocked
adb shell input swipe $((w/2)) $((h*75/100)) $((w/2)) $((h*20/100)) 300; sleep 1; shot 06e-locker-more
back

# play: the camera follows the orb from planet to planet; a burst of shots around each tap shows the glide
tapd "Play" ; sleep 2.2; shot 07-countdown
sleep 2.5; shot 08-play-start
for i in 1 2 3 4 5 6; do
  tapf 50 60; shot "09-glide-$i-a"; shot "09-glide-$i-b"; sleep 0.5
done
adb shell input keyevent KEYCODE_BACK; sleep 1.5; shot 10-paused
adb shell input keyevent KEYCODE_BACK; sleep 5; shot 11-resumed
for i in 1 2 3; do tapf 50 60; sleep 0.9; done
sleep 30; shot 12-later
sleep 15; shot 13-gameover
tapd "Play again" ; sleep 3; shot 14-second-run
adb shell input keyevent KEYCODE_BACK; sleep 1.5
adb shell input keyevent KEYCODE_BACK; sleep 2; shot 15-back-to-menu
adb shell input keyevent KEYCODE_HOME; sleep 2
adb shell am start -n "$pkg/.MainActivity" > /dev/null 2>&1; sleep 5; shot 16-returned
tapd "Not now" || true; sleep 1 # the sign-in offer comes up once, back in the menu after the first run

# a Daily Seed run (uses the free attempt), then practise
tapd "Daily seed" || { back; tapd "Daily seed"; } ; sleep 1.5
tapd "Play today's seed" ; sleep 6; shot 17-daily-play
tapf 50 60; sleep 1; tapf 50 60; sleep 1
adb shell input keyevent KEYCODE_BACK; sleep 1.5; shot 18-daily-paused
adb shell input keyevent KEYCODE_BACK; sleep 5
sleep 40; shot 19-daily-over
tapd "Back to Daily" ; sleep 2.5; shot 20-daily-after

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
